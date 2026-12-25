package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Competitor prices against our packages: each package's size (inverter kVA, battery kWh, panels kWp) from its parts
 * list, the closest package to a competitor's listing, and our price on the same VAT basis. Also the pitch for a
 * prospect from what they spend on fuel. Package prices themselves are never changed here.
 */
final class Competitors {
    private Competitors() {}

    /** A package's size: inverter kVA, battery kWh and panel kWp in total. */
    record Spec(String name, double kva, double kwh, double kwp) {}

    static Map<String, Spec> specs(JsonNode packages, List<Map<String, Object>> bom) {
        Map<String, Spec> out = new LinkedHashMap<>();
        if (packages == null) return out;
        for (JsonNode p : packages) {
            String name = p.path("name").asText(), key = p.path("bomKey").asText();
            double kva = 0, kwh = 0, w = 0;
            for (Map<String, Object> b : bom) {
                double q = num(b, key), cap = num(b, "capacity");
                if (q <= 0 || cap <= 0) continue;
                switch (str(b, "category").toLowerCase(Locale.ROOT)) {
                    case "inverter" -> kva += q * cap;
                    case "battery" -> kwh += q * cap;
                    case "panel" -> w += q * cap;
                    default -> { }
                }
            }
            out.put(name, new Spec(name, kva, kwh, Math.round(w / 100.0) / 10.0));
        }
        return out;
    }

    /**
     * The package nearest a listing: battery size counts most, then the inverter, then the panels (each as a share
     * of the package's own size, so a 5 kWh gap matters more on a small system). Null when nothing to compare.
     */
    static Spec closest(Collection<Spec> specs, double kva, double kwh, double kwp) {
        if (kva <= 0 && kwh <= 0 && kwp <= 0) return null;
        Spec best = null;
        double bestD = Double.MAX_VALUE;
        for (Spec s : specs) {
            if (s.kwh() <= 0 && s.kva() <= 0) continue;
            if (kwp > 0 && s.kwp() <= 0) continue;          // a listing with panels is not a no-panel Basic package
            double d = 0;
            if (kwh > 0) d += 3 * Math.abs(Math.log(kwh / Math.max(s.kwh(), 0.1)));
            if (kva > 0) d += 2 * Math.abs(Math.log(kva / Math.max(s.kva(), 0.1)));
            if (kwp > 0) d += Math.abs(Math.log(kwp / Math.max(s.kwp(), 0.1)));
            if (d < bestD) { bestD = d; best = s; }
        }
        return best;
    }

    /** Fills a Competitor_Prices row's worked-out columns. prices are our package prices excl. VAT. */
    static void fill(Map<String, Object> r, Map<String, Spec> specs, Map<String, Double> prices, double vat) {
        Spec s = closest(specs.values(), num(r, "inverter_kva"), num(r, "battery_kwh"), num(r, "panels_kwp"));
        double their = num(r, "price");
        double kwh = num(r, "battery_kwh");
        r.put("their_per_kwh", their > 0 && kwh > 0 ? round0(their / kwh) : "");
        if (s == null || !prices.containsKey(s.name())) {
            r.put("closest_package", has(r, "battery_kwh") || has(r, "inverter_kva") ? "No close package" : "Type the inverter, battery or panels");
            r.put("our_price", ""); r.put("we_are", ""); r.put("our_per_kwh", "");
            return;
        }
        // we compare like with like: with VAT unless they clearly list it without
        boolean exVat = "No".equalsIgnoreCase(str(r, "price_vat"));
        double ours = round0(prices.get(s.name()) * (exVat ? 1 : 1 + vat));
        r.put("closest_package", s.name() + " (" + fmt(s.kva()) + " kVA, " + fmt(s.kwh()) + " kWh" + (s.kwp() > 0 ? ", " + fmt(s.kwp()) + " kWp" : "") + ")");
        r.put("our_price", ours);
        r.put("we_are", their > 0 ? Math.round((ours / their - 1) * 10000) / 10000.0 : "");
        r.put("our_per_kwh", s.kwh() > 0 ? round0(ours / s.kwh()) : "");
    }

    /** The package name in a closest_package value ("Standard (2 bed) (10 kVA, 15 kWh, 6.2 kWp)" gives "Standard (2 bed)"). */
    static String packageOf(String closest, Collection<String> names) {
        for (String n : names) if (closest.startsWith(n + " (")) return n;
        return "";
    }

    /**
     * What to say to a prospect: what their generator costs them, and the package that pays for itself soonest
     * without being too small (a fuel bill of ₦150,000+ a month is a 3-bed load or more).
     */
    static String pitch(double fuelMonth, Map<String, Double> pricesInclVat) {
        if (fuelMonth <= 0) return "Ask what they spend on diesel or petrol a month";
        String pkg = fuelMonth >= 400_000 ? "Heavy (5 bed)" : fuelMonth >= 250_000 ? "Heavy (4 bed)" : fuelMonth >= 150_000 ? "Premium (3 bed)"
                : fuelMonth >= 80_000 ? "Standard (2 bed)" : "Starter (1 bed)";
        Double price = pricesInclVat.get(pkg);
        String s = "Spends about ₦" + String.format(Locale.ENGLISH, "%,.0f", fuelMonth) + " a month on fuel (₦"
                + String.format(Locale.ENGLISH, "%,.0f", fuelMonth * 12) + " a year).";
        if (price == null || price <= 0) return s;
        return s + " " + pkg + " at ₦" + String.format(Locale.ENGLISH, "%,.0f", price) + " pays for itself in about "
                + fmt(Math.round(price / fuelMonth * 10) / 10.0) + " months of what they spend on fuel now.";
    }

    static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }
}
