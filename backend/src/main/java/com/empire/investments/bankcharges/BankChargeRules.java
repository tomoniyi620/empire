package com.empire.investments.bankcharges;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * What a bank takes on one outgoing transfer (Nigeria, sender pays):
 * CBN electronic transfer fee (tiered, flat), VAT on that fee, ₦50 stamp duty on transfers of ₦10,000 or more
 * (not on salaries), and the Cybersecurity Levy when it is turned on. All figures come from Settings.
 */
public record BankChargeRules(double tier1Max, double fee1, double tier2Max, double fee2, double fee3,
                              double vatRate, double stamp, double stampFrom, boolean levyOn, double levyPct) {

    public static final BankChargeRules DEFAULT = new BankChargeRules(5000, 10, 50000, 25, 50, 0.075, 50, 10000, false, 0.005);

    public static BankChargeRules from(JsonNode s) {
        BankChargeRules d = DEFAULT;
        return new BankChargeRules(
                s.path("bankFeeTier1Max").asDouble(d.tier1Max), s.path("bankFee1").asDouble(d.fee1),
                s.path("bankFeeTier2Max").asDouble(d.tier2Max), s.path("bankFee2").asDouble(d.fee2),
                s.path("bankFee3").asDouble(d.fee3), s.path("bankFeeVatRate").asDouble(d.vatRate),
                s.path("stampDuty").asDouble(d.stamp), s.path("stampDutyFrom").asDouble(d.stampFrom),
                "yes".equalsIgnoreCase(s.path("cyberLevy").asText("No")), s.path("cyberLevyPct").asDouble(d.levyPct));
    }

    public record Charge(double fee, double vat, double stamp, double levy) {
        public double total() { return fee + vat + stamp + levy; }
    }

    /** The charges on one transfer; {@code salary}: no stamp duty. */
    public Charge on(double amount, boolean salary) {
        if (amount <= 0) return new Charge(0, 0, 0, 0);
        double fee = amount <= tier1Max ? fee1 : amount <= tier2Max ? fee2 : fee3;
        double vat = round2(fee * vatRate);
        double st = !salary && amount >= stampFrom ? stamp : 0;
        double lv = levyOn ? round2(amount * levyPct) : 0;
        return new Charge(fee, vat, st, lv);
    }

    static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
}
