package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * The running-cost comparison printed on a quote: what the customer spends now on a generator (fuel and servicing)
 * and on the grid, against the solar system's price, and how soon it pays for itself. Estimates only:
 * <ul>
 *   <li>the generator: from the site assessment (its kVA: up to 7.5 kVA petrol, bigger diesel; hours = waking hours
 *       without grid), else Settings (genHoursPerDay, genPetrolLitresPerHour) for a petrol generator;</li>
 *   <li>fuel prices: the latest in Market figures; with none, there is no comparison (never ₦0);</li>
 *   <li>the grid: only when the assessment has the daily energy use and grid hours (gridTariffPerKwh, Band A).</li>
 * </ul>
 * Settings → quoteRunningCostsOn switches it off; a quote's running_costs = No leaves it off that quote.
 */
final class RunningCosts {

    private RunningCosts() {}

    static final double DAYS = 30.4;
    static final double WAKING_HOURS = 16;

    /** The comparison, or {available: false, reason} when it cannot be worked out. */
    static Map<String, Object> build(Map<String, List<Map<String, Object>>> d, JsonNode settings, double price, String assessmentId,
                                     String showOnQuote, double maintenancePerYear) {
        Map<String, Object> out = new LinkedHashMap<>();
        if ("no".equalsIgnoreCase(settings.path("quoteRunningCostsOn").asText("Yes").trim())) return off(out, "Switched off in Settings");
        if ("no".equalsIgnoreCase(showOnQuote == null ? "" : showOnQuote.trim())) return off(out, "Left off this quote");
        if (price <= 0) return off(out, "No price yet");

        Map<String, Object> sa = null;
        if (assessmentId != null && !assessmentId.isBlank())
            for (Map<String, Object> a : d.getOrDefault("Site_Assessments", List.of()))
                if (str(a, "assessment_id").equalsIgnoreCase(assessmentId.trim())) sa = a;

        // the latest fuel prices typed in Market figures
        double petrol = latest(d, "petrol_price"), diesel = latest(d, "diesel_price");

        double kva = sa == null ? 0 : num(sa, "generator_kva");
        boolean useDiesel = kva > 7.5;
        double fuelPrice = useDiesel ? diesel : petrol;
        if (fuelPrice <= 0) return off(out, "No " + (useDiesel ? "diesel" : "petrol") + " price in Market figures yet");

        double gridHours = sa != null && has(sa, "grid_hours_day") ? Math.max(0, Math.min(24, num(sa, "grid_hours_day"))) : Double.NaN;
        double genHours = Double.isNaN(gridHours) ? set(settings, "genHoursPerDay", 8)
                : Math.max(2, Math.round(WAKING_HOURS * (1 - gridHours / 24)));
        double lph = kva > 0 ? (useDiesel ? Math.max(1.0, 0.22 * kva) : Math.max(0.6, 0.3 * kva))
                : set(settings, "genPetrolLitresPerHour", 1.0);
        double fuelMonth = round(lph * genHours * DAYS * fuelPrice);
        double service = round(set(settings, "genServicePerMonth", 15000));
        double genMonth = fuelMonth + service;

        double dailyKwh = sa == null ? 0 : num(sa, "daily_kwh");
        double tariff = set(settings, "gridTariffPerKwh", 209.5);
        double gridMonth = !Double.isNaN(gridHours) && gridHours > 0 && dailyKwh > 0 && tariff > 0
                ? round(dailyKwh * (gridHours / 24) * DAYS * tariff) : 0;

        double upkeepMonth = maintenancePerYear > 0 ? round(maintenancePerYear / 12) : 0;
        double saving = genMonth - upkeepMonth;
        out.put("available", true);
        out.put("generator", row("label", (kva > 0 ? fmt(kva) + " kVA " + (useDiesel ? "diesel" : "petrol") : useDiesel ? "Diesel" : "Petrol") + " generator, " + fmt(genHours) + " hours a day",
                "fuel_month", fuelMonth, "service_month", service, "month", genMonth, "five_years", genMonth * 60));
        if (gridMonth > 0)
            out.put("grid", row("label", "Grid power, about " + fmt(gridHours) + " hours a day (when it is on)", "month", gridMonth, "five_years", gridMonth * 60));
        out.put("solar", row("label", "This solar system", "price", price, "upkeep_month", upkeepMonth));
        out.put("payback_months", saving > 0 ? Math.round(price / saving) : null);
        out.put("five_year_saving", saving > 0 ? Math.round((saving * 60 - price) / 10000.0) * 10000 : null);
        out.put("basis", "Estimates: " + (useDiesel ? "diesel" : "petrol") + " at ₦" + String.format(Locale.ENGLISH, "%,.0f", fuelPrice) + " a litre, about "
                + fmt(Math.round(lph * 10) / 10.0) + " litre" + (lph == 1 ? "" : "s") + " an hour, ₦" + String.format(Locale.ENGLISH, "%,.0f", service)
                + " a month for servicing" + (gridMonth > 0 ? ", grid at ₦" + fmt(tariff) + " per kWh" : "")
                + (sa != null ? ", from your site assessment" : "") + ". Your actual costs depend on your usage and on fuel prices.");
        return out;
    }

    /**
     * For the website and flier: each package against the typical generator for that home (the package's genKva in
     * the schema). {available, petrol, diesel, hours, fuelMonth, packages: [{name, price, generator, fuel_month,
     * service_month, gen_month, gen_five_years, payback_months, five_year_saving}], basis}.
     */
    static Map<String, Object> forPackages(Map<String, List<Map<String, Object>>> d, JsonNode settings, JsonNode packages, Map<String, Double> prices) {
        Map<String, Object> out = new LinkedHashMap<>();
        double petrol = latest(d, "petrol_price"), diesel = latest(d, "diesel_price");
        double hours = set(settings, "genHoursPerDay", 8);
        double service = round(set(settings, "genServicePerMonth", 15000));
        // for the cost calculator, which works even with no fuel prices yet (the visitor types theirs)
        out.put("service_month", service);
        out.put("grid_tariff", set(settings, "gridTariffPerKwh", 209.5));
        out.put("catalogue", catalogue(d, packages, prices));
        if (petrol > 0) out.put("petrol", petrol);
        if (diesel > 0) out.put("diesel", diesel);
        if (petrol <= 0 && diesel <= 0) return off(out, "No fuel prices in Market figures yet");
        List<Map<String, Object>> list = new ArrayList<>();
        boolean usedPetrol = false, usedDiesel = false;
        for (JsonNode p : packages) {
            double kva = p.path("genKva").asDouble(0), price = prices.getOrDefault(p.path("name").asText(), 0d);
            if (kva <= 0 || price <= 0) continue;
            boolean useDiesel = kva > 7.5;
            double fuel = useDiesel ? diesel : petrol;
            if (fuel <= 0) continue;
            usedPetrol |= !useDiesel; usedDiesel |= useDiesel;
            double lph = useDiesel ? Math.max(1.0, 0.22 * kva) : Math.max(0.6, 0.3 * kva);
            double fuelMonth = round(lph * hours * DAYS * fuel), genMonth = fuelMonth + service;
            double upkeep = round(p.path("maintFee").asDouble(0) / 12), saving = genMonth - upkeep;
            list.add(row("name", p.path("name").asText(), "price", price,
                    "generator", fmt(kva) + " kVA " + (useDiesel ? "diesel" : "petrol"), "litres_hour", Math.round(lph * 10) / 10.0,
                    "fuel_month", fuelMonth, "service_month", service, "gen_month", genMonth, "gen_five_years", genMonth * 60,
                    "payback_months", saving > 0 ? Math.round(price / saving) : null,
                    "five_year_saving", saving > 0 ? Math.round((saving * 60 - price) / 10000.0) * 10000 : null));
        }
        if (list.isEmpty()) return off(out, "No packages to compare");
        list.sort(Comparator.comparingDouble(m -> (double) m.get("price")));
        out.put("available", true);
        LocalDate asOf = latestMonth(d, "petrol_price");
        if (asOf != null) out.put("fuel_as_of", asOf.toString());
        out.put("petrol", petrol);
        out.put("diesel", diesel);
        out.put("hours", hours);
        out.put("packages", list);
        out.put("basis", "Estimates: the generator usually used for that size of home, run " + fmt(hours) + " hours a day"
                + (usedPetrol ? ", petrol at ₦" + String.format(Locale.ENGLISH, "%,.0f", petrol) + " a litre" : "")
                + (usedDiesel ? ", diesel at ₦" + String.format(Locale.ENGLISH, "%,.0f", diesel) + " a litre" : "")
                + ", ₦" + String.format(Locale.ENGLISH, "%,.0f", service) + " a month for servicing. Payback counts the solar package's optional yearly maintenance."
                + " Your actual costs depend on your usage and on fuel prices.");
        return out;
    }


    /**
     * Every package with a price, for the website's cost calculator to match a home's daily use against: {name, price,
     * maint_year, daily_min, daily_max (kWh a day, from the schema's dailyUse "4-7"), panels (solar panels in its
     * Package_BOM; 0 means battery backup charged from the grid), gen_kva}. Cheapest first.
     */
    static List<Map<String, Object>> catalogue(Map<String, List<Map<String, Object>>> d, JsonNode packages, Map<String, Double> prices) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (JsonNode p : packages) {
            String name = p.path("name").asText();
            double price = prices.getOrDefault(name, 0d);
            String[] use = p.path("dailyUse").asText("").split("-");
            double lo, hi;
            try {
                lo = Double.parseDouble(use[0].trim());
                hi = use.length > 1 ? Double.parseDouble(use[1].trim()) : lo;
            } catch (Exception e) { continue; }
            if (price <= 0 || hi <= 0) continue;
            String key = p.path("bomKey").asText("");
            double panels = 0;
            for (Map<String, Object> b : d.getOrDefault("Package_BOM", List.of()))
                if (str(b, "item_code").toUpperCase(Locale.ROOT).startsWith("PV") && !key.isEmpty()) panels += num(b, key);
            list.add(row("name", name, "price", price, "maint_year", p.path("maintFee").asDouble(0), "daily_min", lo, "daily_max", hi,
                    "panels", Math.round(panels), "gen_kva", p.path("genKva").isNumber() ? p.path("genKva").asDouble() : null));
        }
        list.sort(Comparator.comparingDouble(m -> (double) m.get("price")));
        return list;
    }

    private static Map<String, Object> off(Map<String, Object> out, String reason) {
        out.put("available", false);
        out.put("reason", reason);
        return out;
    }

    /** The month of the latest figure for k (null when there is none). */
    static LocalDate latestMonth(Map<String, List<Map<String, Object>>> d, String k) {
        LocalDate best = null;
        for (Map<String, Object> r : d.getOrDefault("Market_Indicators", List.of())) {
            LocalDate m = date(r, "month");
            if (m != null && has(r, k) && num(r, k) > 0 && (best == null || m.isAfter(best))) best = m;
        }
        return best;
    }

    private static double latest(Map<String, List<Map<String, Object>>> d, String k) {
        LocalDate best = null;
        double v = 0;
        for (Map<String, Object> r : d.getOrDefault("Market_Indicators", List.of())) {
            LocalDate m = date(r, "month");
            if (m == null || !has(r, k) || num(r, k) <= 0) continue;
            if (best == null || m.isAfter(best)) { best = m; v = num(r, k); }
        }
        return v;
    }

    private static double set(JsonNode s, String k, double dflt) {
        JsonNode n = s.path(k);
        if (n.isNumber()) return n.asDouble();
        try { return Double.parseDouble(n.asText("").trim()); } catch (Exception e) { return dflt; }
    }

    private static double round(double v) { return Math.round(v / 100.0) * 100.0; }

    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }
}
