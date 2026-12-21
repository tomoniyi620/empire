package com.empire.investments.paydocs;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Proof of payment on every record that moves money: POs, work orders, cars, loans and assets are linkable, and the
 *  records that cover several payments take a receipt for each part. */
class PaymentSourcesTest {

    private static PaymentDocService.Source src(String sheet) {
        return PaymentDocService.SOURCES.stream().filter(s -> s.sheet().equals(sheet)).findFirst().orElseThrow();
    }

    @Test
    void everyMoneyRecordCanHoldProof() {
        for (String s : List.of("Purchase_Orders", "Work_Orders", "PDC_Register", "Loans", "Auto_Vehicles", "Auto_Loans", "Company_Fixed_Assets",
                "Payments", "Expenses", "Auto_Supplier_Payments", "Company_Tax_Payments"))
            assertNotNull(src(s), s);
        assertTrue(src("Purchase_Orders").multi());
        assertTrue(src("Work_Orders").multi());
        assertTrue(src("Auto_Vehicles").multi());
        assertFalse(src("Payments").multi());
        assertEquals("IN", src("Loans").dir());
        assertEquals("OUT", src("Purchase_Orders").dir());
    }

    @Test
    void poAmountAddsDepositAndBalance_woDateFallsBack() {
        Map<String, Object> po = new HashMap<>(Map.of("deposit_paid", 300000, "balance_paid", "200,000"));
        assertEquals(500000, PaymentDocService.num(po, src("Purchase_Orders").amountKey()), 0.01);
        Map<String, Object> wo = new HashMap<>(Map.of("date_issued", "2026-12-01"));
        assertEquals(LocalDate.of(2026, 12, 1), PaymentDocService.date(wo, src("Work_Orders").dateKey()));
        wo.put("actual_completion", "2026-12-10");
        assertEquals(LocalDate.of(2026, 12, 10), PaymentDocService.date(wo, src("Work_Orders").dateKey()));
    }

    @Test
    void depositReceiptMatchesAPurchaseOrderButNotASinglePayment() {
        PaymentDoc d = new PaymentDoc();
        d.setDirection("OUT");
        d.setAmount(300000.0);
        d.setDocDate(LocalDate.of(2026, 12, 2));
        d.setParty("Sun Supplies Ltd");
        Map<String, Object> po = new HashMap<>(Map.of("_key", "PO-0009", "po_date", "2026-12-01", "deposit_paid", 300000,
                "balance_paid", 200000, "supplier", "Sun Supplies Ltd"));
        assertTrue(PaymentDocService.score(d, src("Purchase_Orders"), po) >= 40, "part payment on a PO");
        Map<String, Object> exp = new HashMap<>(Map.of("_key", "EXP-0001", "date", "2026-12-01", "total_incl_vat", 500000,
                "payee_vendor", "Sun Supplies Ltd"));
        assertEquals(0, PaymentDocService.score(d, src("Expenses"), exp), 0.01, "a different amount is not this expense");
        d.setAmount(900000.0);
        assertEquals(0, PaymentDocService.score(d, src("Purchase_Orders"), po), 0.01, "more than the PO paid");
    }
}
