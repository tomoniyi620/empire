package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Works out the calculated (grey) columns of the operations workbook from the typed-in values,
 * following the workbook formulas. Rows are plain maps keyed by the column keys in ops-schema.json.
 * Everything is recalculated on each read, so totals, balances and statuses are always current.
 */
public class OpsCalculator {

    private final Map<String, List<Map<String, Object>>> d;
    private final JsonNode settings;
    private final JsonNode packages;
    private final LocalDate today;

    /** Cash price, maintenance fee and BOM column key for each package name. */
    private final Map<String, Double> packagePrice = new HashMap<>();
    /** The logistics and delivery line every purchase order carries: an estimate until the actual cost is typed. */
    static final String LOGISTICS_CODE = "SVC-PODEL";

    /** The logistics and delivery estimate for a purchase order with this much goods (excl. VAT), to the nearest ₦5,000. */
    double logisticsEstimate(double goods) {
        double lo = setting("logisticsMin", 25_000), hi = setting("logisticsMax", 300_000);
        double small = setting("logisticsSmallUpTo", 2_000_000), large = setting("logisticsLargeFrom", 30_000_000);
        double f = large <= small ? (goods >= large ? 1 : 0) : Math.max(0, Math.min(1, (goods - small) / (large - small)));
        return Math.round((lo + f * (hi - lo)) / 5_000.0) * 5_000.0;
    }

    /** "2382 x 1134 x 30" (or with × or *) in millimetres, else null. */
    static double[] sizeMm(String s) {
        if (s == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*[x×X*]\\s*(\\d+(?:\\.\\d+)?)\\s*[x×X*]\\s*(\\d+(?:\\.\\d+)?)").matcher(s);
        return m.find() ? new double[]{Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3))} : null;
    }

    static boolean isMercyView(String supplier) {
        return supplier != null && supplier.toLowerCase(Locale.ROOT).replace(" ", "").contains("mercyview");
    }
    /** Cost plus the markup, before rounding and before any approved price change. */
    private final Map<String, Double> basePrice = new HashMap<>();
    private final Map<Long, Double> factorCache = new HashMap<>();
    private final Map<String, Double> packageMaint = new HashMap<>();
    private final Map<String, Double> packageCost = new HashMap<>();

    public OpsCalculator(Map<String, List<Map<String, Object>>> data, JsonNode settings, JsonNode packages, LocalDate today) {
        this.d = data;
        this.settings = settings;
        this.packages = packages;
        this.today = today;
    }

    // ------------------------------------------------------------------ helpers

    private List<Map<String, Object>> rows(String sheet) {
        return d.computeIfAbsent(sheet, k -> new ArrayList<>());
    }

    static String str(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    static boolean has(Map<String, Object> m, String k) {
        return !str(m, k).isEmpty();
    }

    /** VAT a super admin typed in "VAT override" replaces the worked-out VAT (0 means no VAT). */
    static double vatOverride(Map<String, Object> r, double computed) {
        return has(r, "vat_override") ? num(r, "vat_override") : computed;
    }

    public static double num(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) return 0;
        if (v instanceof Number n) return n.doubleValue();
        String s = String.valueOf(v).replace(",", "").replace("₦", "").trim();
        if (s.isEmpty()) return 0;
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static LocalDate date(Map<String, Object> m, String k) {
        String s = str(m, k);
        if (s.length() < 10) return null;
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }

    private double setting(String k, double dflt) {
        JsonNode n = settings.get(k);
        if (n == null || n.isNull()) return dflt;
        if (n.isNumber()) return n.asDouble();
        try {
            return Double.parseDouble(n.asText());
        } catch (NumberFormatException e) {
            return dflt;
        }
    }

    /** VAT on solar equipment and installation for a document dated d: none while "VAT suspended" is on (Nigeria Tax Act 2025,
     *  renewable energy equipment) for documents dated on or after its start date. Maintenance and extended warranty keep VAT. */
    private double equipVat(double vat, LocalDate d) {
        return vatSuspendedOn(settings, d) ? 0 : vat;
    }

    public static boolean vatSuspendedOn(JsonNode settings, LocalDate d) {
        if (settings == null || !"yes".equalsIgnoreCase(settings.path("vatSuspended").asText())) return false;
        String from = settings.path("vatSuspendedFrom").asText("").trim();
        if (from.isEmpty() || d == null) return true;
        try { return !d.isBefore(LocalDate.parse(from.length() > 10 ? from.substring(0, 10) : from)); } catch (Exception e) { return true; }
    }

    /** Lines that always carry VAT, suspended or not: yearly maintenance and the extended warranty (Solarcare). */
    static boolean alwaysVat(Map<String, Object> line, String desc) {
        return has(line, "warranty_plan") || has(line, "extended_warranty_no_optional")
                || desc.matches("(?is).*(maintenance|warranty|solarcare|tech support).*");
    }

    private boolean settingYes(String k) {
        JsonNode n = settings.get(k);
        return n != null && "yes".equalsIgnoreCase(n.asText());
    }

    /** A quotation line that gives a discount: item DISC, or no item and a description starting "Discount". */
    static boolean isDiscountLine(Map<String, Object> r) {
        String code = str(r, "item_code_optional");
        if (!code.isEmpty()) return "DISC".equalsIgnoreCase(code);
        return str(r, "description_overrides_item_name").toLowerCase(Locale.ROOT).startsWith("discount");
    }

    /** The discount % on a line as a fraction: "10%" is kept as 0.1, a plain 10 means 10%. */
    static double discountPercent(Map<String, Object> r) {
        double p = Math.abs(num(r, "discount_percent"));
        return Math.min(1, p > 1 ? p / 100 : p);
    }

    static double round0(double v) {
        return BigDecimal.valueOf(v).setScale(0, RoundingMode.HALF_UP).doubleValue();
    }

    static double round2(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** Excel PMT(rate, n, -pv): the level payment that repays pv over n periods. */
    static double pmt(double ratePerPeriod, int n, double pv) {
        if (n <= 0) return 0;
        if (ratePerPeriod == 0) return pv / n;
        double f = Math.pow(1 + ratePerPeriod, n);
        return pv * ratePerPeriod * f / (f - 1);
    }

    /** Excel MATCH ignores letter case, so lookups do too. */
    static final double YARD_M = 0.9144;

    /** A supplier price given per yard ("10mm DC Wire ... / yard"). */
    static boolean perYard(Map<String, Object> supplierPrice) {
        return (str(supplierPrice, "supplier_description") + " " + str(supplierPrice, "notes")).toLowerCase(Locale.ROOT).matches(".*(/\\s*yard|per\\s+yard|\\byards?\\b|\\byd\\b).*");
    }

    static final class CiMap<V> extends HashMap<String, V> {
        @Override
        public V get(Object k) { return super.get(k == null ? null : String.valueOf(k).toLowerCase(Locale.ROOT)); }
        @Override
        public V put(String k, V v) { return super.put(k == null ? null : k.toLowerCase(Locale.ROOT), v); }
        @Override
        public V putIfAbsent(String k, V v) { return super.putIfAbsent(k == null ? null : k.toLowerCase(Locale.ROOT), v); }
        @Override
        public V getOrDefault(Object k, V d) { V v = get(k); return v == null ? d : v; }
        @Override
        public boolean containsKey(Object k) { return super.containsKey(k == null ? null : String.valueOf(k).toLowerCase(Locale.ROOT)); }
        @Override
        public V computeIfAbsent(String k, java.util.function.Function<? super String, ? extends V> f) {
            return super.computeIfAbsent(k == null ? null : k.toLowerCase(Locale.ROOT), f);
        }
    }

    private Map<String, Map<String, Object>> index(String sheet, String key) {
        Map<String, Map<String, Object>> m = new CiMap<>();
        for (Map<String, Object> r : rows(sheet)) {
            String k = str(r, key);
            if (!k.isEmpty()) m.putIfAbsent(k, r);
        }
        return m;
    }

    private Map<String, List<Map<String, Object>>> group(String sheet, String key) {
        Map<String, List<Map<String, Object>>> m = new CiMap<>();
        for (Map<String, Object> r : rows(sheet)) {
            if ("Payments".equals(sheet) && voided(r)) continue; // rejected and reversed payments never count
            String k = str(r, key);
            if (!k.isEmpty()) m.computeIfAbsent(k, x -> new ArrayList<>()).add(r);
        }
        return m;
    }

    private static Object lookup(Map<String, Map<String, Object>> idx, String key, String field) {
        Map<String, Object> r = idx.get(key);
        return r == null ? null : r.get(field);
    }

    private static String lookupStr(Map<String, Map<String, Object>> idx, String key, String field) {
        Object v = lookup(idx, key, field);
        return v == null ? "" : String.valueOf(v);
    }

    private static double sum(List<Map<String, Object>> list, String field) {
        double s = 0;
        if (list != null) for (Map<String, Object> r : list) s += num(r, field);
        return s;
    }

    private static void put(Map<String, Object> r, String k, Object v) {
        if (v instanceof Double dv && (dv.isNaN() || dv.isInfinite())) v = 0d;
        r.put(k, v);
    }

    private static String iso(LocalDate dt) {
        return dt == null ? "" : dt.toString();
    }

    /** Referral earned on a referrer's all-time sales total x: each rate applies only to the part in its band. */
    static double tieredReferral(double x, double pct1, double from2, double pct2, double from3, double pct3) {
        if (x <= 0) return 0;
        return pct1 * Math.min(x, from2)
                + pct2 * Math.max(0, Math.min(x, from3) - from2)
                + pct3 * Math.max(0, x - from3);
    }

    /**
     * Referral commission (marketers) or bonus (employees). Each referrer's sales, oldest first and cancelled ones left out,
     * add up to an all-time total; a sale earns the tiered amount for the part of that total it adds. It is earned as
     * Empire is paid: the share of the customer's total payable received so far (deposit, VAT, instalments).
     */
    private void referralTiers(String byCol, String fullCol, String soFarCol) {
        double p1 = setting("referralPct", 0.01), from2 = setting("referralTier2From", 20_000_000), p2 = setting("referralPct2", 0.02);
        double from3 = setting("referralTier3From", 50_000_000), p3 = setting("referralPct3", 0.03);
        if (from3 < from2) from3 = from2;
        Map<String, List<Map<String, Object>>> byReferrer = new CiMap<>();
        for (Map<String, Object> r : rows("Sales")) {
            put(r, fullCol, 0d);
            put(r, soFarCol, 0d);
            if (has(r, byCol) && !"Cancelled".equalsIgnoreCase(str(r, "status")))
                byReferrer.computeIfAbsent(str(r, byCol), k -> new ArrayList<>()).add(r);
        }
        for (List<Map<String, Object>> list : byReferrer.values()) {
            list.sort(Comparator.comparing((Map<String, Object> r) -> iso(date(r, "sale_date")).isEmpty() ? "9999" : iso(date(r, "sale_date")))
                    .thenComparingDouble(r -> num(r, "_row")));
            double total = 0;
            for (Map<String, Object> r : list) {
                double net = Math.max(0, num(r, "net_price_excl_vat"));
                double full = round0(tieredReferral(total + net, p1, from2, p2, from3, p3) - tieredReferral(total, p1, from2, p2, from3, p3));
                total += net;
                double payable = num(r, "total_payable_by_customer_incl_vat");
                double share = payable <= 0 ? 0 : Math.min(1, Math.max(0, num(r, "paid_to_date")) / payable);
                put(r, fullCol, full);
                put(r, soFarCol, round0(full * share));
            }
        }
    }

    /**
     * Marketer-recruits-marketer override: when the marketer who referred a sale was brought in by another marketer
     * (Marketers recruited_by), that marketer earns marketerOverridePct (default 0.25%) of the sale's price excl. VAT,
     * on top of the referrer's own commission, earned as the customer pays (the same paid share as the commission).
     * One level only, and never to the referrer themselves.
     */
    private void recruiterOverride() {
        double pct = Math.max(0, setting("marketerOverridePct", 0.0025));
        Map<String, Map<String, Object>> marketers = index("Marketers", "name");
        for (Map<String, Object> r : rows("Sales")) {
            String by = str(r, "referred_by_marketer");
            String up = by.isEmpty() ? "" : lookupStr(marketers, by, "recruited_by");
            boolean on = !up.isEmpty() && !up.equalsIgnoreCase(by) && pct > 0 && !"Cancelled".equalsIgnoreCase(str(r, "status"));
            double full = on ? round0(Math.max(0, num(r, "net_price_excl_vat")) * pct) : 0;
            double payable = num(r, "total_payable_by_customer_incl_vat");
            double share = payable <= 0 ? 0 : Math.min(1, Math.max(0, num(r, "paid_to_date")) / payable);
            put(r, "override_marketer", on ? up : "");
            put(r, "override_commission", full);
            put(r, "override_earned_so_far", round0(full * share));
        }
    }

    /** A Referral Payments row for an override on a recruit's sale (payment_for Override), not the marketer's own commission. */
    static boolean isOverride(Map<String, Object> r) {
        return "Override".equalsIgnoreCase(str(r, "payment_for"));
    }

    /** A Referral Payments row for a bonus (payment_for Bonus): owed to the marketer, but not commission on a sale. */
    static boolean isBonus(Map<String, Object> r) {
        return "Bonus".equalsIgnoreCase(str(r, "payment_for"));
    }

    /**
     * Solarcare extended warranty price excl. VAT, as the workbook's Extended_Warranty column K reads Warranty_Rates.
     * A standard package with no typed covered value uses its own rates (Annual = year-1 premium; Prepaid 5 or 10 years);
     * anything else is covered value / 1m x the benchmark for the term, rounded up to the nearest ewRounding.
     * Returns null when the plan or term is missing or the term is not 1-10.
     */
    /** The SolarCare plans on a sale, priced as the Extended_Warranty tab prices them, plus VAT. */
    private double solarcareInclVat(List<Map<String, Object>> plans, String pkg, double saleNet, double vat) {
        double total = 0;
        for (Map<String, Object> e : plans) {
            String plan = str(e, "plan_type");
            int years = "Annual".equalsIgnoreCase(plan) ? 1 : (int) num(e, "prepaid_term_years_1_10");
            double covered = has(e, "covered_value_override") ? num(e, "covered_value_override") : saleNet;
            Double rate = warrantyPrice(settings, pkg, covered, has(e, "covered_value_override"), plan, years);
            double price = has(e, "price_override_excl_vat") ? num(e, "price_override_excl_vat") : rate == null ? 0 : rate;
            total += price + round0(price * vat);
        }
        return round0(total);
    }

    static Double warrantyPrice(JsonNode settings, String pkg, double coveredValue, boolean valueTyped, String plan, int years) {
        boolean annual = "Annual".equalsIgnoreCase(plan);
        if (!annual && !"Prepaid".equalsIgnoreCase(plan)) return null;
        if (annual) years = 1;
        if (years < 1 || years > 10) return null;
        JsonNode rates = null;
        JsonNode all = settings.path("ewPackageRates");
        if (pkg != null && !pkg.isBlank()) for (Iterator<String> it = all.fieldNames(); it.hasNext(); ) {
            String name = it.next();
            if (name.equalsIgnoreCase(pkg.trim())) { rates = all.get(name); break; }
        }
        if (rates != null && !valueTyped) {
            if (annual) return rates.path("annual").asDouble();
            if (years == 5) return rates.path("prepaid5").asDouble();
            if (years == 10) return rates.path("prepaid10").asDouble();
        }
        double step = settings.path("ewRounding").asDouble(100);
        if (step <= 0) step = 1;
        double perMillion = annual ? settings.path("ewAnnualPerMillion").asDouble(10000)
                : settings.path("ewPrepaidPerMillion").path(years - 1).asDouble(0);
        double units = BigDecimal.valueOf(coveredValue / 1_000_000 * perMillion / step).setScale(6, RoundingMode.HALF_UP).doubleValue();
        return Math.ceil(units) * step;
    }

    static String warrantyDescription(String plan, Object years, String pkg, String ewNo) {
        String term = years == null ? "" : String.valueOf(years).trim();
        if (term.endsWith(".0")) term = term.substring(0, term.length() - 2);
        return "Solarcare extended warranty: " + ("Annual".equalsIgnoreCase(plan) ? "annual plan (year 1)"
                : (term.isEmpty() ? "prepaid plan" : term + "-year prepaid plan"))
                + (pkg == null || pkg.isEmpty() ? "" : " - " + pkg) + (ewNo == null || ewNo.isEmpty() ? "" : " (" + ewNo + ")");
    }

    // ------------------------------------------------------------------ run

    public void run() {
        double vat = setting("vatRate", 0.075);
        Map<String, Map<String, Object>> items = index("Items", "item_code");

        // Package_BOM: item details and package prices (cost + markup, rounded)
        for (Map<String, Object> r : rows("Package_BOM")) {
            String code = str(r, "item_code");
            put(r, "description", lookupStr(items, code, "description"));
            put(r, "category", lookupStr(items, code, "category"));
            put(r, "capacity", lookup(items, code, "capacity_w_kva_kwh"));
            put(r, "unit_cost", num(items.getOrDefault(code, Map.of()), "standard_unit_cost"));
        }
        double markup = setting("markup", 0.2), rounding = setting("priceRounding", 1000);
        for (JsonNode p : packages) {
            String bomKey = p.get("bomKey").asText();
            double equip = 0;
            for (Map<String, Object> r : rows("Package_BOM")) equip += num(r, "unit_cost") * num(r, bomKey);
            double total = equip + p.path("installCost").asDouble(0);
            basePrice.put(p.get("name").asText(), total * (1 + markup));
            packagePrice.put(p.get("name").asText(), priceOn(p.get("name").asText(), today));
            packageMaint.put(p.get("name").asText(), p.path("maintFee").asDouble(0));
            packageCost.put(p.get("name").asText(), total);
        }

        Map<String, Map<String, Object>> customersByName = index("Customers", "full_name");
        Map<String, List<Map<String, Object>>> paymentsBySale = group("Payments", "sale_id");
        Map<String, List<Map<String, Object>>> paymentsByInvoice = group("Payments", "invoice_no");

        // Leads: estimated value
        for (Map<String, Object> r : rows("Leads")) {
            double est = has(r, "est_value_override_excl_vat") ? num(r, "est_value_override_excl_vat")
                    : priceOn(str(r, "package_interest"), date(r, "date_received"));
            put(r, "est_value_used", est);
        }

        // Sales
        double minDep = setting("minDeposit", 0.6), apr = setting("apr", 0.25);
        int stdTerm = (int) setting("termMonths", 12);
        boolean maintInLoan = settingYes("maintInLoan");
        Map<String, Map<String, Object>> leadsBySale = index("Leads", "converted_sale_id");
        Map<String, Map<String, Object>> quotesBySale = index("Quotations", "sale_id_when_accepted");
        Map<String, Map<String, Object>> woBySale = index("Work_Orders", "sale_id");
        Map<String, List<Map<String, Object>>> ewBySale = group("Extended_Warranty", "sale_id");
        for (Map<String, Object> r : rows("Sales")) {
            String cust = str(r, "customer");
            put(r, "customer_id", lookupStr(customersByName, cust, "customer_id"));
            boolean financed = "Financed".equalsIgnoreCase(str(r, "sale_type"));
            double base = has(r, "price_override_excl_vat") ? num(r, "price_override_excl_vat")
                    : priceOn(str(r, "package"), priceDay(r));
            double net = base - num(r, "discount");
            // VAT typed on the sale wins, except the full-rate figure the form saved back while the equipment is VAT-suspended
            // (the sale form sends every field, so a sale opened and saved kept the old VAT after "VAT suspended" was turned on)
            boolean savedFullRate = has(r, "vat") && vatSuspendedOn(settings, date(r, "sale_date")) && net != 0
                    && Math.abs(num(r, "vat") - round0(net * vat)) <= 1;
            if (savedFullRate) r.remove("vat");
            double saleVat = has(r, "vat") ? num(r, "vat") : round0(net * equipVat(vat, date(r, "sale_date")));
            if (!has(r, "vat")) put(r, "vat", saleVat);
            put(r, "net_price_excl_vat", net);
            put(r, "total_incl_vat", net + saleVat);
            double depPct = has(r, "deposit_override") ? num(r, "deposit_override") : minDep;
            double deposit = financed ? net * depPct : net;
            put(r, "deposit_excl_vat", deposit);
            // yearly maintenance: in the loan for a financed sale; optional for a cash sale (only when chosen)
            double maint = maintenanceChosen(r, financed) ? (has(r, "maintenance_fee_override") ? num(r, "maintenance_fee_override")
                    : packageMaint.getOrDefault(str(r, "package"), 0d)) : 0;
            put(r, "yearly_maintenance_fee", maint);
            double maintAdded = financed && maintInLoan ? maint : 0;
            put(r, "maintenance_added_to_loan", maintAdded);
            // further years prepaid at the same fee: paid upfront (with the deposit on a financed sale), VAT included
            double maintExtra = maint * (maintYears(r) - 1), maintExtraIncl = maintExtra + round0(maintExtra * vat);
            put(r, "maintenance_extra_years_excl_vat", maintExtra);
            // a cash sale with maintenance pays year 1 (and any prepaid years) with the sale (VAT on it too)
            double cashMaint = financed ? 0 : maint + round0(maint * vat) + maintExtraIncl;
            double financedAmt = financed ? net - deposit + maintAdded : 0;
            put(r, "amount_financed", financedAmt);
            int term = (int) (has(r, "term_override_months") ? num(r, "term_override_months") : 0);
            if (term <= 0) term = (int) num(r, "term_used_months");
            if (term <= 0) term = stdTerm;
            put(r, "term_used_months", term);
            double inst = financedAmt == 0 ? 0 : round0(pmt(apr / 12, term, financedAmt));
            put(r, "monthly_instalment", inst);
            // SolarCare (extended warranty) is optional; when chosen it is paid in full before installation, VAT included:
            // with the deposit on a financed sale, with the full price on a cash sale (owner, 2026-12-27)
            double solarcare = solarcareInclVat(ewBySale.getOrDefault(str(r, "sale_id"), List.of()), str(r, "package"), net, vat);
            put(r, "solarcare_with_deposit_incl_vat", solarcare);
            put(r, "upfront_due_incl_vat", financed ? deposit + saleVat + solarcare + maintExtraIncl : net + saleVat + cashMaint + solarcare);
            double totalPayable = financed ? deposit + inst * term + saleVat + solarcare + maintExtraIncl : net + saleVat + cashMaint + solarcare;
            put(r, "total_payable_by_customer_incl_vat", totalPayable);
            String saleId = str(r, "sale_id");
            double paid = 0;
            for (Map<String, Object> p : paymentsBySale.getOrDefault(saleId, List.of())) {
                String t = str(p, "payment_type");
                if (!"Maintenance fee".equalsIgnoreCase(t) && !"Default charge".equalsIgnoreCase(t)) paid += num(p, "amount");
            }
            put(r, "paid_to_date", paid);
            put(r, "balance_outstanding", totalPayable - paid);
            put(r, "work_order", lookupStr(woBySale, saleId, "wo_no"));
            put(r, "lead_id", lookupStr(leadsBySale, saleId, "lead_id"));
            String emp = has(r, "sales_employee_override") ? str(r, "sales_employee_override")
                    : lookupStr(leadsBySale, saleId, "assigned_employee");
            put(r, "employee_credited", emp);
            put(r, "quote_no", lookupStr(quotesBySale, saleId, "quote_no"));
            if (financed) {
                Map<String, Object> c = customersByName.get(cust);
                int g = 0;
                if (c != null) {
                    if (has(c, "guarantor_1_name") && !"Not Required".equalsIgnoreCase(str(c, "guarantor_1_name"))) g++;
                    if (has(c, "guarantor_2_name") && !"Not Required".equalsIgnoreCase(str(c, "guarantor_2_name"))) g++;
                }
                put(r, "guarantors_financed_sales_need_2", g >= 2 ? "OK" : "MISSING: " + g + " of 2");
            } else {
                put(r, "guarantors_financed_sales_need_2", "");
            }
        }
        referralTiers("referred_by_marketer", "referral_commission", "referral_earned_so_far");
        referralTiers("referred_by_employee", "employee_referral_bonus", "employee_bonus_earned_so_far");
        recruiterOverride();
        Map<String, Map<String, Object>> salesById = index("Sales", "sale_id");
        Map<String, List<Map<String, Object>>> salesByCustomer = group("Sales", "customer");

        // Customers
        for (Map<String, Object> r : rows("Customers")) {
            List<Map<String, Object>> s = salesByCustomer.get(str(r, "full_name"));
            put(r, "total_payable_on_sales", sum(s, "total_payable_by_customer_incl_vat"));
            put(r, "outstanding_balance", sum(s, "balance_outstanding"));
        }

        // Work orders (needed by warranty, maintenance and inventory)
        Map<String, Map<String, Object>> techByName = index("Technicians", "name");
        double retention = setting("retentionPct", 0.1);
        for (Map<String, Object> r : rows("Work_Orders")) {
            String saleId = str(r, "sale_id");
            Map<String, Object> sale = salesById.get(saleId);
            String cust = sale == null ? "" : str(sale, "customer");
            put(r, "customer", cust);
            put(r, "package", sale == null ? "" : str(sale, "package"));
            put(r, "site_address", lookupStr(customersByName, cust, "address_with_landmark"));
            put(r, "technician_id", lookupStr(techByName, str(r, "technician"), "technician_id"));
            double fee = has(r, "technician_fee") ? num(r, "technician_fee") : num(r, "fee_override");
            put(r, "retention_held", fee * retention);
            put(r, "balance_owed_to_technician", fee - num(r, "paid_to_technician"));
            double paid = sale == null ? 0 : num(sale, "paid_to_date");
            double required = sale == null ? 0 : num(sale, "upfront_due_incl_vat") > 0
                    ? num(sale, "upfront_due_incl_vat") : num(sale, "deposit_excl_vat") + num(sale, "vat");
            put(r, "paid_to_date", paid);
            put(r, "deposit_vat_required", required);
            String depStatus = paid >= required - 1 ? "Deposit received" : String.format("Awaiting ₦%,.0f", required - paid);
            put(r, "deposit_status", depStatus);
            String st = str(r, "status");
            boolean started = Set.of("Equipment issued", "In progress", "Completed", "QC passed", "Closed").contains(st);
            put(r, "payment_check", !"Deposit received".equals(depStatus) && started ? "Work started before deposit" : "OK");
        }
        Map<String, Map<String, Object>> woById = index("Work_Orders", "wo_no");

        // Extended warranty (Solarcare): customer, package, value and description
        for (Map<String, Object> r : rows("Extended_Warranty")) {
            Map<String, Object> sale = salesById.get(str(r, "sale_id"));
            put(r, "customer", sale == null ? "Sale not found" : str(sale, "customer"));
            put(r, "package", sale == null ? "" : str(sale, "package"));
            put(r, "covered_system_value_used", has(r, "covered_value_override") ? num(r, "covered_value_override")
                    : (sale == null ? 0 : num(sale, "net_price_excl_vat")));
            String plan = str(r, "plan_type");
            put(r, "years_covered", "Annual".equalsIgnoreCase(plan) ? (Object) 1 : r.get("prepaid_term_years_1_10"));
            Double rate = sale == null && !has(r, "covered_value_override") ? null
                    : warrantyPrice(settings, str(r, "package"), num(r, "covered_system_value_used"), has(r, "covered_value_override"),
                    plan, (int) num(r, "years_covered"));
            put(r, "solarcare_price_excl_vat", rate == null ? "" : rate);
            put(r, "price_used_excl_vat", has(r, "price_override_excl_vat") ? num(r, "price_override_excl_vat") : rate == null ? 0d : rate);
            put(r, "description_on_quote_invoice", warrantyDescription(plan, r.get("prepaid_term_years_1_10"), str(r, "package"), str(r, "ew_no")));
            Map<String, Object> wo = woBySale.get(str(r, "sale_id"));
            LocalDate start = wo == null ? null : date(wo, "actual_completion");
            put(r, "cover_starts_installed_on", iso(start));
            int years = (int) num(r, "years_covered");
            put(r, "cover_ends", start == null || years <= 0 ? "" : iso(start.plusYears(years).minusDays(1)));
        }
        Map<String, Map<String, Object>> ewById = index("Extended_Warranty", "ew_no");

        // Quotation lines and quotations. A line with an item code and no typed price is priced like the
        // workbook's Custom_Quote: Items standard unit cost plus the markup in Settings, to the nearest naira.
        Map<String, Map<String, Object>> quoteHeads = index("Quotations", "quote_no");
        List<Map<String, Object>> planLines = new ArrayList<>(), discountLines = new ArrayList<>();
        for (Map<String, Object> r : rows("Quotation_Lines")) {
            String ew = str(r, "extended_warranty_no_optional");
            if (ew.isEmpty() && has(r, "warranty_plan")) { planLines.add(r); continue; }
            if (ew.isEmpty() && isDiscountLine(r)) { discountLines.add(r); continue; }
            String descUsed = has(r, "description_overrides_item_name") ? str(r, "description_overrides_item_name")
                    : !ew.isEmpty() ? Optional.ofNullable((Object) lookupStr(ewById, ew, "description_on_quote_invoice")).map(String::valueOf).filter(s -> !s.isEmpty()).orElse("Warranty not found")
                    : has(r, "item_code_optional") ? Optional.of(lookupStr(items, str(r, "item_code_optional"), "description")).filter(s -> !s.isEmpty()).orElse("Not in Items") : "";
            put(r, "description_used", descUsed);
            String code = str(r, "item_code_optional");
            double unit = has(r, "unit_price_excl_vat") ? num(r, "unit_price_excl_vat")
                    : !ew.isEmpty() ? num(ewById.getOrDefault(ew, Map.of()), "price_used_excl_vat")
                    : !code.isEmpty() ? Math.round(num(items.getOrDefault(code, Map.of()), "standard_unit_cost") * (1 + markup)) : 0;
            put(r, "unit_price_used", unit);
            double line = num(r, "qty") * unit;
            double rate = !ew.isEmpty() || alwaysVat(r, descUsed) ? vat : equipVat(vat, date(quoteHeads.getOrDefault(str(r, "quote_no"), Map.of()), "quote_date"));
            double lineVat = vatOverride(r, "Yes".equalsIgnoreCase(str(r, "vat_applies")) ? line * rate : 0);
            put(r, "line_total_excl_vat", line);
            put(r, "vat", lineVat);
            put(r, "line_total_incl_vat", line + lineVat);
        }
        // Extended warranty chosen on a quote before there is a sale (plan and term on the line): priced from the
        // quote's package, or for a Custom quote from the value of its other lines. Becomes an EW row at invoicing.
        Map<String, List<Map<String, Object>>> linesSoFar = group("Quotation_Lines", "quote_no");
        for (Map<String, Object> r : planLines) {
            Map<String, Object> q = quoteHeads.getOrDefault(str(r, "quote_no"), Map.of());
            String pkg = str(q, "package");
            boolean standard = !pkg.isEmpty() && !"Custom".equalsIgnoreCase(pkg) && packagePrice.containsKey(pkg);
            double covered = standard ? priceOn(pkg, date(q, "quote_date")) : 0;
            if (!standard) for (Map<String, Object> o : linesSoFar.getOrDefault(str(r, "quote_no"), List.of()))
                if (o != r && !has(o, "warranty_plan") && !has(o, "extended_warranty_no_optional")) covered += num(o, "line_total_excl_vat");
            String plan = str(r, "warranty_plan");
            Double price = warrantyPrice(settings, standard ? pkg : "", covered, !standard, plan, "Annual".equalsIgnoreCase(plan) ? 1 : (int) num(r, "warranty_years"));
            put(r, "description_used", has(r, "description_overrides_item_name") ? str(r, "description_overrides_item_name")
                    : price == null ? "Extended warranty: enter a term of 1-10 years" : warrantyDescription(plan, r.get("warranty_years"), standard ? pkg : "Custom system", ""));
            double unit = has(r, "unit_price_excl_vat") ? num(r, "unit_price_excl_vat") : price == null ? 0 : price;
            put(r, "unit_price_used", unit);
            double qty = has(r, "qty") ? num(r, "qty") : 1;
            double line = qty * unit;
            double lineVat = vatOverride(r, "Yes".equalsIgnoreCase(str(r, "vat_applies")) ? line * vat : 0);
            put(r, "line_total_excl_vat", line);
            put(r, "vat", lineVat);
            put(r, "line_total_incl_vat", line + lineVat);
        }
        // A Discount line always takes money off the quote: the % typed (of the package and the other lines, before VAT
        // and leaving out the extended warranty), else the amount typed, whichever sign it was typed with.
        Map<String, List<Map<String, Object>>> byQuote = group("Quotation_Lines", "quote_no");
        for (Map<String, Object> r : discountLines) {
            String qn = str(r, "quote_no");
            Map<String, Object> q = quoteHeads.getOrDefault(qn, Map.of());
            double qty = has(r, "qty") && num(r, "qty") > 0 ? num(r, "qty") : 1;
            double pct = discountPercent(r);
            double line;
            if (pct > 0) {
                String pkg = str(q, "package");
                double base = pkg.isEmpty() || "Custom".equalsIgnoreCase(pkg) ? 0 : priceOn(pkg, date(q, "quote_date"));
                for (Map<String, Object> o : byQuote.getOrDefault(qn, List.of()))
                    if (o != r && !isDiscountLine(o) && !has(o, "warranty_plan") && !has(o, "extended_warranty_no_optional")) base += num(o, "line_total_excl_vat");
                line = -round0(base * pct);
            } else line = -Math.abs(qty * num(r, "unit_price_excl_vat"));
            put(r, "description_used", has(r, "description_overrides_item_name") ? str(r, "description_overrides_item_name")
                    : pct > 0 ? "Discount (" + BigDecimal.valueOf(pct * 100).stripTrailingZeros().toPlainString() + "%)" : "Discount");
            put(r, "unit_price_used", line / qty);
            double lineVat = vatOverride(r, "Yes".equalsIgnoreCase(str(r, "vat_applies")) ? line * equipVat(vat, date(q, "quote_date")) : 0);
            put(r, "line_total_excl_vat", line);
            put(r, "vat", lineVat);
            put(r, "line_total_incl_vat", line + lineVat);
        }
        Map<String, List<Map<String, Object>>> qlines = group("Quotation_Lines", "quote_no");
        Map<String, Map<String, Object>> leadsById = index("Leads", "lead_id");
        for (Map<String, Object> r : rows("Quotations")) {
            put(r, "customer_id", lookupStr(customersByName, str(r, "customer"), "customer_id"));
            String pkg = str(r, "package");
            double pkgPrice = pkg.isEmpty() || "Custom".equalsIgnoreCase(pkg) ? 0 : priceOn(pkg, date(r, "quote_date"));
            put(r, "package_price_excl_vat", pkgPrice);
            double pkgVat = pkgPrice == 0 || "No".equalsIgnoreCase(str(r, "vat_on_package_blank_yes")) ? 0 : round0(pkgPrice * equipVat(vat, date(r, "quote_date")));
            put(r, "package_vat", pkgVat);
            List<Map<String, Object>> l = qlines.get(str(r, "quote_no"));
            // the extended warranty line, shown on the quotation itself (chosen there or on the line)
            Map<String, Object> wl = l == null ? null : l.stream()
                    .filter(x -> has(x, "warranty_plan") && !has(x, "extended_warranty_no_optional")).findFirst().orElse(null);
            if (wl != null) {
                put(r, "warranty_plan", str(wl, "warranty_plan"));
                if (has(wl, "warranty_years")) put(r, "warranty_years", wl.get("warranty_years")); else r.remove("warranty_years");
                put(r, "warranty_price_excl_vat", num(wl, "line_total_excl_vat"));
            } else {
                r.remove("warranty_plan");
                r.remove("warranty_years");
                r.remove("warranty_price_excl_vat");
            }
            // yearly maintenance (year 1): in the loan when financed, optional for cash
            double qMaint = 0;
            if (maintenanceChosen(r, "Financed".equalsIgnoreCase(str(r, "sale_type")) && maintInLoan))
                qMaint = has(r, "maintenance_fee_override") ? num(r, "maintenance_fee_override")
                        : pkg.isEmpty() || "Custom".equalsIgnoreCase(pkg) ? 0 : packageMaint.getOrDefault(pkg, 0d);
            put(r, "maintenance_price_excl_vat", qMaint);
            // further years prepaid at the same yearly fee (owner, 2026-12-31): paid upfront, with VAT
            double qExtra = qMaint * (maintYears(r) - 1);
            put(r, "maintenance_extra_years_excl_vat", qExtra);
            double sub = sum(l, "line_total_excl_vat") + pkgPrice + qMaint + qExtra,
                    qv = sum(l, "vat") + pkgVat + round0(qMaint * vat) + round0(qExtra * vat);
            put(r, "subtotal_excl_vat", sub);
            put(r, "vat", qv);
            put(r, "total_incl_vat", sub + qv);
            String status = str(r, "status");
            LocalDate valid = date(r, "valid_until");
            put(r, "validity", "Accepted".equals(status) ? "Accepted" : "Rejected".equals(status) ? "Rejected"
                    : valid != null && valid.isBefore(today) ? "Expired" : "Open");
        }

        // Invoice lines and invoices
        Map<String, Map<String, Object>> invoiceHeads = index("Invoices", "invoice_no");
        for (Map<String, Object> r : rows("Invoice_Lines")) {
            String ew = str(r, "extended_warranty_no_optional");
            double unit = has(r, "unit_price_excl_vat") ? num(r, "unit_price_excl_vat")
                    : ew.isEmpty() ? 0 : num(ewById.getOrDefault(ew, Map.of()), "price_used_excl_vat");
            put(r, "unit_price_used", unit);
            put(r, "description_used", has(r, "description") ? str(r, "description")
                    : ew.isEmpty() ? "" : lookupStr(ewById, ew, "description_on_quote_invoice"));
            double line = num(r, "qty") * unit;
            double rate = alwaysVat(r, str(r, "description_used")) ? vat : equipVat(vat, date(invoiceHeads.getOrDefault(str(r, "invoice_no"), Map.of()), "invoice_date"));
            double lineVat = vatOverride(r, "Yes".equalsIgnoreCase(str(r, "vat_applies")) ? line * rate : 0);
            put(r, "line_total_excl_vat", line);
            put(r, "vat", lineVat);
            put(r, "line_total_incl_vat", line + lineVat);
        }
        Map<String, List<Map<String, Object>>> ilines = group("Invoice_Lines", "invoice_no");
        Map<String, Map<String, Object>> quotesById = index("Quotations", "quote_no");
        for (Map<String, Object> r : rows("Invoices")) {
            Map<String, Object> sale = salesById.get(str(r, "sale_id"));
            put(r, "customer", sale == null ? "" : str(sale, "customer"));
            List<Map<String, Object>> l = ilines.get(str(r, "invoice_no"));
            double sub = sum(l, "line_total_excl_vat"), iv = sum(l, "vat"), total = sub + iv;
            double paid = sum(paymentsByInvoice.get(str(r, "invoice_no")), "amount");
            put(r, "subtotal_excl_vat", sub);
            put(r, "vat", iv);
            put(r, "total", total);
            put(r, "paid", paid);
            put(r, "balance", total - paid);
            LocalDate due = date(r, "due_date");
            String status = total == 0 ? "No lines" : total - paid <= 0 ? "Paid"
                    : due != null && due.isBefore(today) ? (paid > 0 ? "Part paid - overdue" : "Overdue")
                    : paid > 0 ? "Part paid" : "Unpaid";
            put(r, "status", status);
            put(r, "lead_id", sale == null ? "" : str(sale, "lead_id"));
            put(r, "sales_employee", sale == null ? "" : str(sale, "employee_credited"));
            String q = sale == null ? "" : str(sale, "quote_no");
            put(r, "quote_no", q);
            if (!q.isEmpty() && "Sale invoice".equalsIgnoreCase(str(r, "invoice_type"))) {
                double qs = num(quotesById.getOrDefault(q, Map.of()), "subtotal_excl_vat");
                put(r, "quote_subtotal_excl_vat", qs);
                put(r, "difference_vs_quote", sub - qs);
            } else {
                put(r, "quote_subtotal_excl_vat", "");
                put(r, "difference_vs_quote", "");
            }
        }
        Map<String, List<Map<String, Object>>> invBySale = group("Invoices", "sale_id");

        // Extended warranty: quote, invoice and payment status (after quotes and invoices)
        Map<String, Map<String, Object>> invoicesById = index("Invoices", "invoice_no");
        Map<String, Map<String, Object>> qlByEw = index("Quotation_Lines", "extended_warranty_no_optional");
        Map<String, List<Map<String, Object>>> ilByEw = group("Invoice_Lines", "extended_warranty_no_optional");
        int ewAlert = (int) setting("warrantyAlertDays", 60);
        for (Map<String, Object> r : rows("Extended_Warranty")) {
            String no = str(r, "ew_no");
            String q = lookupStr(qlByEw, no, "quote_no");
            List<Map<String, Object>> il = ilByEw.get(no);
            String inv = il == null ? "" : str(il.get(0), "invoice_no");
            double invoiced = sum(il, "line_total_excl_vat");
            String invStatus = inv.isEmpty() ? "" : lookupStr(invoicesById, inv, "status");
            put(r, "quote_no", q);
            put(r, "invoice_no", inv);
            put(r, "invoiced_excl_vat", invoiced);
            put(r, "invoice_status", invStatus);
            LocalDate ends = date(r, "cover_ends");
            // the plan is paid with the sale's upfront amount (deposit on financed, full price on cash): paid once that is in
            Map<String, Object> ewSale = salesById.get(str(r, "sale_id"));
            boolean paidWithDeposit = ewSale != null && num(ewSale, "upfront_due_incl_vat") > 0 && num(ewSale, "paid_to_date") + 1 >= num(ewSale, "upfront_due_incl_vat");
            String planStatus = inv.isEmpty() ? (q.isEmpty() ? "Not on a quote or invoice yet" : "Quoted")
                    : !"Paid".equals(invStatus) && !paidWithDeposit ? "Invoiced: " + invStatus
                    : ends == null ? "Paid: cover starts at installation"
                    : ends.isBefore(today) ? "Expired" : ChronoUnit.DAYS.between(today, ends) <= ewAlert ? "Expiring soon" : "Active";
            put(r, "plan_status", planStatus);
            String plan = str(r, "plan_type");
            double term = num(r, "prepaid_term_years_1_10");
            String chk = "Sale not found".equals(str(r, "customer")) ? "Sale ID not found on Sales"
                    : plan.isEmpty() ? "Choose plan type"
                    : "Prepaid".equalsIgnoreCase(plan) && !has(r, "prepaid_term_years_1_10") ? "Enter prepaid term 1-10"
                    : "Prepaid".equalsIgnoreCase(plan) && (term < 1 || term > 10 || term != Math.floor(term)) ? "Term must be a whole number 1-10"
                    : invoiced != 0 && Math.abs(invoiced - num(r, "price_used_excl_vat")) > 1
                    ? String.format(Locale.ROOT, "Invoiced amount differs from price by ₦%,.0f", invoiced - num(r, "price_used_excl_vat")) : "OK";
            put(r, "check", chk);
        }

        // Quotations: invoice link (after invoices)
        for (Map<String, Object> r : rows("Quotations")) {
            String sale = str(r, "sale_id_when_accepted");
            if (sale.isEmpty()) {
                put(r, "invoice_no", "");
                put(r, "invoiced_to_date", "");
            } else {
                List<Map<String, Object>> inv = invBySale.get(sale);
                put(r, "invoice_no", inv == null ? "No invoice yet" : str(inv.get(0), "invoice_no"));
                put(r, "invoiced_to_date", sum(inv, "total"));
            }
        }

        // Leads: conversion details
        Map<String, Map<String, Object>> customersByLead = index("Customers", "lead_id_if_from_a_lead");
        Map<String, Map<String, Object>> quotesByLead = index("Quotations", "lead_id");
        for (Map<String, Object> r : rows("Leads")) {
            String sale = str(r, "converted_sale_id");
            Map<String, Object> s = salesById.get(sale);
            LocalDate conv = s == null ? null : date(s, "sale_date");
            put(r, "conversion_date", iso(conv));
            LocalDate rec = date(r, "date_received");
            put(r, "days_to_convert", conv == null || rec == null ? "" : (Object) Math.max(0, ChronoUnit.DAYS.between(rec, conv)));
            List<Map<String, Object>> inv = sale.isEmpty() ? null : invBySale.get(sale);
            put(r, "invoice_no", sale.isEmpty() ? "" : inv == null ? "No invoice yet" : str(inv.get(0), "invoice_no"));
            put(r, "invoiced_to_date", sale.isEmpty() ? "" : (Object) sum(inv, "total"));
            String st = str(r, "status");
            String check = st.isEmpty() ? "Choose status" : "Converted".equals(st)
                    ? (sale.isEmpty() ? "Waiting for an accepted quote (the sale is added then)" : s == null ? "Sale not found" : "OK")
                    : !sale.isEmpty() ? "Sale ID set but status is not Converted"
                    : "Lost".equals(st) && !has(r, "lost_reason") ? "Add lost reason" : "OK";
            put(r, "check", check);
            String leadId = str(r, "lead_id");
            put(r, "customer_id", lookupStr(customersByLead, leadId, "customer_id"));
            put(r, "quote_no", lookupStr(quotesByLead, leadId, "quote_no"));
            put(r, "quote_status", lookupStr(quotesByLead, leadId, "status"));
        }

        // Payments: customer and instalments paid to date for this sale
        for (Map<String, Object> r : rows("Payments")) {
            String sale = str(r, "sale_id");
            put(r, "customer", lookupStr(salesById, sale, "customer"));
            // what the customer is expected to pay: the invoice paid against, else the sale
            Map<String, Object> inv = has(r, "invoice_no") ? invoicesById.get(str(r, "invoice_no")) : null;
            Map<String, Object> sl = salesById.get(sale);
            if (inv != null) {
                put(r, "amount_expected", num(inv, "total"));
                put(r, "still_to_pay", Math.max(0, num(inv, "balance")));
            } else if (sl != null) {
                put(r, "amount_expected", num(sl, "total_payable_by_customer_incl_vat"));
                put(r, "still_to_pay", Math.max(0, num(sl, "balance_outstanding")));
            } else {
                put(r, "amount_expected", "");
                put(r, "still_to_pay", "");
            }
            if ("Instalment".equalsIgnoreCase(str(r, "payment_type")) && date(r, "date") != null) {
                LocalDate dt = date(r, "date");
                double s = 0;
                for (Map<String, Object> p : paymentsBySale.getOrDefault(sale, List.of())) {
                    LocalDate pd = date(p, "date");
                    if ("Instalment".equalsIgnoreCase(str(p, "payment_type")) && pd != null && !pd.isAfter(dt)) s += num(p, "amount");
                }
                put(r, "instalments_paid_to_date_this_sale", s);
            } else {
                put(r, "instalments_paid_to_date_this_sale", "");
            }
        }

        // Post-dated cheques
        int pdcWindow = (int) setting("pdcAlertDays", 7);
        for (Map<String, Object> r : rows("PDC_Register")) {
            put(r, "customer", lookupStr(salesById, str(r, "sale_id"), "customer"));
            LocalDate cd = date(r, "cheque_date");
            Long days = cd == null ? null : ChronoUnit.DAYS.between(today, cd);
            put(r, "days_to_cheque_date", days == null ? "" : (Object) days);
            String alert = "";
            if (days != null && "Held".equalsIgnoreCase(str(r, "status"))) {
                if (days < 0) alert = "PRESENT NOW: cheque date has passed";
                else if (days <= pdcWindow) alert = "Present within " + pdcWindow + " days";
            }
            put(r, "alert", alert);
        }

        // Warranty register: cover left on each installed item and extended warranty
        int regAlert = (int) setting("warrantyAlertDays", 60);
        for (Map<String, Object> r : rows("Warranty_Register")) {
            LocalDate ends = date(r, "warranty_ends");
            if (ends == null) { put(r, "days_left", ""); put(r, "warranty_status", has(r, "installed_on") ? "No warranty length" : "Not installed"); continue; }
            long left = ChronoUnit.DAYS.between(today, ends);
            put(r, "days_left", Math.max(0, left));
            put(r, "warranty_status", left < 0 ? "Expired" : left <= regAlert ? "Ends within " + regAlert + " days" : "Active");
        }

        // Shutdown boxes: whether each financed customer's power should be on, from confirmed instalments
        shutdownBoxes();

        // Referral payments and marketers
        Map<String, Map<String, Object>> marketersByName = index("Marketers", "name");
        for (Map<String, Object> r : rows("Referral_Payments")) {
            put(r, "marketer_id", lookupStr(marketersByName, str(r, "marketer"), "marketer_id"));
            double due = num(r, "amount_due"), paidNow = num(r, "amount_paid");
            put(r, "payout_status", paidNow <= 0 ? (due > 0 ? "Due" : "")
                    : due > 0 && paidNow < due - 1 ? String.format(Locale.ROOT, "Part paid: ₦%,.0f still due", due - paidNow) : "Paid");
            String sale = str(r, "sale_id_optional");
            boolean ovr = isOverride(r);
            String refBy = sale.isEmpty() ? "" : lookupStr(salesById, sale, ovr ? "override_marketer" : "referred_by_marketer");
            put(r, "commission_due_on_that_sale", sale.isEmpty() ? "" : lookup(salesById, sale, ovr ? "override_earned_so_far" : "referral_earned_so_far"));
            put(r, "referred_by_on_that_sale", sale.isEmpty() ? "" : lookupStr(salesById, sale, "referred_by_marketer"));
            put(r, "check", !has(r, "marketer") ? "Choose marketer" : isBonus(r) ? (sale.isEmpty() ? "OK" : "A bonus is not for a sale: clear the Sale ID") : sale.isEmpty() ? "OK"
                    : refBy.equalsIgnoreCase(str(r, "marketer")) ? "OK"
                    : ovr ? "No override on that sale for " + str(r, "marketer") + (refBy.isEmpty() ? "" : " (it goes to " + refBy + ")")
                    : "Sale was referred by " + (refBy.isEmpty() ? "nobody" : refBy));
        }
        Map<String, List<Map<String, Object>>> refPayByMarketer = group("Referral_Payments", "marketer");
        Map<String, List<Map<String, Object>>> salesByMarketer = group("Sales", "referred_by_marketer");
        Map<String, List<Map<String, Object>>> salesByRecruiter = group("Sales", "override_marketer");
        Map<String, List<Map<String, Object>>> recruitsBy = group("Marketers", "recruited_by");
        for (Map<String, Object> r : rows("Marketers")) {
            List<Map<String, Object>> s = new ArrayList<>();
            for (Map<String, Object> x : salesByMarketer.getOrDefault(str(r, "name"), List.of()))
                if (!"Cancelled".equalsIgnoreCase(str(x, "status"))) s.add(x);
            double earned = sum(s, "referral_earned_so_far");
            put(r, "commission_when_all_paid", sum(s, "referral_commission"));
            List<Map<String, Object>> pays = refPayByMarketer.getOrDefault(str(r, "name"), List.of());
            double paidReg = sum(pays, "amount_paid"), paidCommission = 0;
            double bonuses = 0;
            for (Map<String, Object> p : pays) {
                if (isBonus(p)) bonuses += has(p, "amount_due") ? num(p, "amount_due") : num(p, "amount_paid");
                else if (!isOverride(p)) paidCommission += num(p, "amount_paid");
            }
            put(r, "bonuses_awarded", bonuses);
            List<Map<String, Object>> ov = salesByRecruiter.getOrDefault(str(r, "name"), List.of());
            double overrideEarned = sum(ov, "override_earned_so_far");
            put(r, "override_earned", overrideEarned);
            put(r, "override_when_all_paid", sum(ov, "override_commission"));
            List<String> recruits = new ArrayList<>();
            for (Map<String, Object> x : recruitsBy.getOrDefault(str(r, "name"), List.of()))
                if (!str(x, "name").equalsIgnoreCase(str(r, "name"))) recruits.add(str(x, "name"));
            put(r, "recruits", recruits.isEmpty() ? "" : recruits.size() + ": " + String.join(", ", recruits));
            double paidFlags = 0;
            for (Map<String, Object> x : s) if ("Yes".equalsIgnoreCase(str(x, "referral_paid"))) paidFlags += num(x, "referral_commission");
            put(r, "sales_referred", s.size());
            put(r, "commission_earned", earned);
            put(r, "paid_per_register", paidReg);
            put(r, "balance_owed", earned + overrideEarned + bonuses - paidReg);
            put(r, "paid_per_sales_flags", paidFlags);
            // the Sales flags cover the marketer's own commission only, so override payments are left out here
            put(r, "reconciliation", round0(paidCommission - paidFlags) == 0 ? "Matches Sales flags"
                    : String.format("Differs by ₦%,.0f", Math.abs(paidCommission - paidFlags)));
        }

        // Supplier price lists: for purchase orders only (Items costs, and so every selling price, are never changed)
        Map<String, Map<String, Object>> supplierPrice = new CiMap<>();
        for (Map<String, Object> r : rows("Supplier_Prices")) {
            double listed = num(r, "price_as_listed");
            double ex = "Yes".equalsIgnoreCase(str(r, "listed_incl_vat")) ? round2(listed / (1 + vat)) : listed;
            // priced per yard, kept in metres in Items: the cost per metre (1 yard = 0.9144 m)
            if (perYard(r) && "m".equalsIgnoreCase(lookupStr(items, str(r, "item_code"), "unit"))) ex = round2(ex / YARD_M);
            double itemsCost = num(items.getOrDefault(str(r, "item_code"), Map.of()), "standard_unit_cost");
            put(r, "unit_cost_excl_vat", ex);
            put(r, "items_cost", itemsCost);
            put(r, "change_vs_items", itemsCost > 0 && ex > 0 ? Math.round((ex / itemsCost - 1) * 10000) / 10000.0 : "");
            if (!has(r, "supplier") || !has(r, "item_code") || ex <= 0) continue;
            String k = str(r, "supplier") + "|" + str(r, "item_code");
            Map<String, Object> was = supplierPrice.get(k);
            // the latest price list wins (by its date, then the later upload)
            if (was == null || String.valueOf(date(r, "price_list_date")).compareTo(String.valueOf(date(was, "price_list_date"))) >= 0) supplierPrice.put(k, r);
        }

        // Competitor prices: our price for the same size (as a custom quote) on the same VAT basis; prospects: what to say
        Map<String, Competitors.Spec> specs = Competitors.specs(packages, rows("Package_BOM"));
        for (Map<String, Object> r : rows("Competitor_Prices"))
            Competitors.fill(r, specs, packagePrice, packageCost, packages, rows("Package_BOM"), equipVat(vat, today), setting("priceRounding", 1000));
        Map<String, Double> inclVat = new HashMap<>();
        double pkgVat = equipVat(vat, today);  // none on solar equipment while VAT is suspended
        packagePrice.forEach((k, v) -> inclVat.put(k, round0(v * (1 + pkgVat))));
        for (Map<String, Object> r : rows("Prospects")) put(r, "pitch", Competitors.pitch(num(r, "diesel_month"), inclVat));

        // Requests for quotation: the supplier's details, each line's total and what the supplier quoted in all
        {
            Map<String, Map<String, Object>> rfqSuppliers = index("Suppliers", "supplier_name");
            Map<String, double[]> rfqSums = new HashMap<>();   // rfq no. -> {items total, lines priced, lines}
            for (Map<String, Object> l : rows("RFQ_Lines")) {
                double price = num(l, "unit_price"), qty = num(l, "qty");
                put(l, "line_total", price > 0 ? round0(price * (qty > 0 ? qty : 1)) : "");
                double[] t = rfqSums.computeIfAbsent(str(l, "rfq_no").trim().toLowerCase(Locale.ROOT), k -> new double[3]);
                t[0] += price > 0 ? round0(price * (qty > 0 ? qty : 1)) : 0;
                t[1] += price > 0 ? 1 : 0;
                t[2] += 1;
            }
            for (Map<String, Object> r : rows("RFQs")) {
                Map<String, Object> sup = rfqSuppliers.get(str(r, "supplier"));
                String contact = sup == null ? "" : String.join(", ", java.util.stream.Stream.of(str(sup, "contact_person"), str(sup, "phone")).filter(x -> !x.isBlank()).toList());
                put(r, "supplier_contact", contact);
                put(r, "supplier_email", sup == null ? "" : str(sup, "email"));
                put(r, "supplier_address", sup == null ? "" : str(sup, "address"));
                double[] t = rfqSums.getOrDefault(str(r, "rfq_no").trim().toLowerCase(Locale.ROOT), new double[3]);
                put(r, "lines_total", t[0] > 0 ? t[0] : "");
                put(r, "quoted_total", t[0] > 0 ? round0(t[0] + num(r, "delivery_cost") + num(r, "vat_quoted")) : "");
                put(r, "lines_priced", t[2] == 0 ? "No lines yet" : (int) t[1] + " of " + (int) t[2]);
            }
        }

        // Build rules: the part's name
        for (Map<String, Object> r : rows("Build_Rules"))
            put(r, "part_description", WorkOrderStock.withSize(lookupStr(items, str(r, "part"), "description"), str(r, "size")));

        // the Items row that is a general item in a size (ACC-DCBRK 125A MCCB = the MCCB DC breaker 125A), for its prices
        Map<String, Map<String, Object>> itemsLower = new HashMap<>();
        for (Map<String, Object> it : rows("Items")) itemsLower.putIfAbsent(str(it, "item_code").toLowerCase(Locale.ROOT), it);
        Map<String, String> sizedCache = new HashMap<>();
        java.util.function.BiFunction<String, String, String> sized = (code, size) ->
                sizedCache.computeIfAbsent((code + "|" + size).toLowerCase(Locale.ROOT), k -> Objects.toString(BuildList.sizedItem(itemsLower, code, size), ""));

        // Purchase order lines and purchase orders
        Map<String, Map<String, Object>> poById = index("Purchase_Orders", "po_no");
        Map<String, Map<String, Object>> priceSuppliers = index("Suppliers", "supplier_name");
        Map<String, Map<String, Object>> likeIndex = new HashMap<>();
        java.util.function.Function<Map<String, Object>, String> likeKey = it -> {
            String make = str(it, "make").trim().toLowerCase(Locale.ROOT);
            // a make like "Longi / Aiko / Solar Plus" is no one make
            if (make.isEmpty() || make.contains("/") || num(it, "capacity_w_kva_kwh") <= 0) return null;
            return str(it, "category").toLowerCase(Locale.ROOT) + "|" + make + "|" + num(it, "capacity_w_kva_kwh");
        };
        for (Map<String, Object> sp : supplierPrice.values()) {
            Map<String, Object> it = items.get(str(sp, "item_code"));
            String k = it == null ? null : likeKey.apply(it);
            if (k != null) likeIndex.putIfAbsent(str(sp, "supplier").toLowerCase(Locale.ROOT) + "|" + k, sp);
        }
        java.util.function.BiFunction<String, String, Map<String, Object>> likePrice = (sup, code) -> {
            Map<String, Object> it = items.get(code);
            String k = it == null || sup.isEmpty() ? null : likeKey.apply(it);
            return k == null ? null : likeIndex.get(sup.toLowerCase(Locale.ROOT) + "|" + k);
        };
        Map<String, String[]> poRoute = new HashMap<>();
        for (Map<String, Object> r : rows("Delivery_Rates")) put(r, "status", DeliveryRates.status(r, today));
        // where each purchase order is delivered: our office (Settings address) or straight to the job's site (the
        // work order's site address for the quote's sale, else the customer's address); an address typed on the PO wins
        Map<String, Map<String, Object>> poSuppliers = index("Suppliers", "supplier_name");
        {
            Map<String, Map<String, Object>> poQuotes = index("Quotations", "quote_no");
            Map<String, Map<String, Object>> poWoBySale = index("Work_Orders", "sale_id");
            Map<String, Map<String, Object>> poCustomers = index("Customers", "full_name");
            String office = settings == null ? "" : settings.path("address").asText("");
            for (Map<String, Object> r : rows("Purchase_Orders")) {
                String to = str(r, "deliver_to"), addr;
                if (has(r, "delivery_address_typed")) addr = str(r, "delivery_address_typed");
                else if ("Straight to site".equalsIgnoreCase(to)) {
                    Map<String, Object> q = poQuotes.getOrDefault(str(r, "quote_no"), Map.of());
                    String site = lookupStr(poWoBySale, str(q, "sale_id_when_accepted"), "site_address");
                    if (site.isEmpty()) site = lookupStr(poCustomers, str(q, "customer"), "address_with_landmark");
                    addr = site.isEmpty() ? "Site address not known: type it on the PO" : site;
                } else addr = to.isEmpty() ? "" : office;
                put(r, "delivery_address", addr);
                // the route: the supplier's state (typed, else from its address) to the delivery state (typed, else
                // from the delivery address)
                String fromSt = lookupStr(poSuppliers, str(r, "supplier"), "state");
                if (fromSt.isEmpty()) fromSt = DeliveryRates.stateOf(lookupStr(poSuppliers, str(r, "supplier"), "address"));
                String toSt = has(r, "delivery_state") ? str(r, "delivery_state") : DeliveryRates.stateOf(addr);
                poRoute.put(str(r, "po_no").toLowerCase(Locale.ROOT), new String[]{fromSt, toSt});
                put(r, "delivery_route", to.isEmpty() ? "" : (fromSt.isEmpty() ? "Supplier's state not known (add it on the supplier)" : fromSt)
                        + " → " + (toSt.isEmpty() ? "delivery state not known (choose it on the PO)" : toSt));
            }
        }
        // deliveries: from the supplier's address to where the PO goes; the actual cost becomes the PO's logistics cost
        Map<String, Double> deliveredCost = new HashMap<>();
        Map<String, String> deliveryState = new HashMap<>();
        for (Map<String, Object> r : rows("Deliveries")) {
            String po = str(r, "po_no");
            Map<String, Object> p = poById.getOrDefault(po, Map.of());
            String sup = str(p, "supplier");
            put(r, "supplier", sup);
            put(r, "from_address", lookupStr(poSuppliers, sup, "address"));
            put(r, "deliver_to", str(p, "deliver_to"));
            put(r, "to_address", str(p, "delivery_address"));
            LocalDate shipped = date(r, "date_shipped"), arrived = date(r, "date_arrived");
            put(r, "days_in_transit", shipped != null && arrived != null ? (Object) java.time.temporal.ChronoUnit.DAYS.between(shipped, arrived) : "");
            boolean damage = "yes".equalsIgnoreCase(str(r, "damage"));
            String st;
            if (po.isEmpty()) st = "Choose the purchase order";
            else if (arrived != null && damage) st = "Arrived: damage or shortage reported" + (has(r, "damage_notes") ? "" : " (say what)");
            else if (arrived != null && !has(r, "actual_cost")) st = "Arrived: enter the actual cost";
            else if (arrived != null) st = "Arrived";
            else if (shipped != null) st = "In transit";
            else st = "Booked";
            put(r, "status", st);
            String k = po.toLowerCase(Locale.ROOT);
            if (has(r, "actual_cost")) deliveredCost.merge(k, num(r, "actual_cost"), Double::sum);
            deliveryState.merge(k, st, (a, b) -> a + "; " + b);
        }
        for (Map<String, Object> r : rows("Purchase_Orders"))
            put(r, "delivery_status", deliveryState.getOrDefault(str(r, "po_no").toLowerCase(Locale.ROOT), has(r, "deliver_to") ? "Not booked yet" : ""));
        List<Map<String, Object>> logisticsEstimates = new ArrayList<>();
        for (Map<String, Object> r : rows("PO_Lines")) {
            String code = str(r, "item_code");
            if (code.isEmpty()) continue;
            String size = str(r, "size"), asSized = size.isEmpty() ? "" : sized.apply(code, size);
            put(r, "description", WorkOrderStock.withSize(Optional.of(lookupStr(items, code, "description")).filter(s -> !s.isEmpty()).orElse("Not in Items"), size));
            // the cost: typed on the line, else the PO supplier's latest price list (for a sized line: its price for the
            // item in that size), else Items (the item in that size, else the general item)
            String supplier = lookupStr(poById, str(r, "po_no"), "supplier");
            String priced = asSized.isEmpty() ? code : asSized;
            Map<String, Object> sp = supplierPrice.get(supplier + "|" + priced);
            // a supplier priced from another's list (e.g. the test supplier from Mercy View's)
            String from = lookupStr(priceSuppliers, supplier, "prices_from");
            if (sp == null && !from.isEmpty() && !from.equalsIgnoreCase(supplier)) sp = supplierPrice.get(from + "|" + priced);
            // no price for this code: the supplier's price for the same part under another of our codes (same make,
            // category and size, e.g. the package's PV-620 LONGi panel at Mercy View's LONGi price for PV-620Lm)
            if (sp == null) sp = likePrice.apply(supplier, priced);
            if (sp == null && !from.isEmpty()) sp = likePrice.apply(from, priced);
            boolean logistics = LOGISTICS_CODE.equalsIgnoreCase(code);
            // Mercy View's price is kept in Items under the code with "m" on the end (FX-BB -> FX-BBm, ACC-VREG ->
            // ACC-VREGm; a panel: its LONGi one, PV-620 -> PV-620Lm). Used for Mercy View and suppliers priced from it.
            String mercyCode = null;
            if (sp == null && !logistics && (isMercyView(supplier) || isMercyView(from))) {
                for (String c : new String[]{priced + "m", priced + "Lm"})
                    if (!c.equalsIgnoreCase(priced) && num(items.getOrDefault(c, Map.of()), "standard_unit_cost") > 0
                            && (c.endsWith("Lm") ? "Panel".equalsIgnoreCase(lookupStr(items, code, "category")) : true)) { mercyCode = c; break; }
            }
            double unit;
            if (logistics) {
                // an estimate until the real cost is typed on the line
                if (has(r, "unit_cost_override")) { unit = num(r, "unit_cost_override"); put(r, "cost_from", "Actual cost (typed on the line)"); }
                else if (deliveredCost.containsKey(str(r, "po_no").toLowerCase(Locale.ROOT))) {
                    unit = deliveredCost.get(str(r, "po_no").toLowerCase(Locale.ROOT)) / Math.max(1, num(r, "qty_ordered"));
                    put(r, "cost_from", "Actual cost from the delivery record (Deliveries)");
                }
                else { unit = 0; logisticsEstimates.add(r); } // set below, from the size of the order
            }
            else if (has(r, "unit_cost_override")) { unit = num(r, "unit_cost_override"); put(r, "cost_from", "Typed on the line"); }
            else if (sp != null) {
                unit = num(sp, "unit_cost_excl_vat");
                LocalDate d = date(sp, "price_list_date");
                boolean yards = perYard(sp) && "m".equalsIgnoreCase(lookupStr(items, code, "unit"));
                put(r, "cost_from", str(sp, "supplier") + " price list" + (d == null ? "" : " of " + d) + " (" + str(sp, "price_no") + ")"
                        + (asSized.isEmpty() ? "" : ", as " + asSized)
                        + (yards ? String.format(Locale.ROOT, ", ₦%,.0f a yard = ₦%,.2f a metre", num(sp, "price_as_listed"), unit) : ""));
                // the supplier sells it by the yard: say how many yards the metres are
                if (yards && num(r, "qty_ordered") > 0)
                    put(r, "description", str(r, "description") + String.format(Locale.ROOT, " (%s m = order %d yards)", BuildList.fmt(num(r, "qty_ordered")), (long) Math.ceil(num(r, "qty_ordered") / YARD_M - 1e-9)));
            } else if (mercyCode != null) {
                unit = num(items.getOrDefault(mercyCode, Map.of()), "standard_unit_cost");
                put(r, "cost_from", "Mercy View price (Items " + items.get(mercyCode).get("item_code") + ")");
            } else if (!asSized.isEmpty()) { unit = num(items.getOrDefault(asSized, Map.of()), "standard_unit_cost"); put(r, "cost_from", "Items cost of " + asSized); }
            else if (!size.isEmpty() && !BuildList.sizesFor(code).isEmpty()) {
                unit = num(items.getOrDefault(code, Map.of()), "standard_unit_cost");
                put(r, "cost_from", "Items cost (no " + size + " item or price yet: type the price)");
            } else { unit = num(items.getOrDefault(code, Map.of()), "standard_unit_cost"); put(r, "cost_from", "Items cost"); }
            put(r, "unit_cost_used", unit);
            // weight for the delivery quote: the sized item's weight, else the item's
            Map<String, Object> wItem = !asSized.isEmpty() && has(items.getOrDefault(asSized, Map.of()), "weight_kg") ? items.get(asSized) : items.getOrDefault(code, Map.of());
            put(r, "line_weight_kg", has(wItem, "weight_kg") ? (Object) (Math.round(num(r, "qty_ordered") * num(wItem, "weight_kg") * 10) / 10.0) : "");
            double line = num(r, "qty_ordered") * unit;
            double lv = vatOverride(r, "Yes".equalsIgnoreCase(str(r, "supplier_charges_vat")) ? line * vat : 0);
            put(r, "line_total_excl_vat", line);
            put(r, "vat", lv);
            put(r, "line_total_incl_vat", line + lv);
            String state = lookupStr(poById, str(r, "po_no"), "order_state");
            put(r, "po_state", state);
            // a service (logistics and delivery) is paid, not received into stock
            boolean service = logistics || "Service".equalsIgnoreCase(lookupStr(items, code, "category"));
            put(r, "qty_outstanding", "Cancelled".equalsIgnoreCase(state) || service ? 0 : Math.max(0, num(r, "qty_ordered") - num(r, "qty_received")));
        }
        // the rate card: each PO's delivery priced from its route and the total weight of its goods
        Map<String, List<DeliveryRates.Option>> poQuotes = new HashMap<>();
        Map<String, Double> poKg = new HashMap<>();
        Set<String> poNoWeight = new HashSet<>();
        for (Map<String, Object> l : rows("PO_Lines")) {
            String c = str(l, "item_code"), po = str(l, "po_no").toLowerCase(Locale.ROOT);
            if (c.isEmpty() || LOGISTICS_CODE.equalsIgnoreCase(c) || "Service".equalsIgnoreCase(lookupStr(items, c, "category")) || num(l, "qty_ordered") <= 0) continue;
            if (has(l, "line_weight_kg")) poKg.merge(po, num(l, "line_weight_kg"), Double::sum); else poNoWeight.add(po);
        }
        for (Map.Entry<String, String[]> e : poRoute.entrySet())
            poQuotes.put(e.getKey(), DeliveryRates.quote(rows("Delivery_Rates"), e.getValue()[0], e.getValue()[1], poKg.getOrDefault(e.getKey(), 0.0), today));
        for (Iterator<Map<String, Object>> it = logisticsEstimates.iterator(); it.hasNext(); ) {
            Map<String, Object> r = it.next();
            String po = str(r, "po_no").toLowerCase(Locale.ROOT);
            List<DeliveryRates.Option> q = poQuotes.getOrDefault(po, List.of());
            if (q.isEmpty()) continue;
            DeliveryRates.Option best = q.get(0);
            double unit = best.price() / Math.max(1, num(r, "qty_ordered"));
            put(r, "cost_from", "ESTIMATE from the rate card: " + best.carrier() + " " + best.how()
                    + (poNoWeight.contains(po) ? " (some items have no weight: may be low)" : "") + ". Type the actual cost when known");
            put(r, "unit_cost_used", unit);
            double line = num(r, "qty_ordered") * unit;
            double lv = vatOverride(r, "Yes".equalsIgnoreCase(str(r, "supplier_charges_vat")) ? line * vat : 0);
            put(r, "line_total_excl_vat", line);
            put(r, "vat", lv);
            put(r, "line_total_incl_vat", line + lv);
            it.remove();
        }
        // the logistics estimate grows with the goods on the order: a small delivery (goods up to logisticsSmallUpTo)
        // at logisticsMin, a large one (goods from logisticsLargeFrom) at logisticsMax, in between in proportion
        if (!logisticsEstimates.isEmpty()) {
            Map<String, Double> goods = new HashMap<>();
            for (Map<String, Object> l : rows("PO_Lines")) {
                String c = str(l, "item_code");
                if (c.isEmpty() || LOGISTICS_CODE.equalsIgnoreCase(c) || "Service".equalsIgnoreCase(lookupStr(items, c, "category"))) continue;
                goods.merge(str(l, "po_no").toLowerCase(Locale.ROOT), num(l, "line_total_excl_vat"), Double::sum);
            }
            for (Map<String, Object> r : logisticsEstimates) {
                double g = goods.getOrDefault(str(r, "po_no").toLowerCase(Locale.ROOT), 0.0), unit = logisticsEstimate(g);
                put(r, "cost_from", String.format(Locale.ROOT, "ESTIMATE for ₦%,.0f of goods (₦%,.0f small to ₦%,.0f large delivery): type the actual cost when it is known",
                        g, setting("logisticsMin", 25_000), setting("logisticsMax", 300_000)));
                put(r, "unit_cost_used", unit);
                double line = num(r, "qty_ordered") * unit;
                double lv = vatOverride(r, "Yes".equalsIgnoreCase(str(r, "supplier_charges_vat")) ? line * vat : 0);
                put(r, "line_total_excl_vat", line);
                put(r, "vat", lv);
                put(r, "line_total_incl_vat", line + lv);
            }
        }
        Map<String, List<Map<String, Object>>> poLines = group("PO_Lines", "po_no");
        Map<String, Map<String, Object>> suppliersByName = index("Suppliers", "supplier_name");
        double supDep = setting("supplierDepositPct", 0.7);
        int creditDays = (int) setting("supplierCreditDays", 30);
        for (Map<String, Object> r : rows("Purchase_Orders")) {
            List<Map<String, Object>> l = poLines.get(str(r, "po_no"));
            put(r, "supplier_id", lookupStr(suppliersByName, str(r, "supplier"), "supplier_id"));
            double sub = sum(l, "line_total_excl_vat"), pv = sum(l, "vat"), total = sub + pv;
            // goods only: a logistics and delivery line is never "received"
            List<Map<String, Object>> goods = l == null ? null : l.stream()
                    .filter(x -> !LOGISTICS_CODE.equalsIgnoreCase(str(x, "item_code")) && !"Service".equalsIgnoreCase(lookupStr(items, str(x, "item_code"), "category"))).toList();
            // total weight and size of the goods, to get a delivery quote (GIG and others ask for both)
            double kg = 0, m3 = 0;
            Set<String> noWeight = new TreeSet<>();
            for (Map<String, Object> x : goods == null ? List.<Map<String, Object>>of() : goods) {
                String c = str(x, "item_code");
                if (c.isEmpty() || num(x, "qty_ordered") <= 0) continue;
                if (has(x, "line_weight_kg")) kg += num(x, "line_weight_kg"); else noWeight.add(c);
                double[] mm = sizeMm(lookupStr(items, c, "size_mm"));
                if (mm != null) m3 += num(x, "qty_ordered") * mm[0] * mm[1] * mm[2] / 1e9;
            }
            put(r, "total_weight_kg", Math.round(kg * 10) / 10.0);
            put(r, "total_volume_m3", Math.round(m3 * 100) / 100.0);
            put(r, "weight_missing", noWeight.isEmpty() ? "" : String.join(", ", noWeight) + (kg > 0 ? " (left out of the total)" : ""));
            List<DeliveryRates.Option> q = poQuotes.getOrDefault(str(r, "po_no").toLowerCase(Locale.ROOT), List.of());
            put(r, "delivery_price", q.isEmpty() ? "" : (Object) q.get(0).price());
            put(r, "delivery_options", q.isEmpty() ? (has(r, "deliver_to") ? "No rate for this route yet: add one in Delivery rates" : "") : DeliveryRates.describe(q));
            double qo = sum(goods, "qty_ordered");
            double qr = has(r, "qty_received") ? num(r, "qty_received") : sum(goods, "qty_received");
            put(r, "subtotal_excl_vat", sub);
            put(r, "vat", pv);
            put(r, "total_incl_vat", total);
            put(r, "qty_ordered", qo);
            put(r, "qty_received", qr);
            put(r, "receipt_status", "Cancelled".equalsIgnoreCase(str(r, "order_state")) ? "Cancelled"
                    : qo == 0 ? "No lines" : qr == 0 ? "Awaiting delivery" : qr < qo ? "Partly received" : "Received");
            put(r, "deposit_due", total * supDep);
            LocalDate exp = date(r, "expected_delivery");
            put(r, "balance_due_date", exp == null ? "" : iso(exp.plusDays(creditDays)));
            put(r, "amount_outstanding", total - num(r, "deposit_paid") - num(r, "balance_paid"));
        }
        for (Map<String, Object> r : rows("Deliveries")) {
            List<DeliveryRates.Option> q = poQuotes.getOrDefault(str(r, "po_no").toLowerCase(Locale.ROOT), List.of());
            put(r, "rate_card_price", q.isEmpty() ? "" : (Object) q.get(0).price());
            put(r, "rate_card_detail", q.isEmpty() ? "No rate for this route yet (Delivery rates)" : DeliveryRates.describe(q));
        }
        Map<String, List<Map<String, Object>>> poBySupplier = group("Purchase_Orders", "supplier");
        for (Map<String, Object> r : rows("Suppliers")) {
            double tot = 0, owed = 0;
            int open = 0;
            for (Map<String, Object> p : poBySupplier.getOrDefault(str(r, "supplier_name"), List.of())) {
                if (!"Cancelled".equalsIgnoreCase(str(p, "order_state"))) tot += num(p, "total_incl_vat");
                owed += num(p, "amount_outstanding");
                String rs = str(p, "receipt_status");
                if ("Awaiting delivery".equals(rs) || "Partly received".equals(rs)) open++;
            }
            put(r, "total_purchases_incl_vat", tot);
            put(r, "open_pos", open);
            put(r, "owed_to_supplier", owed);
        }

        // Work order lines: quantity issued = serialised units on the WO + stock issued to the WO
        Map<String, Double> issued = new CiMap<>();
        for (Map<String, Object> inv : rows("Inventory"))
            if (has(inv, "work_order_no") && has(inv, "item_code"))
                issued.merge((str(inv, "work_order_no") + "|" + str(inv, "item_code")).toLowerCase(Locale.ROOT), 1d, Double::sum);
        for (Map<String, Object> mv : rows("Stock_Movements"))
            if (has(mv, "work_order_no") && has(mv, "item_code"))
                issued.merge((str(mv, "work_order_no") + "|" + str(mv, "item_code") + (has(mv, "size") ? "|" + str(mv, "size") : "")).toLowerCase(Locale.ROOT), num(mv, "qty_out") - ("Return from site".equalsIgnoreCase(str(mv, "type")) ? num(mv, "qty_in") : 0), Double::sum);  // a return from site counts back
        for (Map<String, Object> r : rows("WO_Lines")) {
            String code = str(r, "item_code");
            if (code.isEmpty()) continue;
            String size = str(r, "size");
            put(r, "qty_issued", issued.getOrDefault((str(r, "wo_no") + "|" + code + (size.isEmpty() ? "" : "|" + size)).toLowerCase(Locale.ROOT), 0d));
            put(r, "description", WorkOrderStock.withSize(Optional.of(lookupStr(items, code, "description")).filter(s -> !s.isEmpty()).orElse("Not in Items"), size));
            put(r, "category", lookupStr(items, code, "category"));
            put(r, "unit", lookupStr(items, code, "unit"));
            double req = num(r, "qty_required"), iss = num(r, "qty_issued"), ins = num(r, "qty_installed");
            String asSized = size.isEmpty() ? "" : sized.apply(code, size);
            double unit = num(items.getOrDefault(asSized.isEmpty() ? code : asSized, Map.of()), "standard_unit_cost");
            put(r, "unit_cost", unit);
            if (has(r, "qty_required")) {
                put(r, "qty_still_to_issue", Math.max(0, req - iss));
                put(r, "line_status", ins >= req ? "Installed" : iss >= req ? "Issued" : iss > 0 ? "Part issued" : "Not issued");
                put(r, "line_cost", req * unit);
            }
        }

        // Inventory
        Map<String, Integer> serialCount = new HashMap<>();
        for (Map<String, Object> r : rows("Inventory")) if (has(r, "serial_number")) serialCount.merge(str(r, "serial_number"), 1, Integer::sum);
        int warnDays = (int) setting("warrantyAlertDays", 60);
        for (Map<String, Object> r : rows("Inventory")) {
            String code = str(r, "item_code");
            put(r, "description", lookupStr(items, code, "description"));
            put(r, "category", lookupStr(items, code, "category"));
            put(r, "supplier", lookupStr(poById, str(r, "po_no"), "supplier"));
            double poCost = 0;
            for (Map<String, Object> l : poLines.getOrDefault(str(r, "po_no"), List.of()))
                if (code.equals(str(l, "item_code"))) poCost += num(l, "unit_cost_used");
            put(r, "unit_cost", poCost > 0 ? poCost : num(items.getOrDefault(code, Map.of()), "standard_unit_cost"));
            Object wm = lookup(items, code, "warranty_months");
            put(r, "warranty_months", wm == null ? "" : wm);
            put(r, "customer", lookupStr(salesById, str(r, "sale_id"), "customer"));
            LocalDate inst = date(r, "installed_date");
            put(r, "warranty_start", iso(inst));
            int months = (int) num(r, "warranty_months");
            LocalDate end = inst == null || months <= 0 ? null : inst.plusMonths(months);
            put(r, "warranty_end", iso(end));
            put(r, "days_of_warranty_left", end == null ? "" : (Object) ChronoUnit.DAYS.between(today, end));
            put(r, "warranty_status", end == null ? "Not installed" : end.isBefore(today) ? "Expired"
                    : ChronoUnit.DAYS.between(today, end) <= warnDays ? "Expiring soon" : "Active");
            put(r, "duplicate_serial", !has(r, "serial_number") ? "" : serialCount.getOrDefault(str(r, "serial_number"), 0) > 1 ? "DUPLICATE" : "OK");
        }
        Map<String, Map<String, Object>> invBySerial = index("Inventory", "serial_number");

        // Stock movements
        for (Map<String, Object> r : rows("Stock_Movements")) {
            String code = str(r, "item_code"), size = str(r, "size");
            put(r, "description", WorkOrderStock.withSize(lookupStr(items, code, "description"), size));
            double poCost = 0;
            for (Map<String, Object> l : poLines.getOrDefault(str(r, "po_no"), List.of()))
                if (code.equals(str(l, "item_code")) && size.equalsIgnoreCase(str(l, "size"))) poCost += num(l, "unit_cost_used");
            String asSized = size.isEmpty() ? "" : sized.apply(code, size);
            double unit = poCost > 0 ? poCost : num(items.getOrDefault(asSized.isEmpty() ? code : asSized, Map.of()), "standard_unit_cost");
            put(r, "unit_cost", unit);
            put(r, "value_issued", num(r, "qty_out") * unit);
            // the sale the materials went to: typed in (sold to a customer), else the work order's sale
            put(r, "sale_id_via_wo", has(r, "sale_id") ? str(r, "sale_id") : lookupStr(woById, str(r, "work_order_no"), "sale_id"));
        }

        // Maintenance
        int maintWindow = (int) setting("maintAlertDays", 30);
        for (Map<String, Object> r : rows("Maintenance")) {
            String saleId = str(r, "sale_id");
            Map<String, Object> sale = salesById.get(saleId);
            put(r, "customer", sale == null ? "" : str(sale, "customer"));
            String pkg = sale == null ? "" : str(sale, "package");
            put(r, "package", pkg);
            Map<String, Object> wo = woBySale.get(saleId);
            LocalDate inst = wo == null ? null : date(wo, "actual_completion");
            put(r, "installed_on", iso(inst));
            int year = (int) num(r, "maintenance_year_1_2_3");
            LocalDate start = inst == null || year <= 0 ? null : inst.plusMonths(12L * (year - 1));
            LocalDate end = start == null ? null : start.plusMonths(12).minusDays(1);
            put(r, "cover_starts", iso(start));
            put(r, "cover_ends", iso(end));
            double fee = has(r, "fee_override") ? num(r, "fee_override") : packageMaint.getOrDefault(pkg, 0d);
            put(r, "yearly_fee", fee);
            boolean saleFinanced = sale != null && "Financed".equalsIgnoreCase(str(sale, "sale_type"));
            boolean inLoan = year == 1 && saleFinanced && maintInLoan;
            // year 1 of a cash sale, and the years prepaid after it, are paid upfront with the sale or the deposit
            boolean onSale = !inLoan && sale != null && num(sale, "yearly_maintenance_fee") > 0 && year >= 1 && year <= maintYears(sale)
                    && (year > 1 || !saleFinanced);
            put(r, "how_billed", inLoan ? "Included in loan" : onSale ? (saleFinanced ? "Prepaid with the deposit" : "Paid with the sale") : "Invoice separately");
            double amt = inLoan || onSale ? 0 : fee;
            put(r, "amount_to_invoice_excl_vat", amt);
            put(r, "vat", amt * vat);
            put(r, "total_due", amt * (1 + vat));
            double paid = 0;
            for (Map<String, Object> p : paymentsBySale.getOrDefault(saleId, List.of()))
                if ("Maintenance fee".equalsIgnoreCase(str(p, "payment_type")) && (int) num(p, "instalment_no_maintenance_year") == year) paid += num(p, "amount");
            put(r, "paid", paid);
            double bal = Math.max(0, amt * (1 + vat) - paid);
            put(r, "balance", bal);
            String alert = "";
            if (start != null && !"Completed".equalsIgnoreCase(str(r, "visit_status"))) {
                long toStart = ChronoUnit.DAYS.between(today, start);
                if (bal > 0 && toStart <= maintWindow) alert = "Invoice maintenance fee";
                else if (!has(r, "visit_date") && end != null && end.isBefore(today)) alert = "Visit overdue";
                else if (!has(r, "visit_date") && toStart <= maintWindow) alert = "Schedule visit";
            }
            put(r, "alert", alert);
        }

        // Warranty claims
        for (Map<String, Object> r : rows("Warranty_Claims")) {
            String sn = str(r, "serial_number");
            put(r, "item", lookupStr(invBySerial, sn, "description"));
            put(r, "customer", lookupStr(invBySerial, sn, "customer"));
            put(r, "sale_id", lookupStr(invBySerial, sn, "sale_id"));
            put(r, "warranty_status_at_claim", lookupStr(invBySerial, sn, "warranty_status"));
            LocalDate rep = date(r, "date_reported"), res = date(r, "date_resolved");
            put(r, "days_open", rep == null ? "" : (Object) ChronoUnit.DAYS.between(rep, res != null ? res : today));
        }

        // Technicians
        Map<String, List<Map<String, Object>>> woByTech = group("Work_Orders", "technician");
        for (Map<String, Object> r : rows("Technicians")) {
            List<Map<String, Object>> w = woByTech.getOrDefault(str(r, "name"), List.of());
            int done = 0;
            double earned = 0;
            for (Map<String, Object> x : w) {
                if (Set.of("Completed", "QC passed", "Closed").contains(str(x, "status"))) done++;
                earned += has(x, "technician_fee") ? num(x, "technician_fee") : num(x, "fee_override");
            }
            put(r, "jobs_assigned", w.size());
            put(r, "jobs_completed", done);
            put(r, "fees_earned", earned);
            put(r, "fees_still_owed", sum(w, "balance_owed_to_technician"));
        }

        // Technician performance bonuses (app-only tab): what is still owed on each, and each technician's totals
        for (Map<String, Object> r : rows("Technician_Bonuses")) {
            double award = num(r, "amount_awarded"), paid = num(r, "amount_paid");
            put(r, "still_owed", Math.max(0, round0(award - paid)));
            put(r, "status", award <= 0 ? "" : paid > award + 0.5 ? "Overpaid" : paid >= award - 0.5 ? "Paid" : paid > 0 ? "Part paid" : "Owed");
        }
        Map<String, List<Map<String, Object>>> bonusByTech = group("Technician_Bonuses", "technician");
        for (Map<String, Object> r : rows("Technicians")) {
            List<Map<String, Object>> b = bonusByTech.getOrDefault(str(r, "name"), List.of());
            put(r, "bonuses_awarded", sum(b, "amount_awarded"));
            put(r, "bonuses_still_owed", sum(b, "still_owed"));
        }

        // Technician ratings from customer feedback (app-only Feedback tab)
        Map<String, List<Map<String, Object>>> fbByTech = group("Feedback", "technician");
        for (Map<String, Object> r : rows("Technicians")) {
            int n = 0;
            double total = 0;
            for (Map<String, Object> f : fbByTech.getOrDefault(str(r, "name"), List.of())) {
                double v = num(f, "technician_rating");
                if (v >= 1 && v <= 5) { n++; total += v; }
            }
            put(r, "average_rating", n == 0 ? "" : (Object) (Math.round(total / n * 10) / 10.0));
            put(r, "ratings_received", n);
        }

        // Expenses and misc costs
        for (Map<String, Object> r : rows("Expenses")) {
            double a = num(r, "amount_excl_vat"), v = vatOverride(r, "Yes".equalsIgnoreCase(str(r, "vat_applies")) ? a * vat : 0);
            put(r, "vat", v);
            put(r, "total_incl_vat", a + v);
            String wo = str(r, "wo_no_optional"), po = str(r, "po_no_optional");
            String sale = "";
            if (!wo.isEmpty()) sale = lookupStr(woById, wo, "sale_id");
            else if (!po.isEmpty()) {
                for (Map<String, Object> inv : rows("Inventory"))
                    if (po.equalsIgnoreCase(str(inv, "po_no")) && has(inv, "sale_id")) { sale = str(inv, "sale_id"); break; }
            }
            put(r, "sale_id_linked", sale);
            put(r, "link_check", po.isEmpty() && wo.isEmpty() ? "Overhead (not linked)"
                    : !sale.isEmpty() ? "Linked to " + sale
                    : !wo.isEmpty() ? "WO has no Sale ID" : "PO stock not sold yet: counted as overhead for now");
        }
        Map<String, Double> miscByPo = new HashMap<>(), miscByWo = new HashMap<>();
        for (Map<String, Object> r : rows("Misc_Costs")) {
            double a = num(r, "amount_excl_vat"), v = vatOverride(r, "Yes".equalsIgnoreCase(str(r, "vat_applies")) ? a * vat : 0);
            put(r, "vat", v);
            put(r, "total_incl_vat", a + v);
            if (has(r, "po_no")) miscByPo.merge(str(r, "po_no"), a + v, Double::sum);
            if (has(r, "wo_no")) miscByWo.merge(str(r, "wo_no"), a + v, Double::sum);
        }
        for (Map<String, Object> r : rows("Misc_Costs")) {
            String po = str(r, "po_no"), wo = str(r, "wo_no");
            put(r, "linked_to", !po.isEmpty() && !wo.isEmpty() ? "Both: use one" : !po.isEmpty() ? "Purchase order" : !wo.isEmpty() ? "Work order" : "Not linked");
            put(r, "supplier_customer", !po.isEmpty() ? lookupStr(poById, po, "supplier") : !wo.isEmpty() ? lookupStr(woById, wo, "customer") : "");
            put(r, "sale_id", !wo.isEmpty() ? lookupStr(woById, wo, "sale_id") : "");
            put(r, "total_misc_cost_on_this_po_wo", !po.isEmpty() ? (Object) miscByPo.get(po) : !wo.isEmpty() ? (Object) miscByWo.get(wo) : "");
        }

        payroll(salesById);
        loans();
        siteAssessments();
    }

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    /* Sizing rules shared with the Simulation tab's solar needs simulator (SystemSizer). */
    private Object[] pickUnits(Map<String, Map<String, Object>> items, String category, double need) { return SystemSizer.pickUnits(items, category, need); }

    private String closest(Map<String, Map<String, Object>> items, String category, double size) { return SystemSizer.closest(items, category, size); }

    /**
     * Site assessments: the power needs from the appliance list, a suggested system (inverter, battery bank and panels
     * from Items), what the customer's own equipment covers, the quote made from it and what still needs doing.
     */
    private void siteAssessments() {
        Map<String, Map<String, Object>> items = index("Items", "item_code");
        double share = setting("assessBatteryShare", 0.6), area = setting("panelAreaM2", 2.6);
        int quoteDays = (int) setting("assessQuoteDays", 3);
        Map<String, String> quoteFor = new HashMap<>();
        for (Map<String, Object> q : rows("Quotations"))
            if (has(q, "assessment_id")) quoteFor.merge(str(q, "assessment_id").toUpperCase(Locale.ROOT), str(q, "quote_no"), (a, b) -> b.compareTo(a) > 0 ? b : a);
        for (Map<String, Object> r : rows("Site_Assessments")) {
            double peak = 0, daily = 0;
            boolean hasLoads = false;
            try {
                if (has(r, "load_list")) for (com.fasterxml.jackson.databind.JsonNode a : JSON.readTree(str(r, "load_list"))) {
                    double w = a.path("watts").asDouble(0) * Math.max(1, a.path("qty").asDouble(1));
                    if (w <= 0) continue;
                    hasLoads = true;
                    peak += w;
                    daily += w * a.path("hours").asDouble(0) / 1000;
                }
            } catch (Exception ignored) { /* a broken list shows as no loads */ }
            put(r, "peak_load_w", hasLoads ? round0(peak) : "");
            put(r, "daily_kwh", hasLoads ? round2(daily) : "");
            int fit = num(r, "usable_roof_m2") > 0 && area > 0 ? (int) Math.floor(num(r, "usable_roof_m2") / area) : 0;
            put(r, "panels_that_fit", fit > 0 ? fit : "");
            List<String> checks = new ArrayList<>();
            String sInv = "", sBat = "", sPan = "", invCode = "", batCode = "", panCode = "", ownInv = "", ownBat = "", ownPan = "";
            int invN = 0, batN = 0, panN = 0;
            if (hasLoads) {
                double needKva = SystemSizer.needKva(peak), needKwh = SystemSizer.needKwh(daily, share);
                double hasKva = num(r, "existing_inverter_kva"), hasKwh = num(r, "existing_battery_kwh");
                if (hasKva > 100) checks.add("Their inverter is typed as " + fmt(hasKva) + " kVA: that looks like watts (" + fmt(round2(hasKva / 1000)) + " kVA?)");
                if (hasKwh > 200) checks.add("Their battery is typed as " + fmt(hasKwh) + " kWh: that looks like watt-hours (" + fmt(round2(hasKwh / 1000)) + " kWh?)");
                if (hasKva > 0 && hasKva >= needKva) {
                    invCode = ownInv = closest(items, "Inverter", hasKva); invN = 1;
                    sInv = "Use the customer's own " + fmt(hasKva) + " kVA inverter";
                } else {
                    Object[] p = pickUnits(items, "Inverter", needKva);
                    if (p != null) { invCode = (String) p[0]; invN = (int) p[1]; sInv = invN + " × " + invCode + " (" + fmt((double) p[2]) + " kVA)"; }
                    if (hasKva > 0) checks.add("Their " + fmt(hasKva) + " kVA inverter is too small for a " + fmt(round2(needKva)) + " kVA load");
                }
                if (hasKwh > 0 && hasKwh >= needKwh) {
                    batCode = ownBat = closest(items, "Battery", hasKwh); batN = 1;
                    sBat = "Use the customer's own " + fmt(hasKwh) + " kWh battery";
                } else {
                    Object[] p = pickUnits(items, "Battery", needKwh);
                    if (p != null) { batCode = (String) p[0]; batN = (int) p[1]; sBat = batN + " × " + batCode + " (" + fmt((double) p[2]) + " kWh)"; }
                    if (hasKwh > 0) checks.add("Their " + fmt(hasKwh) + " kWh battery is too small: " + fmt(round2(needKwh)) + " kWh needed");
                }
                // panels: enough to recharge a day's energy, worked out on 620 W panels (else the biggest in Items)
                Object[] sp = SystemSizer.sizingPanel(items);
                String panel = sp == null ? "" : (String) sp[0]; double pw = sp == null ? 0 : (double) sp[1];
                if (pw > 0) {
                    int need = SystemSizer.panelsFor(daily, pw);
                    int theirs = (int) num(r, "existing_panels");
                    panCode = panel;
                    if (theirs > 0 && theirs >= need) { panN = theirs; ownPan = "Yes"; sPan = "Use the customer's own " + theirs + " panels"; }
                    else {
                        panN = need; sPan = need + " × " + panel + " (" + fmt(round2(need * pw / 1000)) + " kWp)";
                        if (theirs > 0) checks.add("Their " + theirs + " panels are not enough: " + need + " needed");
                    }
                    if (fit > 0 && panN > fit) checks.add("The roof fits about " + fit + " panels but " + panN + " are suggested");
                }
            }
            put(r, "suggested_inverter", sInv); put(r, "suggested_battery", sBat); put(r, "suggested_panels", sPan);
            put(r, "s_inv_code", invCode); put(r, "s_inv_n", invN > 0 ? invN : "");
            put(r, "s_bat_code", batCode); put(r, "s_bat_n", batN > 0 ? batN : "");
            put(r, "s_panel_code", panCode); put(r, "s_panel_n", panN > 0 ? panN : "");
            put(r, "own_inv_code", ownInv); put(r, "own_bat_code", ownBat); put(r, "own_panels", ownPan);
            com.fasterxml.jackson.databind.JsonNode audit = SolarAudit.parse(str(r, "audit_json"));
            put(r, "audit_findings", SolarAudit.findings(audit, hasLoads ? peak : 0, hasLoads ? daily : 0));
            boolean auditOnly = str(r, "visit_type").startsWith("Audit");
            String quote = quoteFor.getOrDefault(str(r, "assessment_id").toUpperCase(Locale.ROOT), "");
            put(r, "quote_no", quote);
            String st = str(r, "status");
            LocalDate booked = date(r, "booked_for"), done = date(r, "date_done");
            if ("Booked".equalsIgnoreCase(st) || st.isEmpty()) {
                if (!has(r, "assessor_staff") && !has(r, "assessor_technician")) checks.add("Choose who does the assessment");
                if (booked == null) checks.add("Add the date");
                else if (booked.isBefore(today)) checks.add("The booked day has passed: mark it Done, Cancelled or No-show");
            } else if ("Done".equalsIgnoreCase(st)) {
                if (!hasLoads && !auditOnly) checks.add("Add the appliance list (power needs)");
                if (auditOnly && audit == null) checks.add("Fill in the existing system audit");
                if (auditOnly && !has(r, "audit_verdict")) checks.add("Choose what to do with their system (audit verdict)");
                boolean wantsSale = !auditOnly || str(r, "audit_verdict").startsWith("Upgrade") || str(r, "audit_verdict").startsWith("Replace");
                if (wantsSale && quote.isEmpty() && done != null && ChronoUnit.DAYS.between(done, today) >= quoteDays) checks.add("No quote yet, " + ChronoUnit.DAYS.between(done, today) + " days after the assessment");
            }
            put(r, "check", checks.isEmpty() ? "OK" : String.join("; ", checks));
        }
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(round2(v));
    }

    /** Payroll tab (one row per employee per month) and the Employees pay and referral-bonus columns. */
    private void payroll(Map<String, Map<String, Object>> salesById) {
        Map<String, Map<String, Object>> empByName = index("Employees", "full_name");
        for (Map<String, Object> r : rows("Payroll")) {
            if (!has(r, "employee")) continue;
            Map<String, Object> e = empByName.get(str(r, "employee"));
            put(r, "employee_id", e == null ? "" : str(e, "employee_id"));
            double basic = has(r, "basic_salary_override") ? num(r, "basic_salary_override")
                    : e == null ? 0 : num(e, "monthly_basic_salary");
            put(r, "basic_salary_used", basic);
            double gross = basic + num(r, "allowances") + num(r, "overtime") + num(r, "bonus");
            put(r, "gross_pay", gross);
            put(r, "net_pay", gross - num(r, "paye_tax") - num(r, "employee_pension") - num(r, "other_deductions"));
        }
        int year = (int) setting("reportingYear", today.getYear());
        Map<String, List<Map<String, Object>>> payByEmp = group("Payroll", "employee");
        Map<String, List<Map<String, Object>>> salesByEmp = group("Sales", "referred_by_employee");
        for (Map<String, Object> r : rows("Employees")) {
            if (!has(r, "full_name")) continue;
            double gross = 0, net = 0, bonusPaid = 0;
            for (Map<String, Object> p : payByEmp.getOrDefault(str(r, "full_name"), List.of())) {
                LocalDate m = date(p, "pay_month_any_date_in_month");
                if (m != null && m.getYear() == year) {
                    gross += num(p, "gross_pay");
                    net += num(p, "net_pay");
                }
                if (str(p, "bonus_reason").toLowerCase(Locale.ROOT).startsWith("referral")) bonusPaid += num(p, "bonus");
            }
            put(r, "gross_pay_this_year", gross);
            put(r, "net_pay_this_year", net);
            int referred = 0;
            double earned = 0, flagged = 0, whenAllPaid = 0;
            for (Map<String, Object> s : salesByEmp.getOrDefault(str(r, "full_name"), List.of())) {
                if ("Cancelled".equalsIgnoreCase(str(s, "status"))) continue;
                referred++;
                earned += num(s, "employee_bonus_earned_so_far");
                whenAllPaid += num(s, "employee_referral_bonus");
                if ("Yes".equalsIgnoreCase(str(s, "bonus_paid_on_payroll"))) flagged += num(s, "employee_referral_bonus");
            }
            put(r, "customers_referred", referred);
            put(r, "referral_bonus_earned", earned);
            put(r, "referral_bonus_when_all_paid", whenAllPaid);
            put(r, "referral_bonus_paid_on_payroll", bonusPaid);
            put(r, "referral_bonus_owed", earned - bonusPaid);
            put(r, "paid_per_sales_flags", flagged);
            put(r, "reconciliation", round0(bonusPaid - flagged) == 0 ? "Matches Sales flags"
                    : String.format("Differs by ₦%,.0f", Math.abs(bonusPaid - flagged)));
        }
    }

    /** Years of yearly maintenance prepaid on a quote or sale: 1 to 10 (blank or 0 = 1). Years after the first are paid upfront. */
    public static int maintYears(Map<String, Object> r) {
        double v = num(r, "maintenance_years");
        return v < 1 ? 1 : (int) Math.min(10, Math.floor(v));
    }

    /** Yearly maintenance on a sale or quote: always for a financed sale (it goes into the loan), and for cash only when chosen.
     *  An older cash sale with a maintenance fee typed in counts as chosen. */
    static boolean maintenanceChosen(Map<String, Object> r, boolean financed) {
        String v = str(r, "yearly_maintenance");
        if ("No".equalsIgnoreCase(v) && !financed) return false;
        return financed || "Yes".equalsIgnoreCase(v) || has(r, "maintenance_fee_override");
    }

    /** Company loans (money Empire borrows) and their repayments, as on the Loans and Loan_Payments tabs. */
    private void loans() {
        Map<String, Map<String, Object>> loansById = index("Loans", "loan_id");
        // Loan_Payments in row order: interest on the balance still owed before this payment
        Map<String, Double> principalSoFar = new CiMap<>();
        for (Map<String, Object> r : rows("Loan_Payments")) {
            String id = str(r, "loan_id");
            if (id.isEmpty()) continue;
            Map<String, Object> loan = loansById.get(id);
            put(r, "lender", loan == null ? "Loan not found" : str(loan, "lender"));
            if (!has(r, "amount_paid")) continue;
            double amount = num(r, "amount_paid");
            double before = principalSoFar.getOrDefault(id, 0d);
            double interest;
            if (has(r, "interest_override")) interest = num(r, "interest_override");
            else if (loan == null) interest = 0;
            else {
                double base = "Flat".equalsIgnoreCase(str(loan, "interest_method")) ? num(loan, "amount_borrowed")
                        : num(loan, "amount_borrowed") - before;
                interest = Math.min(amount, round0(base * num(loan, "interest_rate_per_year") / 12));
            }
            double principal = amount - interest;
            principalSoFar.put(id, before + principal);
            put(r, "interest", interest);
            put(r, "principal", principal);
            put(r, "balance_owed_after", (loan == null ? 0 : num(loan, "amount_borrowed")) - (before + principal));
        }
        Map<String, List<Map<String, Object>>> payByLoan = group("Loan_Payments", "loan_id");
        for (Map<String, Object> r : rows("Loans")) {
            String id = str(r, "loan_id");
            double amt = num(r, "amount_borrowed"), rate = num(r, "interest_rate_per_year");
            int term = (int) num(r, "term_months");
            double monthly = 0;
            if (has(r, "amount_borrowed") && term > 0) {
                monthly = has(r, "repayment_override") ? num(r, "repayment_override")
                        : "Flat".equalsIgnoreCase(str(r, "interest_method")) ? round0((amt + amt * rate * term / 12) / term)
                        : round0(pmt(rate / 12, term, amt));
                put(r, "monthly_repayment", monthly);
                put(r, "total_to_repay", monthly * term);
                put(r, "total_interest_over_term", monthly * term - amt);
            }
            List<Map<String, Object>> pays = payByLoan.getOrDefault(id, List.of());
            double paid = sum(pays, "amount_paid"), princ = sum(pays, "principal"), intr = sum(pays, "interest");
            put(r, "paid_to_date", paid);
            put(r, "principal_repaid", princ);
            put(r, "interest_paid", intr);
            double balance = amt - princ;
            put(r, "balance_owed", balance);
            LocalDate first = date(r, "first_repayment_date");
            Integer due = null;
            if (first != null && term > 0) {
                if (today.isBefore(first)) due = 0;
                else {
                    int months = (today.getYear() - first.getYear()) * 12 + today.getMonthValue() - first.getMonthValue()
                            + (today.getDayOfMonth() >= first.getDayOfMonth() ? 1 : 0);
                    due = Math.min(term, months);
                }
            }
            put(r, "repayments_due_to_date", due == null ? "" : (Object) due);
            double arrears = due == null || monthly == 0 ? 0 : Math.max(0, Math.min(due * monthly, monthly * term) - paid);
            put(r, "arrears", due == null || monthly == 0 ? "" : (Object) arrears);
            put(r, "next_due_date", first == null || monthly == 0 || balance <= 0 ? ""
                    : iso(first.plusMonths((long) Math.floor(paid / monthly + 0.01))));
            String status = amt == 0 ? "Enter amount" : balance <= 0 ? "Repaid"
                    : first != null && today.isBefore(first) ? "Not started"
                    : arrears > Math.max(100, monthly * 0.01) ? "Behind" : "Current";
            put(r, "status", status);
        }
    }

    /**
     * A package's cash price (excl. VAT) on a day: cost plus the markup, times the price changes approved by then,
     * rounded. A day of null means today. 0 for an unknown package.
     */
    public double priceOn(String pkg, LocalDate day) {
        Double base = basePrice.get(pkg);
        if (base == null) return 0;
        LocalDate d = day == null ? today : day;
        double f = factorCache.computeIfAbsent(d.toEpochDay(), k -> PriceChanges.factor(rows(PriceChanges.SHEET), d));
        double rounding = setting("priceRounding", 1000);
        return rounding > 0 ? round0(base * f / rounding) * rounding : round0(base * f);
    }

    /** The day a sale is priced on: its quotation's date when it came from one, else the sale date. */
    public LocalDate priceDay(Map<String, Object> sale) {
        String q = str(sale, "quote_no");
        if (!q.isEmpty()) for (Map<String, Object> x : rows("Quotations"))
            if (q.equalsIgnoreCase(str(x, "quote_no")) && date(x, "quote_date") != null) return date(x, "quote_date");
        return date(sale, "sale_date");
    }

    /** The price factor in force today (1 = the preset prices). */
    public double factorToday() { return PriceChanges.factor(rows(PriceChanges.SHEET), today); }

    /** Cash price per package, from the current Items costs (for the app's package list and simulator). */
    public Map<String, Double> packagePrices() {
        return packagePrice;
    }

    /**
     * Each package financed the standard way, as a financed sale works it out: the minimum deposit, the balance (with
     * the first year's maintenance when Settings adds it to the loan) over the standard term at the yearly rate.
     * Naira, excluding VAT (VAT is paid in full with the deposit).
     */
    public Map<String, Map<String, Double>> packageFinance() {
        double minDep = setting("minDeposit", 0.6), apr = setting("apr", 0.25);
        int term = (int) setting("termMonths", 12);
        boolean maintInLoan = settingYes("maintInLoan");
        Map<String, Map<String, Double>> out = new LinkedHashMap<>();
        packagePrice.forEach((name, price) -> {
            if (price == null || price <= 0) return;
            double deposit = round0(price * minDep);
            double maint = maintInLoan ? packageMaint.getOrDefault(name, 0d) : 0;
            double financed = price - deposit + maint;
            Map<String, Double> m = new LinkedHashMap<>();
            m.put("deposit", deposit);
            m.put("maintenance_in_loan", maint);
            m.put("financed", financed);
            m.put("monthly", round0(pmt(apr / 12, term, financed)));
            m.put("term", (double) term);
            out.put(name, m);
        });
        return out;
    }

    /** Standard cost per package (equipment at Items costs plus installation), before the markup. */
    public Map<String, Double> packageCosts() {
        return packageCost;
    }

    /**
     * Shutdown boxes (remote power switch with a Simbase SIM) on financed systems. Power is paid up to the due date of
     * the first instalment not yet fully paid, plus the grace days in Settings; only confirmed payments count (a
     * payment still Pending does not keep the power on). Paid off: unlocked for good.
     */
    private void shutdownBoxes() {
        List<Map<String, Object>> boxes = rows("Shutdown_Boxes");
        if (boxes.isEmpty()) return;
        int grace = (int) setting("graceDays", 2);
        Map<String, Map<String, Object>> sales = index("Sales", "sale_id"), customers = index("Customers", "full_name");
        Map<String, Double> paidBySale = new HashMap<>();
        Map<String, List<Map<String, Object>>> reported = new HashMap<>(); // cash and UBA instalments, any status
        for (Map<String, Object> p : rows("Payments")) {
            if (!"Instalment".equalsIgnoreCase(str(p, "payment_type"))) continue;
            String st = str(p, "payment_status"), sid = str(p, "sale_id").toUpperCase(Locale.ROOT);
            String method = str(p, "method");
            if ("Cash".equalsIgnoreCase(method) || "Bank transfer".equalsIgnoreCase(method)) reported.computeIfAbsent(sid, k -> new ArrayList<>()).add(p);
            if (!st.isEmpty() && !"Confirmed".equalsIgnoreCase(st)) continue;
            paidBySale.merge(sid, num(p, "amount"), Double::sum);
        }
        java.time.LocalDateTime now = today.equals(LocalDate.now(java.time.ZoneId.of("Africa/Lagos")))
                ? java.time.LocalDateTime.now(java.time.ZoneId.of("Africa/Lagos")) : today.atTime(12, 0);
        Map<String, Integer> perSim = new HashMap<>(), perSerial = new HashMap<>();
        for (Map<String, Object> b : boxes) {
            if ("Removed".equalsIgnoreCase(str(b, "status"))) continue;
            if (has(b, "sim_iccid")) perSim.merge(str(b, "sim_iccid").replace(" ", ""), 1, Integer::sum);
            if (has(b, "box_serial")) perSerial.merge(str(b, "box_serial").toUpperCase(Locale.ROOT), 1, Integer::sum);
        }
        for (Map<String, Object> b : boxes) {
            String saleId = str(b, "sale_id");
            Map<String, Object> sale = saleId.isEmpty() ? null : sales.get(saleId);
            Map<String, Object> cust = has(b, "customer") ? customers.get(str(b, "customer")) : null;
            put(b, "customer_id", cust != null ? str(cust, "customer_id") : sale != null ? str(sale, "customer_id") : "");
            String status = str(b, "status"), power = "", check = "OK";
            LocalDate paidUntil = null, next = null;
            Object behind = "", arrears = "";
            boolean inUse = !"Removed".equalsIgnoreCase(status) && !"In stock".equalsIgnoreCase(status);
            if (!saleId.isEmpty() && sale == null) check = "Sale ID not found on Sales";
            else if (inUse && sale == null) check = "Enter the financed sale it is installed for";
            else if (!has(b, "sim_iccid")) check = "Enter the SIM ICCID";
            else if (perSim.getOrDefault(str(b, "sim_iccid").replace(" ", ""), 0) > 1) check = "This SIM is on another box";
            else if (has(b, "box_serial") && perSerial.getOrDefault(str(b, "box_serial").toUpperCase(Locale.ROOT), 0) > 1) check = "This serial no. is on another box";
            else if (sale != null && cust != null && !str(sale, "customer").equalsIgnoreCase(str(b, "customer"))) check = "The customer is not the sale's customer";
            if (!inUse) power = "Not in use";
            else if (sale != null && !"Financed".equalsIgnoreCase(str(sale, "sale_type"))) power = "On (not a financed sale)";
            else if (sale != null) {
                double inst = num(sale, "monthly_instalment");
                int term = (int) num(sale, "term_used_months");
                LocalDate first = date(sale, "first_instalment_date");
                double paid = paidBySale.getOrDefault(saleId.toUpperCase(Locale.ROOT), 0d);
                int full = inst <= 0 ? term : (int) Math.floor((paid + 10) / inst);
                if (term > 0 && full >= term) power = "Unlocked for good (paid off)";
                else if (first == null) power = "On (first instalment date not set)";
                else {
                    next = first.plusMonths(full);
                    paidUntil = next.plusDays(grace);
                    LocalDate asOf = today.minusDays(grace);
                    int due = asOf.isBefore(first) ? 0 : Math.min(term, OpsReports.datedifMonths(first, asOf) + 1);
                    double owe = Math.max(0, due * inst - paid);
                    arrears = round2(owe);
                    behind = inst == 0 ? 0 : (int) Math.ceil(owe / inst - 1e-9);
                    power = today.isAfter(paidUntil) ? "Off: instalment overdue since " + next : "On";
                }
            }
            // a cash or UBA instalment reported but not yet confirmed: the shutoff waits 24 hours, once per instalment
            String pause = "";
            if (power.startsWith("Off") && next != null) {
                java.time.LocalDateTime first = null;
                boolean pending = false;
                int instNo = 0;
                for (Map<String, Object> p : reported.getOrDefault(saleId.toUpperCase(Locale.ROOT), List.of())) {
                    java.time.LocalDateTime at = stamp(str(p, "reported_at"));
                    if (at == null) continue;
                    // for this instalment: its number when given, else reported from the month before it fell due
                    int no = (int) num(p, "instalment_no_maintenance_year");
                    if (no > 0 && sale != null && no != (int) Math.round(java.time.temporal.ChronoUnit.MONTHS.between(
                            java.time.YearMonth.from(date(sale, "first_instalment_date")), java.time.YearMonth.from(next))) + 1) continue;
                    if (no <= 0 && at.toLocalDate().isBefore(next.minusMonths(1))) continue;
                    if (first == null || at.isBefore(first)) first = at;
                    if ("Pending".equalsIgnoreCase(str(p, "payment_status")) || str(p, "payment_status").isEmpty()) pending = true;
                }
                if (first != null && pending && now.isBefore(first.plusHours(24))) {
                    pause = first.plusHours(24).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
                    power = "On: payment reported, waiting for confirmation";
                }
            }
            // an approver kept the power on (part payment, dispute ...)
            LocalDate keep = date(b, "override_until");
            if (power.startsWith("Off") && keep != null && !today.isAfter(keep)) power = "On: approved by " + str(b, "override_by") + " until " + keep;
            put(b, "power", power);
            put(b, "pause_until", pause);
            put(b, "paid_until", paidUntil == null ? "" : paidUntil.toString());
            put(b, "next_due_date", next == null ? "" : next.toString());
            put(b, "instalments_behind", behind);
            put(b, "arrears", arrears);
            put(b, "check", check);
            put(b, "box_state", inUse || has(b, "last_state_sent") ? com.empire.investments.shutdown.G203.state(b) : "");
        }
    }

    /** A payment that does not count anywhere: rejected (never received) or reversed (a wrong entry). */
    public static boolean voided(Map<String, Object> p) {
        String st = str(p, "payment_status");
        return "Rejected".equalsIgnoreCase(st) || "Reversed".equalsIgnoreCase(st);
    }

    static java.time.LocalDateTime stamp(String v) {
        if (v == null || v.length() < 16) return null;
        try { return java.time.LocalDateTime.parse(v.substring(0, 16).replace(' ', 'T')); } catch (Exception e) { return null; }
    }
}
