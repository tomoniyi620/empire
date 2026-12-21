package com.empire.investments.ops;

import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * A fleet client's (car owner's) monthly statement: what the vendors paid for their cars, the management
 * fee, deductions, loan repayments and payments made to them, with the balance owed to them; and each of
 * their client loans with its balance. Works on rows already calculated by AutoCalculator.
 */
final class ClientStatement {

    private ClientStatement() {}

    static final class Result {
        final List<Map<String, Object>> cars = new ArrayList<>();
        final List<Map<String, Object>> collections = new ArrayList<>();
        final List<Map<String, Object>> payments = new ArrayList<>();
        final List<Map<String, Object>> loans = new ArrayList<>();
        final List<Map<String, Object>> loanRepayments = new ArrayList<>();
        double opening, shares, fees, deductions, loanDeductions, paid, closing;
        double loanOpening, loanNew, loanRepaid, loanClosing;
        boolean activity;
    }

    private static boolean eq(Object a, Object b) {
        return String.valueOf(a == null ? "" : a).trim().equalsIgnoreCase(String.valueOf(b == null ? "" : b).trim());
    }

    /**
     * The month a payment is for. "For Month" may be a date, "Nov 2026" or just "Nov" (the workbook's way): a bare
     * month name is the latest such month on or before the payment date. Blank means the payment date's month.
     */
    static YearMonth forMonth(Map<String, Object> r, String forKey, String dateKey) {
        String s = str(r, forKey);
        LocalDate paid = date(r, dateKey);
        if (s.length() >= 10 && s.charAt(4) == '-') {
            try { return YearMonth.from(LocalDate.parse(s.substring(0, 10))); } catch (Exception ignored) { }
        }
        if (!s.isEmpty()) {
            String[] w = s.split("[\\s\\-/,]+");
            Month m = null;
            for (Month x : Month.values())
                if (w[0].length() >= 3 && x.getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ROOT)
                        .startsWith(w[0].toLowerCase(Locale.ROOT).substring(0, 3))) m = x;
            if (m != null) {
                if (w.length > 1 && w[1].matches("\\d{4}")) return YearMonth.of(Integer.parseInt(w[1]), m);
                LocalDate ref = paid == null ? LocalDate.now() : paid;
                YearMonth ym = YearMonth.of(ref.getYear(), m);
                return ym.isAfter(YearMonth.from(ref)) ? ym.minusYears(1) : ym;
            }
        }
        return paid == null ? null : YearMonth.from(paid);
    }

    static Result compute(Map<String, List<Map<String, Object>>> d, String client, YearMonth month) {
        Result r = new Result();
        Set<String> cars = new HashSet<>();
        for (Map<String, Object> f : d.getOrDefault("Auto_Fleet_Cars", List.of())) {
            if (!eq(f.get("client_car_owner"), client) || !has(f, "fleet_car_id")) continue;
            cars.add(str(f, "fleet_car_id").toLowerCase(Locale.ROOT));
            r.cars.add(f);
        }
        // money collected for the client's cars, and what was settled with them
        for (Map<String, Object> p : d.getOrDefault("Auto_Vendor_Payments", List.of())) {
            if (!cars.contains(str(p, "fleet_car_id").toLowerCase(Locale.ROOT))) continue;
            YearMonth ym = forMonth(p, "for_month", "date_received");
            if (ym == null || ym.isAfter(month)) continue;
            if (ym.isBefore(month)) { r.opening += num(p, "client_share"); continue; }
            r.collections.add(p);
            r.shares += num(p, "client_share");
            r.fees += num(p, "mgmt_fee") + num(p, "vat_on_fee");
        }
        for (Map<String, Object> p : d.getOrDefault("Auto_Client_Payments", List.of())) {
            if (!cars.contains(str(p, "fleet_car_id").toLowerCase(Locale.ROOT))) continue;
            YearMonth ym = forMonth(p, "for_month", "date_paid");
            if (ym == null || ym.isAfter(month)) continue;
            double settled = num(p, "deductions") + num(p, "loan_repayment") + num(p, "amount_paid_to_client");
            if (ym.isBefore(month)) { r.opening -= settled; continue; }
            r.payments.add(p);
            r.deductions += num(p, "deductions");
            r.loanDeductions += num(p, "loan_repayment");
            r.paid += num(p, "amount_paid_to_client");
        }
        r.closing = r.opening + r.shares - r.deductions - r.loanDeductions - r.paid;

        // client loans: opening balance, new this month, repaid this month, closing balance
        LocalDate start = month.atDay(1), end = month.atEndOfMonth();
        Map<String, Double> repaidBefore = new HashMap<>(), repaidIn = new HashMap<>();
        for (Map<String, Object> p : d.getOrDefault("Auto_Client_Payments", List.of())) {
            if (!has(p, "loan_no") || num(p, "loan_repayment") == 0) continue;
            YearMonth ym = forMonth(p, "for_month", "date_paid");
            if (ym == null || ym.isAfter(month)) continue;
            String k = str(p, "loan_no").toLowerCase(Locale.ROOT);
            if (ym.isBefore(month)) repaidBefore.merge(k, num(p, "loan_repayment"), Double::sum);
            else {
                repaidIn.merge(k, num(p, "loan_repayment"), Double::sum);
                r.loanRepayments.add(row("date", str(p, "date_paid"), "loan_no", str(p, "loan_no"), "how", "Deducted from monthly share",
                        "amount", num(p, "loan_repayment"), "reference", str(p, "reference")));
            }
        }
        for (Map<String, Object> p : d.getOrDefault("Auto_Client_Loan_Repayments", List.of())) {
            LocalDate dt = date(p, "date_paid");
            if (dt == null || dt.isAfter(end) || !has(p, "loan_no")) continue;
            String k = str(p, "loan_no").toLowerCase(Locale.ROOT);
            if (dt.isBefore(start)) repaidBefore.merge(k, num(p, "amount"), Double::sum);
            else {
                repaidIn.merge(k, num(p, "amount"), Double::sum);
                r.loanRepayments.add(row("date", str(p, "date_paid"), "loan_no", str(p, "loan_no"),
                        "how", "Paid directly" + (has(p, "payment_method") ? " (" + str(p, "payment_method") + ")" : ""),
                        "amount", num(p, "amount"), "reference", str(p, "reference")));
            }
        }
        for (Map<String, Object> l : d.getOrDefault("Auto_Client_Loans", List.of())) {
            if (!eq(l.get("client"), client) || !has(l, "loan_no")) continue;
            LocalDate given = date(l, "date_given");
            if (given == null || given.isAfter(end)) continue;
            String k = str(l, "loan_no").toLowerCase(Locale.ROOT);
            double total = num(l, "total_due");
            double open = (given.isBefore(start) ? total : 0) - repaidBefore.getOrDefault(k, 0d);
            double fresh = given.isBefore(start) ? 0 : total, back = repaidIn.getOrDefault(k, 0d);
            double close = open + fresh - back;
            if (Math.abs(open) < 0.005 && fresh == 0 && back == 0) continue;   // settled before this month
            r.loans.add(row("loan_no", str(l, "loan_no"), "date_given", str(l, "date_given"), "purpose", str(l, "purpose"),
                    "fleet_car_id", str(l, "fleet_car_id"), "description", str(l, "description"), "opening", open, "new", fresh,
                    "repaid", back, "closing", close, "instalment", num(l, "monthly_instalment"), "status", str(l, "status")));
            r.loanOpening += open; r.loanNew += fresh; r.loanRepaid += back; r.loanClosing += close;
        }
        r.activity = !r.collections.isEmpty() || !r.payments.isEmpty() || !r.loans.isEmpty()
                || Math.abs(r.opening) >= 0.005 || !r.loanRepayments.isEmpty();
        return r;
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }
}
