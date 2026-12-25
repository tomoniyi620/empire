package com.empire.investments.account;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;


/**
 * My account: the signed-in employee's own payslips, from the Payroll tabs of both businesses, matched on the full name
 * on their login (as Payroll names the employee). Read only; nobody sees anyone else's here.
 */
@RestController
public class MyPayslipsController {
    static final List<String> FIELDS = List.of("payslip_no", "pay_month_any_date_in_month", "basic_salary_used", "allowances", "overtime", "bonus",
            "bonus_reason", "gross_pay", "paye_tax", "employee_pension", "other_deductions", "net_pay", "status", "date_paid", "payment_method");
    private final OpsService ops;

    public MyPayslipsController(OpsService ops) {
        this.ops = ops;
    }

    @GetMapping("/api/account/payslips")
    public Map<String, Object> mine(@AuthenticationPrincipal UserDetails p) {
        User u = ops.user(p.getUsername());
        String name = u.getFullName() == null ? "" : u.getFullName().trim();
        List<Map<String, Object>> out = new ArrayList<>();
        if (!name.isEmpty() && !u.getRole().isPortal()) {
            Map<String, List<Map<String, Object>>> all = ops.computedAll();
            for (String[] b : new String[][]{{"Payroll", "Green Energy (solar)"}, {"Auto_Payroll", "Automobile"}})
                for (Map<String, Object> r : all.getOrDefault(b[0], List.of())) {
                    if (!name.equalsIgnoreCase(str(r, "employee"))) continue;
                    Map<String, Object> m = new LinkedHashMap<>();
                    for (String f : FIELDS) m.put(f, r.get(f));
                    m.put("business", b[1]);
                    out.add(m);
                }
            out.sort((a, c) -> String.valueOf(c.get("pay_month_any_date_in_month")).compareTo(String.valueOf(a.get("pay_month_any_date_in_month"))));
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("name", name);
        res.put("payslips", out);
        return res;
    }

    private static String str(Map<String, Object> m, String k) {
        Object v = m == null ? null : m.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }
}
