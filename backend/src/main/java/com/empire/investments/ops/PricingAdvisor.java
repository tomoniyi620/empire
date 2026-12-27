package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;
import static com.empire.investments.ops.OpsReports.*;

/**
 * Pricing and competitiveness, for Business insights: each package's price today, what it really costs (the latest
 * supplier price lists, else Items costs, plus installation), the markup and profit; where we sit against the
 * competitor prices recorded; and advice on when to raise or lower prices and by how much (the dollar rate,
 * inflation, supplier costs, the market), and when a promotion makes sense. Prices change only when the owner
 * approves a change in Business insights → Pricing.
 */
final class PricingAdvisor {
    private PricingAdvisor() {}

    /** One package: price excl. VAT today, real cost, the imported part of that cost, and its size. */
    record Pkg(String name, double price, double cost, double imported, Competitors.Spec spec) {
        double markup() { return cost > 0 ? price / cost - 1 : 0; }
        double profit() { return price - cost; }
    }

    /** A piece of advice for the Advice table: rank (1 = most urgent), priority, area, text. */
    record Tip(int rank, String priority, String area, String text) {}

    private static final Set<String> IMPORTED = Set.of("panel", "inverter", "battery", "monitoring");

    /** The real cost of each item: the latest supplier price (excl. VAT, cheapest that day), else the Items cost. */
    static Map<String, Double> realUnitCosts(Ctx c) {
        Map<String, Double> out = new HashMap<>();
        Map<String, LocalDate> when = new HashMap<>();
        for (Map<String, Object> s : c.rows("Supplier_Prices")) {
            String code = str(s, "item_code").toLowerCase(Locale.ROOT);
            double v = num(s, "unit_cost_excl_vat");
            LocalDate d = date(s, "price_list_date");
            if (code.isEmpty() || v <= 0) continue;
            LocalDate was = when.get(code);
            if (was == null || (d != null && d.isAfter(was)) || (Objects.equals(d, was) && v < out.get(code))) { out.put(code, v); when.put(code, d); }
        }
        return out;
    }

    /** The newest supplier price list date (null if none). */
    static LocalDate latestPriceList(Ctx c) {
        LocalDate best = null;
        for (Map<String, Object> s : c.rows("Supplier_Prices")) {
            LocalDate d = date(s, "price_list_date");
            if (d != null && (best == null || d.isAfter(best))) best = d;
        }
        return best;
    }

    /** The packages at the price factor given (1 = preset prices, PriceChanges.factor for today's). */
    static List<Pkg> packages(Ctx c, double factor) {
        List<Pkg> out = new ArrayList<>();
        JsonNode pk = c.packages;
        if (pk == null) return out;
        double markup = c.set("markup", 0.2), rounding = c.set("priceRounding", 1000);
        Map<String, Double> real = realUnitCosts(c);
        Map<String, String> cat = new HashMap<>();
        for (Map<String, Object> it : c.rows("Items")) cat.put(str(it, "item_code").toLowerCase(Locale.ROOT), str(it, "category").toLowerCase(Locale.ROOT));
        Map<String, Competitors.Spec> specs = Competitors.specs(pk, c.rows("Package_BOM"));
        for (JsonNode p : pk) {
            String name = p.path("name").asText(), key = p.path("bomKey").asText();
            double install = p.path("installCost").asDouble(0), std = install, cost = install, imported = 0;
            for (Map<String, Object> b : c.rows("Package_BOM")) {
                double q = num(b, key);
                if (q <= 0) continue;
                String code = str(b, "item_code").toLowerCase(Locale.ROOT);
                double unit = real.getOrDefault(code, num(b, "unit_cost"));
                std += q * num(b, "unit_cost");
                cost += q * unit;
                if (IMPORTED.contains(cat.getOrDefault(code, str(b, "category").toLowerCase(Locale.ROOT)))) imported += q * unit;
            }
            if (std <= install) continue;
            double price = std * (1 + markup) * factor;
            price = rounding > 0 ? Math.round(price / rounding) * rounding : Math.round(price);
            out.add(new Pkg(name, price, cost, imported, specs.get(name)));
        }
        return out;
    }

    /** Packages whose price at this factor would earn less than the markup in Settings on their real cost. */
    static List<String> belowFloor(Ctx c, double factor) {
        double min = c.set("markup", 0.2);
        List<String> out = new ArrayList<>();
        for (Pkg p : packages(c, factor))
            if (p.cost() > 0 && p.price() < p.cost() * (1 + min) - 1)
                out.add(p.name() + " (" + money(p.price()) + ", real cost " + money(p.cost()) + ", markup " + pct1(p.markup()) + ")");
        return out;
    }

    /** Adds the Pricing and Competitiveness blocks; returns the advice. salesGrowth: last 3 months on the 3 before (NaN if unknown). */
    static List<Tip> build(Ctx c, Map<String, Object> r, double salesGrowth) {
        List<Tip> tips = new ArrayList<>();
        double target = c.set("markup", 0.2);
        double factor = PriceChanges.factor(c.rows(PriceChanges.SHEET), c.today);
        List<Pkg> pk = packages(c, factor);
        if (pk.isEmpty()) return tips;
        List<Map<String, Object>> approved = PriceChanges.approved(c.rows(PriceChanges.SHEET));
        Map<String, Object> last = null;
        for (Map<String, Object> a : approved) if (!date(a, "effective_from").isAfter(c.today)) last = a;
        LocalDate since = last == null ? null : date(last, "effective_from");

        // ---- the market: dollar rate and inflation since prices were last set
        List<Map<String, Object>> mk = new ArrayList<>(c.rows("Market_Indicators"));
        mk.removeIf(x -> date(x, "month") == null);
        mk.sort(Comparator.comparing(x -> date(x, "month")));
        double rate = 0, infl = 0;
        for (Map<String, Object> x : mk) { if (has(x, "usd_rate")) rate = num(x, "usd_rate"); if (has(x, "inflation_pct")) infl = num(x, "inflation_pct"); }
        double refRate = last != null && num(last, "usd_rate_at") > 0 ? num(last, "usd_rate_at") : c.set("costsAtUsdRate", 0);
        String refWhat = last != null && num(last, "usd_rate_at") > 0 ? "at the last price change (" + since + ")" : "when Items costs were priced (Settings)";
        if (refRate <= 0 && rate > 0) {   // fall back to 3 months ago
            YearMonth back = YearMonth.from(c.today).minusMonths(3);
            for (Map<String, Object> x : mk) if (has(x, "usd_rate") && !YearMonth.from(date(x, "month")).isAfter(back)) refRate = num(x, "usd_rate");
            refWhat = "3 months ago";
        }
        double fx = rate > 0 && refRate > 0 ? rate / refRate - 1 : Double.NaN;
        LocalDate costsFrom = since != null ? since : c.today.minusMonths(3);
        double months = Math.max(0, ChronoUnit.DAYS.between(costsFrom, c.today) / 30.44);

        double cost = 0, imported = 0, price = 0;
        double worst = Double.MAX_VALUE;
        String worstName = "";
        for (Pkg p : pk) {
            cost += p.cost(); imported += p.imported(); price += p.price();
            if (p.markup() < worst) { worst = p.markup(); worstName = p.name(); }
        }
        double impShare = cost > 0 ? imported / cost : 0;
        LocalDate list = latestPriceList(c);
        boolean freshList = list != null && !list.isBefore(c.today.minusDays(45));
        // supplier price lists newer than the reference already carry the dollar move; else estimate it
        double fxPart = Double.isNaN(fx) || freshList ? 0 : impShare * fx;
        double inflPart = infl > 0 ? (1 - impShare) * infl * months / 12 : 0;
        double toKeepMargin = worst < target + 0.02 && worst > -1 ? (1 + target + 0.02) / (1 + worst) - 1 : 0;
        double suggest = Math.max(toKeepMargin, fxPart + inflPart);
        suggest = Math.round(suggest * 200) / 200.0;   // to the nearest 0.5%

        // ---- competitors: the last 6 months of listings, against each package
        Map<String, List<Double>> market = new HashMap<>();
        int listings = 0;
        LocalDate newest = null;
        Set<String> names = new LinkedHashSet<>();
        for (Pkg p : pk) names.add(p.name());
        for (Map<String, Object> x : c.rows("Competitor_Prices")) {
            LocalDate d = date(x, "date_seen");
            if (d == null || d.isBefore(c.today.minusMonths(6)) || num(x, "price") <= 0) continue;
            String pkg = Competitors.packageOf(str(x, "closest_package"), names);
            if (pkg.isEmpty()) continue;
            // on the same basis as ours excl. VAT: their price less VAT unless they list it without
            double vat = c.set("vatRate", 0.075);
            double theirs = "No".equalsIgnoreCase(str(x, "price_vat")) ? num(x, "price") : num(x, "price") / (1 + vat);
            // a listing of another size counts at the package's size: theirs scaled by our package price over our price
            // for their size (a custom quote), so a bigger or smaller system does not look cheaper or dearer than it is
            double ours = num(x, "our_price"), pkgPrice = 0;
            for (Pkg p : pk) if (p.name().equals(pkg)) pkgPrice = p.price();
            if (ours > 0 && pkgPrice > 0) {
                double oursExVat = "No".equalsIgnoreCase(str(x, "price_vat")) ? ours : ours / (1 + vat);
                theirs = theirs * pkgPrice / oursExVat;
            }
            market.computeIfAbsent(pkg, k -> new ArrayList<>()).add(theirs);
            listings++;
            if (newest == null || d.isAfter(newest)) newest = d;
        }
        int above = 0, below = 0, compared = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Pkg p : pk) {
            List<Double> m = market.getOrDefault(p.name(), List.of());
            double med = median(m);
            Object pos = "";
            if (!m.isEmpty()) {
                compared++;
                double v = p.price() / med - 1;
                pos = Math.round(v * 1000) / 1000.0;
                if (v > 0.10) above++;
                if (v < -0.10) below++;
            }
            double kwh = p.spec() == null ? 0 : p.spec().kwh();
            double after = p.price() * (1 + suggest);
            rows.add(row("package", p.name(), "price", p.price(), "cost", Math.round(p.cost()), "markup", Math.round(p.markup() * 1000) / 1000.0,
                    "profit", Math.round(p.profit()), "per_kwh", kwh > 0 ? Math.round(p.price() / kwh) : "",
                    "n", m.size(), "low", m.isEmpty() ? "" : Math.round(Collections.min(m)), "median", m.isEmpty() ? "" : Math.round(med),
                    "high", m.isEmpty() ? "" : Math.round(Collections.max(m)), "position", pos,
                    "promo_room", p.cost() > 0 ? Math.max(0, Math.round((1 - p.cost() * (1 + target) / p.price()) * 1000) / 1000.0) : ""));
        }
        blocks(r).add(noted(table("Pricing: markup and profit today", List.of(col("package", "Package", "text"),
                        col("price", "Price today (excl. VAT)", "money"), col("cost", "Real cost (latest supplier prices + installation)", "money"),
                        col("markup", "Markup on real cost", "percent"), col("profit", "Profit per sale", "money"),
                        col("per_kwh", "Price per kWh of battery", "money"), col("promo_room", "Most it can come down (keeping " + pct(target) + ")", "percent"),
                        col("n", "Competitor prices (6 months)", "number"), col("low", "Market low (excl. VAT)", "money"),
                        col("median", "Market middle", "money"), col("high", "Market high", "money"),
                        col("position", "Us against the middle", "percent")), rows, null),
                "Prices include the price changes approved so far (" + (factor == 1 ? "none in force: preset prices" : "together " + signed(factor - 1)) + "). "
                        + "Real cost: each part at the latest supplier price list" + (list == null ? " (none uploaded yet, so Items costs)" : " (newest " + list + "), else Items cost")
                        + ", plus installation. Competitor prices are taken without VAT unless they listed it without; add them in the Competitor prices tab."));

        // ---- why prices might move
        List<Map<String, Object>> drivers = new ArrayList<>();
        if (!Double.isNaN(fx))
            drivers.add(row("driver", "Dollar rate", "now", rate > 0 ? "₦" + String.format(Locale.ENGLISH, "%,.0f", rate) + " to $1" : "",
                    "change", "Naira " + (fx > 0 ? "down " : "up ") + pct1(Math.abs(fx)) + " since " + refWhat,
                    "effect", freshList ? "Already in the supplier price list of " + list + " (" + pct(impShare) + " of cost is imported)"
                            : "Imported parts are " + pct(impShare) + " of cost: about " + signed(fxPart) + " on prices"));
        if (infl > 0)
            drivers.add(row("driver", "Inflation", "now", pct1(infl) + " a year", "change", fmt1(months) + " months since " + (since == null ? "3 months ago" : "the last price change"),
                    "effect", "Local costs (installation, cables, labour) are " + pct(1 - impShare) + " of cost: about " + signed(inflPart) + " on prices"));
        drivers.add(row("driver", "Supplier costs", "now", list == null ? "No price list yet" : "Price list of " + list,
                "change", "Lowest markup now " + pct1(worst) + " (" + worstName + "); target " + pct(target),
                "effect", toKeepMargin > 0 ? "Prices need " + signed(toKeepMargin) + " to keep " + pct(target) + " plus a 2% cushion on every package" : "Every package earns at least " + pct(target) + " plus 2%"));
        if (compared > 0)
            drivers.add(row("driver", "Competitors", "now", listings + " price" + (listings > 1 ? "s" : "") + " in 6 months (newest " + newest + ")",
                    "change", above + " package" + (above == 1 ? "" : "s") + " more than 10% above the market middle, " + below + " more than 10% below",
                    "effect", above > 0 ? "A price rise would widen the gap on " + above + "; sell on what is included (installation, warranty, maintenance, finance)" : "Room to hold or raise prices against the market"));
        blocks(r).add(table("What moves our prices", List.of(col("driver", "What", "text"), col("now", "Now", "text"),
                col("change", "Change", "text"), col("effect", "Effect on our prices", "longtext")), drivers, null));

        // ---- the advice: raise, lower, or a promotion
        boolean demandUp = false;
        for (Map<String, Object> x : c.rows("Power_Sector_Watch")) {
            LocalDate d = date(x, "date");
            if (d != null && !d.isBefore(c.today.minusDays(30)) && "Grid failures".equals(str(x, "topic"))) demandUp = true;
        }
        double fuelCh = fuelChange(mk);
        if (!Double.isNaN(fuelCh) && fuelCh >= 0.10) demandUp = true;
        double room = Double.MAX_VALUE;
        for (Pkg p : pk) if (p.cost() > 0) room = Math.min(room, 1 - p.cost() * (1 + target) / p.price());
        boolean slow = !Double.isNaN(salesGrowth) && salesGrowth < -0.10;

        if (suggest >= 0.03) {
            String why = toKeepMargin >= fxPart + inflPart ? "supplier costs leave " + worstName + " at a " + pct1(worst) + " markup"
                    : (fxPart > 0 ? "the naira is down " + pct1(fx) + " " + refWhat : "") + (fxPart > 0 && inflPart > 0 ? " and " : "")
                    + (inflPart > 0 ? "inflation of " + pct1(infl) + " over " + fmt1(months) + " months" : "");
            tips.add(new Tip(1, "Act", "Pricing", "Raise prices by about " + pct1(suggest) + ": " + why + ". "
                    + (above > 0 ? above + " package" + (above == 1 ? " is" : "s are") + " already above the market middle, so consider a smaller rise there or lead with what is included. " : "")
                    + "Enter it in Business insights → Pricing and approve it; quotes and sales already made keep their prices."));
        } else if (!Double.isNaN(fx) && fx <= -0.05 && above > 0 && room > 0.05) {
            double cut = Math.min(Math.abs(fx) * impShare, room - 0.03);
            cut = Math.round(cut * 200) / 200.0;
            if (cut >= 0.02)
                tips.add(new Tip(2, "Focus", "Pricing", "The naira is up " + pct1(-fx) + " " + refWhat + " and " + above + " package" + (above == 1 ? " is" : "s are")
                        + " more than 10% above the market middle: a cut of about " + pct1(cut) + " keeps at least " + pct(target) + " on every package. Ask suppliers for new prices first."));
        } else if (suggest > 0)
            tips.add(new Tip(3, "Watch", "Pricing", "Costs are up about " + pct1(suggest) + " since prices were last set: not yet worth a change (below 3%). Look again next month."));

        if (room >= 0.05) {
            double promo = Math.min(0.10, Math.floor((room - 0.02) * 100) / 100);
            if (demandUp)
                tips.add(new Tip(3, "Info", "Promotion", "No promotion needed now: " + (fuelCh >= 0.10 ? "fuel is up " + pct(fuelCh) + " in 3 months" : "grid failures are in the news")
                        + ", so people are looking for power. Push marketing and follow-ups at full price."));
            else if (slow || above > 0 || compared == 0 && YearMonth.from(c.today).getMonthValue() == 1)
                tips.add(new Tip(2, "Focus", "Promotion", "A promotion of up to " + pct(promo) + " for 2 to 4 weeks still keeps " + pct(target) + " on every package"
                        + (slow ? " (sales are down " + pct(-salesGrowth) + " on the 3 months before)" : above > 0 ? " (" + above + " package" + (above == 1 ? " is" : "s are") + " above the market middle)" : " (January is usually slow)")
                        + ". Enter it in Pricing as a reduction with an end date; it ends by itself."));
        }
        if (listings == 0)
            tips.add(new Tip(3, "Info", "Competitiveness", "No competitor prices recorded in 6 months: add prices you see (installer websites, Jiji, Instagram, fliers, what customers tell you) in Business insights → Competitor prices."));
        else if (newest != null && newest.isBefore(c.today.minusDays(60)))
            tips.add(new Tip(3, "Watch", "Competitiveness", "The newest competitor price is from " + newest + ": add this month's so the comparison stays current."));
        return tips;
    }

    private static double fuelChange(List<Map<String, Object>> mk) {
        Map<String, Object> last = null, before = null;
        for (Map<String, Object> x : mk) if (has(x, "petrol_price")) last = x;
        if (last == null) return Double.NaN;
        YearMonth lm = YearMonth.from(date(last, "month"));
        for (Map<String, Object> x : mk) if (has(x, "petrol_price") && !YearMonth.from(date(x, "month")).isAfter(lm.minusMonths(3))) before = x;
        return before == null || num(before, "petrol_price") <= 0 ? Double.NaN : num(last, "petrol_price") / num(before, "petrol_price") - 1;
    }

    static double median(List<Double> v) {
        if (v.isEmpty()) return Double.NaN;
        List<Double> s = new ArrayList<>(v);
        Collections.sort(s);
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
    }

    private static Map<String, Object> noted(Map<String, Object> t, String note) { t.put("note", note); return t; }
    static String pct(double v) { return Math.round(v * 100) + "%"; }
    static String pct1(double v) { return fmt1(Math.round(v * 1000) / 10.0) + "%"; }
    static String signed(double v) { return (v >= 0 ? "+" : "-") + pct1(Math.abs(v)); }
    private static String fmt1(double v) { double x = Math.round(v * 10) / 10.0; return x == Math.rint(x) ? String.valueOf((long) x) : String.valueOf(x); }
    static String money(double v) { return "₦" + String.format(Locale.ENGLISH, "%,.0f", v); }
}
