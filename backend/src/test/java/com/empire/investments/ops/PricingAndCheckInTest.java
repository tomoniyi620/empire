package com.empire.investments.ops;

import com.empire.investments.audit.AuditEntry;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Approved price changes by date, competitor matching, follow-ups and the staff check-in. */
class PricingAndCheckInTest {

    private static final ObjectMapper M = new ObjectMapper();
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 20);

    private static JsonNode res(String path) throws Exception {
        try (InputStream in = PricingAndCheckInTest.class.getClassLoader().getResourceAsStream(path)) {
            return M.readTree(in);
        }
    }

    private static Map<String, List<Map<String, Object>>> seed(JsonNode schema) throws Exception {
        JsonNode seed = res("ops/ops-seed.json");
        Map<String, List<Map<String, Object>>> d = new LinkedHashMap<>();
        for (JsonNode s : schema.get("sheets")) d.put(s.get("name").asText(), new ArrayList<>());
        seed.fields().forEachRemaining(e -> {
            if (!d.containsKey(e.getKey())) return;
            for (JsonNode r : e.getValue()) d.get(e.getKey()).add(M.convertValue(r, new TypeReference<LinkedHashMap<String, Object>>() {}));
        });
        return d;
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void factorAddsUpAndPromotionsEnd() {
        List<Map<String, Object>> rows = List.of(
                row("status", "Approved", "effective_from", "2026-12-01", "change_pct", 0.05),
                row("status", "Approved", "effective_from", "2026-12-15", "change_pct", 0.03),
                row("status", "Approved", "effective_from", "2026-12-18", "ends_on", "2026-12-24", "change_pct", -0.10),
                row("status", "Cancelled", "effective_from", "2026-12-02", "change_pct", 0.20));
        assertEquals(1.0, PriceChanges.factor(rows, LocalDate.of(2026, 11, 30)), 1e-9);
        assertEquals(1.05, PriceChanges.factor(rows, LocalDate.of(2026, 12, 10)), 1e-9);
        assertEquals(1.05 * 1.03, PriceChanges.factor(rows, LocalDate.of(2026, 12, 16)), 1e-9);
        assertEquals(1.05 * 1.03 * 0.9, PriceChanges.factor(rows, LocalDate.of(2026, 12, 24)), 1e-9);
        assertEquals(1.05 * 1.03, PriceChanges.factor(rows, LocalDate.of(2026, 12, 25)), 1e-9);
    }

    @Test
    void aPriceChangeMovesNewPricesButNotOldQuotesOrSales() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        ObjectNode settings = (ObjectNode) schema.get("settings").deepCopy();
        Map<String, List<Map<String, Object>>> d = seed(schema);
        OpsCalculator before = new OpsCalculator(d, settings, schema.get("packages"), TODAY);
        before.run();
        double starter = before.packagePrices().get("Starter (1 bed)");
        assertEquals(5_904_000, starter, 0.5, "the preset Starter price");

        d = seed(schema);
        d.get("Price_Changes").add(row("status", "Approved", "effective_from", "2026-12-15", "change_pct", 0.05));
        d.get("Quotations").add(row("quote_no", "QT-9001", "quote_date", "2026-12-10", "package", "Starter (1 bed)", "status", "Sent"));
        d.get("Quotations").add(row("quote_no", "QT-9002", "quote_date", "2026-12-16", "package", "Starter (1 bed)", "status", "Sent"));
        d.get("Sales").add(row("sale_id", "SL-9001", "sale_date", "2026-12-18", "package", "Starter (1 bed)", "quote_no", "QT-9001", "sale_type", "Cash"));
        OpsCalculator c = new OpsCalculator(d, settings, schema.get("packages"), TODAY);
        c.run();
        assertEquals(6_199_000, c.packagePrices().get("Starter (1 bed)"), 0.5, "today's price: +5%, rounded to the nearest 1,000");
        Map<String, Double> byQuote = new HashMap<>();
        for (Map<String, Object> q : d.get("Quotations")) byQuote.put(OpsCalculator.str(q, "quote_no"), OpsCalculator.num(q, "package_price_excl_vat"));
        assertEquals(starter, byQuote.get("QT-9001"), 0.5, "a quote made before the change keeps its price");
        assertEquals(6_199_000, byQuote.get("QT-9002"), 0.5);
        Map<String, Object> sale = d.get("Sales").stream().filter(s -> "SL-9001".equals(s.get("sale_id"))).findFirst().orElseThrow();
        assertEquals(starter, OpsCalculator.num(sale, "net_price_excl_vat"), 0.5, "a sale from an earlier quote keeps the quote's price");
    }

    @Test
    void competitorListingFindsTheClosestPackage() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        ObjectNode settings = (ObjectNode) schema.get("settings").deepCopy();
        Map<String, List<Map<String, Object>>> d = seed(schema);
        d.get("Competitor_Prices").add(row("date_seen", "2026-12-01", "competitor", "(training) Test Solar", "inverter_kva", 10, "battery_kwh", 15,
                "panels_kwp", 6, "price", 8_000_000, "price_vat", "Yes"));
        d.get("Prospects").add(row("business_name", "(training) School", "diesel_month", 300_000));
        new OpsCalculator(d, settings, schema.get("packages"), TODAY).run();
        Map<String, Object> cp = d.get("Competitor_Prices").get(0);
        assertTrue(OpsCalculator.str(cp, "closest_package").startsWith("Standard (2 bed)"), OpsCalculator.str(cp, "closest_package"));
        assertEquals(Math.round(7_506_000 * 1.075), OpsCalculator.num(cp, "our_price"), 1, "compared with VAT, as they listed it");
        assertTrue(OpsCalculator.str(d.get("Prospects").get(0), "pitch").contains("Heavy (4 bed)"));
    }

    @Test
    void competitorListingIsPricedAsACustomQuoteForItsSize() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        ObjectNode settings = (ObjectNode) schema.get("settings").deepCopy();
        Map<String, List<Map<String, Object>>> d = seed(schema);
        // Premium (3 bed) is 10 kVA, 30 kWh and 12 panels; this listing has the same inverter and battery, fewer panels
        d.get("Competitor_Prices").add(row("date_seen", "2026-12-01", "competitor", "(training) Test Solar", "inverter_kva", 10, "battery_kwh", 30,
                "panels_kwp", 5, "price", 10_000_000, "price_vat", "No"));
        // the same size as Standard (2 bed): the custom price is the package price
        d.get("Competitor_Prices").add(row("date_seen", "2026-12-01", "competitor", "(training) Test Solar", "inverter_kva", 10, "battery_kwh", 15,
                "panels_kwp", 6.2, "price", 8_000_000, "price_vat", "No"));
        OpsCalculator calc = new OpsCalculator(d, settings, schema.get("packages"), TODAY);
        calc.run();
        Map<String, Object> a = d.get("Competitor_Prices").get(0), b = d.get("Competitor_Prices").get(1);
        double premium = calc.packagePrices().get("Premium (3 bed)");
        assertTrue(OpsCalculator.str(a, "closest_package").startsWith("Premium (3 bed)"), OpsCalculator.str(a, "closest_package"));
        assertTrue(OpsCalculator.str(a, "our_build").contains("BAT-CW-15 (30 kWh)"), OpsCalculator.str(a, "our_build"));
        assertTrue(OpsCalculator.num(a, "our_price") < premium, "fewer panels than the package costs less: " + OpsCalculator.num(a, "our_price"));
        assertTrue(OpsCalculator.num(a, "our_price") > premium * 0.8, "but only the panels' worth less");
        assertEquals(calc.packagePrices().get("Standard (2 bed)"), OpsCalculator.num(b, "our_price"), 1, "the package's own size gives its own price");
    }

    @Test
    void followUpsAndCheckIn() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        Map<String, List<Map<String, Object>>> d = seed(schema);
        d.get("Leads").clear();
        d.get("Quotations").clear();
        d.get("Leads").add(row("lead_id", "LD-9001", "lead_name", "(training) A", "assigned_employee", "Bola Test", "status", "Contacted",
                "next_follow_up", "2026-12-18", "last_contact", "2026-12-10"));
        d.get("Leads").add(row("lead_id", "LD-9002", "lead_name", "(training) B", "assigned_employee", "Bola Test", "status", "Lost", "next_follow_up", "2026-12-01"));
        d.get("Quotations").add(row("quote_no", "QT-9003", "quote_date", "2026-12-05", "status", "Sent", "prepared_by", "Bola Test", "customer", "(training) C"));
        d.get("Quotations").add(row("quote_no", "QT-9004", "quote_date", "2026-12-18", "status", "Sent", "prepared_by", "Bola Test"));
        OpsReports.Ctx c = new OpsReports.Ctx(d, schema.get("settings"), TODAY);
        assertEquals(2, FollowUps.items(c).size(), "the due lead and the week-old quote; not the lost lead or the new quote");
        assertEquals(2, FollowUps.byPerson(c).get("bola test"));

        List<AuditEntry> audit = new ArrayList<>();
        for (int day = 1; day <= 15; day++) audit.add(entry("bola", TODAY.minusDays(day), "Changed a row in Leads"));
        audit.add(entry("chidi", TODAY.minusDays(40), "Signed in"));
        c.audit = audit;
        c.staff = new LinkedHashMap<>(Map.of("bola", new String[] {"Bola Test", "SALES"}, "chidi", new String[] {"Chidi Test", "SALES"}));
        Map<String, Object> r = StaffCheckIn.build(c);
        int[] n = StaffCheckIn.summary(r);
        assertEquals(1, n[0], "Bola: 1 lead followed up, 2 quotes, 15 days in the app");
        assertEquals(1, n[1], "Chidi: not in the app this month");
    }

    private static AuditEntry entry(String user, LocalDate d, String action) {
        AuditEntry a = new AuditEntry();
        a.setUsername(user);
        a.setAt(LocalDateTime.of(d, java.time.LocalTime.NOON));
        a.setAction(action);
        a.setStatus(200);
        return a;
    }

    @Test
    void partsEmpireMakesOrTheTechnicianBuysAreNotOrdered() {
        assertTrue(WorkOrderStock.notBought(row("category", "Shut-off device", "not_ordered", "Made by Empire"), "SD-CTRL"));
        assertTrue(WorkOrderStock.notBought(row("category", "Accessory", "not_ordered", "Technician buys locally"), "ACC-CONS"));
        assertTrue(WorkOrderStock.notBought(row("category", "Service"), "SVC-INSTALL"));
        assertFalse(WorkOrderStock.notBought(row("category", "Accessory"), "ACC-DB"));
    }

    @Test
    void purchaseOrdersUseMercyViewPricesAndCarryAnEstimatedLogisticsLine() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        ObjectNode settings = (ObjectNode) schema.get("settings").deepCopy();
        Map<String, List<Map<String, Object>>> d = seed(schema);
        d.get("Items").add(row("item_code", "FX-T1", "description", "(training) Extinguisher", "category", "Accessory", "standard_unit_cost", 20_000));
        d.get("Items").add(row("item_code", "FX-T1m", "description", "(training) Extinguisher", "category", "Accessory", "standard_unit_cost", 14_000));
        d.get("Items").add(row("item_code", "PV-T1", "description", "(training) Panel", "category", "Panel", "make", "Longi", "standard_unit_cost", 130_000));
        d.get("Items").add(row("item_code", "PV-T1Lm", "description", "(training) LONGi panel", "category", "Panel", "make", "Longi", "standard_unit_cost", 126_000));
        d.get("Items").add(row("item_code", "PV-T1Am", "description", "(training) Aiko panel", "category", "Panel", "make", "Aiko", "standard_unit_cost", 126_500));
        d.get("Items").add(row("item_code", OpsCalculator.LOGISTICS_CODE, "description", "Logistics and delivery", "category", "Service", "standard_unit_cost", 25_000));
        d.get("Suppliers").add(row("supplier_name", "Mercy View Energy (training)"));
        d.get("Suppliers").add(row("supplier_name", "(training) Test Supplier", "prices_from", "Mercy View Energy (training)"));
        d.get("Suppliers").add(row("supplier_name", "(training) Other Supplier"));
        for (String[] po : new String[][]{{"PO-9001", "(training) Test Supplier"}, {"PO-9002", "(training) Other Supplier"}}) {
            d.get("Purchase_Orders").add(row("po_no", po[0], "supplier", po[1], "order_state", "Sent"));
            d.get("PO_Lines").add(row("po_no", po[0], "item_code", "FX-T1", "qty_ordered", 2));
            d.get("PO_Lines").add(row("po_no", po[0], "item_code", "PV-T1", "qty_ordered", 8));
            d.get("PO_Lines").add(row("po_no", po[0], "item_code", OpsCalculator.LOGISTICS_CODE, "qty_ordered", 1));
        }
        d.get("PO_Lines").add(row("po_no", "PO-9001", "item_code", OpsCalculator.LOGISTICS_CODE, "qty_ordered", 1, "unit_cost_override", 18_000, "_tag", "actual"));
        new OpsCalculator(d, settings, schema.get("packages"), TODAY).run();
        Map<String, Double> unit = new HashMap<>();
        Map<String, Double> out = new HashMap<>();
        for (Map<String, Object> l : d.get("PO_Lines")) {
            String k = OpsCalculator.str(l, "po_no") + "|" + OpsCalculator.str(l, "item_code") + (l.containsKey("_tag") ? "|actual" : "");
            unit.put(k, OpsCalculator.num(l, "unit_cost_used"));
            out.put(k, OpsCalculator.num(l, "qty_outstanding"));
        }
        assertEquals(14_000, unit.get("PO-9001|FX-T1"), 0.5, "priced from Mercy View: the Items cost of the code with m");
        assertEquals(126_000, unit.get("PO-9001|PV-T1"), 0.5, "a panel at Mercy View's LONGi price");
        assertEquals(20_000, unit.get("PO-9002|FX-T1"), 0.5, "another supplier: the Items cost");
        assertEquals(130_000, unit.get("PO-9002|PV-T1"), 0.5);
        assertEquals(25_000, unit.get("PO-9001|" + OpsCalculator.LOGISTICS_CODE), 0.5, "logistics: a small delivery (goods 1,036,000)");
        assertEquals(18_000, unit.get("PO-9001|" + OpsCalculator.LOGISTICS_CODE + "|actual"), 0.5, "logistics: the actual cost once typed");
        assertEquals(0, out.get("PO-9001|" + OpsCalculator.LOGISTICS_CODE), 0.5, "logistics is never waiting to be received");
        assertEquals(8, out.get("PO-9001|PV-T1"), 0.5);
        // the customer's price is untouched: Items still holds 130,000 for the panel
        Map<String, Object> panel = d.get("Items").stream().filter(r -> "PV-T1".equals(r.get("item_code"))).findFirst().orElseThrow();
        assertEquals(130_000, OpsCalculator.num(panel, "standard_unit_cost"), 0.5);
    }

    @Test
    void preTaskCheckSaysWhetherTheTaskMayStart() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Pre_Task_Assessments", new ArrayList<>(List.of(
                row("task", "Panel mounting on a roof"),
                row("task", "Panel mounting on a roof", "checks_done", "✓ Ladder inspected"),
                row("task", "Panel mounting on a roof", "checks_done", "✓ Ladder inspected", "safe_to_start", "Yes"),
                row("task", "Panel mounting on a roof", "checks_done", "✓ Ladder inspected", "safe_to_start", "No"),
                row("task", "Other", "checks_done", "✓ PPE", "safe_to_start", "Yes", "other_hazards", "Dog on site"))));
        new SafetyCalculator(d, null, TODAY).run();
        List<String> st = d.get("Pre_Task_Assessments").stream().map(r -> OpsCalculator.str(r, "status")).toList();
        assertEquals("Do the checklist", st.get(0));
        assertEquals("Answer: safe to start?", st.get(1));
        assertEquals("Safe to start", st.get(2));
        assertTrue(st.get(3).startsWith("STOP"), st.get(3));
        assertEquals("Add the controls for the other hazards", st.get(4));
    }

    @Test
    void logisticsEstimateGrowsWithTheOrder() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        OpsCalculator c = new OpsCalculator(new HashMap<>(), (ObjectNode) schema.get("settings").deepCopy(), schema.get("packages"), TODAY);
        assertEquals(25_000, c.logisticsEstimate(500_000), 0.5);
        assertEquals(25_000, c.logisticsEstimate(2_000_000), 0.5);
        assertEquals(165_000, c.logisticsEstimate(16_000_000), 0.5, "half way: 162,500 to the nearest 5,000");
        assertEquals(300_000, c.logisticsEstimate(30_000_000), 0.5);
        assertEquals(300_000, c.logisticsEstimate(80_000_000), 0.5);
    }

    @Test
    void deliveriesSetWhereThePoGoesAndTheActualLogisticsCost() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        ObjectNode settings = (ObjectNode) schema.get("settings").deepCopy();
        Map<String, List<Map<String, Object>>> d = seed(schema);
        d.get("Items").add(row("item_code", OpsCalculator.LOGISTICS_CODE, "description", "Logistics and delivery", "category", "Service", "standard_unit_cost", 0));
        d.get("Suppliers").add(row("supplier_name", "(training) Supplier", "address", "(training) Ojo, Lagos"));
        d.get("Customers").add(row("full_name", "(training) Site Customer", "address_with_landmark", "(training) Site address"));
        d.get("Quotations").add(row("quote_no", "QT-9100", "quote_date", "2026-12-10", "customer", "(training) Site Customer", "status", "Sent"));
        d.get("Purchase_Orders").add(row("po_no", "PO-9101", "supplier", "(training) Supplier", "deliver_to", "Our office", "order_state", "Sent"));
        d.get("Purchase_Orders").add(row("po_no", "PO-9102", "supplier", "(training) Supplier", "deliver_to", "Straight to site", "quote_no", "QT-9100", "order_state", "Sent"));
        for (String po : List.of("PO-9101", "PO-9102")) d.get("PO_Lines").add(row("po_no", po, "item_code", OpsCalculator.LOGISTICS_CODE, "qty_ordered", 1));
        d.get("Deliveries").add(row("po_no", "PO-9101", "carrier", "(training) Carrier", "date_shipped", "2026-12-15", "date_arrived", "2026-12-17", "actual_cost", 180_000, "damage", "No"));
        new OpsCalculator(d, settings, schema.get("packages"), TODAY).run();
        Map<String, Map<String, Object>> po = new HashMap<>();
        for (Map<String, Object> r : d.get("Purchase_Orders")) po.put(OpsCalculator.str(r, "po_no"), r);
        assertEquals(settings.get("address").asText(), OpsCalculator.str(po.get("PO-9101"), "delivery_address"), "our office: the Settings address");
        assertEquals("(training) Site address", OpsCalculator.str(po.get("PO-9102"), "delivery_address"), "straight to site: the customer's address");
        assertEquals("Arrived", OpsCalculator.str(po.get("PO-9101"), "delivery_status"));
        assertEquals("Not booked yet", OpsCalculator.str(po.get("PO-9102"), "delivery_status"));
        Map<String, Object> del = d.get("Deliveries").get(0);
        assertEquals("(training) Ojo, Lagos", OpsCalculator.str(del, "from_address"));
        assertEquals(2, OpsCalculator.num(del, "days_in_transit"), 0.5);
        Map<String, Double> unit = new HashMap<>();
        for (Map<String, Object> l : d.get("PO_Lines")) unit.put(OpsCalculator.str(l, "po_no"), OpsCalculator.num(l, "unit_cost_used"));
        assertEquals(180_000, unit.get("PO-9101"), 0.5, "the delivery's actual cost replaces the estimate");
        assertEquals(25_000, unit.get("PO-9102"), 0.5, "no delivery yet: the estimate");
    }

    @Test
    void purchaseOrderAddsUpWeightAndSizeForTheDeliveryQuote() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        ObjectNode settings = (ObjectNode) schema.get("settings").deepCopy();
        Map<String, List<Map<String, Object>>> d = seed(schema);
        d.get("Items").add(row("item_code", "PV-W1", "description", "(training) Panel", "category", "Panel", "weight_kg", 33.5, "size_mm", "2382 x 1134 x 30"));
        d.get("Items").add(row("item_code", "INV-W1", "description", "(training) Inverter", "category", "Inverter", "weight_kg", 16.3, "size_mm", "141×322×497"));
        d.get("Items").add(row("item_code", "BAT-W1", "description", "(training) Battery", "category", "Battery"));
        d.get("Purchase_Orders").add(row("po_no", "PO-9201", "supplier", "(training) Supplier", "order_state", "Sent"));
        d.get("PO_Lines").add(row("po_no", "PO-9201", "item_code", "PV-W1", "qty_ordered", 10));
        d.get("PO_Lines").add(row("po_no", "PO-9201", "item_code", "INV-W1", "qty_ordered", 1));
        d.get("PO_Lines").add(row("po_no", "PO-9201", "item_code", "BAT-W1", "qty_ordered", 1));
        new OpsCalculator(d, settings, schema.get("packages"), TODAY).run();
        Map<String, Object> po = d.get("Purchase_Orders").stream().filter(r -> "PO-9201".equals(r.get("po_no"))).findFirst().orElseThrow();
        assertEquals(351.3, OpsCalculator.num(po, "total_weight_kg"), 0.05);
        assertEquals(Math.round((10 * 2.382 * 1.134 * 0.030 + 0.141 * 0.322 * 0.497) * 100) / 100.0, OpsCalculator.num(po, "total_volume_m3"), 0.005);
        assertTrue(OpsCalculator.str(po, "weight_missing").startsWith("BAT-W1"), OpsCalculator.str(po, "weight_missing"));
    }

    @Test
    void rateCardPricesTheDeliveryFromRouteAndWeight() throws Exception {
        assertEquals("Lagos", DeliveryRates.stateOf("No. 6 (training) Close, Ojo, Lagos State"));
        assertEquals(DeliveryRates.FCT, DeliveryRates.stateOf("House 7, (training) Estate, Abuja"));
        assertEquals("", DeliveryRates.stateOf("(training) Nigeria"), "Nigeria is not Niger");
        JsonNode schema = res("ops/ops-schema.json");
        ObjectNode settings = (ObjectNode) schema.get("settings").deepCopy();
        settings.put("address", "House 7, (training) Estate, Abuja");
        Map<String, List<Map<String, Object>>> d = seed(schema);
        d.get("Items").add(row("item_code", OpsCalculator.LOGISTICS_CODE, "description", "Logistics and delivery", "category", "Service", "standard_unit_cost", 0));
        d.get("Items").add(row("item_code", "BAT-R1", "description", "(training) Battery", "category", "Battery", "weight_kg", 100));
        d.get("Suppliers").add(row("supplier_name", "(training) Lagos Supplier", "address", "(training) Ojo, Lagos State"));
        d.get("Delivery_Rates").add(row("carrier", "(training) Parcel", "pricing", "Per kg (parcel or shared load)", "from_state", "Lagos", "to_state", "FCT (Abuja)", "rate_per_kg", 600, "minimum_charge", 20_000, "active", "Yes"));
        d.get("Delivery_Rates").add(row("carrier", "(training) Truck", "pricing", "Per load (truck)", "from_state", "Lagos", "to_state", "FCT (Abuja)", "price_per_load", 250_000, "max_load_kg", 5_000, "active", "Yes"));
        d.get("Delivery_Rates").add(row("carrier", "(training) Old", "pricing", "Per kg (parcel or shared load)", "from_state", "Lagos", "to_state", "FCT (Abuja)", "rate_per_kg", 100, "valid_until", "2026-11-30", "active", "Yes"));
        d.get("Purchase_Orders").add(row("po_no", "PO-9301", "supplier", "(training) Lagos Supplier", "deliver_to", "Our office", "order_state", "Sent"));
        d.get("Purchase_Orders").add(row("po_no", "PO-9302", "supplier", "(training) Lagos Supplier", "deliver_to", "Our office", "order_state", "Sent"));
        d.get("PO_Lines").add(row("po_no", "PO-9301", "item_code", "BAT-R1", "qty_ordered", 2));
        d.get("PO_Lines").add(row("po_no", "PO-9302", "item_code", "BAT-R1", "qty_ordered", 6));
        for (String po : List.of("PO-9301", "PO-9302")) d.get("PO_Lines").add(row("po_no", po, "item_code", OpsCalculator.LOGISTICS_CODE, "qty_ordered", 1));
        new OpsCalculator(d, settings, schema.get("packages"), TODAY).run();
        Map<String, Map<String, Object>> po = new HashMap<>();
        for (Map<String, Object> r : d.get("Purchase_Orders")) po.put(OpsCalculator.str(r, "po_no"), r);
        assertEquals("Lagos → FCT (Abuja)", OpsCalculator.str(po.get("PO-9301"), "delivery_route"));
        assertEquals(120_000, OpsCalculator.num(po.get("PO-9301"), "delivery_price"), 0.5, "200 kg x 600 by parcel beats the truck");
        assertEquals(250_000, OpsCalculator.num(po.get("PO-9302"), "delivery_price"), 0.5, "600 kg: the truck (360,000 by parcel)");
        assertFalse(OpsCalculator.str(po.get("PO-9301"), "delivery_options").contains("(training) Old"), "an expired rate is not used");
        Map<String, Double> unit = new HashMap<>();
        for (Map<String, Object> l : d.get("PO_Lines")) if (OpsCalculator.LOGISTICS_CODE.equals(l.get("item_code"))) unit.put(OpsCalculator.str(l, "po_no"), OpsCalculator.num(l, "unit_cost_used"));
        assertEquals(120_000, unit.get("PO-9301"), 0.5, "the logistics line uses the rate card");
        assertEquals(250_000, unit.get("PO-9302"), 0.5);
        assertEquals("Expired: enter the new rate", OpsCalculator.str(d.get("Delivery_Rates").get(2), "status"));
    }
}
