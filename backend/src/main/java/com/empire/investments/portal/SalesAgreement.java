package com.empire.investments.portal;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.ops.OpsService;
import com.empire.investments.recorddocs.RecordDoc;
import com.empire.investments.recorddocs.RecordDocRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.*;
import com.lowagie.text.pdf.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The agreements that go with every solar quotation, and that accepting the quotation in the customer portal accepts:
 * the Sales Agreement for a cash sale or the Supply, Installation, Finance and Access Agreement for a financed one (whose
 * signatures and the 2 guarantors' Schedule D are still completed before installation), and the SolarCare Extended
 * Warranty Agreement when the quotation includes a SolarCare plan. The wording is in legal/*-agreement.json; the
 * customer's and Empire's details, the finance terms and the plan are filled in from the quotation, the Customers tab and
 * Settings. Customers read a PDF (logo letterhead, the faded logo behind every page); the copy that is kept is a Word
 * document built on Empire's own Word layout (legal/agreement-shell.docx: letterhead, header, footer and watermark),
 * filed under Green Energy on the Legal tab's Contracts register when the customer accepts.
 */
@Service
public class SalesAgreement {

    private static final Logger log = LoggerFactory.getLogger(SalesAgreement.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final String CONTRACTS = "Legal_Contracts";
    static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    /** The three agreements: number prefix, name, the Contracts register type, wording file and file-name word. */
    public enum Kind {
        CASH("SA-", "Sales Agreement", "Sales agreement", "legal/sales-agreement.json", "Sales-Agreement"),
        FINANCE("FA-", "Supply, Installation, Finance and Access Agreement", "Supply, Installation, Finance and Access Agreement",
                "legal/finance-agreement.json", "Finance-Agreement"),
        SOLARCARE("SC-", "Empire SolarCare Extended Warranty Agreement", "SolarCare extended warranty agreement",
                "legal/solarcare-agreement.json", "SolarCare-Agreement");

        final String prefix, title, contractType, resource, file;

        Kind(String prefix, String title, String contractType, String resource, String file) {
            this.prefix = prefix;
            this.title = title;
            this.contractType = contractType;
            this.resource = resource;
            this.file = file;
        }

        public static Kind of(String s) {
            for (Kind k : values()) if (k.name().equalsIgnoreCase(s)) return k;
            throw new IllegalArgumentException("Unknown agreement");
        }
    }

    private final OpsService ops;
    private final PrivateStorage storage;
    private final RecordDocRepository docs;
    private final Map<Kind, JsonNode> templates = new EnumMap<>(Kind.class);
    private final byte[] logo, shell;

    public SalesAgreement(OpsService ops, PrivateStorage storage, RecordDocRepository docs) throws IOException {
        this.ops = ops;
        this.storage = storage;
        this.docs = docs;
        ObjectMapper m = new ObjectMapper();
        for (Kind k : Kind.values())
            try (InputStream in = new ClassPathResource(k.resource).getInputStream()) { templates.put(k, m.readTree(in)); }
        this.logo = bytes("static/images/logo.png");
        this.shell = bytes("legal/agreement-shell.docx");
    }

    private static byte[] bytes(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) { return in.readAllBytes(); } catch (IOException e) { return null; }
    }

    static String s(Map<String, Object> r, String k) {
        Object v = r == null ? null : r.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    static double num(Map<String, Object> r, String k) {
        try { return Double.parseDouble(s(r, k).replace(",", "")); } catch (NumberFormatException e) { return 0; }
    }

    private static String or(String a, String b) { return a == null || a.isBlank() ? b : a; }

    static String money(double v) { return String.format(Locale.ENGLISH, "%,.0f", v); }

    static boolean financed(Map<String, Object> quote) { return "Financed".equalsIgnoreCase(s(quote, "sale_type")); }

    static boolean solarcare(Map<String, Object> quote) { return !s(quote, "warranty_plan").isEmpty(); }

    /** The agreements that go with this quotation: the sale's (cash or finance), then SolarCare when a plan is on it. */
    public static List<Kind> kinds(Map<String, Object> quote) {
        List<Kind> out = new ArrayList<>();
        out.add(financed(quote) ? Kind.FINANCE : Kind.CASH);
        if (solarcare(quote)) out.add(Kind.SOLARCARE);
        return out;
    }

    public static String number(Map<String, Object> quote, Kind k) { return k.prefix + s(quote, "quote_no"); }

    public static String fileName(Map<String, Object> quote, Kind k, String ext) { return number(quote, k) + "-" + k.file + "." + ext; }

    /** For the portal and the staff screens: each agreement's kind, number and name. */
    public static List<Map<String, Object>> list(Map<String, Object> quote) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Kind k : kinds(quote)) out.add(Map.of("kind", k.name(), "number", number(quote, k), "title", k.title));
        return out;
    }

    /** Finance terms for the quotation, worked out as the sale will be: the minimum deposit on the price (yearly
     *  maintenance, when it is in the loan, is financed in full), the rest over the term at the yearly rate in Settings. */
    record Terms(double cash, double deposit, double financed, int term, double instalment, double total, double credit) {}

    static Terms terms(Map<String, Object> quote, JsonNode settings) {
        double maint = num(quote, "maintenance_price_excl_vat");
        // maintenance years prepaid after the first are paid upfront, outside the loan
        double extra = num(quote, "maintenance_extra_years_excl_vat");
        double cash = num(quote, "subtotal_excl_vat");
        double net = cash - maint - extra;
        double deposit = Math.round(net * settings.path("minDeposit").asDouble(0.6));
        double financedAmt = net - deposit + maint;
        int term = Math.max(1, settings.path("termMonths").asInt(12));
        double r = settings.path("apr").asDouble(0.25) / 12;
        double inst = Math.round(r == 0 ? financedAmt / term : financedAmt * r * Math.pow(1 + r, term) / (Math.pow(1 + r, term) - 1));
        double total = deposit + extra + inst * term;
        return new Terms(cash, deposit, financedAmt, term, inst, total, total - cash);
    }

    /** The SolarCare plan in words, as the quotation has it (annual, or prepaid for a number of years). */
    static String planText(Map<String, Object> quote) {
        String plan = s(quote, "warranty_plan");
        if (plan.isEmpty()) return "";
        if ("Annual".equalsIgnoreCase(plan)) return "SolarCare annual plan: one additional year at a time, renewed each year";
        String years = s(quote, "warranty_years").replaceAll("\\.0$", "");
        return "SolarCare prepaid plan: " + (years.isEmpty() ? "" : years + " additional year" + ("1".equals(years) ? "" : "s"));
    }

    /** What fills the gaps: the quotation, the customer's record and Empire's details from Settings. */
    static Map<String, String> values(Map<String, Object> quote, Map<String, Object> customer, JsonNode settings, Kind k) {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("quote_no", s(quote, "quote_no"));
        v.put("number", number(quote, k));
        v.put("customer", or(s(quote, "customer"), s(customer, "full_name")));
        v.put("address", or(s(customer, "address_with_landmark"), "(address not recorded)"));
        v.put("phone", or(s(customer, "phone"), or(s(customer, "whatsapp"), "(not recorded)")));
        v.put("email", or(s(customer, "email"), "(not recorded)"));
        v.put("company", settings.path("companyName").asText("Empire International Limited"));
        v.put("rc", settings.path("rcNumber").asText(""));
        v.put("co_address", settings.path("address").asText(""));
        v.put("co_phone", settings.path("phone").asText(""));
        v.put("co_email", settings.path("email").asText(""));
        v.put("bank_name", settings.path("bankName").asText(""));
        v.put("account_no", settings.path("accountNumber").asText(""));
        v.put("account_name", settings.path("accountName").asText(""));
        v.put("package", or(s(quote, "package"), "Custom"));
        Terms t = terms(quote, settings);
        v.put("term", String.valueOf(t.term()));
        v.put("cash_price", money(t.cash()));
        v.put("vat", money(num(quote, "vat")));
        v.put("deposit", money(t.deposit()));
        v.put("financed", money(t.financed()));
        v.put("instalment", money(t.instalment()));
        double wp = num(quote, "warranty_price_excl_vat"), wv = Math.round(wp * settings.path("vatRate").asDouble(0.075));
        v.put("warranty_plan_text", planText(quote));
        v.put("warranty_price", money(wp));
        v.put("warranty_vat", money(wv));
        v.put("warranty_total", money(wp + wv));
        return v;
    }

    static String fillIn(String text, Map<String, String> v) {
        String out = text;
        for (Map.Entry<String, String> e : v.entrySet()) out = out.replace("{" + e.getKey() + "}", e.getValue());
        return out;
    }

    private Map<String, Object> customerOf(Map<String, Object> quote) {
        String id = s(quote, "customer_id"), name = s(quote, "customer");
        List<Map<String, Object>> cs = ops.computedAll().getOrDefault("Customers", List.of());
        for (Map<String, Object> c : cs) if (!id.isEmpty() && id.equalsIgnoreCase(s(c, "customer_id"))) return c;
        for (Map<String, Object> c : cs) if (!name.isEmpty() && name.equalsIgnoreCase(s(c, "full_name"))) return c;
        return Map.of();
    }

    /** One agreement for one quotation, filled in: number, title, date, blocks and how it was accepted. */
    public Map<String, Object> filled(Map<String, Object> quote, Kind k) {
        JsonNode tpl = templates.get(k);
        JsonNode settings = ops.settings();
        Map<String, String> v = values(quote, customerOf(quote), settings, k);
        List<Map<String, Object>> blocks = new ArrayList<>();
        for (JsonNode b : tpl.path("blocks")) {
            Map<String, Object> o = new LinkedHashMap<>();
            if (b.has("meta")) continue;
            if (b.has("h")) { o.put("h", fillIn(b.path("h").asText(), v)); o.put("lvl", b.path("lvl").asText("Heading1")); }
            else if (b.has("table")) {
                List<List<String>> rows = new ArrayList<>();
                if (b.path("table").isTextual()) rows = scheduleA(quote, settings);
                else for (JsonNode r : b.path("table")) {
                    List<String> cells = new ArrayList<>();
                    for (JsonNode c : r) cells.add(fillIn(c.asText(""), v));
                    rows.add(cells);
                }
                o.put("table", rows);
            } else if (b.has("b")) o.put("b", fillIn(b.path("b").asText(), v));
            else { o.put("n", b.path("n").asText("")); o.put("x", fillIn(b.path("x").asText(""), v)); }
            blocks.add(o);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", k.name());
        out.put("number", number(quote, k));
        out.put("quote_no", s(quote, "quote_no"));
        out.put("date", s(quote, "quote_date"));
        out.put("title", tpl.path("title").asText(k.title));
        out.put("financed", k == Kind.FINANCE);
        out.put("version", tpl.path("version").asText(""));
        out.put("blocks", blocks);
        out.put("accepted", acceptedLine(quote));
        return out;
    }

    /** Schedule A for a financed quotation: this order's price, deposit, amount financed and instalments. */
    static List<List<String>> scheduleA(Map<String, Object> quote, JsonNode settings) {
        Terms t = terms(quote, settings);
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("Item", "Amount (₦, excluding VAT)"));
        rows.add(List.of("Package", or(s(quote, "package"), "Custom") + " (Quotation " + s(quote, "quote_no") + ")"));
        rows.add(List.of("Cash price", money(t.cash())));
        rows.add(List.of("Minimum deposit", money(t.deposit())));
        rows.add(List.of("Amount financed", money(t.financed())));
        rows.add(List.of("Instalments", t.term() + " monthly"));
        rows.add(List.of("Monthly payment", money(t.instalment())));
        double extra = num(quote, "maintenance_extra_years_excl_vat");
        if (extra > 0) rows.add(List.of("Yearly maintenance, years 2 to " + com.empire.investments.ops.OpsCalculator.maintYears(quote) + ", prepaid with the deposit", money(extra)));
        rows.add(List.of(extra > 0 ? "Total payable (deposit, prepaid maintenance and instalments)" : "Total payable (deposit plus instalments)", money(t.total())));
        rows.add(List.of("Credit charge (total payable minus cash price)", money(t.credit())));
        rows.add(List.of("VAT, payable in full with the deposit", money(num(quote, "vat"))));
        // the SolarCare plan on a financed order is paid in full with the deposit (its VAT is in the VAT line)
        double wp = num(quote, "warranty_price_excl_vat");
        if (wp > 0) rows.add(List.of("SolarCare extended warranty, paid in full with the deposit", money(wp)));
        return rows;
    }

    /** The acceptance line kept on the quotation's notes, if the customer has accepted. */
    public static String acceptedLine(Map<String, Object> quote) {
        for (String line : s(quote, "notes").split("\n"))
            if (line.startsWith("Agreement") && line.contains(" accepted with Quotation ")) return line.trim();
        return "";
    }

    /** The line written when the customer accepts: which agreements, when, and which portal account. */
    public static String acceptance(Map<String, Object> quote, User u, LocalDateTime at) {
        List<String> names = new ArrayList<>();
        for (Kind k : kinds(quote)) names.add(number(quote, k) + " (" + k.title + ")");
        return (names.size() == 1 ? "Agreement " : "Agreements ") + String.join(" and ", names) + " accepted with Quotation "
                + s(quote, "quote_no") + " in the Empire customer portal on "
                + at.format(DateTimeFormatter.ofPattern("d MMMM yyyy 'at' HH:mm", Locale.ENGLISH)) + " (Lagos time), portal account " + u.getUsername() + ".";
    }

    private static String closing(Map<String, Object> f, String acceptedText) {
        if (acceptedText != null && !acceptedText.isBlank()) return acceptedText;
        return "Not yet accepted. Accepting Quotation " + f.get("quote_no") + " in the Empire customer portal accepts this Agreement."
                + (Boolean.TRUE.equals(f.get("financed")) ? " The signatures in clause 19 and the 2 guarantors' Schedule D are still completed before installation." : "");
    }

    // ------------------------------------------------------------------ PDF, to read; Word, to keep

    private static String metaLine(Map<String, Object> f) {
        return "Agreement No.: " + f.get("number") + "     Quotation No.: " + f.get("quote_no") + "     Date: " + f.get("date");
    }

    /** The agreement as a PDF: letterhead with the logo, the logo faded behind every page, page numbers. */
    @SuppressWarnings("unchecked")
    public byte[] pdf(Map<String, Object> quote, Kind k, String acceptedText) {
        Map<String, Object> f = filled(quote, k);
        return LetterDoc.pdf(logo, ops.settings(), String.valueOf(f.get("title")), f.get("number") + " · " + f.get("title"), metaLine(f),
                (List<Map<String, Object>>) f.get("blocks"), closing(f, acceptedText), acceptedText != null && !acceptedText.isBlank());
    }

    /** The agreement as a Word document, on Empire's Word layout (letterhead, header, footer and the logo watermark). */
    @SuppressWarnings("unchecked")
    public byte[] docx(Map<String, Object> quote, Kind k, String acceptedText) throws IOException {
        Map<String, Object> f = filled(quote, k);
        return LetterDoc.docx(shell, ops.settings(), String.valueOf(f.get("title")), metaLine(f),
                (List<Map<String, Object>>) f.get("blocks"), closing(f, acceptedText));
    }

    // ------------------------------------------------------------------ filing

    /**
     * When the customer accepts the quotation: each of its agreements, with the acceptance written on it, goes on the
     * Contracts register under Green Energy with its Word copy attached. Never stops the acceptance itself: a failure is
     * logged. Returns the contract numbers filed.
     */
    public List<String> file(Map<String, Object> quote, String acceptedText, User by) {
        List<String> filed = new ArrayList<>();
        String quoteNo = s(quote, "quote_no"), who = by == null ? "customer-portal" : by.getUsername();
        for (Kind k : kinds(quote)) {
            try {
                String number = number(quote, k);
                Optional<Map<String, Object>> had = ops.computedAll().getOrDefault(CONTRACTS, List.of()).stream()
                        .filter(c -> s(c, "title").startsWith(number + " ")).findFirst();
                if (had.isPresent()) { filed.add(s(had.get(), "contract_no")); continue; }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("title", number + " " + k.title + ", Quotation " + quoteNo);
                row.put("party", s(quote, "customer"));
                row.put("contract_type", k.contractType);
                row.put("business", "Green Energy");
                row.put("start_date", LocalDateTime.now(LAGOS).toLocalDate().toString());
                double value = k == Kind.SOLARCARE ? num(quote, "warranty_price_excl_vat") : num(quote, "total_incl_vat");
                if (value > 0) row.put("value", value);
                // the finance agreement is still signed by both (and the 2 guarantors) before installation
                row.put("signed_by_both", k == Kind.FINANCE ? "No" : "Yes");
                row.put("where_kept", "In the app: this record's documents (Word). Copies to OneDrive Green Energy business on request.");
                row.put("notes", acceptedText);
                String key = ops.systemCreate(CONTRACTS, row, who);
                byte[] word = docx(quote, k, acceptedText);
                String name = fileName(quote, k, "docx");
                String storageKey = "record-docs/" + CONTRACTS + "/" + key.replaceAll("[^A-Za-z0-9_-]", "_") + "/" + UUID.randomUUID() + "-" + name;
                storage.put(storageKey, word, DOCX);
                RecordDoc d = new RecordDoc();
                d.setSheet(CONTRACTS);
                d.setRecordKey(key);
                d.setFileName(name);
                d.setContentType(DOCX);
                d.setSizeBytes(word.length);
                d.setStorageKey(storageKey);
                d.setUploadedBy(who);
                d.setUploadedAt(LocalDateTime.now(LAGOS));
                docs.save(d);
                Audit.note("Filed the accepted " + k.title, CONTRACTS + " " + key, number + " / " + quoteNo);
                filed.add(key);
            } catch (Exception e) {
                log.warn("{} for {} not filed", k.title, quoteNo, e);
            }
        }
        return filed;
    }
}
