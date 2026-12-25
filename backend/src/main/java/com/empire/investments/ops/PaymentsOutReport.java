package com.empire.investments.ops;

import java.time.LocalDate;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;
import static com.empire.investments.ops.OpsReports.*;

/** "Who we paid": every payment out of both businesses, by payee, with totals. Tables sort on the screen. */
final class PaymentsOutReport {

    private PaymentsOutReport() {}

    static final String GREEN = "Green Energy", AUTO = "Automobile", COMPANY = "Company Level";

    /**
     * @param period "" for all time, "2026" for a year, "2026-12" for a month
     * @param payroll include staff pay (only for people who may see payroll)
     * @param techFees include technician fees (admin-only figures on Work Orders)
     */
    static Map<String, Object> build(OpsReports.Ctx c, String period, boolean payroll, boolean techFees) {
        String p = period == null ? "" : period.trim();
        List<Map<String, Object>> all = payments(c, payroll, techFees);
        // period filter, newest first
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : all) if (p.isEmpty() || String.valueOf(r.get("date")).startsWith(p)) rows.add(r);
        rows.sort(Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("date"))).reversed());

        Map<String, Map<String, Object>> byPayee = new LinkedHashMap<>();
        Map<String, double[]> byType = new TreeMap<>();
        double total = 0;
        for (Map<String, Object> r : rows) {
            double amt = (double) r.get("amount");
            total += amt;
            String k = r.get("type") + "|" + String.valueOf(r.get("payee")).toLowerCase(Locale.ROOT);
            Map<String, Object> e = byPayee.computeIfAbsent(k, x -> row("payee", r.get("payee"), "type", r.get("type"),
                    "business", r.get("business"), "payments", 0d, "total", 0d, "last_paid", ""));
            e.put("payments", num(e, "payments") + 1);
            e.put("total", num(e, "total") + amt);
            if (!Objects.equals(e.get("business"), r.get("business"))) e.put("business", "Both");
            if (String.valueOf(r.get("date")).compareTo(String.valueOf(e.get("last_paid"))) > 0) e.put("last_paid", r.get("date"));
            double[] t = byType.computeIfAbsent(String.valueOf(r.get("type")), x -> new double[2]);
            t[0]++;
            t[1] += amt;
        }
        List<Map<String, Object>> payees = new ArrayList<>(byPayee.values());
        payees.sort(Comparator.comparingDouble((Map<String, Object> e) -> num(e, "total")).reversed());
        List<Map<String, Object>> types = new ArrayList<>();
        for (Map.Entry<String, double[]> t : byType.entrySet())
            types.add(row("type", t.getKey(), "payments", t.getValue()[0], "total", t.getValue()[1]));
        types.sort(Comparator.comparingDouble((Map<String, Object> e) -> num(e, "total")).reversed());

        String when = p.isEmpty() ? "All time" : p.length() == 4 ? "Year " + p : monthName(p);
        Map<String, Object> r = report("Who we paid · " + when,
                "Money paid out of Green Energy and Automobile: marketers, technicians, "
                        + (payroll ? "staff pay, " : "") + "suppliers, expenses, job costs, fleet clients (shares and payments on their behalf), assets bought, lenders and tax. "
                        + "Tap a column heading to sort, and tap it again to reverse the order."
                        + (techFees ? " The Work Orders tab does not keep the date a technician was paid, so their payments show the job's completion date." : "")
                        + (payroll ? "" : " Staff pay is left out because you do not have access to payroll."));
        blocks(r).add(kv(when, "Total paid out", total, "money", "Payments", (double) rows.size(), "number",
                "People and companies paid", (double) payees.size(), "number"));
        blocks(r).add(table("By type", List.of(col("type", "Type", "text"), col("payments", "Payments", "number"), col("total", "Total paid", "money")),
                types, row("type", "Total", "payments", (double) rows.size(), "total", total)));
        blocks(r).add(table("By person or company", List.of(col("payee", "Paid to", "text"), col("type", "Type", "text"),
                col("business", "Business", "text"), col("payments", "Payments", "number"), col("total", "Total paid", "money"),
                col("last_paid", "Last paid", "date")), payees, row("payee", "Total", "payments", (double) rows.size(), "total", total)));
        blocks(r).add(table("Every payment", List.of(col("date", "Date", "date"), col("payee", "Paid to", "text"), col("type", "Type", "text"),
                col("business", "Business", "text"), col("what_for", "For", "longtext"), col("amount", "Amount", "money"),
                col("method", "Method", "text"), col("reference", "Reference", "text"), col("record", "Record", "text")),
                rows, row("date", "Total", "amount", total)));

        // period choices: all time, each year, each month that has payments
        TreeSet<String> years = new TreeSet<>(Comparator.reverseOrder()), months = new TreeSet<>(Comparator.reverseOrder());
        for (Map<String, Object> x : all) {
            String d = String.valueOf(x.get("date"));
            if (d.length() >= 7) { years.add(d.substring(0, 4)); months.add(d.substring(0, 7)); }
        }
        List<String> options = new ArrayList<>();
        for (String y : years) {
            options.add(y + " · Year " + y);
            for (String m : months) if (m.startsWith(y)) options.add(m + " · " + monthName(m));
        }
        r.put("id", "payments_out");
        r.put("asOf", c.today.toString());
        r.put("params", Map.of("period", Map.of("label", "Period", "options", options)));
        return r;
    }

    private static String monthName(String ym) {
        try {
            LocalDate d = LocalDate.parse(ym + "-01");
            return d.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + d.getYear();
        } catch (Exception e) { return ym; }
    }

    /**
     * Every payment out of both businesses, one row each (date, payee, type, business, what for, amount, method,
     * reference, record). Used by Who we paid and by the Accounts dashboard's "Spent this month", so the two agree.
     */
    static List<Map<String, Object>> payments(OpsReports.Ctx c, boolean payroll, boolean techFees) {
        List<Map<String, Object>> all = new ArrayList<>();

        for (Map<String, Object> r : c.rows("Referral_Payments")) {
            double amt = num(r, "amount_paid");
            if (amt <= 0) continue;
            String forWhat = str(r, "payment_for").isEmpty() ? "Commission" : str(r, "payment_for");
            String sale = str(r, "sale_id_optional");
            String what = "Bonus".equalsIgnoreCase(forWhat) ? str(r, "notes") : forWhat + (sale.isEmpty() ? "" : " on " + sale);
            all.add(pay(str(r, "date_paid"), str(r, "marketer"), "Marketer", GREEN, what.isEmpty() ? forWhat : what, amt,
                    str(r, "payment_method"), str(r, "reference"), "Referral payment " + str(r, "payment_no")));
        }
        if (techFees) for (Map<String, Object> w : c.rows("Work_Orders")) {
            double amt = num(w, "paid_to_technician");
            if (amt <= 0) continue;
            String d = str(w, "actual_completion").isEmpty() ? str(w, "date_issued") : str(w, "actual_completion");
            all.add(pay(d, str(w, "technician"), "Technician", GREEN,
                    "Fee for " + str(w, "wo_no") + (str(w, "customer").isEmpty() ? "" : " (" + str(w, "customer") + ")")
                            + (num(w, "balance_owed_to_technician") >= 1 ? ", " + naira(num(w, "balance_owed_to_technician")) + " still owed" : ""),
                    amt, "", "", "Work order " + str(w, "wo_no")));
        }
        for (Map<String, Object> b : c.rows("Technician_Bonuses")) {
            double amt = num(b, "amount_paid");
            if (amt <= 0) continue;
            String why = str(b, "reason").isEmpty() ? "Performance bonus" : "Performance bonus: " + str(b, "reason");
            if (!str(b, "wo_no_optional").isEmpty()) why += " (" + str(b, "wo_no_optional") + ")";
            all.add(pay(str(b, "date_paid"), str(b, "technician"), "Technician", GREEN, why, amt,
                    str(b, "payment_method"), str(b, "reference"), "Technician bonus " + str(b, "bonus_no")));
        }
        if (payroll) for (String[] b : new String[][]{{"Payroll", GREEN}, {"Auto_Payroll", AUTO}})
            for (Map<String, Object> s : c.rows(b[0])) {
                boolean paid = has(s, "date_paid") || "Paid".equalsIgnoreCase(str(s, "status"));
                if (!paid || num(s, "net_pay") <= 0) continue;
                LocalDate m = date(s, "pay_month_any_date_in_month");
                all.add(pay(str(s, "date_paid").isEmpty() ? str(s, "pay_month_any_date_in_month") : str(s, "date_paid"),
                        str(s, "employee"), "Staff (net pay)", b[1],
                        "Pay for " + (m == null ? "" : m.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " " + m.getYear()),
                        num(s, "net_pay"), str(s, "payment_method"), str(s, "reference"), "Payslip " + str(s, "payslip_no")));
            }
        for (Map<String, Object> e : c.rows("Expenses")) {
            double amt = num(e, "total_incl_vat");
            if (amt <= 0) continue;
            String who = str(e, "payee_vendor").isEmpty() ? "(No payee) " + str(e, "category") : str(e, "payee_vendor");
            String what = str(e, "description").isEmpty() ? str(e, "category") : str(e, "description");
            all.add(pay(str(e, "date"), who, "Expense", GREEN, what, amt, str(e, "payment_method"), str(e, "reference_receipt_no"),
                    "Expense " + str(e, "expense_no")));
        }
        for (Map<String, Object> m : c.rows("Misc_Costs")) {
            double amt = num(m, "total_incl_vat");
            if (amt <= 0 || "No".equalsIgnoreCase(str(m, "paid"))) continue;
            String who = str(m, "payee").isEmpty() ? "(Cost) " + str(m, "category") : str(m, "payee");
            String what = str(m, "description").isEmpty() ? str(m, "category") : str(m, "description");
            String on = !str(m, "wo_no").isEmpty() ? str(m, "wo_no") : str(m, "po_no");
            all.add(pay(str(m, "payment_date").isEmpty() ? str(m, "date") : str(m, "payment_date"), who, "Job cost", GREEN,
                    what + (on.isEmpty() ? "" : " (" + on + ")"), amt, str(m, "payment_method"), str(m, "reference_receipt_no"),
                    "Misc cost " + str(m, "cost_id")));
        }
        for (Map<String, Object> po : c.rows("Purchase_Orders")) {
            double amt = num(po, "deposit_paid") + num(po, "balance_paid");
            if (amt <= 0) continue;
            all.add(pay(str(po, "po_date"), str(po, "supplier"), "Supplier", GREEN, "Purchase order " + str(po, "po_no"), amt, "", "",
                    "Purchase order " + str(po, "po_no")));
        }
        for (Map<String, Object> l : c.rows("Loan_Payments")) {
            double amt = num(l, "amount_paid");
            if (amt <= 0) continue;
            all.add(pay(str(l, "date_paid"), str(l, "lender"), "Lender", GREEN, "Loan repayment " + str(l, "loan_id"), amt,
                    str(l, "payment_method"), str(l, "reference"), "Loan payment " + str(l, "payment_id")));
        }
        // Automobile
        for (Map<String, Object> m : c.rows("Auto_Marketer_Payments")) {
            double amt = num(m, "amount");
            if (amt <= 0) continue;
            all.add(pay(str(m, "date_paid"), str(m, "marketer"), "Marketer", AUTO,
                    str(m, "referral_no").isEmpty() ? "Referral" : "Referral " + str(m, "referral_no"), amt,
                    str(m, "payment_method"), str(m, "reference"), "Marketer payment " + str(m, "payment_no")));
        }
        for (Map<String, Object> s : c.rows("Auto_Supplier_Payments")) {
            double amt = num(s, "amount");
            if (amt <= 0) continue;
            all.add(pay(str(s, "payment_date"), str(s, "supplier_name"), "Supplier", AUTO,
                    str(s, "what_for") + (str(s, "car_id").isEmpty() ? "" : " (" + str(s, "car_id") + ")"), amt,
                    str(s, "payment_method"), str(s, "reference_receipt"), "Voucher " + str(s, "voucher_no")));
        }
        for (Map<String, Object> s : c.rows("Auto_Client_Payments")) {
            double amt = num(s, "amount_paid_to_client");
            if (amt <= 0) continue;
            all.add(pay(str(s, "date_paid"), str(s, "client_owner"), "Fleet client", AUTO,
                    "Share for " + str(s, "for_month") + (str(s, "fleet_car_id").isEmpty() ? "" : " (" + str(s, "fleet_car_id") + ")"), amt,
                    str(s, "payment_method"), str(s, "reference"), "Voucher " + str(s, "voucher_no")));
        }
        for (Map<String, Object> e : c.rows("Auto_Expenses")) {
            double amt = num(e, "amount");
            if (amt <= 0) continue;
            all.add(pay(str(e, "date"), "(Expense) " + str(e, "category"), "Expense", AUTO,
                    str(e, "description").isEmpty() ? str(e, "category") : str(e, "description"), amt,
                    str(e, "paid_from_method"), str(e, "receipt_ref"), "Automobile expense"));
        }
        for (Map<String, Object> l : c.rows("Auto_Repayments")) {
            double amt = num(l, "amount_paid");
            if (amt <= 0) continue;
            all.add(pay(str(l, "payment_date"), "Loan " + str(l, "loan_id"), "Lender", AUTO, "Loan repayment", amt,
                    str(l, "payment_method"), str(l, "reference"), "Loan " + str(l, "loan_id")));
        }
        for (Map<String, Object> l : c.rows("Auto_Client_Loans")) {
            // money the company paid out for a fleet client (repairs, insurance, papers, cash advance); the client pays it back
            double amt = num(l, "amount");
            if (amt <= 0) continue;
            String to = str(l, "paid_by_company_to");
            all.add(pay(str(l, "date_given"), to.isEmpty() ? str(l, "client") : to, "Paid for fleet client", AUTO,
                    (str(l, "purpose").isEmpty() ? "Payment" : str(l, "purpose")) + " for " + str(l, "client")
                            + (str(l, "fleet_car_id").isEmpty() ? "" : " (" + str(l, "fleet_car_id") + ")"), amt,
                    "", "", "Payment on client's behalf " + str(l, "loan_no")));
        }
        // company level
        for (Map<String, Object> e : c.rows("Company_Entries")) {
            double amt = num(e, "total_incl_vat");
            if (amt <= 0 || !str(e, "type").toLowerCase(Locale.ROOT).contains("expense")) continue;
            all.add(pay(str(e, "date"), "(Company) " + str(e, "category"), "Expense", COMPANY,
                    str(e, "description").isEmpty() ? str(e, "category") : str(e, "description"), amt,
                    str(e, "paid_received_via"), str(e, "reference"), "Company entry " + str(e, "entry_no")));
        }
        for (Map<String, Object> f : c.rows("Company_Fixed_Assets")) {
            double amt = num(f, "cost");
            if (amt <= 0) continue;
            String biz = str(f, "business");
            all.add(pay(str(f, "date_acquired"), "(Asset) " + str(f, "description"), "Asset bought",
                    biz.isEmpty() ? COMPANY : biz, str(f, "description"), amt, "", "", "Fixed asset " + str(f, "asset_no")));
        }
        for (Map<String, Object> t : c.rows("Company_VAT_Payments")) {
            double amt = num(t, "amount_paid");
            if (amt <= 0) continue;
            all.add(pay(str(t, "date_paid"), "Tax office (VAT)", "Tax", COMPANY, "VAT for " + str(t, "vat_month"), amt, "",
                    str(t, "receipt_ref"), "VAT payment " + str(t, "payment_no")));
        }
        for (Map<String, Object> t : c.rows("Company_Tax_Payments")) {
            double amt = num(t, "amount_paid");
            if (amt <= 0) continue;
            all.add(pay(str(t, "date_paid"), "Tax office (company tax)", "Tax", COMPANY, "Company tax " + str(t, "tax_year"), amt, "",
                    str(t, "receipt_ref"), "Tax payment " + str(t, "payment_no")));
        }

        return all;
    }

    /** The total paid out in a period ("2026-12" for a month), as Who we paid adds it up. */
    static double total(OpsReports.Ctx c, String period, boolean payroll, boolean techFees) {
        double t = 0;
        for (Map<String, Object> r : payments(c, payroll, techFees)) if (String.valueOf(r.get("date")).startsWith(period)) t += (double) r.get("amount");
        return t;
    }

    /** The same, by type (Marketer, Technician, Expense, Supplier and so on), largest first. */
    static List<Map<String, Object>> byType(OpsReports.Ctx c, String period, boolean payroll, boolean techFees) {
        Map<String, Double> m = new TreeMap<>();
        for (Map<String, Object> r : payments(c, payroll, techFees))
            if (String.valueOf(r.get("date")).startsWith(period)) m.merge(String.valueOf(r.get("type")), (double) r.get("amount"), Double::sum);
        List<Map<String, Object>> out = new ArrayList<>();
        m.forEach((k, v) -> { Map<String, Object> x = new LinkedHashMap<>(); x.put("type", k); x.put("total", v); out.add(x); });
        out.sort(Comparator.comparingDouble((Map<String, Object> x) -> (double) x.get("total")).reversed());
        return out;
    }

    private static Map<String, Object> pay(String date, String payee, String type, String business, String what, double amount,
                                           String method, String ref, String record) {
        String d = date == null ? "" : date.length() > 10 ? date.substring(0, 10) : date;
        return row("date", d, "payee", payee.isBlank() ? "(Not named)" : payee.trim(), "type", type, "business", business,
                "what_for", what == null ? "" : what.trim(), "amount", amount, "method", method, "reference", ref, "record", record.trim());
    }
}
