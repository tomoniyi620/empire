package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.*;

/**
 * Test accounts, for training and trials: a customer, supplier, technician or marketer marked "Test account" (test_account = Yes,
 * admins only) and everything that hangs off them (lead, quotes, sale, invoices, payments, work and purchase orders,
 * stock, warranties, shutdown box ...) are left out of the books before anything is worked out, so no report,
 * dashboard, insight, payable, fee or stock figure counts them. The rows stay in their sheets for staff to train on,
 * the test customer's portal works as for any customer, and technicians' and suppliers' portals never show them.
 */
public final class TestAccounts {

    private TestAccounts() {}

    /** The sheets of the parties that can be test accounts. */
    static final String[] PARTIES = {"Customers", "Suppliers", "Technicians", "Marketers",
            "Auto_Customers", "Auto_Vendors", "Auto_Clients", "Auto_Marketers", "Auto_Vehicles"};

    /** Sheets whose rows are found by a customer's name in a plain (not linked) column. */
    static final String[] NAME_COLUMNS = {"customer", "customer_name"};

    public static boolean isTest(Map<String, Object> customer) {
        return "yes".equalsIgnoreCase(OpsCalculator.str(customer, "test_account"));
    }

    /** Names (lower case) of the test customers. */
    public static Set<String> names(Map<String, List<Map<String, Object>>> d) {
        Set<String> out = new HashSet<>();
        for (Map<String, Object> c : d.getOrDefault("Customers", List.of()))
            if (isTest(c) && !OpsCalculator.str(c, "full_name").isEmpty()) out.add(OpsCalculator.str(c, "full_name").toLowerCase(Locale.ROOT));
        return out;
    }

    /** True if the sale belongs to a test customer. */
    public static boolean testSale(Map<String, List<Map<String, Object>>> d, String saleId) {
        Set<String> names = names(d);
        if (names.isEmpty() || saleId == null || saleId.isBlank()) return false;
        for (Map<String, Object> s : d.getOrDefault("Sales", List.of()))
            if (saleId.equalsIgnoreCase(OpsCalculator.str(s, "sale_id")))
                return names.contains(OpsCalculator.str(s, "customer").toLowerCase(Locale.ROOT));
        return false;
    }

    /**
     * The data without the test accounts. Starting from the test customers, a row goes when it links (a ref column,
     * or a plain customer column) to a row that went, repeated until nothing more goes. A test customer's own lead
     * goes too. Returns the same map when there is no test account.
     */
    public static Map<String, List<Map<String, Object>>> without(Map<String, List<Map<String, Object>>> d, OpsSchema schema) {
        Set<String> names = names(d);
        boolean any = !names.isEmpty();
        for (String party : PARTIES) for (Map<String, Object> c : d.getOrDefault(party, List.of())) if (isTest(c)) any = true;
        if (!any) return d;
        // for each sheet, its ref columns: column key -> [target sheet, target column key]
        Map<String, Map<String, String[]>> refs = new HashMap<>();
        for (String sheet : d.keySet()) {
            JsonNode sh = schema.sheet(sheet);
            if (sh == null) continue;
            Map<String, String[]> m = new HashMap<>();
            for (JsonNode c : sh.path("columns")) {
                JsonNode ref = c.get("ref");
                if (ref == null) continue;
                String target = ref.path("sheet").asText(), col = ref.path("col").asText();
                String targetKey = keyOfColumn(schema, target, col);
                if (targetKey != null) m.put(c.get("key").asText(), new String[]{target, targetKey});
            }
            refs.put(sheet, m);
        }
        Map<String, Set<String>> gone = new HashMap<>(); // "Sheet|column" -> values (lower case) of rows that went
        Map<String, Set<Map<String, Object>>> dropped = new HashMap<>();
        for (String party : PARTIES)
            for (Map<String, Object> c : d.getOrDefault(party, List.of()))
                if (isTest(c)) drop(dropped, gone, party, c);
        boolean more = true;
        while (more) {
            more = false;
            for (Map.Entry<String, List<Map<String, Object>>> e : d.entrySet()) {
                String sheet = e.getKey();
                Set<Map<String, Object>> out = dropped.computeIfAbsent(sheet, k -> Collections.newSetFromMap(new IdentityHashMap<>()));
                Map<String, String[]> r = refs.getOrDefault(sheet, Map.of());
                for (Map<String, Object> row : e.getValue()) {
                    if (out.contains(row)) continue;
                    boolean go = false;
                    for (String nc : NAME_COLUMNS)
                        if (!(r.containsKey(nc)) && names.contains(OpsCalculator.str(row, nc).toLowerCase(Locale.ROOT))) go = true;
                    for (Map.Entry<String, String[]> ref : r.entrySet()) {
                        if (go) break;
                        String v = OpsCalculator.str(row, ref.getKey()).toLowerCase(Locale.ROOT);
                        if (!v.isEmpty() && gone.getOrDefault(ref.getValue()[0] + "|" + ref.getValue()[1], Set.of()).contains(v)) go = true;
                    }
                    if (go) { drop(dropped, gone, sheet, row); more = true; }
                }
            }
            // a test customer's own lead (the customer links to it, not the other way)
            for (Map<String, Object> c : dropped.getOrDefault("Customers", Set.of())) {
                String lead = OpsCalculator.str(c, "lead_id_if_from_a_lead");
                if (lead.isEmpty()) continue;
                for (Map<String, Object> l : d.getOrDefault("Leads", List.of()))
                    if (lead.equalsIgnoreCase(OpsCalculator.str(l, "lead_id")) && !dropped.computeIfAbsent("Leads",
                            k -> Collections.newSetFromMap(new IdentityHashMap<>())).contains(l)) {
                        drop(dropped, gone, "Leads", l);
                        more = true;
                    }
            }
        }
        Map<String, List<Map<String, Object>>> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : d.entrySet()) {
            Set<Map<String, Object>> x = dropped.getOrDefault(e.getKey(), Set.of());
            List<Map<String, Object>> keep = new ArrayList<>();
            for (Map<String, Object> row : e.getValue()) if (!x.contains(row)) keep.add(row);
            out.put(e.getKey(), keep);
        }
        return out;
    }

    private static void drop(Map<String, Set<Map<String, Object>>> dropped, Map<String, Set<String>> gone, String sheet, Map<String, Object> row) {
        dropped.computeIfAbsent(sheet, k -> Collections.newSetFromMap(new IdentityHashMap<>())).add(row);
        for (Map.Entry<String, Object> e : row.entrySet()) {
            String v = e.getValue() == null ? "" : String.valueOf(e.getValue()).trim().toLowerCase(Locale.ROOT);
            if (!v.isEmpty() && !e.getKey().startsWith("_")) gone.computeIfAbsent(sheet + "|" + e.getKey(), k -> new HashSet<>()).add(v);
        }
    }

    /** The key of the column at a letter (e.g. Customers "B" is full_name). */
    static String keyOfColumn(OpsSchema schema, String sheet, String letter) {
        JsonNode sh = schema.sheet(sheet);
        if (sh == null) return null;
        for (JsonNode c : sh.path("columns")) if (letter.equalsIgnoreCase(c.path("col").asText())) return c.path("key").asText();
        return null;
    }
}
