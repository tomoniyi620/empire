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
}
