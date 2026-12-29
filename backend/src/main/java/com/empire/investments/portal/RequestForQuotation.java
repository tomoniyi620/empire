package com.empire.investments.portal;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * A request for quotation to a supplier (the RFQs tab, admins only), made from Empire's RFQ template
 * (legal/request-for-quotation.json, from "Empire Request for Quotation Template.docx"): the RFQ's dates, the supplier and
 * Empire's details are filled in, Schedule 1 lists the RFQ's lines (with what the supplier quoted, once it is back) and
 * Schedule 2 shows how the packages are built, from the Package BOM. As a PDF to send, or as a Word document to keep.
 */
@RestController
@RequestMapping("/api/rfq")
public class RequestForQuotation {

    static final String SHEET = "RFQs", LINES = "RFQ_Lines";

    private final OpsService ops;
    private final OpsAccess access;
    private final JsonNode template;
    private final byte[] logo, shell;

    public RequestForQuotation(OpsService ops, OpsAccess access) throws IOException {
        this.ops = ops;
        this.access = access;
        try (InputStream in = new ClassPathResource("legal/request-for-quotation.json").getInputStream()) {
            this.template = new ObjectMapper().readTree(in);
        }
        this.logo = bytes("static/images/logo.png");
        this.shell = bytes("legal/agreement-shell.docx");
    }

    private static byte[] bytes(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) { return in.readAllBytes(); } catch (IOException e) { return null; }
    }

    private static String s(Map<String, Object> r, String k) { return SalesAgreement.s(r, k); }

    private static double num(Map<String, Object> r, String k) { return SalesAgreement.num(r, k); }

    private static String date(String iso) {
        if (iso == null || iso.isBlank()) return "";
        try { return LocalDate.parse(iso.substring(0, 10)).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)); }
        catch (RuntimeException e) { return iso; }
    }

    private static String blank(String v, String line) { return v == null || v.isBlank() ? line : v; }

    private static String money(double v) { return v > 0 ? SalesAgreement.money(v) : ""; }

    // ------------------------------------------------------------------ access

    private Map<String, Object> rfq(UserDetails p, String no) {
        User u = ops.user(p.getUsername());
        if (u == null || !access.canView(u, SHEET)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Requests for quotation are for admins");
        return ops.computedAll().getOrDefault(SHEET, List.of()).stream()
                .filter(r -> no.trim().equalsIgnoreCase(s(r, "rfq_no"))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "RFQ not found"));
    }

    /** The template's item list (Schedule 1), to start a new RFQ's lines from. */
    @GetMapping("/template-lines")
    public List<Map<String, Object>> templateLines(@AuthenticationPrincipal UserDetails p) {
        User u = ops.user(p.getUsername());
        if (u == null || !access.canView(u, SHEET)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Requests for quotation are for admins");
        List<Map<String, Object>> out = new ArrayList<>();
        for (JsonNode l : template.path("defaultLines"))
            out.add(Map.of("description", l.path("description").asText(), "unit", l.path("unit").asText("pc")));
        return out;
    }

    @GetMapping("/{no}.pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String no, @AuthenticationPrincipal UserDetails p) {
        Map<String, Object> r = rfq(p, no);
        return PortalQuotes.pdfResponse(pdf(r), fileName(r, "pdf"));
    }

    @GetMapping("/{no}.docx")
    public ResponseEntity<byte[]> word(@PathVariable String no, @AuthenticationPrincipal UserDetails p) throws IOException {
        Map<String, Object> r = rfq(p, no);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(SalesAgreement.DOCX))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName(r, "docx")).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(docx(r));
    }

    // ------------------------------------------------------------------ the document

    /** RFQ-0001-Supplier-Name.pdf: the RFQ number and the supplier, as the template asks suppliers to name their reply. */
    static String fileName(Map<String, Object> r, String ext) {
        String sup = s(r, "supplier").replaceAll("[^A-Za-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return s(r, "rfq_no") + (sup.isEmpty() ? "" : "-" + sup) + "-Request-for-Quotation." + ext;
    }

    private boolean returned(Map<String, Object> r) {
        return List.of("returned", "awarded", "not awarded").contains(s(r, "status").toLowerCase(Locale.ROOT));
    }

    Map<String, String> values(Map<String, Object> r, JsonNode st) {
        Map<String, String> v = new HashMap<>();
        String line = "____________________";
        v.put("company", st.path("companyName").asText("Empire International Limited"));
        v.put("rc", st.path("rcNumber").asText(""));
        v.put("co_address", st.path("address").asText(""));
        v.put("co_email", st.path("email").asText(""));
        v.put("rfq_no", s(r, "rfq_no"));
        v.put("date_issued", blank(date(s(r, "date_issued")), line));
        String closing = String.join(" at ", java.util.stream.Stream.of(date(s(r, "closing_date")), s(r, "closing_time")).filter(x -> !x.isBlank()).toList());
        v.put("closing", blank(closing, "____________ at ____________"));
        v.put("questions_by", blank(date(s(r, "questions_by")), line));
        v.put("empire_contact", blank(s(r, "empire_contact"), st.path("phone").asText(line)));
        v.put("supplier", blank(s(r, "supplier"), line));
        v.put("supplier_contact", blank(s(r, "supplier_contact"), line));
        v.put("supplier_email", blank(s(r, "supplier_email"), line));
        v.put("supplier_address", blank(s(r, "supplier_address"), line));
        String vat = s(r, "prices_include_vat");
        v.put("vat_box", ("Included".equalsIgnoreCase(vat) ? "[X]" : "[ ]") + " included  " + ("Excluded".equalsIgnoreCase(vat) && returned(r) ? "[X]" : "[ ]") + " excluded");
        v.put("lines_total", blank(money(num(r, "lines_total")), "____________"));
        v.put("delivery_cost", blank(money(num(r, "delivery_cost")), "____________"));
        v.put("vat_quoted", blank(money(num(r, "vat_quoted")), "____________"));
        return v;
    }

    /** Schedule 1: the RFQ's lines, or the template's list when it has none yet; the supplier's columns once it is back. */
    List<List<String>> items(Map<String, Object> r) {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("No.", "Description and minimum specification", "Unit", "Qty", "Brand, model and warranty offered", "Unit price (₦)", "Total (₦)", "Lead time (days)"));
        String no = s(r, "rfq_no");
        List<Map<String, Object>> lines = ops.computedAll().getOrDefault(LINES, List.of()).stream()
                .filter(l -> no.equalsIgnoreCase(s(l, "rfq_no"))).toList();
        int i = 0;
        if (lines.isEmpty()) {
            for (JsonNode l : template.path("defaultLines"))
                rows.add(List.of(String.valueOf(++i), l.path("description").asText(), l.path("unit").asText("pc"), "", "", "", "", ""));
            rows.add(List.of(String.valueOf(++i), "Other items: ______________________", "", "", "", "", "", ""));
            return rows;
        }
        for (Map<String, Object> l : lines) {
            double q = num(l, "qty");
            rows.add(List.of(String.valueOf(++i), s(l, "description"), s(l, "unit"), q > 0 ? SalesAgreement.money(q) : "",
                    s(l, "brand_model_offered"), money(num(l, "unit_price")), money(num(l, "line_total")),
                    num(l, "lead_time_days") > 0 ? SalesAgreement.money(num(l, "lead_time_days")) : ""));
        }
        return rows;
    }

    /** Schedule 2: each package's panels, inverters and batteries, from the Package BOM. */
    List<List<String>> packages() {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("Package", "Panels", "Inverter", "Battery"));
        List<Map<String, Object>> bom = ops.computedAll().getOrDefault("Package_BOM", List.of());
        JsonNode packs = ops.packages();
        if (packs == null) return rows;
        for (JsonNode p : packs) {
            String key = p.path("bomKey").asText();
            Map<String, List<String>> parts = new LinkedHashMap<>();
            for (String c : List.of("panel", "inverter", "battery")) parts.put(c, new ArrayList<>());
            for (Map<String, Object> b : bom) {
                double q = num(b, key), cap = num(b, "capacity");
                String cat = s(b, "category").toLowerCase(Locale.ROOT);
                if (q <= 0 || !parts.containsKey(cat)) continue;
                String unit = switch (cat) { case "panel" -> "W"; case "inverter" -> " kVA"; default -> " kWh"; };
                parts.get(cat).add(SalesAgreement.money(q) + " × " + (cap > 0 ? trim(cap) + unit : s(b, "description")));
            }
            rows.add(List.of(p.path("name").asText(), or(parts.get("panel")), or(parts.get("inverter")), or(parts.get("battery"))));
        }
        return rows;
    }

    private static String or(List<String> l) { return l.isEmpty() ? "None" : String.join(", ", l); }

    private static String trim(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    /** The template's blocks, filled in. */
    List<Map<String, Object>> blocks(Map<String, Object> r) {
        Map<String, String> v = values(r, ops.settings());
        List<Map<String, Object>> out = new ArrayList<>();
        for (JsonNode b : template.path("blocks")) {
            Map<String, Object> o = new LinkedHashMap<>();
            if (b.has("h")) {
                o.put("h", b.path("h").asText());
                if (b.has("lvl")) o.put("lvl", b.path("lvl").asText());
            } else if (b.has("table")) {
                List<List<String>> rows;
                if (b.path("table").isTextual()) rows = "items".equals(b.path("table").asText()) ? items(r) : packages();
                else {
                    rows = new ArrayList<>();
                    for (JsonNode row : b.path("table")) {
                        List<String> cells = new ArrayList<>();
                        for (JsonNode c : row) cells.add(SalesAgreement.fillIn(c.asText(), v));
                        rows.add(cells);
                    }
                }
                o.put("table", rows);
                if (b.has("widths")) {
                    List<Double> w = new ArrayList<>();
                    for (JsonNode x : b.path("widths")) w.add(x.asDouble());
                    o.put("widths", w);
                }
            } else if (b.has("b")) o.put("b", SalesAgreement.fillIn(b.path("b").asText(), v));
            else { o.put("n", b.path("n").asText("")); o.put("x", SalesAgreement.fillIn(b.path("x").asText(""), v)); }
            out.add(o);
        }
        return out;
    }

    private String metaLine(Map<String, Object> r) {
        return "RFQ no. " + s(r, "rfq_no") + " · " + template.path("subtitle").asText("");
    }

    private String closing(Map<String, Object> r) {
        if (returned(r)) return "Quotation received from " + blank(s(r, "supplier"), "the supplier")
                + (s(r, "date_returned").isBlank() ? "" : " on " + date(s(r, "date_returned"))) + ": the supplier's prices are in Schedule 1.";
        return "Please return this RFQ, completed and signed, by " + blank(String.join(" at ", java.util.stream.Stream.of(date(s(r, "closing_date")), s(r, "closing_time"))
                .filter(x -> !x.isBlank()).toList()), "the closing date") + ".";
    }

    public byte[] pdf(Map<String, Object> r) {
        String title = template.path("title").asText("Request for Quotation");
        return LetterDoc.pdf(logo, ops.settings(), title, s(r, "rfq_no") + " · " + title, metaLine(r), blocks(r), closing(r), returned(r));
    }

    public byte[] docx(Map<String, Object> r) throws IOException {
        return LetterDoc.docx(shell, ops.settings(), template.path("title").asText("Request for Quotation"), metaLine(r), blocks(r), closing(r));
    }
}
