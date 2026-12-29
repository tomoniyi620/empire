package com.empire.investments.ops;

import java.util.Map;

import static com.empire.investments.ops.OpsCalculator.num;
import static com.empire.investments.ops.OpsCalculator.str;

/**
 * What kind of payment an amount is, from the sale it pays: the whole balance (or the full price) is a full payment,
 * the VAT alone is VAT, the deposit with its VAT is "Deposit + VAT", and anything less is a deposit, or an instalment
 * once a financed sale's deposit is paid.
 */
public final class PaymentKind {
    private PaymentKind() {}

    /** Close enough to be the same figure: within ₦1, or 0.5% for large amounts typed from a slip. */
    static boolean same(double a, double b) {
        return b > 0 && Math.abs(a - b) <= Math.max(1, b * 0.005);
    }

    public static String guess(Map<String, Object> sale, double amount) {
        if (sale == null || amount <= 0) return "";
        double total = num(sale, "total_payable_by_customer_incl_vat");
        if (total <= 0) total = num(sale, "total_incl_vat");
        double paid = Math.max(0, num(sale, "paid_to_date"));
        double balance = has(sale, "balance_outstanding") ? num(sale, "balance_outstanding") : total - paid;
        boolean financed = "Financed".equalsIgnoreCase(str(sale, "sale_type"));
        // the SolarCare plan is paid with the deposit (financed) or the full price (cash), so it counts as part of "Deposit + VAT"
        double vat = num(sale, "vat"), deposit = num(sale, "deposit_excl_vat") + num(sale, "solarcare_with_deposit_incl_vat");
        boolean depositDone = financed && deposit + vat > 0 && paid + 1 >= deposit + vat;

        if (same(amount, balance) || same(amount, total) || amount > balance && balance > 0) return "Full payment";
        if (!depositDone && same(amount, deposit + vat)) return "Deposit + VAT";
        if (same(amount, vat)) return "VAT";
        if (depositDone) return "Instalment";
        return "Deposit";
    }

    private static boolean has(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v != null && !String.valueOf(v).isBlank();
    }
}
