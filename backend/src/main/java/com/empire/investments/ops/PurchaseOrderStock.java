package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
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
import static com.empire.investments.ops.WorkOrderStock.find;

/**
 * Purchase orders and stock. A PO's lines can be filled from a quotation (its package list and its own items). When the
 * goods come in they are received into stock: serialised items (panels, inverters, batteries) become one Inventory row
 * per unit with its serial number; other items get a Stock Movement "Receipt". The PO is then Confirmed, or Backlogged
 * while some of it is still to come. Setting a PO to Confirmed by hand receives everything still outstanding.
 */
@RestController
@RequestMapping("/api/ops/purchase-orders")
public class PurchaseOrderStock {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final OpsService service;
    private final OpsAccess access;
    private final OpsSchema schema;

    public PurchaseOrderStock(OpsService service, OpsAccess access, OpsSchema schema) {
        this.service = service;
        this.access = access;
        this.schema = schema;
    }

    /** The parts on a quotation, to fill a purchase order's lines (item code, qty, description, standard cost). */
    @GetMapping("/from-quote")
    public Map<String, Object> fromQuote(@RequestParam String quote, @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canView(u, "PO_Lines") || !access.canView(u, "Quotations"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot see quotations and PO lines");
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> parts = new LinkedHashMap<>(WorkOrderStock.partsForQuote(all, schema.packages(), quote.trim()));
        // what Empire makes itself (and services) is left off: add it by hand if a supplier is to make it
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : all.getOrDefault("Items", List.of())) items.putIfAbsent(str(it, "item_code").toLowerCase(Locale.ROOT), it);
        if (parts.get("lines") instanceof List<?> lines) {
            List<Object> keep = new ArrayList<>();
            List<String> left = new ArrayList<>();
            for (Object o : lines) {
                String code = o instanceof Map<?, ?> m ? String.valueOf(m.get("item_code")) : "";
                if (WorkOrderStock.notBought(items.getOrDefault(code.toLowerCase(Locale.ROOT), Map.of()), code)) left.add(code);
                else keep.add(o);
            }
            parts.put("lines", keep);
            if (!left.isEmpty()) parts.put("leftOff", left);
        }
        return parts;
    }

    /**
     * Ordering for stock (no quotation or work order): every active part whose stock, with what is already on order, is
     * below its reorder level in Items, and how many bring it back up. supplier (optional): only items whose preferred
     * supplier is this one or not set.
     */
    @GetMapping("/restock")
    public Map<String, Object> restock(@RequestParam(required = false) String supplier, @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canView(u, "PO_Lines") || !access.canView(u, "Items")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot see PO lines and items");
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        return restockLines(all, supplier == null ? "" : supplier.trim());
    }

    static Map<String, Object> restockLines(Map<String, List<Map<String, Object>>> all, String supplier) {
        Map<String, Double> onOrder = new HashMap<>();
        for (Map<String, Object> l : all.getOrDefault("PO_Lines", List.of()))
            if (has(l, "po_no") && !has(l, "size")) onOrder.merge(str(l, "item_code").toLowerCase(Locale.ROOT), num(l, "qty_outstanding"), Double::sum);
        List<Map<String, Object>> lines = new ArrayList<>();
        int withLevel = 0;
        for (Map<String, Object> it : all.getOrDefault("Items", List.of())) {
            String code = str(it, "item_code"), cat = str(it, "category");
            double level = num(it, "reorder_level_set_yours");
            if (code.isEmpty() || level <= 0 || "No".equalsIgnoreCase(str(it, "active")) || WorkOrderStock.notBought(it, code)) continue;
            withLevel++;
            if (!supplier.isEmpty() && has(it, "preferred_supplier") && !supplier.equalsIgnoreCase(str(it, "preferred_supplier"))) continue;
            boolean serial = "Yes".equalsIgnoreCase(str(it, "serialised"));
            double have = WorkOrderStock.inStock(all, code, "", serial), ordered = onOrder.getOrDefault(code.toLowerCase(Locale.ROOT), 0d);
            double need = Math.ceil(level - have - ordered - 1e-9);
            if (need <= 0) continue;
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("item_code", code);
            l.put("qty", need);
            l.put("description", str(it, "description"));
            l.put("serialised", serial);
            l.put("why", "For stock: reorder level " + fmt(level) + ", in stock " + fmt(have) + (ordered > 0 ? ", on order " + fmt(ordered) : ""));
            lines.add(l);
        }
        return Map.of("source", "items below their reorder level", "lines", lines, "itemsWithLevel", withLevel);
    }

    /**
     * Gives the breakers and boxes on a purchase order made before sizes their size (ACC-DCBRK -> 125A MCCB and 63A ...),
     * from the parts list of the work order the line is for, else of the PO's quotation. A line is split when the parts
     * list has more than one size; lines already received are left alone. The work order's own lines are sized the same
     * way, so stock and the order stay in step.
     */
    @PostMapping("/{poNo}/size-lines")
    @Transactional
    public Map<String, Object> sizeLines(@PathVariable String poNo, @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canEdit(u, "PO_Lines")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Operations sizes the lines");
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> po = find(all, "Purchase_Orders", "po_no", poNo);
        if (po == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, poNo + " not found");
        String no = str(po, "po_no");
        if ("Cancelled".equalsIgnoreCase(str(po, "order_state"))) throw new ResponseStatusException(HttpStatus.CONFLICT, no + " is cancelled");
        List<String> done = new ArrayList<>(), skipped = new ArrayList<>();
        Set<String> wos = new LinkedHashSet<>();
        for (Map<String, Object> l : all.getOrDefault("PO_Lines", List.of())) {
            if (!no.equalsIgnoreCase(str(l, "po_no"))) continue;
            String code = str(l, "item_code");
            if (BuildList.sizesFor(code).isEmpty() || has(l, "size")) continue;
            if (num(l, "qty_received") > 0) { skipped.add(code + ": already received"); continue; }
            String wo = woOf(str(l, "notes"));
            List<Map<String, Object>> parts = sizedParts(all, wo, str(po, "quote_no"), code);
            if (parts.isEmpty()) { skipped.add(code + ": no work order or quotation to size it from (choose the size on the line)"); continue; }
            if (!wo.isEmpty()) wos.add(wo);
            done.addAll(split("PO_Lines", l, "qty_ordered", parts, u, Map.of("po_no", no)));
        }
        // the work orders' own lines, so what is short and what is in stock match the sized PO lines
        for (String wo : wos) for (Map<String, Object> l : all.getOrDefault("WO_Lines", List.of())) {
            String code = str(l, "item_code");
            if (!wo.equalsIgnoreCase(str(l, "wo_no")) || BuildList.sizesFor(code).isEmpty() || has(l, "size") || num(l, "qty_issued") > 0) continue;
            List<Map<String, Object>> parts = sizedParts(all, wo, "", code);
            if (!parts.isEmpty()) done.addAll(split("WO_Lines", l, "qty_required", parts, u, Map.of("wo_no", wo)));
        }
        if (done.isEmpty() && skipped.isEmpty()) return Map.of("sized", List.of(), "skipped", List.of(), "message", "Nothing to size on " + no);
        Audit.note("Sized breaker and box lines", "Purchase_Orders " + no, String.join("; ", done) + (skipped.isEmpty() ? "" : "; not sized: " + String.join("; ", skipped)));
        return Map.of("sized", done, "skipped", skipped);
    }

    /** "For WO-0002: not in stock" -> WO-0002 */
    static String woOf(String notes) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)\\bfor\\s+(WO-\\d+)").matcher(notes == null ? "" : notes);
        return m.find() ? m.group(1).toUpperCase(Locale.ROOT) : "";
    }

    /** The sized lines of this general item on the work order's parts list (else the quotation's): [{size, qty}]. */
    private List<Map<String, Object>> sizedParts(Map<String, List<Map<String, Object>>> all, String wo, String quoteNo, String code) {
        Map<String, Object> parts = Map.of();
        if (!wo.isEmpty()) {
            Map<String, Object> w = find(all, "Work_Orders", "wo_no", wo);
            if (w != null && has(w, "sale_id")) parts = WorkOrderStock.partsFor(all, schema.packages(), str(w, "sale_id"));
        }
        if (!(parts.get("lines") instanceof List<?> got && !got.isEmpty()) && quoteNo != null && !quoteNo.isBlank()) parts = WorkOrderStock.partsForQuote(all, schema.packages(), quoteNo);
        List<Map<String, Object>> out = new ArrayList<>();
        if (parts.get("lines") instanceof List<?> ls) for (Object o : ls)
            if (o instanceof Map<?, ?> m && code.equalsIgnoreCase(String.valueOf(m.get("item_code"))) && m.get("size") != null && !String.valueOf(m.get("size")).isBlank())
                out.add(Map.of("size", String.valueOf(m.get("size")), "qty", ((Number) m.get("qty")).doubleValue()));
        return out;
    }

    /** Puts the line's quantity over the sizes in turn: the line keeps the first size, a new line takes each other one. */
    private List<String> split(String sheet, Map<String, Object> line, String qtyKey, List<Map<String, Object>> parts, User u, Map<String, Object> parent) {
        double left = num(line, qtyKey);
        List<String> out = new ArrayList<>();
        String code = str(line, "item_code");
        for (int i = 0; i < parts.size() && left > 0; i++) {
            double q = i == parts.size() - 1 ? left : Math.min(left, num(parts.get(i), "qty"));
            left -= q;
            String size = str(parts.get(i), "size");
            if (i == 0) service.update(sheet, str(line, "_key"), Map.of("size", size, qtyKey, q), u);
            else {
                Map<String, Object> v = new LinkedHashMap<>(parent);
                v.put("item_code", code);
                v.put("size", size);
                v.put(qtyKey, q);
                for (String k : List.of("supplier_charges_vat", "brand_model_ordered", "notes")) if (has(line, k)) v.put(k, line.get(k));
                service.create(sheet, v, u);
            }
            out.add(sheet.replace("_", " ") + ": " + code + " " + size + " × " + fmt(q));
        }
        return out;
    }

    /** Each PO line: ordered, received so far, still to come, and whether its item has serial numbers. */
    @GetMapping("/{poNo}/receive")
    public Map<String, Object> lines(@PathVariable String poNo, @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canView(u, "PO_Lines")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot see PO lines");
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> po = find(all, "Purchase_Orders", "po_no", poNo);
        if (po == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, poNo + " not found");
        return Map.of("po_no", str(po, "po_no"), "order_state", str(po, "order_state"), "lines", outstanding(all, str(po, "po_no")),
                "canReceive", access.canEdit(u, "Inventory") && access.canEdit(u, "Stock_Movements") && access.canEdit(u, "PO_Lines"));
    }

    static List<Map<String, Object>> outstanding(Map<String, List<Map<String, Object>>> all, String poNo) {
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : all.getOrDefault("Items", List.of())) items.putIfAbsent(str(it, "item_code").toLowerCase(Locale.ROOT), it);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : all.getOrDefault("PO_Lines", List.of())) {
            if (!poNo.equalsIgnoreCase(str(l, "po_no")) || !has(l, "item_code")) continue;
            Map<String, Object> it = items.getOrDefault(str(l, "item_code").toLowerCase(Locale.ROOT), Map.of());
            // logistics and delivery (a service) is not goods to receive
            if (OpsCalculator.LOGISTICS_CODE.equalsIgnoreCase(str(l, "item_code")) || "Service".equalsIgnoreCase(str(it, "category"))) continue;
            double ordered = num(l, "qty_ordered"), received = num(l, "qty_received");
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("line_key", str(l, "_key"));
            r.put("item_code", str(l, "item_code"));
            r.put("size", str(l, "size"));
            r.put("description", str(l, "description"));
            r.put("brand_model_ordered", str(l, "brand_model_ordered"));
            r.put("serialised", "Yes".equalsIgnoreCase(str(it, "serialised")));
            r.put("ordered", ordered);
            r.put("received", received);
            r.put("outstanding", Math.max(0, ordered - received));
            out.add(r);
        }
        return out;
    }

    /** How rows get written: by the signed-in user (checked access) or by the app itself. */
    interface Writer {
        String create(String sheet, Map<String, Object> v);
        void update(String sheet, String key, Map<String, Object> v);
    }

    /**
     * Receives goods into stock. Body: {date, location, lines: [{line_key, qty, serials: [..]}]}. Serialised items need
     * whole numbers; a serial number left blank can be filled in later on the Inventory tab.
     */
    @PostMapping("/{poNo}/receive")
    @Transactional
    public Map<String, Object> receive(@PathVariable String poNo, @RequestBody Map<String, Object> body,
                                       @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canEdit(u, "Inventory") || !access.canEdit(u, "Stock_Movements") || !access.canEdit(u, "PO_Lines"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Operations and admins receive stock");
        Writer w = new Writer() {
            public String create(String sheet, Map<String, Object> v) { return String.valueOf(service.create(sheet, v, u).get("key")); }
            public void update(String sheet, String key, Map<String, Object> v) { service.update(sheet, key, v, u); }
        };
        List<Map<String, Object>> want = new ArrayList<>();
        if (body.get("lines") instanceof List<?> ls) for (Object o : ls) if (o instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked") Map<String, Object> mm = (Map<String, Object>) m;
            want.add(mm);
        }
        String date = body.get("date") == null || String.valueOf(body.get("date")).isBlank() ? LocalDate.now(LAGOS).toString() : String.valueOf(body.get("date"));
        String location = body.get("location") == null ? "" : String.valueOf(body.get("location")).trim();
        return doReceive(poNo, date, location, want, w, true);
    }

    /** A PO set to Confirmed by hand: receive everything still outstanding (serial numbers to be filled in later). */
    public void receiveAllAsSystem(String poNo, String by) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        List<Map<String, Object>> want = new ArrayList<>();
        for (Map<String, Object> l : outstanding(all, poNo))
            if (num(l, "outstanding") > 0) want.add(new HashMap<>(Map.of("line_key", l.get("line_key"), "qty", l.get("outstanding"))));
        if (want.isEmpty()) return;
        Writer w = new Writer() {
            public String create(String sheet, Map<String, Object> v) { return service.systemCreate(sheet, v, by); }
            public void update(String sheet, String key, Map<String, Object> v) { service.systemUpdate(sheet, key, v, by); }
        };
        doReceive(poNo, LocalDate.now(LAGOS).toString(), "", want, w, false);
    }

    private Map<String, Object> doReceive(String poNo, String date, String location, List<Map<String, Object>> want, Writer w, boolean setState) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> po = find(all, "Purchase_Orders", "po_no", poNo);
        if (po == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, poNo + " not found");
        String no = str(po, "po_no");
        if ("Cancelled".equalsIgnoreCase(str(po, "order_state")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, no + " is cancelled");
        Map<String, Map<String, Object>> byKey = new HashMap<>();
        for (Map<String, Object> l : outstanding(all, no)) byKey.put(str(l, "line_key"), l);
        Map<String, Map<String, Object>> lineRows = new HashMap<>();
        for (Map<String, Object> l : all.getOrDefault("PO_Lines", List.of())) lineRows.put(str(l, "_key"), l);

        int units = 0, moves = 0;
        for (Map<String, Object> x : want) {
            String key = str(x, "line_key");
            Map<String, Object> l = byKey.get(key);
            if (l == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Line " + key + " is not on " + no);
            double q = num(x, "qty");
            if (q <= 0) continue;
            String code = str(l, "item_code");
            if (q > num(l, "outstanding") + 1e-9)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, code + ": only " + fmt(num(l, "outstanding")) + " still to come on " + no);
            boolean serial = Boolean.TRUE.equals(l.get("serialised"));
            if (serial) {
                if (q != Math.rint(q)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, code + " has serial numbers: receive whole units");
                List<String> serials = new ArrayList<>();
                if (x.get("serials") instanceof List<?> ss) for (Object s : ss) if (s != null && !String.valueOf(s).isBlank()) serials.add(String.valueOf(s).trim());
                if (new HashSet<>(serials).size() < serials.size())
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, code + ": the same serial number is typed twice");
                for (int i = 0; i < (int) q; i++) {
                    Map<String, Object> v = new LinkedHashMap<>();
                    v.put("date_received", date);
                    v.put("item_code", code);
                    v.put("po_no", no);
                    v.put("status", "In stock");
                    if (i < serials.size()) v.put("serial_number", serials.get(i));
                    if (!location.isEmpty()) v.put("location", location);
                    if (has(l, "brand_model_ordered")) v.put("model_actual", l.get("brand_model_ordered"));
                    v.put("notes", "Received on " + no + (i < serials.size() ? "" : ": serial number still to fill in"));
                    w.create("Inventory", v);
                    units++;
                }
            } else {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("date", date);
                v.put("type", "Receipt");
                v.put("item_code", code);
                if (has(l, "size")) v.put("size", l.get("size"));
                v.put("qty_in", q);
                v.put("po_no", no);
                v.put("notes", "Received on " + no + (location.isEmpty() ? "" : " into " + location));
                w.create("Stock_Movements", v);
                moves++;
            }
            Map<String, Object> lineNow = lineRows.get(key);
            w.update("PO_Lines", key, Map.of("qty_received", num(lineNow, "qty_received") + q));
        }
        if (units == 0 && moves == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nothing to receive: type the quantities that came in");

        double left = 0;
        for (Map<String, Object> l : outstanding(service.computedAll(), no)) left += num(l, "outstanding");
        String state = left > 0 ? "Backlogged" : "Confirmed";
        if (setState && !state.equalsIgnoreCase(str(po, "order_state"))) w.update("Purchase_Orders", no, Map.of("order_state", state));
        Audit.note("Received stock on a purchase order", "Purchase_Orders " + no,
                units + " serialised unit(s), " + moves + " stock receipt(s)" + (left > 0 ? "; " + fmt(left) + " still to come" : "; all received"));
        return Map.of("units", units, "movements", moves, "order_state", setState ? state : str(po, "order_state"), "still_to_come", left);
    }

    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }
}
