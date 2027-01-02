package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
public class OpsService {

    static final String SETTINGS_SHEET = "_Settings";
    static final String SETTINGS_KEY = "settings";
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final OpsRecordRepository repo;
    private final OpsSchema schema;
    private final OpsAccess access;
    private final UserRepository users;
    private final ObjectMapper mapper;

    private final com.empire.investments.notify.Notifier notifier;
    private final OpsWorkflow workflow;
    /** Never gives a deleted row's number again (null in unit tests: numbers then follow the rows as before). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private IdCounter idCounter;
    @org.springframework.beans.factory.annotation.Autowired(required = false) @org.springframework.context.annotation.Lazy
    private PoSender poSender;

    /** The next row number for a numbered tab: after the last row and after any number given before, even if deleted. */
    private int firstFreeNo(String sheet, int rowNo) {
        return idCounter == null ? rowNo : Math.max(rowNo, idCounter.last(sheet) + 1);
    }

    public OpsService(OpsRecordRepository repo, OpsSchema schema, OpsAccess access,
                      UserRepository users, ObjectMapper mapper, com.empire.investments.notify.Notifier notifier,
                      @org.springframework.context.annotation.Lazy OpsWorkflow workflow) {
        this.notifier = notifier;
        this.workflow = workflow;
        this.repo = repo;
        this.schema = schema;
        this.access = access;
        this.users = users;
        this.mapper = mapper;
    }

    // ------------------------------------------------------------------ users

    public User user(String username) {
        return users.findByUsername(username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unknown user"));
    }

    private void requireSheet(String sheet) {
        if (!schema.exists(sheet)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown sheet: " + sheet);
    }

    // ------------------------------------------------------------------ settings

    /** The standard packages from the schema. */
    public com.fasterxml.jackson.databind.JsonNode packages() { return schema.packages(); }

    /** Our packages' sizes, e.g. "Standard (2 bed): 10 kVA inverter, 15 kWh battery, 6.2 kWp panels" (competitor price search). */
    public List<String> packageSizes() {
        List<String> out = new ArrayList<>();
        for (Competitors.Spec s : Competitors.specs(packages(), computedAll().getOrDefault("Package_BOM", List.of())).values())
            out.add(s.name() + ": " + Competitors.fmt(s.kva()) + " kVA inverter, " + Competitors.fmt(s.kwh()) + " kWh battery"
                    + (s.kwp() > 0 ? ", " + Competitors.fmt(s.kwp()) + " kWp panels" : ", no panels"));
        return out;
    }

    public ObjectNode settings() {
        ObjectNode s = schema.defaultSettings().deepCopy();
        repo.findBySheetAndRecordKey(SETTINGS_SHEET, SETTINGS_KEY).ifPresent(r -> {
            try {
                JsonNode saved = mapper.readTree(r.getDataJson());
                saved.fields().forEachRemaining(e -> s.set(e.getKey(), e.getValue()));
            } catch (Exception ignored) {
            }
        });
        return s;
    }

    @Transactional
    /** A tab's title as users see it ("Car sales"), for the audit log. */
    private String title(String sheet) {
        String t = schema.exists(sheet) ? schema.sheet(sheet).path("title").asText("") : "";
        return t.isEmpty() ? sheet : t;
    }

    public ObjectNode saveSettings(Map<String, Object> changes, User user) {
        if (!access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admins only");
        ObjectNode current = settings();
        Map<String, Object> before = mapper.convertValue(current.deepCopy(), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        ObjectNode defaults = (ObjectNode) schema.defaultSettings();
        changes.forEach((k, v) -> {
            if (defaults.has(k)) current.set(k, mapper.valueToTree(v));
        });
        OpsRecord r = repo.findBySheetAndRecordKey(SETTINGS_SHEET, SETTINGS_KEY).orElseGet(() -> {
            OpsRecord n = new OpsRecord();
            n.setSheet(SETTINGS_SHEET);
            n.setRecordKey(SETTINGS_KEY);
            n.setRowNo(1);
            n.setCreatedBy(user.getUsername());
            return n;
        });
        r.setDataJson(write(current));
        r.setUpdatedBy(user.getUsername());
        repo.save(r);
        com.empire.investments.audit.Audit.note("Changed settings", "Settings", com.empire.investments.audit.Audit.diff(before,
                mapper.convertValue(current, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {})));
        return current;
    }

    // ------------------------------------------------------------------ discount limits

    static final double DISCOUNT_MANAGER = 300_000, DISCOUNT_ADMIN = 500_000;

    /**
     * Who may give a discount, and how much. A manager up to ₦300,000 and an admin up to ₦500,000 on the most
     * expensive package, in proportion for a cheaper job (its price before the discount over that package's price,
     * never more than the full amount); a super admin any amount that still leaves a profit (not below cost). Other
     * staff cannot give a discount: a manager or an admin enters it. Settings discountLimitManager and
     * discountLimitAdmin change the amounts. Checked when a sale's discount or a quotation's Discount line changes.
     */
    private void checkDiscountLimit(String sheet, String key, Map<String, Object> before, Map<String, Object> after, User user) {
        boolean sale = sheet.equals("Sales");
        if (!sale && !(sheet.equals("Quotation_Lines") && OpsCalculator.isDiscountLine(after))) return;
        List<String> keys = sale ? List.of("discount", "package", "price_override_excl_vat", "quote_no")
                : List.of("unit_price_excl_vat", "discount_percent", "qty", "item_code_optional", "description_overrides_item_name", "quote_no");
        boolean changed = false;
        for (String k : keys) if (!Objects.equals(OpsCalculator.str(before, k), OpsCalculator.str(after, k))) changed = true;
        if (!changed) return;
        ObjectNode set = settings();
        Map<String, List<Map<String, Object>>> data = new LinkedHashMap<>(computedAll());
        if (!sale) {  // the quotation with this line as it will be saved
            List<Map<String, Object>> lines = new ArrayList<>(data.getOrDefault("Quotation_Lines", List.of()));
            lines.removeIf(l -> key != null && key.equals(OpsCalculator.str(l, "_key")));
            Map<String, Object> me = new LinkedHashMap<>(after);
            me.put("_key", key == null ? "(new line)" : key);
            lines.add(me);
            data.put("Quotation_Lines", lines);
        }
        OpsCalculator c = new OpsCalculator(data, set, schema.packages(), LocalDate.now(LAGOS));
        c.run();
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : data.getOrDefault("Items", List.of())) items.put(OpsCalculator.str(it, "item_code").toLowerCase(Locale.ROOT), it);
        double discount = 0, value = 0, cost = 0;
        String quoteNo = OpsCalculator.str(after, "quote_no"), pkg;
        if (sale) {
            discount = OpsCalculator.num(after, "discount");
            pkg = OpsCalculator.str(after, "package");
            boolean override = OpsCalculator.has(after, "price_override_excl_vat");
            value = override ? OpsCalculator.num(after, "price_override_excl_vat") : c.priceOn(pkg, c.priceDay(after));
            if (!override && c.packageCosts().containsKey(pkg)) cost = c.packageCosts().get(pkg);
            else cost = quoteCost(data, items, quoteNo, false);
        } else {
            Map<String, Object> q = data.getOrDefault("Quotations", List.of()).stream()
                    .filter(x -> quoteNo.equalsIgnoreCase(OpsCalculator.str(x, "quote_no"))).findFirst().orElse(Map.of());
            pkg = OpsCalculator.str(q, "package");
            boolean standard = !pkg.isEmpty() && !"Custom".equalsIgnoreCase(pkg);
            value = standard ? c.priceOn(pkg, OpsCalculator.date(q, "quote_date")) : 0;
            cost = standard ? c.packageCosts().getOrDefault(pkg, 0d) : 0;
            for (Map<String, Object> l : data.getOrDefault("Quotation_Lines", List.of())) {
                if (!quoteNo.equalsIgnoreCase(OpsCalculator.str(l, "quote_no")) || OpsCalculator.has(l, "warranty_plan") || OpsCalculator.has(l, "extended_warranty_no_optional")) continue;
                if (OpsCalculator.isDiscountLine(l)) discount -= OpsCalculator.num(l, "line_total_excl_vat");
                else value += OpsCalculator.num(l, "line_total_excl_vat");
            }
            cost += quoteCost(data, items, quoteNo, true);
        }
        if (discount < 1) return;
        String what = sale ? "this sale" : "quote " + quoteNo;
        if (user.getRole() == User.Role.SUPER_ADMIN) {
            if (cost > 0 && value - discount < cost - 1)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A discount of " + money(discount) + " would sell " + what + " below cost ("
                        + money(cost) + " before VAT). The most it can be is " + money(Math.max(0, value - cost)) + ", the whole profit.");
            return;
        }
        double top = c.packagePrices().values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
        String topName = c.packagePrices().entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("most expensive");
        double share = top > 0 && value > 0 ? Math.min(1, value / top) : 1;
        double cap;
        String who, ask;
        if (user.getRole() == User.Role.ADMIN) { cap = set.path("discountLimitAdmin").asDouble(DISCOUNT_ADMIN); who = "an admin"; ask = "the super admin"; }
        else if (user.manages()) { cap = set.path("discountLimitManager").asDouble(DISCOUNT_MANAGER); who = "a manager"; ask = "an admin"; }
        else throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only a manager or an admin can give a discount. Ask one of them to enter it.");
        double allowed = Math.floor(cap * share);
        if (discount > allowed + 1)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The most " + who + " can take off " + what + " is " + money(allowed)
                    + (share < 1 ? " (" + money(cap) + " on the " + topName + " package, in proportion to " + money(value) + " before VAT)" : "")
                    + ". Ask " + ask + " for more.");
        com.empire.investments.audit.Audit.note("Gave a discount", sheet + " " + (sale ? OpsCalculator.str(after, "sale_id") : quoteNo),
                money(discount) + " off " + money(value) + " by " + user.getUsername() + " (" + who + ", limit " + money(allowed) + ")");
    }

    /** What a quotation's lines cost the company: items at standard cost, lines with no item (installation, fees) at their price. */
    private static double quoteCost(Map<String, List<Map<String, Object>>> data, Map<String, Map<String, Object>> items, String quoteNo, boolean skipExtras) {
        if (quoteNo.isEmpty()) return 0;
        double cost = 0;
        for (Map<String, Object> l : data.getOrDefault("Quotation_Lines", List.of())) {
            if (!quoteNo.equalsIgnoreCase(OpsCalculator.str(l, "quote_no")) || OpsCalculator.isDiscountLine(l)) continue;
            if (skipExtras && (OpsCalculator.has(l, "warranty_plan") || OpsCalculator.has(l, "extended_warranty_no_optional"))) continue;
            Map<String, Object> it = items.get(OpsCalculator.str(l, "item_code_optional").toLowerCase(Locale.ROOT));
            cost += it != null && OpsCalculator.num(it, "standard_unit_cost") > 0
                    ? OpsCalculator.num(l, "qty") * OpsCalculator.num(it, "standard_unit_cost") : OpsCalculator.num(l, "line_total_excl_vat");
        }
        return cost;
    }

    // ------------------------------------------------------------------ minimum markup

    /**
     * Prices may not go below standard cost plus the markup in Settings (20%), the same margin every package earns.
     * Staff are stopped; an admin or super admin may go below it, and that is written to the audit log. Checked only
     * when the price changes, so later edits to a row an admin approved still save.
     */
    private String[] checkMinimumMarkup(String sheet, Map<String, Object> before, Map<String, Object> after, User user) {
        if (!sheet.equals("Sales") && !sheet.equals("Quotation_Lines")) return null;
        List<String> priceKeys = sheet.equals("Sales") ? List.of("package", "price_override_excl_vat", "discount", "quote_no")
                : List.of("item_code_optional", "unit_price_excl_vat");
        boolean changed = false;
        for (String k : priceKeys) if (!Objects.equals(OpsCalculator.str(before, k), OpsCalculator.str(after, k))) changed = true;
        if (!changed) return null;
        ObjectNode set = settings();
        double markup = set.path("markup").asDouble(0.2);
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : rawRows("Items")) items.put(OpsCalculator.str(it, "item_code"), it);
        double price, floor, list, qty = 1;
        String what, ref;
        if (sheet.equals("Quotation_Lines")) {
            String code = OpsCalculator.str(after, "item_code_optional");
            if (code.isEmpty() || !OpsCalculator.has(after, "unit_price_excl_vat") || !items.containsKey(code)) return null;
            price = OpsCalculator.num(after, "unit_price_excl_vat");
            floor = OpsCalculator.num(items.get(code), "standard_unit_cost") * (1 + markup);
            list = Math.round(floor);
            qty = Math.max(1, OpsCalculator.num(after, "qty"));
            what = code + " at " + money(price) + " each";
            ref = "Quote " + OpsCalculator.str(after, "quote_no") + ", " + code;
        } else {
            Map<String, List<Map<String, Object>>> data = computedAll();
            OpsCalculator c = new OpsCalculator(data, set, schema.packages(), LocalDate.now(LAGOS));
            c.run();
            String pkg = OpsCalculator.str(after, "package");
            boolean override = OpsCalculator.has(after, "price_override_excl_vat");
            list = override ? OpsCalculator.num(after, "price_override_excl_vat") : c.priceOn(pkg, c.priceDay(after));
            price = list - OpsCalculator.num(after, "discount");
            ref = "Sale " + (OpsCalculator.has(after, "sale_id") ? OpsCalculator.str(after, "sale_id") + " " : "") + OpsCalculator.str(after, "customer")
                    + (pkg.isEmpty() ? "" : " (" + pkg + ")");
            String quote = OpsCalculator.str(after, "quote_no");
            // an approved price reduction is the owner's decision: the package's own price is never "below the markup"
            if (!override && c.packageCosts().containsKey(pkg)) floor = Math.min(c.packageCosts().get(pkg) * (1 + markup), list);
            else if (!quote.isEmpty()) {
                // a custom sale: its quote's items at cost plus the markup; typed lines with no item (installation, Solarcare) at their price
                floor = 0;
                boolean any = false;
                for (Map<String, Object> l : data.getOrDefault("Quotation_Lines", List.of())) {
                    if (!quote.equalsIgnoreCase(OpsCalculator.str(l, "quote_no"))) continue;
                    any = true;
                    String code = OpsCalculator.str(l, "item_code_optional");
                    floor += items.containsKey(code) ? OpsCalculator.num(l, "qty") * OpsCalculator.num(items.get(code), "standard_unit_cost") * (1 + markup)
                            : OpsCalculator.num(l, "line_total_excl_vat");
                }
                if (!any) floor = -1;
            } else floor = -1; // no package or quote to cost it from: only the discount is reported
            what = "this sale at " + money(price);
        }
        String pctMarkup = Math.round(markup * 100) + "%";
        // lost profit: what was given away against the list price (a sale's discount, or a quote line typed under its price)
        double lost = Math.max(0, list - price) * qty;
        boolean below = floor > 0 && price < floor - 1;
        String[] notice = null;
        if (lost >= 1 || below) {
            double cost = floor > 0 ? floor / (1 + markup) : 0;
            String body = ref + ": lost profit " + money(lost) + (list > 0 ? " (" + Math.round(lost / (list * qty) * 1000) / 10.0 + "% off " + money(list * qty) + ")" : "")
                    + ", by " + user.getUsername() + "."
                    + (cost > 0 ? " Price " + money(price * qty) + ", markup on cost now " + Math.round((price / cost - 1) * 1000) / 10.0 + "% (minimum " + pctMarkup + ")." : "");
            notice = new String[]{below ? "Priced below the " + pctMarkup + " markup: lost profit " + money(lost) : "Lost profit " + money(lost) + " on a discount", body};
        }
        if (!below) return notice;
        if (!access.isAdmin(user))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The price is below the minimum " + pctMarkup + " markup: "
                    + what + ", the lowest allowed is " + money(floor) + ". Only an admin can approve a lower price.");
        com.empire.investments.audit.Audit.note("Priced below the minimum " + pctMarkup + " markup", sheet + " " + OpsCalculator.str(after, sheet.equals("Sales") ? "sale_id" : "quote_no"),
                what + "; minimum " + money(floor));
        return notice;
    }

    /** Every admin and super admin hears of each discount (lost profit), including the one who gave it. */
    private void sendLostProfit(String[] notice, String sheet, String key) {
        if (notice == null) return;
        String url = sheet.equals("Sales") ? "/staff/sheet/?s=Sales&k=" + key : "/staff/sheet/?s=Quotation_Lines&k=" + key;
        String body = sheet.equals("Sales") && !notice[1].contains(key) ? notice[1].replaceFirst("^Sale ", "Sale " + key + " ") : notice[1];
        notifier.send(notifier.staffOf(List.of(), true), null, notice[0], body, url);
    }

    private List<Map<String, Object>> rawRows(String sheet) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (OpsRecord r : repo.findBySheetOrderByRowNoAsc(sheet)) out.add(read(r.getDataJson()));
        return out;
    }

    private static String money(double v) {
        return "₦" + String.format(Locale.ENGLISH, "%,.0f", v);
    }

    // ------------------------------------------------------------------ audit checks closed after review

    static final String REVIEWS_SHEET = "_AuditReviews";

    /** Audit check items a super admin has reviewed and closed: signature -> {by, on, note}. */
    public ObjectNode auditReviews() {
        return repo.findBySheetAndRecordKey(REVIEWS_SHEET, "reviews").map(r -> {
            try { return (ObjectNode) mapper.readTree(r.getDataJson()); } catch (Exception e) { return mapper.createObjectNode(); }
        }).orElseGet(mapper::createObjectNode);
    }

    /** Close (reviewed) or reopen one audit check item. Super admin only. */
    @Transactional
    public ObjectNode reviewAuditCheck(String sig, String label, String note, boolean close, User user) {
        if (user.getRole() != User.Role.SUPER_ADMIN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a super admin can close audit checks");
        if (sig == null || sig.isBlank() || sig.length() > 2000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Which check?");
        ObjectNode all = auditReviews();
        if (close) {
            ObjectNode v = mapper.createObjectNode();
            v.put("by", user.getUsername());
            v.put("on", java.time.LocalDateTime.now(java.time.ZoneId.of("Africa/Lagos")).withNano(0).toString());
            v.put("note", note == null ? "" : note.trim());
            all.set(sig, v);
        } else all.remove(sig);
        OpsRecord r = repo.findBySheetAndRecordKey(REVIEWS_SHEET, "reviews").orElseGet(() -> {
            OpsRecord n = new OpsRecord();
            n.setSheet(REVIEWS_SHEET);
            n.setRecordKey("reviews");
            n.setRowNo(1);
            n.setCreatedBy(user.getUsername());
            return n;
        });
        r.setDataJson(write(all));
        r.setUpdatedBy(user.getUsername());
        repo.save(r);
        com.empire.investments.audit.Audit.note(close ? "Closed an audit check after review" : "Reopened an audit check", "Audit checks",
                (label == null ? "" : label) + (note == null || note.isBlank() ? "" : " · note: " + note.trim()));
        return all;
    }

    // ------------------------------------------------------------------ closed months

    /**
     * The date that puts a row in a month of the books. Once a month is closed (setting "booksClosedThrough",
     * YYYY-MM), rows dated in it or before can no longer be added, deleted or have their amounts or dates changed,
     * by anyone, until an admin reopens the month. Notes and statuses can still be updated.
     */
    static final Map<String, String> BOOK_DATE = Map.ofEntries(
            Map.entry("Sales", "sale_date"), Map.entry("Invoices", "invoice_date"), Map.entry("Payments", "date"),
            Map.entry("PDC_Register", "cheque_date"), Map.entry("Referral_Payments", "date_paid"),
            Map.entry("Expenses", "date"), Map.entry("Misc_Costs", "date"), Map.entry("Purchase_Orders", "po_date"),
            Map.entry("Stock_Movements", "date"), Map.entry("Payroll", "pay_month_any_date_in_month"),
            Map.entry("Loans", "date_received"), Map.entry("Loan_Payments", "date_paid"),
            Map.entry("Auto_Sales", "sale_date"), Map.entry("Auto_Buyer_Payments", "payment_date"),
            Map.entry("Auto_Expenses", "date"), Map.entry("Auto_Supplier_Payments", "payment_date"),
            Map.entry("Auto_Invoices", "invoice_date"), Map.entry("Auto_Vendor_Payments", "date_received"),
            Map.entry("Auto_Client_Payments", "date_paid"), Map.entry("Auto_Repayments", "payment_date"),
            Map.entry("Auto_Loans", "date_received"), Map.entry("Auto_Client_Loans", "date_given"),
            Map.entry("Auto_Client_Loan_Repayments", "date_paid"), Map.entry("Auto_Marketer_Payments", "date_paid"),
            Map.entry("Auto_Payroll", "pay_month_any_date_in_month"), Map.entry("Company_Entries", "date"),
            Map.entry("Company_VAT_Payments", "date_paid"), Map.entry("Company_Tax_Payments", "date_paid"),
            Map.entry("Company_Fixed_Assets", "date_acquired"), Map.entry("Company_Cash", "date"));

    /** Typed by a super admin to replace the worked-out VAT on a row (see OpsCalculator.vatOverride). */
    static final String VAT_OVERRIDE = "vat_override";

    /**
     * Columns only a super admin sets or changes (schema "superAdminOnly", e.g. Test account): anyone else saving the
     * record may leave them as they are (blank counts as No), but not change them.
     */
    static void checkSuperAdminOnly(OpsSchema schema, String sheet, Map<String, Object> before, Map<String, Object> after, User user) {
        if (user.getRole() == User.Role.SUPER_ADMIN) return;
        for (String k : schema.superAdminOnlyKeys(sheet)) {
            String was = plainValue(before.get(k)), now = plainValue(after.get(k));
            if (!was.equalsIgnoreCase(now))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a super admin can change \"" + schema.label(sheet, k) + "\".");
        }
    }

    private static String plainValue(Object v) {
        String t = v == null ? "" : String.valueOf(v).trim();
        return t.equalsIgnoreCase("No") ? "" : t;
    }

    private static final Set<String> FIGURE_TYPES = Set.of("money", "number", "percent", "date");

    /** "2026-11" when the books are closed through November 2026, or "" when no month is closed. */
    public String booksClosedThrough() {
        String s = settings().path("booksClosedThrough").asText("").trim();
        return s.matches("\\d{4}-\\d{2}") ? s : "";
    }

    static String monthName(String ym) {
        try {
            java.time.YearMonth m = java.time.YearMonth.parse(ym);
            return m.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + m.getYear();
        } catch (Exception e) {
            return ym;
        }
    }

    private boolean inClosedMonth(Map<String, Object> row, String dateKey, String closed) {
        String d = OpsCalculator.str(row, dateKey);
        return d.length() >= 7 && d.substring(0, 7).compareTo(closed) <= 0;
    }

    /** Refuses a change that would alter a closed month (see BOOK_DATE). */
    /**
     * E-invoicing (from 1 July 2027, Settings eInvoiceStart): an Automobile invoice dated on or after the start cannot be
     * issued, or moved to another bill-to, while the bill-to has no Tax ID (TIN, RC number or NIN) on their record.
     */
    private void checkEInvoice(String sheet, Map<String, Object> before, Map<String, Object> after) {
        if (!"Auto_Invoices".equals(sheet)) return;
        String billTo = OpsCalculator.str(after, "bill_to");
        LocalDate date = OpsCalculator.date(after, "invoice_date");
        // an invoice already issued is left alone unless its bill-to or date changes
        if (!before.isEmpty() && billTo.equalsIgnoreCase(OpsCalculator.str(before, "bill_to"))
                && Objects.equals(date, OpsCalculator.date(before, "invoice_date"))) return;
        LocalDate start = EInvoiceData.start(settings());
        if (date == null || date.isBefore(start)) return;
        String why = EInvoiceData.refuse(computedAll(), billTo, date, start);   // test accounts included: they are let through
        if (why != null) throw new ResponseStatusException(HttpStatus.CONFLICT, why);
    }

    private void checkBooksOpen(String sheet, Map<String, Object> before, Map<String, Object> after, boolean deleting) {
        String dateKey = BOOK_DATE.get(sheet);
        if (dateKey == null) return;
        String closed = booksClosedThrough();
        if (closed.isEmpty()) return;
        boolean wasClosed = !before.isEmpty() && inClosedMonth(before, dateKey, closed);
        boolean isClosed = !deleting && inClosedMonth(after, dateKey, closed);
        if (!wasClosed && !isClosed) return;
        String why = "The books are closed through " + monthName(closed) + ". ";
        if (deleting) throw new ResponseStatusException(HttpStatus.CONFLICT, why + "This row is in a closed month and cannot be deleted. Ask an admin to reopen the month.");
        if (before.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, why + "Date this entry in an open month, or ask an admin to reopen the month.");
        Map<String, String> types = schema.columnTypes(sheet);
        Set<String> keys = new HashSet<>(before.keySet());
        keys.addAll(after.keySet());
        for (String k : keys) {
            if (k.startsWith("_") || !FIGURE_TYPES.contains(types.getOrDefault(k, "text"))) continue;
            if (!sameValue(before.get(k), after.get(k), types.get(k)))
                throw new ResponseStatusException(HttpStatus.CONFLICT, why + "Amounts and dates in a closed month cannot change ("
                        + label(sheet, k) + "). Record a correction in an open month, or ask an admin to reopen the month.");
        }
    }

    private static boolean sameValue(Object a, Object b, String type) {
        String sa = a == null ? "" : String.valueOf(a).trim(), sb = b == null ? "" : String.valueOf(b).trim();
        if ("date".equals(type)) return sa.equals(sb);
        if (sa.isEmpty() || sb.isEmpty()) return sa.isEmpty() && sb.isEmpty();
        try {
            return Math.abs(Double.parseDouble(sa.replace(",", "")) - Double.parseDouble(sb.replace(",", ""))) < 0.005;
        } catch (NumberFormatException e) {
            return sa.equals(sb);
        }
    }

    /**
     * Closes the books through a month (YYYY-MM): the Accounts and Audit department or an admin. Only a month that
     * has ended, and later than the month already closed.
     */
    public Map<String, Object> closeMonth(String month, User user) {
        if (!access.isAdmin(user) && !access.isAccounts(user))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Accounts and Audit or an admin can close a month");
        java.time.YearMonth m;
        try { m = java.time.YearMonth.parse(month == null ? "" : month.trim()); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the month as YYYY-MM"); }
        if (!m.isBefore(java.time.YearMonth.now(LAGOS)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only a month that has ended can be closed");
        String closed = booksClosedThrough();
        if (!closed.isEmpty() && m.toString().compareTo(closed) <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The books are already closed through " + monthName(closed));
        writeBooks(m.toString(), user.getUsername());
        com.empire.investments.audit.Audit.note("Closed the books", "Books",
                "Closed through " + monthName(m.toString()) + (closed.isEmpty() ? "" : " (was " + monthName(closed) + ")"));
        return booksStatus();
    }

    /** Reopens a month (and every month after it): admins only. */
    public Map<String, Object> reopenMonth(String month, User user) {
        if (!access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can reopen a month");
        String closed = booksClosedThrough();
        java.time.YearMonth m;
        try { m = java.time.YearMonth.parse(month == null ? "" : month.trim()); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the month as YYYY-MM"); }
        if (closed.isEmpty() || m.toString().compareTo(closed) > 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, monthName(m.toString()) + " is not closed");
        String now = m.minusMonths(1).toString();
        writeBooks(now, user.getUsername());
        com.empire.investments.audit.Audit.note("Reopened the books", "Books",
                "Reopened from " + monthName(m.toString()) + "; now closed through " + monthName(now) + " (was " + monthName(closed) + ")");
        return booksStatus();
    }

    public Map<String, Object> booksStatus() {
        ObjectNode s = settings();
        String closed = booksClosedThrough();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("closedThrough", closed);
        out.put("closedThroughName", closed.isEmpty() ? "" : monthName(closed));
        out.put("closedBy", closed.isEmpty() ? "" : s.path("booksClosedBy").asText(""));
        out.put("closedOn", closed.isEmpty() ? "" : s.path("booksClosedOn").asText(""));
        java.time.YearMonth last = java.time.YearMonth.now(LAGOS).minusMonths(1);
        String next = closed.isEmpty() ? last.toString() : java.time.YearMonth.parse(closed).plusMonths(1).toString();
        out.put("nextToClose", next.compareTo(last.toString()) <= 0 ? next : "");
        out.put("nextToCloseName", next.compareTo(last.toString()) <= 0 ? monthName(next) : "");
        return out;
    }

    @Transactional
    void writeBooks(String closedThrough, String by) {
        ObjectNode current = settings();
        current.put("booksClosedThrough", closedThrough);
        current.put("booksClosedBy", by);
        current.put("booksClosedOn", LocalDate.now(LAGOS).toString());
        OpsRecord r = repo.findBySheetAndRecordKey(SETTINGS_SHEET, SETTINGS_KEY).orElseGet(() -> {
            OpsRecord n = new OpsRecord();
            n.setSheet(SETTINGS_SHEET);
            n.setRecordKey(SETTINGS_KEY);
            n.setRowNo(1);
            n.setCreatedBy(by);
            return n;
        });
        r.setDataJson(write(current));
        r.setUpdatedBy(by);
        repo.save(r);
    }

    // ------------------------------------------------------------------ reading

    /** Every sheet's rows with calculated columns filled in. */
    public Map<String, List<Map<String, Object>>> computedAll() { return compute(false); }

    /**
     * The data for the books (reports, dashboards, accounts checks, technicians' and suppliers' portals, stock for real
     * jobs): the test accounts are left out before anything is worked out, so no total counts them.
     */
    public Map<String, List<Map<String, Object>>> booksData() { return compute(true); }

    /** The books data when that row is a real one, else (a test account's row) all the data. */
    public Map<String, List<Map<String, Object>>> dataFor(String sheet, String idColumn, String id) {
        Map<String, List<Map<String, Object>>> books = booksData();
        boolean real = id != null && books.getOrDefault(sheet, List.of()).stream().anyMatch(r -> id.equalsIgnoreCase(OpsCalculator.str(r, idColumn)));
        return real ? books : computedAll();
    }

    /** True if the row belongs to a test account (it is not in the books). */
    public boolean testRow(String sheet, String idColumn, String id) {
        if (id == null || id.isBlank()) return false;
        Map<String, List<Map<String, Object>>> books = booksData();
        return books.getOrDefault(sheet, List.of()).stream().noneMatch(r -> id.equalsIgnoreCase(OpsCalculator.str(r, idColumn)));
    }

    /** Every sheet's rows as stored (no calculated columns), with their _key and _row, in row order. */
    Map<String, List<Map<String, Object>>> rawData() {
        Map<String, List<Map<String, Object>>> data = new LinkedHashMap<>();
        for (String s : schema.sheetNames()) data.put(s, new ArrayList<>());
        for (OpsRecord r : repo.findAll()) {
            if (!schema.exists(r.getSheet())) continue;
            Map<String, Object> row = read(r.getDataJson());
            row.put("_key", r.getRecordKey());
            row.put("_row", r.getRowNo());
            data.get(r.getSheet()).add(row);
        }
        for (List<Map<String, Object>> l : data.values())
            l.sort(Comparator.comparingInt(m -> ((Number) m.get("_row")).intValue()));
        return data;
    }

    private Map<String, List<Map<String, Object>>> compute(boolean books) {
        Map<String, List<Map<String, Object>>> data = new LinkedHashMap<>();
        for (String s : schema.sheetNames()) data.put(s, new ArrayList<>());
        for (OpsRecord r : repo.findAll()) {
            if (!schema.exists(r.getSheet())) continue;
            Map<String, Object> row = read(r.getDataJson());
            row.put("_key", r.getRecordKey());
            row.put("_row", r.getRowNo());
            row.put("_createdBy", r.getCreatedBy());
            row.put("_updatedBy", r.getUpdatedBy());
            row.put("_updatedAt", r.getUpdatedAt() == null ? null : r.getUpdatedAt().toString());
            data.get(r.getSheet()).add(row);
        }
        for (List<Map<String, Object>> l : data.values())
            l.sort(Comparator.comparingInt(m -> ((Number) m.get("_row")).intValue()));
        if (books) data = new LinkedHashMap<>(TestAccounts.without(data, schema));
        ObjectNode settings = settings();
        LocalDate today = LocalDate.now(LAGOS);
        new OpsCalculator(data, settings, schema.packages(), today).run();
        new AutoCalculator(data, settings, today).run();
        new LegalCalculator(data, settings, today).run();
        new SafetyCalculator(data, settings, today).run();
        return data;
    }

    /** The user's departments, joined with commas (null for admins). */
    static String dept(User user) {
        if (user.departments().isEmpty()) return null;
        return String.join(",", user.departments().stream().map(Enum::name).toList());
    }

    public List<Map<String, Object>> list(String sheet, User user) {
        requireSheet(sheet);
        if (!access.canView(user, sheet)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No access to " + sheet);
        List<Map<String, Object>> rows = computedAll().get(sheet);
        if (!access.isAdmin(user)) {
            Set<String> hidden = schema.hiddenKeys(sheet, dept(user));
            if (!hidden.isEmpty()) for (Map<String, Object> r : rows) hidden.forEach(r::remove);
        }
        return rows;
    }

    public Map<String, Double> packagePrices() {
        Map<String, List<Map<String, Object>>> data = computedAll();
        OpsCalculator c = new OpsCalculator(data, settings(), schema.packages(), LocalDate.now(LAGOS));
        c.run();
        return c.packagePrices();
    }

    /** Each package's standard finance plan (deposit, monthly payment, term), at today's prices. */
    public Map<String, Map<String, Double>> packageFinance() {
        Map<String, List<Map<String, Object>>> data = computedAll();
        OpsCalculator c = new OpsCalculator(data, settings(), schema.packages(), LocalDate.now(LAGOS));
        c.run();
        return c.packageFinance();
    }

    // ------------------------------------------------------------------ writing

    @Transactional
    public Map<String, Object> create(String sheet, Map<String, Object> values, User user) {
        requireSheet(sheet);
        if (!access.canEdit(user, sheet)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can view but not add to " + sheet);
        Map<String, Object> clean = cleanInputs(sheet, values);
        if (user.getRole() != User.Role.SUPER_ADMIN) clean.remove(VAT_OVERRIDE); // only a super admin overrides VAT
        checkSuperAdminOnly(schema, sheet, Map.of(), clean, user); // e.g. Test account: only a super admin sets it
        if (!access.isAdmin(user)) schema.hiddenKeys(sheet, dept(user)).forEach(clean::remove); // columns staff cannot see, they cannot fill in
        workflow.prefill(sheet, clean, user.getUsername());
        checkBooksOpen(sheet, Map.of(), clean, false);
        checkAssessment(sheet, Map.of(), clean, user);
        checkPayment(sheet, Map.of(), clean, user, true);
        checkPowerOverride(sheet, Map.of(), clean, user);
        checkBonusAward(sheet, Map.of(), clean, user);
        checkEInvoice(sheet, Map.of(), clean);
        checkSitePhotos(sheet, null, Map.of(), clean, user);
        checkVatMonth(sheet, Map.of(), clean);
        rollComplianceDue(sheet, Map.of(), clean);
        String[] lostProfit = checkMinimumMarkup(sheet, Map.of(), clean, user);
        checkDiscountLimit(sheet, null, Map.of(), clean, user);
        checkInstallAuthorised(sheet, Map.of(), clean, user);
        checkFinanceApproval(sheet, Map.of(), clean, user);
        String trigger = schema.trigger(sheet);
        if (trigger != null && OpsCalculator.str(clean, trigger).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Fill in " + label(sheet, trigger) + " first");
        }
        int rowNo = repo.maxRowNo(sheet) + 1;
        String idKey = schema.idKey(sheet);
        String prefix = schema.prefix(sheet);
        String key;
        if (prefix != null && idKey != null) {
            int no = firstFreeNo(sheet, rowNo);
            key = prefix + String.format("%0" + schema.digits(sheet) + "d", no);
            while (repo.findBySheetAndRecordKey(sheet, key).isPresent() || !childLines(sheet, key).isEmpty()) {
                no++;
                key = prefix + String.format("%0" + schema.digits(sheet) + "d", no);
            }
            if (no > rowNo) rowNo = no;
            if (idCounter != null) idCounter.used(sheet, no);
            clean.put(idKey, key);
        } else if (idKey != null) {
            key = OpsCalculator.str(clean, idKey);
            if (key.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Fill in " + label(sheet, idKey));
            if (repo.findBySheetAndRecordKey(sheet, key).isPresent())
                throw new ResponseStatusException(HttpStatus.CONFLICT, key + " already exists");
        } else {
            key = "L" + rowNo + "-" + UUID.randomUUID().toString().substring(0, 8);
        }
        OpsRecord r = new OpsRecord();
        r.setSheet(sheet);
        r.setRecordKey(key);
        r.setRowNo(rowNo);
        r.setDataJson(write(clean));
        r.setCreatedBy(user.getUsername());
        r.setUpdatedBy(user.getUsername());
        repo.save(r);
        com.empire.investments.audit.Audit.note("Added a row to " + title(sheet), sheet + " " + key, com.empire.investments.audit.Audit.summary(clean));
        syncQuoteWarranty(sheet, key, clean, values, user.getUsername());
        noticeAfterSave(sheet, key, Map.of(), clean, user.getUsername());
        sendLostProfit(lostProfit, sheet, key);
        workflow.afterSave(sheet, key, Map.of(), clean, user.getUsername());
        int attached = attachPoLines(sheet, key, values, user);
        return attached > 0 ? Map.of("key", key, "linesAttached", attached) : Map.of("key", key);
    }

    @Transactional
    public Map<String, Object> update(String sheet, String key, Map<String, Object> values, User user) {
        requireSheet(sheet);
        if (!access.canEdit(user, sheet)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can view but not change " + sheet);
        OpsRecord r = repo.findBySheetAndRecordKey(sheet, key)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, key + " not found"));
        Map<String, Object> current = read(r.getDataJson());
        Map<String, Object> before = read(r.getDataJson());
        Map<String, Object> clean = cleanInputs(sheet, values);
        String idKey = schema.idKey(sheet);
        if (schema.prefix(sheet) != null && idKey != null) clean.remove(idKey);
        for (String k : schema.inputKeys(sheet)) {
            if (values.containsKey(k)) {
                if (clean.containsKey(k)) current.put(k, clean.get(k));
                else current.remove(k);
            }
        }
        if (user.getRole() != User.Role.SUPER_ADMIN) { // only a super admin overrides VAT: keep what is stored
            if (before.containsKey(VAT_OVERRIDE)) current.put(VAT_OVERRIDE, before.get(VAT_OVERRIDE));
            else current.remove(VAT_OVERRIDE);
        }
        checkSuperAdminOnly(schema, sheet, before, current, user); // e.g. Test account: only a super admin changes it
        if (!access.isAdmin(user)) {
            // staff never see admin-only columns, so keep what is stored
            for (String k : schema.hiddenKeys(sheet, dept(user))) {
                Map<String, Object> old = read(r.getDataJson());
                if (old.containsKey(k)) current.put(k, old.get(k));
                else current.remove(k);
            }
        }
        workflow.prefill(sheet, current, user.getUsername());
        checkBooksOpen(sheet, before, current, false);
        checkAssessment(sheet, before, current, user);
        checkPayment(sheet, before, current, user, false);
        checkPowerOverride(sheet, before, current, user);
        checkBonusAward(sheet, before, current, user);
        checkEInvoice(sheet, before, current);
        checkSitePhotos(sheet, key, before, current, user);
        checkVatMonth(sheet, before, current);
        rollComplianceDue(sheet, before, current);
        String[] lostProfit = checkMinimumMarkup(sheet, before, current, user);
        checkDiscountLimit(sheet, key, before, current, user);
        checkInstallAuthorised(sheet, before, current, user);
        checkFinanceApproval(sheet, before, current, user);
        com.empire.investments.audit.Audit.note("Changed a row in " + title(sheet), sheet + " " + key,
                com.empire.investments.audit.Audit.diff(read(r.getDataJson()), current));
        r.setDataJson(write(current));
        r.setUpdatedBy(user.getUsername());
        repo.save(r);
        syncQuoteWarranty(sheet, key, current, values, user.getUsername());
        noticeAfterSave(sheet, key, before, current, user.getUsername());
        sendLostProfit(lostProfit, sheet, key);
        workflow.afterSave(sheet, key, before, current, user.getUsername());
        int attached = attachPoLines(sheet, key, values, user);
        return attached > 0 ? Map.of("key", key, "linesAttached", attached) : Map.of("key", key);
    }

    /**
     * A financed sale goes to Operations (purchase order and work order) once the deposit is paid and a super admin has
     * authorised the installation. Only a super admin sets or changes it; who and when is stamped by the app.
     */
    private void checkInstallAuthorised(String sheet, Map<String, Object> before, Map<String, Object> after, User user) {
        if (!"Sales".equals(sheet)) return;
        String was = OpsCalculator.str(before, "install_authorised"), now = OpsCalculator.str(after, "install_authorised");
        if (before.containsKey("install_authorised_by")) after.put("install_authorised_by", before.get("install_authorised_by"));
        else after.remove("install_authorised_by");
        if (was.equalsIgnoreCase(now)) return;
        if (user.getRole() != User.Role.SUPER_ADMIN)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a super admin authorises the installation of a financed sale.");
        // clauses 5.3, 5.4 and 5.7: no installation on finance until a manager has approved the finance (after Finance
        // verified the customer's application and both guarantors' forms and documents)
        if ("Yes".equalsIgnoreCase(now) && "Financed".equalsIgnoreCase(OpsCalculator.str(after, "sale_type"))) {
            String customer = OpsCalculator.str(after, "customer");
            if (financeApproval == null || !financeApproval.approved(customer)) {
                String why = financeApproval == null ? "" : String.join("; ", financeApproval.check(customer).missing());
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Installation not authorised: " + customer
                        + "'s finance has not had the manager's approval yet (Customers tab)" + (why.isEmpty() ? "." : ". Still to do: " + why + "."));
            }
        }
        after.put("install_authorised_by", user.getUsername() + ", " + java.time.LocalDateTime.now(ZoneId.of("Africa/Lagos")).format(STAMP));
        com.empire.investments.audit.Audit.note("Yes".equalsIgnoreCase(now) ? "Authorised a financed installation" : "Withdrew an installation authorisation",
                "Sales " + OpsCalculator.str(after, "sale_id"), user.getUsername());
    }

    private com.empire.investments.portal.FinanceApproval financeApproval;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setFinanceApproval(@org.springframework.context.annotation.Lazy com.empire.investments.portal.FinanceApproval f) { this.financeApproval = f; }

    /**
     * The manager's finance approval on a customer: set by a staff manager or an admin, never by whoever verified the
     * customer's or the guarantors' forms, and only once everything is in and verified. Who and when is stamped.
     */
    private void checkFinanceApproval(String sheet, Map<String, Object> before, Map<String, Object> after, User user) {
        if (!"Customers".equals(sheet)) return;
        // Finance checks the standing order with the bank: nobody else marks it (Sales may not verify their own sale's money)
        for (String k : List.of("standing_order", "standing_order_verified"))
            if (!OpsCalculator.str(before, k).equals(OpsCalculator.str(after, k)) && !paymentApprover(user))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Finance records and verifies the standing order (Finance checklist on the customer).");
        String was = OpsCalculator.str(before, "finance_approval"), now = OpsCalculator.str(after, "finance_approval");
        if (before.containsKey("finance_approved_by")) after.put("finance_approved_by", before.get("finance_approved_by"));
        else after.remove("finance_approved_by");
        if (was.equalsIgnoreCase(now)) return;
        boolean manager = user.manages() || user.getRole() == User.Role.ADMIN || user.getRole() == User.Role.SUPER_ADMIN;
        if (!manager) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a manager or an admin gives the finance approval.");
        String customer = OpsCalculator.str(after, "full_name");
        if ("Approved".equalsIgnoreCase(now) && financeApproval != null) {
            com.empire.investments.portal.FinanceApproval.Readiness r = financeApproval.check(customer);
            if (!r.ready()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Not ready for approval: " + String.join("; ", r.missing()) + ".");
            if (r.verifiers().contains(user.getUsername()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "You verified part of this application: another manager or an admin gives the approval.");
        }
        after.put("finance_approved_by", (now.isEmpty() ? "Cleared by " : now + " by ") + user.getUsername() + ", "
                + java.time.LocalDateTime.now(ZoneId.of("Africa/Lagos")).format(STAMP));
        com.empire.investments.audit.Audit.note("Finance approval: " + (now.isEmpty() ? "cleared" : now), "Customers " + customer, user.getUsername());
    }

    static final java.time.format.DateTimeFormatter STAMP = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    static final Set<String> PAY_STAMPS = Set.of("reported_at", "confirmed_by", "confirmed_at");

    /** Super admins, admins, managers and the Finance department approve cash and UBA payments and keep a customer's power on. */
    public boolean paymentApprover(User user) {
        return access.isAdmin(user) || user.manages() || (user.getRole() == User.Role.STAFF && user.hasDepartment(User.Department.FINANCE));
    }

    /**
     * Payment rules: Pending, then Confirmed or Rejected; a confirmed payment that was wrong is Reversed with a
     * reason (payments are never deleted). Cash is taken only for monthly instalments. Cash and transfers to the UBA
     * account are confirmed only by an approver. Who set the status, and when, is stamped by the app.
     */
    private void checkPayment(String sheet, Map<String, Object> before, Map<String, Object> after, User user, boolean creating) {
        if (!"Payments".equals(sheet)) return;
        // the stamps are the app's: whatever was typed is put back
        for (String k : PAY_STAMPS) { if (before.containsKey(k)) after.put(k, before.get(k)); else after.remove(k); }
        String now = java.time.LocalDateTime.now(ZoneId.of("Africa/Lagos")).format(STAMP);
        if (creating) after.put("reported_at", now);
        String was = creating ? "" : OpsCalculator.str(before, "payment_status"), st = OpsCalculator.str(after, "payment_status");
        if (st.isEmpty()) { st = "Pending"; after.put("payment_status", st); }
        String method = OpsCalculator.str(after, "method"), type = OpsCalculator.str(after, "payment_type");
        if ("Cash".equalsIgnoreCase(method) && !"Instalment".equalsIgnoreCase(type))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cash is accepted only for monthly instalments. Other payments go to the UBA account or through Paystack.");
        boolean reason = !OpsCalculator.str(after, "status_reason").isEmpty();
        if (!creating && was.equalsIgnoreCase(st)) {
            if (("Confirmed".equalsIgnoreCase(was) || "Rejected".equalsIgnoreCase(was) || "Reversed".equalsIgnoreCase(was))) {
                for (String k : List.of("date", "sale_id", "payment_type", "method", "amount", "invoice_no", "instalment_no_maintenance_year"))
                    if (!String.valueOf(before.getOrDefault(k, "")).equals(String.valueOf(after.getOrDefault(k, ""))))
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A " + was.toLowerCase(Locale.ROOT)
                                + " payment cannot be changed. If it is wrong, set it to Reversed with a reason and enter it again.");
            }
            return;
        }
        // the status changes (or a new payment is saved with a status other than Pending)
        boolean ok = switch (was.isEmpty() ? "Pending" : was) {
            case "Pending" -> List.of("Pending", "Confirmed", "Rejected").contains(st);
            // a super admin may also take a confirmed payment back to Pending or Rejected (e.g. a test payment)
            case "Confirmed" -> "Reversed".equals(st) || (user.getRole() == User.Role.SUPER_ADMIN && List.of("Pending", "Rejected").contains(st));
            // a rejected payment the customer has since proved (e.g. a fuller bank statement): reopened or accepted by an approver
            case "Rejected" -> List.of("Pending", "Confirmed").contains(st);
            default -> false;
        };
        if ("Rejected".equalsIgnoreCase(was) && ok) {
            if (!paymentApprover(user))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Finance, a manager or an admin can reopen a rejected payment.");
            if (OpsCalculator.str(after, "status_reason").equals(OpsCalculator.str(before, "status_reason")))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say why the rejected payment is now " + st.toLowerCase(Locale.ROOT)
                        + " (e.g. the customer sent their bank statement): write it in the reason.");
            com.empire.investments.audit.Audit.note("Reopened a rejected payment", "Payments " + OpsCalculator.str(after, "payment_id"),
                    "Rejected to " + st + " by " + user.getUsername() + ". Reason: " + OpsCalculator.str(after, "status_reason"));
        }
        if ("Confirmed".equalsIgnoreCase(was) && !"Reversed".equals(st) && !reason)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the reason the confirmed payment is now " + st.toLowerCase(Locale.ROOT));
        if (!ok) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, (was.isEmpty() ? "A new payment" : "A " + was.toLowerCase(Locale.ROOT) + " payment")
                + " cannot be set to " + st + ". Pending payments are Confirmed or Rejected; a rejected one the customer has since proved goes back to Pending or Confirmed; a confirmed payment that was wrong is Reversed.");
        if (("Rejected".equals(st) || "Reversed".equals(st)) && !reason)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the reason it is " + st.toLowerCase(Locale.ROOT));
        boolean needsApprover = "Cash".equalsIgnoreCase(method) || "Bank transfer".equalsIgnoreCase(method) || "Reversed".equals(st);
        if (!"Pending".equals(st) && needsApprover && !paymentApprover(user))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Finance, a manager or an admin can " + ("Confirmed".equals(st) ? "confirm" : "Rejected".equals(st) ? "reject" : "reverse")
                    + " a " + ("Reversed".equals(st) ? "" : method.toLowerCase(Locale.ROOT) + " ") + "payment. Save it as Pending; they are told.");
        if (!"Pending".equals(st)) { after.put("confirmed_by", user.getUsername()); after.put("confirmed_at", now); }
        else if ("Confirmed".equalsIgnoreCase(was) || "Rejected".equalsIgnoreCase(was)) { after.remove("confirmed_by"); after.remove("confirmed_at"); }
        if ("Confirmed".equalsIgnoreCase(was))
            com.empire.investments.audit.Audit.note("Changed a confirmed payment", "Payments " + OpsCalculator.str(after, "payment_id"),
                    "Confirmed to " + st + " by " + user.getUsername() + ". Reason: " + OpsCalculator.str(after, "status_reason"));
    }

    /**
     * A VAT payment is recorded against the month the VAT is for (the return filed by the 21st of the next month), so the
     * VAT month can never be this month or later: e.g. the return filed on 21 December is for November.
     */
    static void checkVatMonth(String sheet, Map<String, Object> before, Map<String, Object> after) {
        if (!"Company_VAT_Payments".equals(sheet)) return;
        String v = OpsCalculator.str(after, "vat_month");
        if (v.isEmpty() || v.equals(OpsCalculator.str(before, "vat_month"))) return;
        LocalDate m = OpsCalculator.date(after, "vat_month");
        LocalDate thisMonth = LocalDate.now(ZoneId.of("Africa/Lagos")).withDayOfMonth(1);
        if (m != null && !m.isBefore(thisMonth))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The VAT month is the month the VAT is for, not the day you filed: the return filed by "
                    + "21 " + monthName(thisMonth.toString().substring(0, 7)) + " is for " + monthName(thisMonth.minusMonths(1).toString().substring(0, 7))
                    + ". Choose " + monthName(thisMonth.minusMonths(1).toString().substring(0, 7)) + " or earlier.");
        if (m != null) after.put("vat_month", m.withDayOfMonth(1).toString());
    }

    /**
     * When a repeating compliance item is marked done (its last done date is on or after its next due date), the next due
     * date moves on by its frequency: a monthly VAT return done on 21 December is next due 21 January.
     */
    static void rollComplianceDue(String sheet, Map<String, Object> before, Map<String, Object> after) {
        if (!"Compliance_Register".equals(sheet)) return;
        LocalDate done = OpsCalculator.date(after, "last_done"), due = OpsCalculator.date(after, "next_due");
        if (done == null || due == null || done.isBefore(due)) return;
        if (OpsCalculator.str(after, "last_done").equals(OpsCalculator.str(before, "last_done"))
                && OpsCalculator.str(after, "next_due").equals(OpsCalculator.str(before, "next_due"))) return;
        java.time.Period step = switch (OpsCalculator.str(after, "frequency")) {
            case "Monthly" -> java.time.Period.ofMonths(1);
            case "Quarterly" -> java.time.Period.ofMonths(3);
            case "Every 6 months" -> java.time.Period.ofMonths(6);
            case "Yearly" -> java.time.Period.ofYears(1);
            case "Every 2 years" -> java.time.Period.ofYears(2);
            case "Every 3 years" -> java.time.Period.ofYears(3);
            default -> null;
        };
        if (step == null) return;
        LocalDate next = due;
        for (int i = 0; i < 100 && !next.isAfter(done); i++) next = due.plus(step.multipliedBy(i + 1));
        after.put("next_due", next.toString());
    }

    /** A technician's performance bonus is awarded by an admin; Finance only records paying it. */
    /** Before and after installation photos (absent in tests). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    com.empire.investments.sitephotos.SitePhotoService sitePhotos;

    /** A work order is not finished (Completed, QC passed, Closed) until its required before and after photos are in; the super admin may override. */
    private void checkSitePhotos(String sheet, String key, Map<String, Object> before, Map<String, Object> after, User user) {
        if (!"Work_Orders".equals(sheet) || sitePhotos == null || user.getRole() == User.Role.SUPER_ADMIN) return;
        java.util.Set<String> done = com.empire.investments.sitephotos.SitePhotoService.DONE;
        String now = OpsCalculator.str(after, "status").toLowerCase(java.util.Locale.ROOT), was = OpsCalculator.str(before, "status").toLowerCase(java.util.Locale.ROOT);
        if (!done.contains(now) || done.contains(was)) return;
        String why = sitePhotos.blockFinish(after, key);
        if (why != null) throw new ResponseStatusException(HttpStatus.CONFLICT, why);
    }

    private void checkBonusAward(String sheet, Map<String, Object> before, Map<String, Object> after, User user) {
        if (!"Technician_Bonuses".equals(sheet) || access.isAdmin(user)) return;
        if (before.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can award a technician bonus. Finance records paying it.");
        for (String k : List.of("technician", "wo_no_optional", "reason", "details", "amount_awarded", "date_awarded"))
            if (!OpsCalculator.str(before, k).equals(OpsCalculator.str(after, k)))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can change who gets a bonus, what it is for or how much it is");
    }

    /** Keeping a customer's power on beyond what they have paid needs an approver and a reason. */
    private void checkPowerOverride(String sheet, Map<String, Object> before, Map<String, Object> after, User user) {
        if (!"Shutdown_Boxes".equals(sheet)) return;
        // adding a box, taking one out (Removed) or moving it to another sale or customer is for admins only
        if (!access.isAdmin(user)) {
            if (before.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can add a shutdown box");
            boolean removedNow = "Removed".equalsIgnoreCase(OpsCalculator.str(after, "status")), removedBefore = "Removed".equalsIgnoreCase(OpsCalculator.str(before, "status"));
            if (removedNow != removedBefore) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can remove a shutdown box or put one back in use");
            for (String k : List.of("sale_id", "customer"))
                if (!OpsCalculator.str(before, k).isEmpty() && !OpsCalculator.str(before, k).equalsIgnoreCase(OpsCalculator.str(after, k)))
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can move a shutdown box to another sale or customer");
        }
        // letting a technician work on a box outside an open job is for admins only
        for (String k : List.of("tech_access_for", "tech_access_until"))
            if (!OpsCalculator.str(before, k).equals(OpsCalculator.str(after, k)) && !access.isAdmin(user))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can let a technician work on a box");
        String was = OpsCalculator.str(before, "override_until"), now = OpsCalculator.str(after, "override_until");
        if (was.equals(now) && OpsCalculator.str(before, "override_reason").equals(OpsCalculator.str(after, "override_reason"))) {
            if (before.containsKey("override_by")) after.put("override_by", before.get("override_by")); else after.remove("override_by");
            return;
        }
        if (!paymentApprover(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Finance, a manager or an admin can keep a customer's power on beyond what is paid");
        if (!now.isEmpty() && OpsCalculator.str(after, "override_reason").isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the reason for keeping the power on");
        if (now.isEmpty()) { after.remove("override_by"); after.remove("override_reason"); }
        else after.put("override_by", user.getUsername());
    }

    /** A Custom quote needs a finished site assessment; only an admin may quote without one. */
    private void checkAssessment(String sheet, Map<String, Object> before, Map<String, Object> after, User user) {
        if (!"Quotations".equals(sheet) || !"Custom".equalsIgnoreCase(OpsCalculator.str(after, "package")) || access.isAdmin(user)) return;
        boolean changed = before.isEmpty() || !"Custom".equalsIgnoreCase(OpsCalculator.str(before, "package"))
                || !OpsCalculator.str(before, "assessment_id").equalsIgnoreCase(OpsCalculator.str(after, "assessment_id"));
        if (!changed) return;
        String id = OpsCalculator.str(after, "assessment_id");
        Map<String, Object> a = id.isEmpty() ? null : computedAll().getOrDefault("Site_Assessments", List.of()).stream()
                .filter(x -> id.equalsIgnoreCase(OpsCalculator.str(x, "assessment_id"))).findFirst().orElse(null);
        if (a == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A custom quote needs a site assessment. Book one in Site assessments, then choose it here. Only an admin can quote without one.");
        if (!"Done".equalsIgnoreCase(OpsCalculator.str(a, "status")))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Site assessment " + id + " is not done yet. Finish it first; only an admin can quote without one.");
    }

    /** "The ball is in your court" after staff add or change a row. by never gets their own notice. */
    /** A warranty claim's customer: from its serial number's sale, else the name in "Customer app: (name)" (reported with no serial). */
    public static String claimCustomer(Map<String, Object> claim) {
        String n = OpsCalculator.str(claim, "customer");
        if (!n.isEmpty()) return n;
        String rb = OpsCalculator.str(claim, "reported_by");
        return rb.regionMatches(true, 0, "Customer app:", 0, 13) ? rb.substring(13).trim() : "";
    }

    /** A test account's claim: linked to a test sale, or reported from a test customer's portal. */
    public boolean testClaim(Map<String, Object> claim, Map<String, List<Map<String, Object>>> d) {
        if (testRow("Warranty_Claims", "claim_id", OpsCalculator.str(claim, "claim_id"))) return true;
        String n = claimCustomer(claim);
        return !n.isEmpty() && TestAccounts.names(d).contains(n.toLowerCase(Locale.ROOT));
    }

    /**
     * Service requests (owner, 2026-12-28): the technician hears when a claim is given to them (a test account's claim only
     * reaches a test technician); the customer hears when a technician is assigned and when the status changes.
     */
    private void claimNotices(String key, Map<String, Object> before, Map<String, Object> now, String by) {
        if (before.isEmpty()) return;
        Map<String, List<Map<String, Object>>> d = computedAll();
        Map<String, Object> c = d.getOrDefault("Warranty_Claims", List.of()).stream().filter(r -> key.equals(r.get("_key"))).findFirst().orElse(now);
        String id = OpsCalculator.str(c, "claim_id").isEmpty() ? key : OpsCalculator.str(c, "claim_id");
        String tech = OpsCalculator.str(now, "technician"), st = OpsCalculator.str(now, "status"), was = OpsCalculator.str(before, "status");
        String cust = claimCustomer(c);
        boolean closed = "Resolved".equalsIgnoreCase(st) || "Rejected".equalsIgnoreCase(st);
        Set<String> custLogins = cust.isEmpty() ? Set.of() : notifier.portalOf(User.Role.CUSTOMER, cust);
        if (!tech.isEmpty() && !tech.equalsIgnoreCase(OpsCalculator.str(before, "technician")) && !closed) {
            if (!testClaim(c, d) || testRow("Technicians", "name", tech)) {
                Map<String, Object> cr = d.getOrDefault("Customers", List.of()).stream()
                        .filter(r -> cust.equalsIgnoreCase(OpsCalculator.str(r, "full_name"))).findFirst().orElse(Map.of());
                String fault = OpsCalculator.str(c, "fault_description");
                String best = fault.contains("Best time to visit: ") ? fault.substring(fault.indexOf("Best time to visit: ") + 20).split(" \\| ")[0] : "";
                String what = fault.split(" \\| ")[0];
                String item = join(OpsCalculator.str(c, "item"), OpsCalculator.str(c, "serial_number").isEmpty() ? "" : "serial " + OpsCalculator.str(c, "serial_number"));
                notifier.send(notifier.portalOf(User.Role.TECHNICIAN, tech), null, "Service request " + id,
                        (cust.isEmpty() ? "" : cust + (OpsCalculator.str(cr, "phone").isEmpty() ? "" : ", " + OpsCalculator.str(cr, "phone"))
                                + (OpsCalculator.str(cr, "address_with_landmark").isEmpty() ? "" : ", " + OpsCalculator.str(cr, "address_with_landmark")) + ". ")
                                + (item.isEmpty() ? "" : item + ": ") + what + (best.isEmpty() ? "" : ". Best time to visit: " + best)
                                + ". Open your portal for the details.", "/portal/?as=TECHNICIAN");
            }
            if (!custLogins.isEmpty())
                notifier.send(custLogins, null, "A technician is on your service request",
                        "Technician " + tech + " will handle your service request " + id + " and will contact you to arrange a visit."
                                + " Questions? Message us here or call 09066059936.", "/portal/");
        }
        if (!st.isEmpty() && !st.equalsIgnoreCase(was) && !custLogins.isEmpty()) {
            String action = OpsCalculator.str(now, "action");
            String body = switch (st) {
                case "With supplier" -> "The faulty item from your service request " + id + " has gone to the supplier under warranty. We will tell you when it is back.";
                case "Resolved" -> "Your service request " + id + " is resolved" + (action.isEmpty() || "Rejected".equalsIgnoreCase(action) ? "" : " (" + action.toLowerCase(Locale.ROOT) + ")")
                        + ". If the problem comes back, report it again in your portal or call 09066059936.";
                case "Rejected" -> "Your service request " + id + " could not be covered under warranty. Message us here or call 09066059936 and we will talk you through it.";
                default -> "Your service request " + id + " is open again. We will be in touch.";
            };
            notifier.send(custLogins, null, "Service request " + id + ": " + st, body, "/portal/");
        }
        // sent to the supplier under warranty: the item's supplier is told it is coming (a test claim only reaches a test supplier)
        if ("With supplier".equalsIgnoreCase(st) && !"With supplier".equalsIgnoreCase(was) && poSender != null) {
            String serial = OpsCalculator.str(c, "serial_number");
            Map<String, Object> inv = serial.isEmpty() ? Map.of() : d.getOrDefault("Inventory", List.of()).stream()
                    .filter(r -> serial.equalsIgnoreCase(OpsCalculator.str(r, "serial_number"))).findFirst().orElse(Map.of());
            String supplier = OpsCalculator.str(inv, "supplier");
            String item = join(OpsCalculator.str(c, "item"), serial.isEmpty() ? "" : "serial " + serial);
            String rma = OpsCalculator.str(now, "supplier_rma_no");
            if (!supplier.isEmpty())
                poSender.tellSupplier(supplier, testClaim(c, d), "Warranty return from Empire: " + id,
                        "Empire International Limited is returning a faulty item under warranty" + (item.isEmpty() ? "" : ": " + item)
                                + (OpsCalculator.str(inv, "po_no").isEmpty() ? "" : " (supplied on " + OpsCalculator.str(inv, "po_no") + ")")
                                + ". Fault: " + OpsCalculator.str(c, "fault_description").split(" \\| ")[0] + (rma.isEmpty() ? "" : ". Your RMA no.: " + rma)
                                + ". Please repair or replace it under warranty (" + id + ").", "Warranty return " + id + " from Empire International Limited", by);
        }
    }

    private void noticeAfterSave(String sheet, String key, Map<String, Object> before, Map<String, Object> now, String by) {
        String s = OpsCalculator.str(now, "status"), was = OpsCalculator.str(before, "status");
        switch (sheet) {
            case "Leads" -> {
                if (!before.isEmpty()) return;
                notifier.send(notifier.staffOf(List.of(User.Department.SALES), true), by, "New lead: " + OpsCalculator.str(now, "lead_name"),
                        join(OpsCalculator.str(now, "location_address"), OpsCalculator.str(now, "package_interest"),
                                OpsCalculator.str(now, "marketer").isEmpty() ? "" : "from " + OpsCalculator.str(now, "marketer")) + " (" + key + ")",
                        "/staff/sheet/?s=Leads&k=" + key);
            }
            case "Auto_Leads" -> {
                if (!before.isEmpty()) return;
                notifier.send(notifier.staffOf(List.of(User.Department.AUTOMOBILE, User.Department.AUTO_SALES), true), by, "New car enquiry: " + OpsCalculator.str(now, "lead_name"),
                        join(OpsCalculator.str(now, "interest"), OpsCalculator.str(now, "location")) + " (" + key + ")",
                        "/auto/sheet/?s=Auto_Leads&k=" + key);
            }
            case "Work_Orders" -> {
                workOrderDates(key, before, now);
                String tech = OpsCalculator.str(now, "technician");
                if (tech.isEmpty() || tech.equalsIgnoreCase(OpsCalculator.str(before, "technician"))) return;
                // a test account's job goes only to a test technician: a real technician is never told about it
                if (testRow("Work_Orders", "wo_no", key) && !testRow("Technicians", "name", tech)) return;
                notifier.send(notifier.portalOf(User.Role.TECHNICIAN, tech), null, "New work order " + key,
                        "Empire assigned you a job" + (OpsCalculator.str(now, "scheduled_start").isEmpty() ? "" : ", starting " + OpsCalculator.str(now, "scheduled_start"))
                                + ". Open your portal for the details.", "/portal/?as=TECHNICIAN");
            }
            case "Warranty_Claims" -> claimNotices(key, before, now, by);
            case "Payments" -> {
                // a cash or UBA payment waiting to be checked: Finance, managers and admins confirm or reject it
                String m = OpsCalculator.str(now, "method"), ps = OpsCalculator.str(now, "payment_status");
                if ("Rejected".equalsIgnoreCase(ps) && !"Rejected".equalsIgnoreCase(OpsCalculator.str(before, "payment_status"))) {
                    // the customer is told why, and that they can send more proof from their portal
                    String sale = OpsCalculator.str(now, "sale_id");
                    String customer = computedAll().getOrDefault("Sales", List.of()).stream().filter(x -> sale.equals(OpsCalculator.str(x, "sale_id")))
                            .map(x -> OpsCalculator.str(x, "customer")).findFirst().orElse("");
                    if (!customer.isEmpty())
                        notifier.send(notifier.portalOf(User.Role.CUSTOMER, customer), null, "We could not confirm your payment",
                                String.format(Locale.ROOT, "Your payment of ₦%,.0f was not accepted: %s. If you have more proof (e.g. your bank statement or the bank's"
                                        + " transfer receipt), send it from your portal under that payment, or call us on 09066059936.", OpsCalculator.num(now, "amount"),
                                        OpsCalculator.str(now, "status_reason")), "/portal/payments/");
                    return;
                }
                if (!"Pending".equalsIgnoreCase(ps) || "Pending".equalsIgnoreCase(OpsCalculator.str(before, "payment_status"))) return;
                if (!"Cash".equalsIgnoreCase(m) && !"Bank transfer".equalsIgnoreCase(m)) return;
                notifier.send(notifier.approvers(), by,
                        "Payment to confirm: " + key + ("Cash".equalsIgnoreCase(m) ? " (cash)" : " (UBA transfer)"),
                        String.format(Locale.ROOT, "₦%,.0f %s for %s. Check it and set it to Confirmed or Rejected.", OpsCalculator.num(now, "amount"),
                                OpsCalculator.str(now, "payment_type").toLowerCase(Locale.ROOT), OpsCalculator.str(now, "sale_id"))
                                + ("Instalment".equalsIgnoreCase(OpsCalculator.str(now, "payment_type")) ? " The customer's shutoff waits up to 24 hours for it." : ""),
                        "/staff/sheet/?s=Payments&k=" + key);
            }
            default -> { }
        }
    }

    /**
     * A work order's dates set or moved, or the job cancelled: the technician already on it is told (a newly assigned
     * one hears through "New work order"), and the customer hears their installation date.
     */
    private void workOrderDates(String key, Map<String, Object> before, Map<String, Object> now) {
        if (before.isEmpty()) return;
        String tech = OpsCalculator.str(now, "technician"), st = OpsCalculator.str(now, "status");
        boolean sameTech = !tech.isEmpty() && tech.equalsIgnoreCase(OpsCalculator.str(before, "technician"));
        boolean cancelled = "Cancelled".equalsIgnoreCase(st) && !"Cancelled".equalsIgnoreCase(OpsCalculator.str(before, "status"));
        String start = OpsCalculator.str(now, "scheduled_start"), end = OpsCalculator.str(now, "target_completion");
        boolean moved = !start.equals(OpsCalculator.str(before, "scheduled_start")) || !end.equals(OpsCalculator.str(before, "target_completion"));
        boolean done = List.of("Completed", "QC passed", "Closed", "Cancelled").stream().anyMatch(st::equalsIgnoreCase);
        boolean test = testRow("Work_Orders", "wo_no", key);
        String when = start.isEmpty() ? "" : start + (end.isEmpty() || end.equals(start) ? "" : " to " + end);
        if (sameTech && (!test || testRow("Technicians", "name", tech))) {
            if (cancelled)
                notifier.send(notifier.portalOf(User.Role.TECHNICIAN, tech), null, "Work order " + key + " cancelled",
                        "Empire cancelled work order " + key + ". Do not go to the site. Return any equipment issued for it.", "/portal/?as=TECHNICIAN");
            else if (moved && !done && !start.isEmpty())
                notifier.send(notifier.portalOf(User.Role.TECHNICIAN, tech), null, "Work order " + key + ": new dates",
                        "Work order " + key + " is now scheduled for " + when + ". Open your portal for the details.", "/portal/?as=TECHNICIAN");
        }
        // the customer: the installation date, when it is set or moved
        if (moved && !done && !start.isEmpty()) {
            Map<String, Object> wo = computedAll().getOrDefault("Work_Orders", List.of()).stream().filter(r -> key.equals(r.get("_key"))).findFirst().orElse(Map.of());
            String customer = OpsCalculator.str(wo, "customer");
            if (customer.isEmpty()) return;
            boolean had = !OpsCalculator.str(before, "scheduled_start").isEmpty();
            notifier.send(notifier.portalOf(User.Role.CUSTOMER, customer), null, had ? "Your installation has a new date" : "Your installation is booked",
                    "Your solar installation is " + (had ? "now " : "") + "scheduled for " + when + (tech.isEmpty() ? "" : ", with technician " + tech)
                            + ". Please make sure someone is home to give access. Need another date? Message us here or call 09066059936 (" + key + ").", "/portal/");
        }
    }

    private static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isBlank()) b.append(b.length() == 0 ? "" : ", ").append(p.trim());
        return b.toString();
    }

    /**
     * The extended warranty chosen on a quotation (plan and term) is kept as one priced quote line, as the Quote builder
     * makes it, so totals, printing and quote-to-invoice work as before. No plan removes that line.
     */
    private void syncQuoteWarranty(String sheet, String quoteNo, Map<String, Object> head, Map<String, Object> values, String by) {
        if (!"Quotations".equals(sheet) || values == null || !values.containsKey("warranty_plan")) return;
        String plan = OpsCalculator.str(head, "warranty_plan");
        plan = plan.equalsIgnoreCase("Annual") ? "Annual" : plan.equalsIgnoreCase("Prepaid") ? "Prepaid" : "";
        long years = (long) OpsCalculator.num(head, "warranty_years");
        if (plan.equals("Prepaid") && (years < 1 || years > 10))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a warranty term of 1 to 10 years for the prepaid plan");
        List<OpsRecord> lines = new ArrayList<>();
        for (OpsRecord l : repo.findBySheetOrderByRowNoAsc("Quotation_Lines")) {
            Map<String, Object> d = read(l.getDataJson());
            if (quoteNo.equals(OpsCalculator.str(d, "quote_no")) && !OpsCalculator.str(d, "warranty_plan").isEmpty()
                    && OpsCalculator.str(d, "extended_warranty_no_optional").isEmpty()) lines.add(l);
        }
        if (plan.isEmpty()) {
            for (OpsRecord l : lines) repo.delete(l);
            if (!lines.isEmpty()) com.empire.investments.audit.Audit.note("Took the extended warranty off a quotation", quoteNo, null);
            return;
        }
        if (lines.isEmpty()) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("quote_no", quoteNo);
            v.put("warranty_plan", plan);
            if (plan.equals("Prepaid")) v.put("warranty_years", years);
            v.put("qty", 1);
            v.put("vat_applies", "No".equalsIgnoreCase(OpsCalculator.str(head, "vat_on_package_blank_yes")) ? "No" : "Yes");
            systemCreate("Quotation_Lines", v, by);
            com.empire.investments.audit.Audit.note("Added an extended warranty to a quotation", quoteNo,
                    plan + (plan.equals("Prepaid") ? ", " + years + " years" : ""));
            return;
        }
        OpsRecord l = lines.get(0);
        Map<String, Object> d = read(l.getDataJson());
        if (plan.equals(OpsCalculator.str(d, "warranty_plan")) && (plan.equals("Annual") || years == (long) OpsCalculator.num(d, "warranty_years"))) return;
        d.put("warranty_plan", plan);
        if (plan.equals("Prepaid")) d.put("warranty_years", years); else d.remove("warranty_years");
        l.setDataJson(write(d));
        l.setUpdatedBy(by);
        repo.save(l);
        com.empire.investments.audit.Audit.note("Changed the extended warranty on a quotation", quoteNo,
                plan + (plan.equals("Prepaid") ? ", " + years + " years" : ""));
    }

    /**
     * PO lines are entered first with a blank PO no.; saving a purchase order with
     * "_attachLines" (the lines' keys) puts those lines on it. A line already on another PO is left alone.
     */
    private int attachPoLines(String sheet, String poNo, Map<String, Object> values, User user) {
        if (!"Purchase_Orders".equals(sheet) || values == null || !(values.get("_attachLines") instanceof List<?> keys)) return 0;
        if (keys.isEmpty()) return 0;
        if (!access.canEdit(user, "PO_Lines")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can view but not change PO_Lines");
        int n = 0;
        for (Object k : keys) {
            Optional<OpsRecord> line = repo.findBySheetAndRecordKey("PO_Lines", String.valueOf(k));
            if (line.isEmpty()) continue;
            Map<String, Object> data = read(line.get().getDataJson());
            if (!OpsCalculator.str(data, "po_no").isEmpty()) continue;
            data.put("po_no", poNo);
            line.get().setDataJson(write(data));
            line.get().setUpdatedBy(user.getUsername());
            repo.save(line.get());
            n++;
        }
        return n;
    }

    @Transactional
    public void delete(String sheet, String key, User user) {
        requireSheet(sheet);
        if ("Payments".equals(sheet) && user.getRole() != User.Role.SUPER_ADMIN)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only a super admin can delete a payment: set its status to Rejected (not received) or Reversed (a wrong entry), with a reason");
        if (!access.canDelete(user, sheet)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can delete rows");
        if ("Shutdown_Boxes".equals(sheet) && !access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can remove a shutdown box");
        repo.findBySheetAndRecordKey(sheet, key).ifPresent(r -> {
            // a super admin may delete any row, even in a closed month (noted in the audit log)
            boolean closedMonth = false;
            if (user.getRole() == User.Role.SUPER_ADMIN) {
                try { checkBooksOpen(sheet, read(r.getDataJson()), Map.of(), true); } catch (ResponseStatusException e) { closedMonth = true; }
            } else checkBooksOpen(sheet, read(r.getDataJson()), Map.of(), true);
            // a document's lines go with it (a purchase order's lines go back to waiting for a PO), so a later
            // document can never pick them up
            List<OpsRecord> lines = childLines(sheet, key);
            boolean po = "Purchase_Orders".equals(sheet);
            // a purchase order's goods leave stock with it (refused if any of them has already been used)
            String stockGone = po ? removePoStock(key) : "";
            for (OpsRecord l : lines) {
                if (po) {
                    Map<String, Object> v = read(l.getDataJson());
                    v.remove(CHILD_LINES.get(sheet)[1]);
                    v.remove("qty_received");
                    l.setDataJson(write(v));
                    l.setUpdatedBy(user.getUsername());
                    repo.save(l);
                } else repo.delete(l);
            }
            String also = (lines.isEmpty() ? "" : po ? " " + lines.size() + " PO line(s) set back to waiting for a PO." : " Also deleted its " + lines.size() + " line(s).") + stockGone
                    + releaseLinked(sheet, key);
            // a line taken off a sent order: the supplier gets the updated order
            if ("PO_Lines".equals(sheet) && poSender != null) poSender.changed(OpsCalculator.str(read(r.getDataJson()), "po_no"), user.getUsername());
            com.empire.investments.audit.Audit.note("Deleted a row from " + title(sheet), sheet + " " + key,
                    (closedMonth ? "In a closed month (" + monthName(booksClosedThrough()) + " or earlier). " : "") + "Deleted row: " + com.empire.investments.audit.Audit.summary(read(r.getDataJson())) + also);
            repo.delete(r);
        });
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    com.empire.investments.paydocs.PaymentDocRepository paymentDocs;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    com.empire.investments.docview.DocLinkRepository docLinks;

    /**
     * A deleted record lets go of what pointed at it, so a later record given the same number does not inherit it:
     * its proof of payment documents are unlinked (kept, back in the unfiled list) and its "view online" links removed.
     */
    private String releaseLinked(String sheet, String key) {
        int docs = 0, links = 0;
        if (paymentDocs != null) for (var d : paymentDocs.findByLinkedSheetAndLinkedKey(sheet, key)) {
            d.setLinkedSheet(null);
            d.setLinkedKey(null);
            d.setLinkedBy(null);
            d.setLinkedAt(null);
            d.setFilled(null);
            paymentDocs.save(d);
            docs++;
        }
        if (docLinks != null) {
            var l = docLinks.findBySheetAndRecordKey(sheet, key);
            links = l.size();
            docLinks.deleteAll(l);
        }
        return (docs == 0 ? "" : " " + docs + " payment document(s) unlinked (kept, now unfiled).")
                + (links == 0 ? "" : " " + links + " customer view link(s) removed.");
    }

    /**
     * Takes a deleted purchase order's goods out of stock: the units received on it (Inventory) and its receipts
     * (Stock_Movements). Refused when any of it has been used already: a unit no longer in stock or put on a work order
     * or sale, or loose stock that would go below zero. Returns a note for the audit log.
     */
    private String removePoStock(String poNo) {
        List<OpsRecord> units = new ArrayList<>(), receipts = new ArrayList<>();
        List<String> used = new ArrayList<>();
        for (OpsRecord r : repo.findBySheetOrderByRowNoAsc("Inventory")) {
            Map<String, Object> v = read(r.getDataJson());
            if (!poNo.equalsIgnoreCase(OpsCalculator.str(v, "po_no"))) continue;
            String st = OpsCalculator.str(v, "status");
            if (!(st.isEmpty() || "In stock".equalsIgnoreCase(st)) || !OpsCalculator.str(v, "work_order_no").isEmpty() || !OpsCalculator.str(v, "sale_id").isEmpty())
                used.add(r.getRecordKey() + " " + OpsCalculator.str(v, "item_code") + (st.isEmpty() ? "" : " (" + st + ")"));
            units.add(r);
        }
        Map<String, Double> balance = new HashMap<>(), fromPo = new HashMap<>();
        for (OpsRecord r : repo.findBySheetOrderByRowNoAsc("Stock_Movements")) {
            Map<String, Object> v = read(r.getDataJson());
            String code = OpsCalculator.str(v, "item_code").toUpperCase(Locale.ROOT);
            balance.merge(code, OpsCalculator.num(v, "qty_in") - OpsCalculator.num(v, "qty_out"), Double::sum);
            if (poNo.equalsIgnoreCase(OpsCalculator.str(v, "po_no")) && "Receipt".equalsIgnoreCase(OpsCalculator.str(v, "type"))) {
                receipts.add(r);
                fromPo.merge(code, OpsCalculator.num(v, "qty_in"), Double::sum);
            }
        }
        fromPo.forEach((code, q) -> {
            double left = balance.getOrDefault(code, 0d) - q;
            if (left < -1e-9) used.add(code + " (" + qtyText(-left) + " of the " + qtyText(q) + " received already issued)");
        });
        if (!used.isEmpty())
            throw new ResponseStatusException(HttpStatus.CONFLICT, poNo + " cannot be deleted: some of its goods have already left stock: "
                    + String.join("; ", used.subList(0, Math.min(6, used.size()))) + (used.size() > 6 ? "; and " + (used.size() - 6) + " more" : "")
                    + ". Return them to stock or correct them first, or set the PO to Cancelled instead.");
        for (OpsRecord r : units) repo.delete(r);
        for (OpsRecord r : receipts) repo.delete(r);
        return units.isEmpty() && receipts.isEmpty() ? "" : " Took its goods out of stock: " + units.size() + " unit(s) on Inventory and " + receipts.size() + " stock receipt(s).";
    }

    private static String qtyText(double q) { return q == Math.rint(q) ? String.valueOf((long) q) : String.valueOf(q); }

    /** Documents and the tab of lines that belong to each (and the line column naming the document). */
    static final Map<String, String[]> CHILD_LINES = Map.of(
            "Quotations", new String[]{"Quotation_Lines", "quote_no"},
            "Invoices", new String[]{"Invoice_Lines", "invoice_no"},
            "Work_Orders", new String[]{"WO_Lines", "wo_no"},
            "Purchase_Orders", new String[]{"PO_Lines", "po_no"});

    /** The lines that name this document (also lines left behind earlier, so their number is never given out again). */
    private List<OpsRecord> childLines(String sheet, String key) {
        String[] c = CHILD_LINES.get(sheet);
        if (c == null || key == null || key.isEmpty() || !schema.exists(c[0])) return List.of();
        return repo.findBySheetOrderByRowNoAsc(c[0]).stream()
                .filter(l -> key.equalsIgnoreCase(OpsCalculator.str(read(l.getDataJson()), c[1]))).toList();
    }

    /** Keep only typed-in columns, drop empty values, convert numbers and dates. */
    private Map<String, Object> cleanInputs(String sheet, Map<String, Object> values) {
        Set<String> inputs = schema.inputKeys(sheet);
        Map<String, String> types = schema.columnTypes(sheet);
        Map<String, Object> out = new LinkedHashMap<>();
        if (values == null) return out;
        for (Map.Entry<String, Object> e : values.entrySet()) {
            if (!inputs.contains(e.getKey())) continue;
            Object v = e.getValue();
            if (v == null) continue;
            String s = String.valueOf(v).trim();
            if (s.isEmpty()) continue;
            String t = types.getOrDefault(e.getKey(), "text");
            if (t.equals("money") || t.equals("number") || t.equals("percent")) {
                String n = s.replace(",", "").replace("₦", "").replace("%", "").trim();
                try {
                    double dv = Double.parseDouble(n);
                    if (t.equals("percent") && s.contains("%")) dv = dv / 100;
                    out.put(e.getKey(), dv == Math.rint(dv) && Math.abs(dv) < 1e15 ? (Object) (long) dv : dv);
                } catch (NumberFormatException ex) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label(sheet, e.getKey()) + " must be a number");
                }
            } else if (t.equals("date")) {
                String dt = s.length() >= 10 ? s.substring(0, 10) : s;
                try {
                    LocalDate.parse(dt);
                } catch (Exception ex) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label(sheet, e.getKey()) + " must be a date");
                }
                out.put(e.getKey(), dt);
            } else {
                out.put(e.getKey(), s.length() > 2000 ? s.substring(0, 2000) : s);
            }
        }
        return out;
    }

    private String label(String sheet, String key) {
        for (JsonNode c : schema.sheet(sheet).get("columns")) if (c.get("key").asText().equals(key)) return c.get("label").asText();
        return key;
    }

    // ------------------------------------------------------------------ system writes (portal approvals)

    /**
     * Adds a row on behalf of an approval (e.g. a marketer's lead approved by Sales).
     * Access was checked by the caller; only typed-in columns are kept.
     */
    @Transactional
    public String systemCreate(String sheet, Map<String, Object> values, String by) {
        requireSheet(sheet);
        Map<String, Object> clean = cleanInputs(sheet, values);
        int rowNo = repo.maxRowNo(sheet) + 1;
        String idKey = schema.idKey(sheet), prefix = schema.prefix(sheet), key;
        if (prefix != null && idKey != null) {
            int no = firstFreeNo(sheet, rowNo);
            key = prefix + String.format("%0" + schema.digits(sheet) + "d", no);
            while (repo.findBySheetAndRecordKey(sheet, key).isPresent() || !childLines(sheet, key).isEmpty()) {
                no++;
                key = prefix + String.format("%0" + schema.digits(sheet) + "d", no);
            }
            if (no > rowNo) rowNo = no;
            if (idCounter != null) idCounter.used(sheet, no);
            clean.put(idKey, key);
        } else if (idKey != null && !OpsCalculator.str(clean, idKey).isEmpty()) {
            key = OpsCalculator.str(clean, idKey);
        } else {
            key = "L" + rowNo + "-" + UUID.randomUUID().toString().substring(0, 8);
        }
        OpsRecord r = new OpsRecord();
        r.setSheet(sheet);
        r.setRecordKey(key);
        r.setRowNo(rowNo);
        r.setDataJson(write(clean));
        r.setCreatedBy(by);
        r.setUpdatedBy(by);
        repo.save(r);
        return key;
    }

    /** Runs the follow-on steps (OpsWorkflow) for a row the app added itself, e.g. a referral approved in the portal. */
    @Transactional
    public void afterSystemCreate(String sheet, String key, String by) {
        repo.findBySheetAndRecordKey(sheet, key).ifPresent(r -> workflow.afterSave(sheet, key, Map.of(), read(r.getDataJson()), by));
    }

    /** Changes only the given typed-in columns of one row. Returns false if the row is not found. */
    @Transactional
    /** Runs the follow-on steps of a change made by the system (e.g. an approved portal form). */
    public void workflowAfter(String sheet, String key, Map<String, Object> before, Map<String, Object> now, String by) {
        workflow.afterSave(sheet, key, before, now, by);
    }

    public boolean systemUpdate(String sheet, String key, Map<String, Object> values, String by) {
        requireSheet(sheet);
        Optional<OpsRecord> found = repo.findBySheetAndRecordKey(sheet, key);
        if (found.isEmpty()) return false;
        OpsRecord r = found.get();
        Map<String, Object> current = read(r.getDataJson());
        Map<String, Object> clean = cleanInputs(sheet, values);
        String idKey = schema.idKey(sheet);
        if (schema.prefix(sheet) != null && idKey != null) clean.remove(idKey);
        current.putAll(clean);
        r.setDataJson(write(current));
        r.setUpdatedBy(by);
        repo.save(r);
        return true;
    }

    /**
     * Writes values only the app keeps (not typed in by staff, e.g. what a shutdown box was last told).
     * A null or empty value removes the entry. Returns false if the row is not found.
     */
    @Transactional
    public boolean systemSet(String sheet, String key, Map<String, Object> values, String by) {
        requireSheet(sheet);
        Optional<OpsRecord> found = repo.findBySheetAndRecordKey(sheet, key);
        if (found.isEmpty()) return false;
        OpsRecord r = found.get();
        Map<String, Object> current = read(r.getDataJson());
        values.forEach((k, v) -> { if (v == null || String.valueOf(v).isEmpty()) current.remove(k); else current.put(k, v); });
        r.setDataJson(write(current));
        r.setUpdatedBy(by);
        repo.save(r);
        return true;
    }

    /** Finds the record key of the first row whose column matches the value (ignoring case). */
    public Optional<String> findKey(String sheet, String column, String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        for (OpsRecord r : repo.findBySheetOrderByRowNoAsc(sheet)) {
            Object v = read(r.getDataJson()).get(column);
            if (v != null && String.valueOf(v).trim().equalsIgnoreCase(value.trim())) return Optional.of(r.getRecordKey());
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------ import

    /** Loads ops-seed.json (the workbook's current data) when the tables are empty. */
    @Transactional
    public int importSeed(JsonNode seed, String by) {
        int n = 0;
        Iterator<Map.Entry<String, JsonNode>> it = seed.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            String sheet = e.getKey();
            if (!schema.exists(sheet)) continue;
            String idKey = schema.idKey(sheet);
            int row = 0;
            for (JsonNode rec : e.getValue()) {
                row = rec.path("_row").asInt(row + 1);
                Map<String, Object> values = mapper.convertValue(rec, new TypeReference<Map<String, Object>>() {});
                values.remove("_row");
                String key = idKey != null ? OpsCalculator.str(values, idKey) : "";
                if (key.isEmpty()) key = "L" + row + "-" + UUID.randomUUID().toString().substring(0, 8);
                if (repo.findBySheetAndRecordKey(sheet, key).isPresent()) continue;
                OpsRecord r = new OpsRecord();
                r.setSheet(sheet);
                r.setRecordKey(key);
                r.setRowNo(row);
                r.setDataJson(write(values));
                r.setCreatedBy(by);
                r.setUpdatedBy(by);
                repo.save(r);
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ rename a person everywhere

    /**
     * Every typed-in cell, in every tab of every business, that holds exactly this name (ignoring case and spaces at
     * the ends): {sheet, key, column}. With apply, they are changed to the new name (worked-out columns follow on
     * their own). Used by the admins' "Rename everywhere".
     */
    @Transactional
    public List<Map<String, Object>> renameCells(String from, String to, boolean apply, String by) {
        List<Map<String, Object>> out = new ArrayList<>();
        String f = from.trim();
        for (OpsRecord r : repo.findAll()) {
            if (!schema.exists(r.getSheet())) continue;
            Set<String> inputs = schema.inputKeys(r.getSheet());
            Map<String, String> types = schema.columnTypes(r.getSheet());
            Map<String, Object> data = read(r.getDataJson());
            boolean changed = false;
            for (Map.Entry<String, Object> e : data.entrySet()) {
                String type = types.getOrDefault(e.getKey(), "");
                if (!inputs.contains(e.getKey()) || !(type.equals("text") || type.equals("ref"))) continue; // names only, never statuses or amounts
                if (!(e.getValue() instanceof String s) || !s.trim().equalsIgnoreCase(f)) continue;
                out.add(new LinkedHashMap<>(Map.of("sheet", r.getSheet(), "key", r.getRecordKey(), "column", e.getKey())));
                if (apply) { e.setValue(to.trim()); changed = true; }
            }
            if (changed) {
                r.setDataJson(write(data));
                r.setUpdatedBy(by);
                repo.save(r);
            }
        }
        return out;
    }

    /** How many typed-in cells already hold this name. */
    public int cellsNamed(String name) {
        return renameCells(name, name, false, null).size();
    }

    // ------------------------------------------------------------------ json

    private Map<String, Object> read(String json) {
        try {
            return mapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String write(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
