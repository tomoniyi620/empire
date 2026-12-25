package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PaymentKindTest {

    static Map<String, Object> sale(String type, double total, double deposit, double vat, double paid) {
        Map<String, Object> s = new HashMap<>();
        s.put("sale_type", type);
        s.put("total_payable_by_customer_incl_vat", total);
        s.put("deposit_excl_vat", deposit);
        s.put("vat", vat);
        s.put("paid_to_date", paid);
        s.put("balance_outstanding", total - paid);
        return s;
    }

    @Test
    void thePaymentTypeFollowsTheAmount() {
        Map<String, Object> cash = sale("Cash", 6_346_800, 2_952_000, 442_800, 0);
        assertEquals("Full payment", PaymentKind.guess(cash, 6_346_800));
        assertEquals("Full payment", PaymentKind.guess(cash, 6_346_000)); // a typo of a few hundred naira on a slip
        assertEquals("Deposit + VAT", PaymentKind.guess(cash, 3_394_800));
        assertEquals("VAT", PaymentKind.guess(cash, 442_800));
        assertEquals("Deposit", PaymentKind.guess(cash, 1_000_000));
        // the rest of a part-paid sale is a full payment
        assertEquals("Full payment", PaymentKind.guess(sale("Cash", 6_346_800, 2_952_000, 442_800, 3_394_800), 2_952_000));
    }

    @Test
    void aFinancedSaleWithItsDepositPaidTakesInstalments() {
        Map<String, Object> f = sale("Financed", 8_000_000, 2_000_000, 300_000, 2_300_000);
        assertEquals("Instalment", PaymentKind.guess(f, 450_000));
        assertEquals("Full payment", PaymentKind.guess(f, 5_700_000));
        assertEquals("Deposit", PaymentKind.guess(sale("Financed", 8_000_000, 2_000_000, 300_000, 0), 500_000));
        assertEquals("", PaymentKind.guess(null, 500_000));
    }
}
