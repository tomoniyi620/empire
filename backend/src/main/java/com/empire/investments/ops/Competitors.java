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

    /** Units of one part: how many, which item, and what they cost at Items costs. */
    record Part(String code, double n, double cap, double cost) {}

    /**
     * The cheapest way to reach `need` (kVA, kWh or W) with one kind of part from the parts lists: n of the same item,
     * n rounded up. Null when the parts lists have no such part with a size and a cost.
     */
    static Part cheapest(List<Map<String, Object>> bom, String category, double need) {
        if (need <= 0) return null;
        Part best = null;
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> b : bom) {
            String code = str(b, "item_code");
            double cap = num(b, "capacity"), unit = num(b, "unit_cost");
            if (!category.equalsIgnoreCase(str(b, "category")) || cap <= 0 || unit <= 0 || !seen.add(code.toLowerCase(Locale.ROOT))) continue;
            double n = Math.ceil(need / cap - 1e-9);
            Part p = new Part(code, n, cap, n * unit);
            if (best == null || p.cost() < best.cost() - 0.5 || (Math.abs(p.cost() - best.cost()) <= 0.5 && p.n() < best.n())) best = p;
        }
        return best;
    }

    /** What a custom quote for a listing's size would be built from, at Items costs (installation not included). */
    record Build(double cost, String text) {}

    /**
     * The listing's size built from our parts: the inverter, batteries and panels for exactly its kVA, kWh and kWp
     * (the cheapest of our items, rounded up to whole units), and the rest of the closest package's parts as they are.
     * A size the listing does not give keeps the package's own parts.
     */
    static Build build(String bomKey, List<Map<String, Object>> bom, double kva, double kwh, double kwp) {
        double cost = 0;
        List<String> text = new ArrayList<>();
        Map<String, Part> sized = new HashMap<>();
        sized.put("inverter", cheapest(bom, "inverter", kva));
        sized.put("battery", cheapest(bom, "battery", kwh));
        sized.put("panel", cheapest(bom, "panel", kwp * 1000));
        for (Map<String, Object> b : bom) {
            double q = num(b, bomKey);
            if (q <= 0) continue;
            String cat = str(b, "category").toLowerCase(Locale.ROOT);
            if (sized.get(cat) != null) continue;           // replaced by the listing's size
            cost += q * num(b, "unit_cost");
        }
        for (String cat : List.of("inverter", "battery", "panel")) {
            Part p = sized.get(cat);
            if (p == null) continue;
            cost += p.cost();
            double total = p.n() * p.cap();
            text.add(fmt(p.n()) + " × " + p.code() + " (" + (cat.equals("panel") ? fmt(Math.round(total / 100.0) / 10.0) + " kWp"
                    : fmt(Math.round(total * 10) / 10.0) + (cat.equals("inverter") ? " kVA" : " kWh")) + ")");
        }
        return new Build(cost, String.join(", ", text));
    }

    /**
     * Fills a Competitor_Prices row's worked-out columns: our price for the same size, as a custom quote would be (the
     * parts for the listing's size plus the closest package's other parts and installation, at that package's markup
     * and approved price changes), on the same VAT basis. prices and costs are per package, excl. VAT.
     */
    static void fill(Map<String, Object> r, Map<String, Spec> specs, Map<String, Double> prices, Map<String, Double> costs,
                     JsonNode packages, List<Map<String, Object>> bom, double vat, double rounding) {
        double kva = num(r, "inverter_kva"), kwh = num(r, "battery_kwh"), kwp = num(r, "panels_kwp");
        Spec s = closest(specs.values(), kva, kwh, kwp);
        double their = num(r, "price");
        r.put("their_per_kwh", their > 0 && kwh > 0 ? round0(their / kwh) : "");
        if (s == null || !prices.containsKey(s.name())) {
            r.put("closest_package", has(r, "battery_kwh") || has(r, "inverter_kva") ? "No close package" : "Type the inverter, battery or panels");
            r.put("our_price", ""); r.put("we_are", ""); r.put("our_per_kwh", ""); r.put("our_build", "");
            return;
        }
        String key = "";
        double install = 0;
        if (packages != null) for (JsonNode p : packages)
            if (s.name().equals(p.path("name").asText())) { key = p.path("bomKey").asText(); install = p.path("installCost").asDouble(0); }
        double price = prices.get(s.name()), cost = costs.getOrDefault(s.name(), 0.0);
        double exVatOurs = price;
        String built = "";
        if (!key.isEmpty() && cost > 0) {
            Build b = build(key, bom, kva, kwh, kwp);
            double custom = (b.cost() + install) * (price / cost);
            exVatOurs = rounding > 0 ? Math.round(custom / rounding) * rounding : Math.round(custom);
            built = b.text() + (b.text().isEmpty() ? "" : ", ") + "the rest of " + s.name() + "'s parts and its installation";
        }
        // we compare like with like: with VAT unless they clearly list it without
        boolean exVat = "No".equalsIgnoreCase(str(r, "price_vat"));
        double ours = round0(exVatOurs * (exVat ? 1 : 1 + vat));
        r.put("closest_package", s.name() + " (" + fmt(s.kva()) + " kVA, " + fmt(s.kwh()) + " kWh" + (s.kwp() > 0 ? ", " + fmt(s.kwp()) + " kWp" : "") + ")");
        r.put("our_build", built);
        r.put("our_price", ours);
        r.put("we_are", their > 0 ? Math.round((ours / their - 1) * 10000) / 10000.0 : "");
        double perKwh = kwh > 0 ? kwh : s.kwh();
        r.put("our_per_kwh", perKwh > 0 ? round0(ours / perKwh) : "");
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
