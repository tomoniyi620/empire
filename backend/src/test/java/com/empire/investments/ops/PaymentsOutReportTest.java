package com.empire.investments.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PaymentsOutReportTest {

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]);
        return r;
    }

    private Map<String, List<Map<String, Object>>> data() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Referral_Payments", List.of(
                m("payment_no", "RP-1", "date_paid", "2026-12-20", "marketer", "Test Marketer", "payment_for", "Bonus", "amount_paid", 10000d, "notes", "Bonus: signed in"),
                m("payment_no", "RP-2", "marketer", "Test Marketer", "payment_for", "Commission", "amount_due", 5000d, "amount_paid", 0d)));
        d.put("Work_Orders", List.of(m("wo_no", "WO-1", "technician", "Test Tech", "actual_completion", "2026-11-05", "paid_to_technician", 30000d)));
        d.put("Payroll", List.of(m("payslip_no", "PS-1", "employee", "Test Staff", "pay_month_any_date_in_month", "2026-12-01", "date_paid", "2026-12-28", "net_pay", 80000d)));
        d.put("Auto_Supplier_Payments", List.of(m("voucher_no", "V-1", "payment_date", "2025-06-01", "supplier_name", "Test Supplier", "amount", 500000d, "what_for", "Car")));
        return d;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> table(Map<String, Object> r, String title) {
        for (Object b : (List<Object>) r.get("blocks"))
            if (title.equals(((Map<String, Object>) b).get("title"))) return (List<Map<String, Object>>) ((Map<String, Object>) b).get("rows");
        throw new AssertionError("no table " + title);
    }

    private Map<String, Object> run(String period, boolean payroll, boolean tech) {
        return PaymentsOutReport.build(new OpsReports.Ctx(data(), new ObjectMapper().createObjectNode(), LocalDate.of(2026, 12, 23)), period, payroll, tech);
    }

    @Test
    void listsEveryPaymentOutNewestFirst() {
        List<Map<String, Object>> rows = table(run("", true, true), "Every payment");
        assertEquals(4, rows.size(), "unpaid commission is left out");
        assertEquals("2026-12-28", rows.get(0).get("date"));
        assertEquals("Staff (net pay)", rows.get(0).get("type"));
        assertEquals("Supplier", rows.get(3).get("type"));
    }

    @Test
    void periodAndAccessFilter() {
        assertEquals(3, table(run("2026", true, true), "Every payment").size());
        assertEquals(2, table(run("2026-12", true, true), "Every payment").size());
        List<Map<String, Object>> limited = table(run("", false, false), "Every payment");
        assertEquals(2, limited.size());
        assertTrue(limited.stream().noneMatch(r -> r.get("type").equals("Technician") || r.get("type").equals("Staff (net pay)")));
    }

    @Test
    void totalsByPayee() {
        List<Map<String, Object>> p = table(run("", true, true), "By person or company");
        assertEquals("Test Supplier", p.get(0).get("payee"));
        assertEquals(500000d, p.get(0).get("total"));
    }

    /** One payment in every tab that holds money going out, each a different amount, all in December 2026. */
    private Map<String, List<Map<String, Object>>> everyTab() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        String dt = "2026-12-10";
        d.put("Referral_Payments", List.of(m("payment_no", "RP-1", "date_paid", dt, "marketer", "M", "amount_paid", 1d)));
        d.put("Work_Orders", List.of(m("wo_no", "WO-1", "technician", "T", "actual_completion", dt, "paid_to_technician", 2d)));
        d.put("Technician_Bonuses", List.of(m("bonus_no", "TB-1", "date_paid", dt, "technician", "T", "amount_paid", 4d),
                m("bonus_no", "TB-2", "technician", "T", "amount_awarded", 999d, "amount_paid", 0d)));
        d.put("Payroll", List.of(m("payslip_no", "PS-1", "employee", "S", "date_paid", dt, "net_pay", 8d)));
        d.put("Auto_Payroll", List.of(m("payslip_no", "APS-1", "employee", "S", "date_paid", dt, "net_pay", 16d)));
        d.put("Expenses", List.of(m("expense_no", "EX-1", "date", dt, "total_incl_vat", 32d)));
        d.put("Misc_Costs", List.of(m("cost_id", "MC-1", "date", dt, "total_incl_vat", 64d),
                m("cost_id", "MC-2", "date", dt, "total_incl_vat", 999d, "paid", "No")));
        d.put("Purchase_Orders", List.of(m("po_no", "PO-1", "po_date", dt, "deposit_paid", 100d, "balance_paid", 28d)));
        d.put("Loan_Payments", List.of(m("payment_id", "LP-1", "date_paid", dt, "amount_paid", 256d)));
        d.put("Auto_Marketer_Payments", List.of(m("payment_no", "AMP-1", "date_paid", dt, "amount", 512d)));
        d.put("Auto_Supplier_Payments", List.of(m("voucher_no", "V-1", "payment_date", dt, "amount", 1024d)));
        d.put("Auto_Client_Payments", List.of(m("voucher_no", "CV-1", "date_paid", dt, "amount_paid_to_client", 2048d)));
        d.put("Auto_Expenses", List.of(m("date", dt, "amount", 4096d)));
        d.put("Auto_Repayments", List.of(m("loan_id", "AL-1", "payment_date", dt, "amount_paid", 8192d)));
        d.put("Auto_Client_Loans", List.of(m("loan_no", "PB-1", "client", "C", "date_given", dt, "amount", 16384d)));
        d.put("Company_Entries", List.of(m("entry_no", "OE-1", "date", dt, "type", "Expense", "total_incl_vat", 32768d),
                m("entry_no", "OE-2", "date", dt, "type", "Income", "total_incl_vat", 999d)));
        d.put("Company_Fixed_Assets", List.of(m("asset_no", "FA-1", "date_acquired", dt, "business", "Green Energy", "cost", 65536d)));
        d.put("Company_VAT_Payments", List.of(m("payment_no", "VP-1", "date_paid", dt, "amount_paid", 131072d)));
        d.put("Company_Tax_Payments", List.of(m("payment_no", "TP-1", "date_paid", dt, "amount_paid", 262144d)));
        return d;
    }

    @Test
    void everyPaymentOutIsCountedOnceAndNothingElse() {
        OpsReports.Ctx c = new OpsReports.Ctx(everyTab(), new ObjectMapper().createObjectNode(), LocalDate.of(2026, 12, 23));
        // powers of two (the purchase order's 100 + 28 make 128): each tab counted exactly once adds up to 2^19 - 1;
        // unpaid bonus, unpaid job cost and company income (999 each) must not appear
        assertEquals(524287d, PaymentsOutReport.total(c, "2026-12", true, true));
        assertEquals(19, PaymentsOutReport.payments(c, true, true).size());
        assertEquals(0d, PaymentsOutReport.total(c, "2026-11", true, true));
        // without payroll and technician fees: staff pay (8 + 16) and the job fee (2) are left out
        assertEquals(524287d - 26, PaymentsOutReport.total(c, "2026-12", false, false));
        double byType = PaymentsOutReport.byType(c, "2026-12", true, true).stream().mapToDouble(x -> (double) x.get("total")).sum();
        assertEquals(524287d, byType, "the breakdown adds up to the total");
    }
}
