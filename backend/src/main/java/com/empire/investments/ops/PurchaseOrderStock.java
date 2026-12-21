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
        return WorkOrderStock.partsForQuote(service.computedAll(), schema.packages(), quote.trim());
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
            double ordered = num(l, "qty_ordered"), received = num(l, "qty_received");
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("line_key", str(l, "_key"));
            r.put("item_code", str(l, "item_code"));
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
