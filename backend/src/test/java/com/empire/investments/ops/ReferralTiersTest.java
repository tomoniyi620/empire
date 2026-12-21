package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Referral commission: 1% to ₦20m, 2% from ₦20m to ₦50m, 3% above, on each referrer's all-time total, earned as Empire is paid. */
class ReferralTiersTest {

    private static final ObjectMapper M = new ObjectMapper();

    private static JsonNode schema() throws Exception {
        try (InputStream in = ReferralTiersTest.class.getClassLoader().getResourceAsStream("ops/ops-schema.json")) {
            return M.readTree(in);
        }
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void bands() {
        assertEquals(100_000, OpsCalculator.tieredReferral(10_000_000, 0.01, 20e6, 0.02, 50e6, 0.03), 0.01);
        assertEquals(400_000, OpsCalculator.tieredReferral(30_000_000, 0.01, 20e6, 0.02, 50e6, 0.03), 0.01);
        assertEquals(800_000, OpsCalculator.tieredReferral(50_000_000, 0.01, 20e6, 0.02, 50e6, 0.03), 0.01);
        assertEquals(1_100_000, OpsCalculator.tieredReferral(60_000_000, 0.01, 20e6, 0.02, 50e6, 0.03), 0.01);
    }

    @Test
    void allTimeTotalAndPaidAsWeArePaid() throws Exception {
        JsonNode s = schema();
        Map<String, List<Map<String, Object>>> d = new LinkedHashMap<>();
        for (JsonNode sh : s.get("sheets")) d.put(sh.get("name").asText(), new ArrayList<>());
        d.get("Marketers").add(row("name", "Ada", "_row", 1));
        // three cash sales by the same marketer: ₦15m, ₦15m (crosses ₦20m), ₦25m (crosses ₦50m)
        d.get("Sales").add(row("sale_id", "SL-1", "sale_date", "2026-01-10", "customer", "A", "package", "Custom", "sale_type", "Cash",
                "price_override_excl_vat", 15_000_000, "vat", 0, "referred_by_marketer", "Ada", "_row", 1));
        d.get("Sales").add(row("sale_id", "SL-2", "sale_date", "2026-02-10", "customer", "B", "package", "Custom", "sale_type", "Cash",
                "price_override_excl_vat", 15_000_000, "vat", 0, "referred_by_marketer", "Ada", "_row", 2));
        d.get("Sales").add(row("sale_id", "SL-3", "sale_date", "2026-03-10", "customer", "C", "package", "Custom", "sale_type", "Cash",
                "price_override_excl_vat", 25_000_000, "vat", 0, "referred_by_marketer", "Ada", "_row", 3));
        // SL-1 fully paid, SL-2 half paid, SL-3 nothing yet
        d.get("Payments").add(row("payment_id", "PAY-1", "date", "2026-01-10", "sale_id", "SL-1", "payment_type", "Full payment", "amount", 15_000_000, "_row", 1));
        d.get("Payments").add(row("payment_id", "PAY-2", "date", "2026-02-10", "sale_id", "SL-2", "payment_type", "Deposit", "amount", 7_500_000, "_row", 2));
        new OpsCalculator(d, s.get("settings"), s.get("packages"), LocalDate.of(2026, 4, 1)).run();

        List<Map<String, Object>> sales = d.get("Sales");
        assertEquals(150_000, OpsCalculator.num(sales.get(0), "referral_commission"), 0.5);   // 1% of 15m
        assertEquals(250_000, OpsCalculator.num(sales.get(1), "referral_commission"), 0.5);   // 1% of 5m + 2% of 10m
        assertEquals(550_000, OpsCalculator.num(sales.get(2), "referral_commission"), 0.5);   // 2% of 20m + 3% of 5m
        assertEquals(150_000, OpsCalculator.num(sales.get(0), "referral_earned_so_far"), 0.5);
        assertEquals(125_000, OpsCalculator.num(sales.get(1), "referral_earned_so_far"), 0.5);
        assertEquals(0, OpsCalculator.num(sales.get(2), "referral_earned_so_far"), 0.5);
        Map<String, Object> ada = d.get("Marketers").get(0);
        assertEquals(275_000, OpsCalculator.num(ada, "commission_earned"), 0.5);
        assertEquals(950_000, OpsCalculator.num(ada, "commission_when_all_paid"), 0.5);           // 1% of 20m + 2% of 30m + 3% of 5m
    }

    /** A marketer brought in by another: the recruiter earns 0.25% of the recruit's sales, on top, as the customer pays. */
    @Test
    void recruiterEarnsOverrideOnTop() throws Exception {
        JsonNode s = schema();
        Map<String, List<Map<String, Object>>> d = new LinkedHashMap<>();
        for (JsonNode sh : s.get("sheets")) d.put(sh.get("name").asText(), new ArrayList<>());
        d.get("Marketers").add(row("name", "Ada", "_row", 1));
        d.get("Marketers").add(row("name", "Bayo", "recruited_by", "Ada", "_row", 2));
        d.get("Sales").add(row("sale_id", "SL-1", "sale_date", "2026-01-10", "customer", "A", "package", "Custom", "sale_type", "Cash",
                "price_override_excl_vat", 20_000_000, "vat", 0, "referred_by_marketer", "Bayo", "_row", 1));
        d.get("Payments").add(row("payment_id", "PAY-1", "date", "2026-01-10", "sale_id", "SL-1", "payment_type", "Deposit", "amount", 10_000_000, "_row", 1));
        new OpsCalculator(d, s.get("settings"), s.get("packages"), LocalDate.of(2026, 4, 1)).run();

        Map<String, Object> sale = d.get("Sales").get(0);
        assertEquals(200_000, OpsCalculator.num(sale, "referral_commission"), 0.5);   // Bayo: 1% of 20m, unchanged
        assertEquals("Ada", sale.get("override_marketer"));
        assertEquals(50_000, OpsCalculator.num(sale, "override_commission"), 0.5);    // Ada: 0.25% of 20m
        assertEquals(25_000, OpsCalculator.num(sale, "override_earned_so_far"), 0.5); // half paid
        Map<String, Object> ada = d.get("Marketers").get(0), bayo = d.get("Marketers").get(1);
        assertEquals(25_000, OpsCalculator.num(ada, "override_earned"), 0.5);
        assertEquals(25_000, OpsCalculator.num(ada, "balance_owed"), 0.5);
        assertEquals("1: Bayo", ada.get("recruits"));
        assertEquals(100_000, OpsCalculator.num(bayo, "balance_owed"), 0.5);
        assertEquals(0, OpsCalculator.num(bayo, "override_earned"), 0.5);

        // both show up as Due in Referral Payments, the override marked as such; paying it is checked against the sale
        List<Map<String, Object>> due = ReferralPayouts.missing(d);
        assertEquals(2, due.size());
        Map<String, Object> ov = due.stream().filter(r -> "Ada".equals(r.get("marketer"))).findFirst().orElseThrow();
        assertEquals("Override", ov.get("payment_for"));
        assertEquals(25_000.0, (double) ov.get("amount_due"));
        d.get("Referral_Payments").add(row("marketer", "Ada", "sale_id_optional", "SL-1", "payment_for", "Override", "amount_paid", 25_000, "_row", 1));
        d.get("Referral_Payments").add(row("marketer", "Ada", "sale_id_optional", "SL-1", "amount_paid", 1, "_row", 2));
        new OpsCalculator(d, s.get("settings"), s.get("packages"), LocalDate.of(2026, 4, 1)).run();
        assertEquals("OK", d.get("Referral_Payments").get(0).get("check"));
        assertEquals("Sale was referred by Bayo", d.get("Referral_Payments").get(1).get("check"));

        // a marketer recorded as bringing in themselves earns nothing extra
        d.get("Marketers").get(1).put("recruited_by", "Bayo");
        new OpsCalculator(d, s.get("settings"), s.get("packages"), LocalDate.of(2026, 4, 1)).run();
        assertEquals(0, OpsCalculator.num(d.get("Sales").get(0), "override_commission"), 0.5);
    }
}
