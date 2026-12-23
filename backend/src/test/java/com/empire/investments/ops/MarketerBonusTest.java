package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class MarketerBonusTest {

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> x = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) x.put((String) kv[i], kv[i + 1]);
        return x;
    }

    @Test
    void aBonusNeverCoversCommission() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Sales", List.of(m("sale_id", "SAL-0001", "sale_date", "2026-12-01", "referred_by_marketer", "Ada", "referral_earned_so_far", 5000, "status", "Active", "customer", "Bola")));
        // a ₦10,000 bonus row: commission of ₦5,000 is still missing its "Due" row
        d.put("Referral_Payments", List.of(m("marketer", "Ada", "payment_for", "Bonus", "amount_due", 10000, "notes", "Bonus: test")));
        List<Map<String, Object>> rows = ReferralPayouts.missing(d);
        assertEquals(1, rows.size());
        assertEquals(5000.0, ((Number) rows.get(0).get("amount_due")).doubleValue());
    }

    @Test
    void stillDueAndMarketerType() {
        assertEquals(10000, MarketerPayouts.stillDue(m("amount_due", 10000)));
        assertEquals(4000, MarketerPayouts.stillDue(m("amount_due", 10000, "amount_paid", 6000)));
        assertEquals(0, MarketerPayouts.stillDue(m("amount_due", 10000, "amount_paid", 10000)));
        assertTrue(MarketerPayouts.paidMarketer(m("marketer_type", "Paid (on salary)")));
        assertFalse(MarketerPayouts.paidMarketer(m("marketer_type", "")));
        assertTrue(OpsCalculator.isBonus(m("payment_for", "Bonus")));
    }
}
