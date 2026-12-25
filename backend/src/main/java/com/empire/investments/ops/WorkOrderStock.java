package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Work orders and stock.
 * The parts to install come from the sale's quotation: a custom quote's parts list (from the quote builder), or a
 * package quote's Package BOM plus any extra items on the quote; with no quote, the sale's package. Stock is then issued
 * from the work order: serialised units (one Inventory row per serial number) are linked to it, other items are issued
 * as a Stock Movement "Issue to WO". Both count as issued on the work order lines.
 */
@RestController
@RequestMapping("/api/ops/work-orders")
public class WorkOrderStock {

    private final OpsService service;
    private final OpsAccess access;
    private final OpsSchema schema;

    public WorkOrderStock(OpsService service, OpsAccess access, OpsSchema schema) {
        this.service = service;
        this.access = access;
        this.schema = schema;
    }

    // ------------------------------------------------------------------ parts list

    /**
     * Never put on a purchase order by the app: services (installation, discounts) and parts Empire makes itself
     * (Items "Not ordered on POs": made by Empire, e.g. the SD-CTRL control switch, or bought locally by the technician, e.g. ACC-CONS consumables). They can still be typed onto a PO by hand.
     */
    static boolean notBought(Map<String, Object> item, String code) {
        return "Service".equalsIgnoreCase(str(item, "category")) || code.toUpperCase(Locale.ROOT).startsWith("SVC-")
                || has(item, "not_ordered");
    }

    /** The parts a work order for this sale should carry (item code, qty), and where they come from. */
    public static Map<String, Object> partsFor(Map<String, List<Map<String, Object>>> all, JsonNode packages, String saleId) {
        Map<String, Object> sale = find(all, "Sales", "sale_id", saleId);
        if (sale == null) return Map.of("source", "", "lines", List.of());
        String quoteNo = str(sale, "quote_no");
        Map<String, Object> quote = quoteNo.isEmpty() ? null : find(all, "Quotations", "quote_no", quoteNo);
        return parts(all, packages, quote, quoteNo, quote != null && has(quote, "package") ? str(quote, "package") : str(sale, "package"));
    }

    /** The parts on a quotation (its package list and its own item lines), e.g. to order them on a purchase order. */
    static Map<String, Object> partsForQuote(Map<String, List<Map<String, Object>>> all, JsonNode packages, String quoteNo) {
        Map<String, Object> quote = find(all, "Quotations", "quote_no", quoteNo);
        if (quote == null) return Map.of("source", "", "lines", List.of());
        return parts(all, packages, quote, str(quote, "quote_no"), str(quote, "package"));
    }

    private static Map<String, Object> parts(Map<String, List<Map<String, Object>>> all, JsonNode packages,
                                             Map<String, Object> quote, String quoteNo, String pkg) {
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : all.getOrDefault("Items", List.of())) items.putIfAbsent(str(it, "item_code").toLowerCase(Locale.ROOT), it);
        LinkedHashMap<String, Double> qty = new LinkedHashMap<>();
        Map<String, String> codeCase = new HashMap<>();
        List<String> from = new ArrayList<>();
        String bomKey = "";
        for (JsonNode p : packages) if (p.path("name").asText().equalsIgnoreCase(pkg)) bomKey = p.path("bomKey").asText();

        if (!bomKey.isEmpty()) {
            for (Map<String, Object> b : all.getOrDefault("Package_BOM", List.of())) {
                double q = num(b, bomKey);
                if (q > 0 && has(b, "item_code")) add(qty, codeCase, str(b, "item_code"), q, items);
            }
            from.add(pkg + " package list");
        }
        if (quote != null) {
            int n = 0;
            for (Map<String, Object> l : all.getOrDefault("Quotation_Lines", List.of())) {
                if (!quoteNo.equalsIgnoreCase(str(l, "quote_no")) || !has(l, "item_code_optional")) continue;
                double q = has(l, "qty") ? num(l, "qty") : 1;
                if (q > 0 && add(qty, codeCase, str(l, "item_code_optional"), q, items)) n++;
            }
            if (n > 0) from.add(bomKey.isEmpty() ? "quotation " + quoteNo + " parts list" : "extra items on quotation " + quoteNo);
        }
        // the real parts: build rules (rails, clamps, wire for the measured run ...) and sized breakers and boxes
        Map<String, Object> assessment = assessmentFor(all, quote, quoteNo);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (BuildList.Line b : BuildList.expand(qty, codeCase, items, all.getOrDefault("Build_Rules", List.of()), assessment)) {
            Map<String, Object> it = items.getOrDefault(b.code().toLowerCase(Locale.ROOT), Map.of());
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("item_code", b.code());
            l.put("size", b.size());
            l.put("qty", b.qty());
            l.put("description", withSize(str(it, "description"), b.size()));
            l.put("serialised", "Yes".equalsIgnoreCase(str(it, "serialised")));
            l.put("why", b.why());
            lines.add(l);
        }
        if (assessment != null) from.add("site assessment " + str(assessment, "assessment_id"));
        return Map.of("source", String.join(" + ", from), "quote_no", quoteNo, "lines", lines);
    }

    static String withSize(String description, String size) {
        return size == null || size.isBlank() ? description : (description.isBlank() ? "" : description + " – ") + size;
    }

    /** The site assessment behind a quotation: the one it names, else the one that names it. */
    static Map<String, Object> assessmentFor(Map<String, List<Map<String, Object>>> all, Map<String, Object> quote, String quoteNo) {
        if (quote != null && has(quote, "assessment_id")) {
            Map<String, Object> a = find(all, "Site_Assessments", "assessment_id", str(quote, "assessment_id"));
            if (a != null) return a;
        }
        return quoteNo == null || quoteNo.isBlank() ? null : find(all, "Site_Assessments", "quote_no", quoteNo);
    }

    /** Parts only: installation and other services are not issued from stock. */
    private static boolean add(Map<String, Double> qty, Map<String, String> codeCase, String code, double q, Map<String, Map<String, Object>> items) {
        Map<String, Object> it = items.get(code.toLowerCase(Locale.ROOT));
        String cat = it == null ? "" : str(it, "category").toLowerCase(Locale.ROOT);
        if (code.toUpperCase(Locale.ROOT).startsWith("SVC-") || cat.contains("service") || cat.contains("labour") || cat.contains("installation")) return false;
        String k = code.toLowerCase(Locale.ROOT);
        qty.merge(k, q, Double::sum);
        codeCase.putIfAbsent(k, code);
        return true;
    }

    /** Adds the parts list to a work order that has no lines yet (the app itself, when the deposit opens the work order). */
    int fillAsSystem(String woNo, String saleId, String by) {
        Map<String, List<Map<String, Object>>> all = service.dataFor("Work_Orders", "wo_no", woNo);
        if (all.getOrDefault("WO_Lines", List.of()).stream().anyMatch(l -> woNo.equalsIgnoreCase(str(l, "wo_no")))) return 0;
        @SuppressWarnings("unchecked") List<Map<String, Object>> lines = (List<Map<String, Object>>) partsFor(all, schema.packages(), saleId).get("lines");
        for (Map<String, Object> l : lines) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("wo_no", woNo);
            row.put("item_code", l.get("item_code"));
            if (has(l, "size")) row.put("size", l.get("size"));
            row.put("qty_required", l.get("qty"));
            if (has(l, "why")) row.put("notes", l.get("why"));
            service.systemCreate("WO_Lines", row, by);
        }
        return lines.size();
    }

    @GetMapping("/{woNo}/parts")
    public Map<String, Object> parts(@PathVariable String woNo, @RequestParam(required = false) String sale,
                                     @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canView(u, "WO_Lines")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot see work order lines");
        Map<String, List<Map<String, Object>>> all = service.dataFor("Work_Orders", "wo_no", woNo);
        String saleId = sale;
        if (saleId == null || saleId.isBlank()) {
            Map<String, Object> wo = find(all, "Work_Orders", "wo_no", woNo);
            if (wo == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, woNo + " not found");
            saleId = str(wo, "sale_id");
        }
        return partsFor(all, schema.packages(), saleId);
    }

    // ------------------------------------------------------------------ stock

    /** For each item on the work order: required, issued, still to issue, what is in stock, and the serial numbers free to issue. */
    @GetMapping("/{woNo}/stock")
    public Map<String, Object> stock(@PathVariable String woNo, @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canView(u, "WO_Lines")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot see work order lines");
        Map<String, List<Map<String, Object>>> all = service.dataFor("Work_Orders", "wo_no", woNo);
        Map<String, Object> wo = find(all, "Work_Orders", "wo_no", woNo);
        if (wo == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, woNo + " not found");
        String no = str(wo, "wo_no");
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : all.getOrDefault("Items", List.of())) items.putIfAbsent(str(it, "item_code").toLowerCase(Locale.ROOT), it);

        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : all.getOrDefault("WO_Lines", List.of())) {
            if (!no.equalsIgnoreCase(str(l, "wo_no")) || !has(l, "item_code")) continue;
            String code = str(l, "item_code"), size = str(l, "size");
            boolean serial = "Yes".equalsIgnoreCase(str(items.getOrDefault(code.toLowerCase(Locale.ROOT), Map.of()), "serialised"));
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("item_code", code);
            r.put("size", size);
            r.put("description", l.get("description"));
            r.put("serialised", serial);
            r.put("required", num(l, "qty_required"));
            r.put("issued", num(l, "qty_issued"));
            r.put("to_issue", Math.max(0, num(l, "qty_required") - num(l, "qty_issued")));
            r.put("in_stock", inStock(all, code, size, serial));
            List<Map<String, Object>> free = new ArrayList<>(), on = new ArrayList<>();
            for (Map<String, Object> inv : all.getOrDefault("Inventory", List.of())) {
                if (!code.equalsIgnoreCase(str(inv, "item_code"))) continue;
                if (no.equalsIgnoreCase(str(inv, "work_order_no"))) on.add(unit(inv));
                else if (serial && freeUnit(inv)) free.add(unit(inv));
            }
            r.put("available_units", free);
            r.put("units_on_wo", on);
            List<Map<String, Object>> moves = new ArrayList<>();
            for (Map<String, Object> m : all.getOrDefault("Stock_Movements", List.of()))
                if (no.equalsIgnoreCase(str(m, "work_order_no")) && code.equalsIgnoreCase(str(m, "item_code")) && size.equalsIgnoreCase(str(m, "size")))
                    moves.add(Map.of("movement_id", str(m, "movement_id"), "date", str(m, "date"), "type", str(m, "type"),
                            "qty_out", num(m, "qty_out"), "qty_in", num(m, "qty_in")));
            r.put("movements", moves);
            out.add(r);
        }
        boolean canIssue = access.canEdit(u, "Stock_Movements") && access.canEdit(u, "Inventory");
        return Map.of("wo_no", no, "lines", out, "canIssue", canIssue);
    }

    private static boolean freeUnit(Map<String, Object> inv) {
        return "In stock".equalsIgnoreCase(str(inv, "status")) && !has(inv, "work_order_no");
    }

    private static Map<String, Object> unit(Map<String, Object> inv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", str(inv, "_key"));
        m.put("stock_id", str(inv, "stock_id"));
        m.put("serial_number", str(inv, "serial_number"));
        m.put("make", (str(inv, "make_actual") + " " + str(inv, "model_actual")).trim());
        m.put("location", str(inv, "location"));
        m.put("status", str(inv, "status"));
        return m;
    }

    /**
     * What a work order still needs that is not in stock goes onto PO lines waiting for a purchase order (no PO number
     * yet), one line per item for this work order, kept up to date when the parts list changes. Operations ticks them
     * onto a purchase order. Returns the items to order (code -> qty).
     */
    public static Map<String, Double> queueToOrder(OpsService service, String woNo, String by) {
        Map<String, List<Map<String, Object>>> all = service.dataFor("Work_Orders", "wo_no", woNo);
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : all.getOrDefault("Items", List.of())) items.putIfAbsent(str(it, "item_code").toLowerCase(Locale.ROOT), it);
        // keyed "code|size" (size blank for most items)
        Map<String, Double> need = new LinkedHashMap<>();
        for (Map<String, Object> l : all.getOrDefault("WO_Lines", List.of())) {
            if (!woNo.equalsIgnoreCase(str(l, "wo_no")) || !has(l, "item_code")) continue;
            String code = str(l, "item_code");
            if (notBought(items.getOrDefault(code.toLowerCase(Locale.ROOT), Map.of()), code)) continue;  // installation, discounts, made by Empire: not bought
            need.merge(code + "|" + str(l, "size"), Math.max(0, num(l, "qty_required") - num(l, "qty_issued")), Double::sum);
        }
        Map<String, Double> order = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : need.entrySet()) {
            String code = codeOf(e.getKey());
            boolean serial = "Yes".equalsIgnoreCase(str(items.getOrDefault(code.toLowerCase(Locale.ROOT), Map.of()), "serialised"));
            double short_ = Math.ceil(Math.max(0, e.getValue() - Math.max(0, inStock(all, code, sizeOf(e.getKey()), serial))));
            order.put(e.getKey(), short_);
        }
        String tag = "For " + woNo.toUpperCase(Locale.ROOT);
        Map<String, Map<String, Object>> waiting = new HashMap<>();
        for (Map<String, Object> pl : all.getOrDefault("PO_Lines", List.of()))
            if (!has(pl, "po_no") && str(pl, "notes").startsWith(tag)) waiting.put((str(pl, "item_code") + "|" + str(pl, "size")).toLowerCase(Locale.ROOT), pl);
        Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : order.entrySet()) {
            Map<String, Object> w = waiting.remove(e.getKey().toLowerCase(Locale.ROOT));
            if (e.getValue() <= 0) {
                if (w != null) service.systemUpdate("PO_Lines", str(w, "_key"), Map.of("qty_ordered", 0, "notes", tag + ": in stock now, not needed"), by);
                continue;
            }
            String label = sizeOf(e.getKey()).isEmpty() ? codeOf(e.getKey()) : codeOf(e.getKey()) + " " + sizeOf(e.getKey());
            out.put(label, e.getValue());
            String note = tag + ": not in stock (" + e.getValue().intValue() + " short)";
            if (w != null) {
                if (num(w, "qty_ordered") != e.getValue()) service.systemUpdate("PO_Lines", str(w, "_key"), Map.of("qty_ordered", e.getValue(), "notes", note), by);
            } else {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("item_code", codeOf(e.getKey()));
                if (!sizeOf(e.getKey()).isEmpty()) row.put("size", sizeOf(e.getKey()));
                row.put("qty_ordered", e.getValue());
                row.put("notes", note);
                service.systemCreate("PO_Lines", row, by);
            }
        }
        // items no longer on the work order
        for (Map<String, Object> w : waiting.values())
            if (num(w, "qty_ordered") != 0) service.systemUpdate("PO_Lines", str(w, "_key"), Map.of("qty_ordered", 0, "notes", tag + ": off the parts list, not needed"), by);
        return out;
    }

    /** Operations: put what this work order still needs and is not in stock on the PO lines waiting for a purchase order. */
    @PostMapping("/{woNo}/to-order")
    public Map<String, Object> toOrder(@PathVariable String woNo, @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canEdit(u, "PO_Lines")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Operations adds lines to order");
        if (find(service.computedAll(), "Work_Orders", "wo_no", woNo) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, woNo + " not found");
        return Map.of("toOrder", queueToOrder(service, woNo, u.getUsername()));
    }

    /** In stock now: serialised = units "In stock" not on a work order; others = all stock movements in less out. */
    private static String codeOf(String key) { int i = key.lastIndexOf('|'); return i < 0 ? key : key.substring(0, i); }

    private static String sizeOf(String key) { int i = key.lastIndexOf('|'); return i < 0 ? "" : key.substring(i + 1); }

    /** In stock now, for an item in a size (blank size: the item without one). */
    static double inStock(Map<String, List<Map<String, Object>>> all, String code, String size, boolean serial) {
        if (serial) {
            double n = 0;
            for (Map<String, Object> inv : all.getOrDefault("Inventory", List.of()))
                if (code.equalsIgnoreCase(str(inv, "item_code")) && freeUnit(inv)) n++;
            return n;
        }
        String sz = size == null ? "" : size.trim();
        // a general item in a size also counts the same part bought under its own code (ACC-DCBRK 125A MCCB = ACC-MDCBRKm)
        String alias = "";
        if (!sz.isEmpty()) {
            Map<String, Map<String, Object>> items = new HashMap<>();
            for (Map<String, Object> it : all.getOrDefault("Items", List.of())) items.putIfAbsent(str(it, "item_code").toLowerCase(Locale.ROOT), it);
            alias = Objects.toString(BuildList.sizedItem(items, code, sz), "");
        }
        double n = 0;
        for (Map<String, Object> m : all.getOrDefault("Stock_Movements", List.of())) {
            String mc = str(m, "item_code"), ms = str(m, "size");
            if ((code.equalsIgnoreCase(mc) && sz.equalsIgnoreCase(ms)) || (!alias.isEmpty() && alias.equalsIgnoreCase(mc) && ms.isEmpty()))
                n += num(m, "qty_in") - num(m, "qty_out");
        }
        return n;
    }

    /**
     * Issues stock to the work order. Body: {date, units: [inventory keys of serialised units], lines: [{item_code, qty}]}.
     * Serialised units are linked to the work order (status Issued to technician); other items get a Stock Movement "Issue to WO".
     */
    @PostMapping("/{woNo}/issue")
    @Transactional
    public Map<String, Object> issue(@PathVariable String woNo, @RequestBody Map<String, Object> body,
                                     @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canEdit(u, "Stock_Movements") || !access.canEdit(u, "Inventory"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Operations and admins issue stock");
        Map<String, List<Map<String, Object>>> all = service.dataFor("Work_Orders", "wo_no", woNo);
        Map<String, Object> wo = find(all, "Work_Orders", "wo_no", woNo);
        if (wo == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, woNo + " not found");
        String no = str(wo, "wo_no");
        String date = body.get("date") == null || String.valueOf(body.get("date")).isBlank()
                ? LocalDate.now(ZoneId.of("Africa/Lagos")).toString() : String.valueOf(body.get("date"));

        int units = 0, moves = 0;
        Object ku = body.get("units");
        if (ku instanceof List<?> keys) for (Object k : keys) {
            Map<String, Object> inv = all.getOrDefault("Inventory", List.of()).stream()
                    .filter(x -> String.valueOf(k).equals(str(x, "_key"))).findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Stock unit " + k + " not found"));
            if (!freeUnit(inv))
                throw new ResponseStatusException(HttpStatus.CONFLICT, str(inv, "serial_number") + " (" + str(inv, "item_code") + ") is not in stock any more");
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("work_order_no", no);
            if (has(wo, "sale_id")) v.put("sale_id", wo.get("sale_id"));
            v.put("status", "Issued to technician");
            service.update("Inventory", str(inv, "_key"), v, u);
            units++;
        }
        Object kl = body.get("lines");
        if (kl instanceof List<?> lines) for (Object o : lines) {
            if (!(o instanceof Map<?, ?> m)) continue;
            String code = m.get("item_code") == null ? "" : String.valueOf(m.get("item_code")).trim();
            double q = m.get("qty") == null ? 0 : Double.parseDouble(String.valueOf(m.get("qty")));
            if (code.isEmpty() || q == 0) continue;
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("date", date);
            v.put("type", q > 0 ? "Issue to WO" : "Return from site");
            v.put("item_code", code);
            String size = m.get("size") == null ? "" : String.valueOf(m.get("size")).trim();
            if (!size.isEmpty()) v.put("size", size);
            if (q > 0) v.put("qty_out", q); else v.put("qty_in", -q);
            v.put("work_order_no", no);
            v.put("notes", (q > 0 ? "Issued from work order " : "Returned to stock from work order ") + no);
            service.create("Stock_Movements", v, u);
            moves++;
        }
        if (units == 0 && moves == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nothing to issue: tick serial numbers or type quantities");
        Audit.note("Issued stock to a work order", "Work_Orders " + no, units + " serialised unit(s), " + moves + " stock movement(s)");
        return Map.of("units", units, "movements", moves);
    }

    /** Takes a serialised unit back off the work order, into stock. */
    @PostMapping("/{woNo}/unissue")
    @Transactional
    public Map<String, Object> unissue(@PathVariable String woNo, @RequestBody Map<String, Object> body,
                                       @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canEdit(u, "Inventory")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Operations and admins return stock");
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        String key = String.valueOf(body.get("unit"));
        Map<String, Object> inv = all.getOrDefault("Inventory", List.of()).stream().filter(x -> key.equals(str(x, "_key"))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Stock unit not found"));
        if (!woNo.equalsIgnoreCase(str(inv, "work_order_no")))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That unit is not on " + woNo);
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("work_order_no", "");
        v.put("sale_id", "");
        v.put("status", "In stock");
        service.update("Inventory", key, v, u);
        return Map.of("returned", str(inv, "serial_number"));
    }

    static Map<String, Object> find(Map<String, List<Map<String, Object>>> all, String sheet, String key, String value) {
        if (value == null || value.isBlank()) return null;
        return all.getOrDefault(sheet, List.of()).stream().filter(r -> value.trim().equalsIgnoreCase(str(r, key))).findFirst().orElse(null);
    }
}
