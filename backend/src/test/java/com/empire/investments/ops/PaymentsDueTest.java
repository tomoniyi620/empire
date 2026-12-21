package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Referral payouts that show up by themselves, and when customers are reminded to pay. */
class PaymentsDueTest {

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Map<String, List<Map<String, Object>>> data() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Sales", new ArrayList<>(List.of(
                row("sale_id", "SL-0001", "sale_date", "2026-11-01", "customer", "Ada", "referred_by_marketer", "Musa", "referral_earned_so_far", 30000.0),
                row("sale_id", "SL-0002", "sale_date", "2026-12-01", "customer", "Bola", "referred_by_marketer", "Musa", "referral_earned_so_far", 20000.0),
                row("sale_id", "SL-0003", "sale_date", "2026-12-02", "customer", "Chi", "referred_by_marketer", "Musa", "referral_earned_so_far", 5000.0,
                        "status", "Cancelled"))));
        d.put("Referral_Payments", new ArrayList<>());
        return d;
    }

    @Test
    void earnedCommissionShowsUpAsDuePerSale() {
        Map<String, List<Map<String, Object>>> d = data();
        List<Map<String, Object>> rows = ReferralPayouts.missing(d);
        assertEquals(2, rows.size());  // the cancelled sale earns nothing
        assertEquals("SL-0001", rows.get(0).get("sale_id_optional"));
        assertEquals(30000.0, (double) rows.get(0).get("amount_due"));
        assertEquals(20000.0, (double) rows.get(1).get("amount_due"));

        // once listed, nothing more until the customer pays more
        for (Map<String, Object> r : rows) d.get("Referral_Payments").add(r);
        assertTrue(ReferralPayouts.missing(d).isEmpty());

        // the next payment earns 10,000 more on SL-0002: only that shows up
        d.get("Sales").get(1).put("referral_earned_so_far", 30000.0);
        List<Map<String, Object>> more = ReferralPayouts.missing(d);
        assertEquals(1, more.size());
        assertEquals("SL-0002", more.get(0).get("sale_id_optional"));
        assertEquals(10000.0, (double) more.get(0).get("amount_due"));
    }

    @Test
    void aLumpSumAlreadyPaidCounts() {
        Map<String, List<Map<String, Object>>> d = data();
        d.get("Referral_Payments").add(row("marketer", "Musa", "amount_paid", 45000.0));  // paid without naming a sale
        List<Map<String, Object>> rows = ReferralPayouts.missing(d);
        assertEquals(1, rows.size());
        assertEquals(5000.0, (double) rows.get(0).get("amount_due"));
    }

    @Test
    void remindersBeforeOnAndAWeekAfterTheDueDay() {
        LocalDate due = LocalDate.of(2026, 12, 20);
        assertNull(DueReminderJob.stage(due, LocalDate.of(2026, 12, 16), 3));
        assertEquals("soon", DueReminderJob.stage(due, LocalDate.of(2026, 12, 17), 3));
        assertEquals("due", DueReminderJob.stage(due, LocalDate.of(2026, 12, 20), 3));
        assertEquals("due", DueReminderJob.stage(due, LocalDate.of(2026, 12, 22), 3));  // server was off on the day
        assertNull(DueReminderJob.stage(due, LocalDate.of(2026, 12, 25), 3));
        assertEquals("late", DueReminderJob.stage(due, LocalDate.of(2026, 12, 27), 3));
    }

    @Test
    void financedSalesRemindTheNextInstalmentAndOnlyTheUpfrontPartOfTheirInvoice() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Sales", List.of(row("sale_id", "SL-0009", "customer", "Ada", "sale_type", "Financed", "monthly_instalment", 100000.0,
                "term_used_months", 12, "first_instalment_date", "2027-01-15", "balance_outstanding", 900000.0,
                "deposit_excl_vat", 600000.0, "vat", 75000.0, "paid_to_date", 675000.0 + 250000.0)));
        d.put("Payments", List.of(row("sale_id", "SL-0009", "payment_type", "Instalment", "amount", 250000.0)));
        d.put("Invoices", List.of(row("invoice_no", "INV-0009", "sale_id", "SL-0009", "customer", "Ada", "invoice_type", "Sale invoice",
                "due_date", "2026-12-20", "balance", 900000.0)));
        List<DueReminderJob.Due> dues = DueReminderJob.dues(d);
        assertEquals(1, dues.size());  // deposit and VAT paid: the invoice is not reminded
        DueReminderJob.Due x = dues.get(0);
        assertEquals("inst|SL-0009|3", x.key());  // 2.5 instalments paid: the 3rd is next, 50,000 left on it
        assertEquals(50000.0, x.amount());
        assertEquals(LocalDate.of(2027, 3, 15), x.due());
    }
}
