package com.empire.investments.bankcharges;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BankChargeRulesTest {

    private final BankChargeRules r = BankChargeRules.DEFAULT;

    @Test
    void cbnTiersVatAndStampDuty() {
        var small = r.on(5000, false);
        assertEquals(10, small.fee());
        assertEquals(0.75, small.vat(), 1e-9);
        assertEquals(0, small.stamp()); // below ₦10,000
        var mid = r.on(10000, false);
        assertEquals(25, mid.fee());
        assertEquals(50, mid.stamp());
        assertEquals(76.88, mid.total(), 0.01); // 25 + 1.875 (rounded 1.88) + 50
        var big = r.on(50001, false);
        assertEquals(50, big.fee());
        assertEquals(3.75, big.vat(), 1e-9);
        assertEquals(0, big.levy()); // levy off by default
    }

    @Test
    void salariesPayNoStampDutyAndLevyWhenOn() {
        assertEquals(0, r.on(250000, true).stamp());
        var on = new BankChargeRules(5000, 10, 50000, 25, 50, 0.075, 50, 10000, true, 0.005);
        assertEquals(500, on.on(100000, false).levy(), 1e-9);
    }

    @Test
    void picksOnlyTransfersFromTheStartDate() {
        LocalDate from = LocalDate.of(2026, 12, 18), today = LocalDate.of(2026, 12, 20);
        Map<String, List<Map<String, Object>>> d = Map.of(
                "Expenses", List.of(
                        Map.of("_key", "EXP-0001", "date", "2026-12-19", "payment_method", "Bank transfer", "total_incl_vat", 20000, "category", "Rent"),
                        Map.of("_key", "EXP-0002", "date", "2026-12-10", "payment_method", "Bank transfer", "total_incl_vat", 20000, "category", "Rent"),
                        Map.of("_key", "EXP-0003", "date", "2026-12-19", "payment_method", "Cash", "total_incl_vat", 20000, "category", "Rent"),
                        Map.of("_key", "EXP-0004", "date", "2026-12-19", "payment_method", "Bank transfer", "total_incl_vat", 100, "category", "Bank charges")),
                "Misc_Costs", List.of(
                        Map.of("_key", "MC-0001", "payment_date", "2026-12-19", "paid", "Yes", "payment_method", "Bank transfer", "total_incl_vat", 3000, "category", "Fuel"),
                        Map.of("_key", "MC-0002", "payment_date", "2026-12-19", "paid", "No", "payment_method", "Bank transfer", "total_incl_vat", 3000, "category", "Fuel")),
                "Payroll", List.of(Map.of("_key", "PSL-0001", "date_paid", "2026-12-19", "status", "Paid", "payment_method", "Bank transfer", "net_pay", 150000)),
                "Purchase_Orders", List.of(Map.of("_key", "PO-0001", "po_date", "2026-12-18", "deposit_paid", 500000, "balance_paid", 0)));
        var t = BankChargeService.transfers(d, from, today);
        assertEquals(List.of("EXP-0001", "MC-0001", "PSL-0001", "PO-0001"), t.stream().map(BankChargeService.Transfer::key).toList());
        assertTrue(t.get(2).salary());
        assertEquals(today, t.get(3).date());
    }

    @Test
    void statementDueFromTheFifth() {
        assertFalse(BankChargeService.statementDue("2026-12", LocalDate.of(2027, 1, 4)));
        assertTrue(BankChargeService.statementDue("2026-12", LocalDate.of(2027, 1, 5)));
    }
}
