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
}
