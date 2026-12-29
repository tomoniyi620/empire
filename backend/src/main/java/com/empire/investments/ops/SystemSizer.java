package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Sizes a solar system from a home's or business's appliance list, with the same rules as a site assessment
 * (OpsCalculator.siteAssessments): the inverter covers every load at once with headroom, the battery bank holds the
 * share of the day's energy used off the sun, and the panels recharge a day's energy. Then it offers the cheapest
 * standard package that covers it and a custom system priced like the Custom quote builder (CustomQuote), and says
 * which to go with. Prices only: no costs or margins, so any staff member may use it (the Simulation tab).
 */
@Service
public class SystemSizer {

    /** Headroom on the peak load, inverter power factor, usable battery depth, sun hours a day and charging efficiency. */
    static final double HEADROOM = 1.25, POWER_FACTOR = 0.8, BATTERY_USABLE = 0.9, SUN_HOURS = 5, CHARGE_EFF = 0.8;

    /** kVA of inverter for a peak load in watts. */
    static double needKva(double peakW) { return peakW * HEADROOM / POWER_FACTOR / 1000; }

    /** kWh of battery for a day's use, when {@code share} of it comes from the battery. */
    static double needKwh(double dailyKwh, double share) { return dailyKwh * share / BATTERY_USABLE; }

    /** Panels of {@code panelW} watts to recharge a day's energy. */
    static int panelsFor(double dailyKwh, double panelW) {
        return panelW <= 0 ? 0 : (int) Math.ceil(round2(dailyKwh / (SUN_HOURS * CHARGE_EFF) * 1000 / panelW));
    }

    /** An active item of a category and how many of it make up {@code need}: the fewest units, then the least spare. */
    static Object[] pickUnits(Map<String, Map<String, Object>> items, String category, double need) {
        Object[] best = null;
        for (Map<String, Object> it : items.values()) {
            if (!category.equalsIgnoreCase(str(it, "category")) || "No".equalsIgnoreCase(str(it, "active"))) continue;
            double cap = num(it, "capacity_w_kva_kwh");
            if (cap <= 0) continue;
            int n = (int) Math.max(1, Math.ceil(round2(need / cap)));
            double total = n * cap;
            if (best == null || n < (int) best[1] || (n == (int) best[1] && total < (double) best[2])) best = new Object[]{str(it, "item_code"), n, total};
        }
        return best;
    }

    /** The active item of a category whose size is closest to {@code size}. */
    static String closest(Map<String, Map<String, Object>> items, String category, double size) {
        String best = ""; double gap = Double.MAX_VALUE;
        for (Map<String, Object> it : items.values()) {
            if (!category.equalsIgnoreCase(str(it, "category")) || "No".equalsIgnoreCase(str(it, "active"))) continue;
            double g = Math.abs(num(it, "capacity_w_kva_kwh") - size);
            if (g < gap) { gap = g; best = str(it, "item_code"); }
        }
        return best;
    }

    /** Suggested panel counts are worked out on 620 W panels, the size Empire installs. */
    static final double SIZING_PANEL_W = 620;

    /**
     * The panel the suggested quantities are built from: an active 620 W panel (PV-620 first, else the first by code),
     * else the biggest active panel. {code, watts}, or null.
     */
    static Object[] sizingPanel(Map<String, Map<String, Object>> items) {
        Object[] best = null;
        for (Map<String, Object> it : items.values()) {
            if (!"Panel".equalsIgnoreCase(str(it, "category")) || "No".equalsIgnoreCase(str(it, "active")) || num(it, "capacity_w_kva_kwh") != SIZING_PANEL_W) continue;
            String code = str(it, "item_code");
            if (best == null || "PV-620".equalsIgnoreCase(code) || (!"PV-620".equalsIgnoreCase((String) best[0]) && code.compareToIgnoreCase((String) best[0]) < 0))
                best = new Object[]{code, SIZING_PANEL_W};
        }
        return best != null ? best : biggestPanel(items);
    }

    /** The biggest active panel: {code, watts}, or null. */
    static Object[] biggestPanel(Map<String, Map<String, Object>> items) {
        Object[] best = null;
        for (Map<String, Object> it : items.values())
            if ("Panel".equalsIgnoreCase(str(it, "category")) && !"No".equalsIgnoreCase(str(it, "active"))
                    && (best == null || num(it, "capacity_w_kva_kwh") > (double) best[1]))
                best = new Object[]{str(it, "item_code"), num(it, "capacity_w_kva_kwh")};
        return best != null && (double) best[1] > 0 ? best : null;
    }

    private final OpsService service;
    private final OpsSchema schema;

    public SystemSizer(OpsService service, OpsSchema schema) {
        this.service = service;
        this.schema = schema;
    }

    /**
     * Body: {loads: [{item, watts, qty, hours}], solar: true (panels; false = battery backup only), batteryShare
     * (0.2-1, else Settings assessBatteryShare), own: {inverterKva, batteryKwh, panels}}.
     */
    public Map<String, Object> size(Map<String, Object> in) {
        Map<String, List<Map<String, Object>>> d = service.computedAll();
        JsonNode settings = service.settings();
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : d.getOrDefault("Items", List.of())) items.putIfAbsent(str(it, "item_code"), it);

        double peak = 0, daily = 0;
        if (in.get("loads") instanceof List<?> loads) for (Object o : loads) {
            if (!(o instanceof Map<?, ?> l)) continue;
            double w = n(l.get("watts")) * Math.max(1, n(l.get("qty")));
            if (w <= 0) continue;
            peak += w;
            daily += w * Math.min(24, n(l.get("hours"))) / 1000;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (peak <= 0) { out.put("ready", false); return out; }

        boolean solar = !Boolean.FALSE.equals(in.get("solar")) && !"No".equalsIgnoreCase(String.valueOf(in.get("solar")));
        double share = n(in.get("batteryShare"));
        if (share < 0.2 || share > 1) share = settings.path("assessBatteryShare").asDouble(0.6);
        Map<?, ?> own = in.get("own") instanceof Map<?, ?> m ? m : Map.of();
        double ownKva = n(own.get("inverterKva")), ownKwh = n(own.get("batteryKwh"));
        int ownPanels = (int) n(own.get("panels"));

        double kva = needKva(peak), kwh = needKwh(daily, share);
        Object[] panel = solar ? sizingPanel(items) : null;
        int panelsNeeded = panel == null ? 0 : panelsFor(daily, (double) panel[1]);
        out.put("ready", true);
        out.put("peak_w", round0(peak));
        out.put("daily_kwh", round2(daily));
        out.put("battery_share", share);
        out.put("need_kva", round2(kva));
        out.put("need_kwh", round2(kwh));
        out.put("need_panels", panelsNeeded);
        out.put("panel_w", panel == null ? 0 : panel[1]);

        // the custom system: what the assessment would suggest, using the customer's own equipment where it is big enough
        List<String> notes = new ArrayList<>();
        Map<String, Object> cq = new LinkedHashMap<>();
        cq.put("vat", "Yes");
        cq.put("maintenance", "No");
        cq.put("solar", panel != null ? "Yes" : "No");
        Map<String, Object> sys = new LinkedHashMap<>();
        if (ownKva > 0 && ownKva >= kva) {
            cq.put("inverter", closest(items, "Inverter", ownKva)); cq.put("inverters", 1); cq.put("ownInverter", true);
            sys.put("inverter", "Their own " + fmt(ownKva) + " kVA inverter");
        } else {
            Object[] p = pickUnits(items, "Inverter", kva);
            if (p != null) { cq.put("inverter", p[0]); cq.put("inverters", p[1]); sys.put("inverter", p[1] + " × " + desc(items, (String) p[0]) + " (" + fmt(round2((double) p[2])) + " kVA)"); }
            if (ownKva > 0) notes.add("Their " + fmt(ownKva) + " kVA inverter is too small for this load (" + fmt(round2(kva)) + " kVA needed).");
        }
        if (ownKwh > 0 && ownKwh >= kwh) {
            cq.put("battery", closest(items, "Battery", ownKwh)); cq.put("batteries", 1); cq.put("ownBattery", true);
            sys.put("battery", "Their own " + fmt(ownKwh) + " kWh battery");
        } else {
            Object[] p = pickUnits(items, "Battery", kwh);
            if (p != null) { cq.put("battery", p[0]); cq.put("batteries", p[1]); sys.put("battery", p[1] + " × " + desc(items, (String) p[0]) + " (" + fmt(round2((double) p[2])) + " kWh)"); }
            if (ownKwh > 0) notes.add("Their " + fmt(ownKwh) + " kWh battery is too small (" + fmt(round2(kwh)) + " kWh needed).");
        }
        if (panel != null) {
            cq.put("panel", panel[0]);
            if (ownPanels > 0 && ownPanels >= panelsNeeded) {
                cq.put("panels", ownPanels); cq.put("ownPanels", true);
                sys.put("panels", "Their own " + ownPanels + " panels");
            } else {
                cq.put("panels", panelsNeeded);
                sys.put("panels", panelsNeeded + " × " + desc(items, (String) panel[0]) + " (" + fmt(round2(panelsNeeded * (double) panel[1] / 1000)) + " kWp)");
                if (ownPanels > 0) notes.add("Their " + ownPanels + " panels are not enough (" + panelsNeeded + " needed).");
            }
        }
        Map<String, Object> custom = null;
        if (cq.containsKey("inverter") && cq.containsKey("battery")) {
            Map<String, Object> r = CustomQuote.compute(d, settings, schema.packages(), cq);
            @SuppressWarnings("unchecked") Map<String, Object> pr = (Map<String, Object>) r.get("pricing");
            custom = new LinkedHashMap<>();
            custom.put("price", num(pr, "cashPrice"));
            custom.put("price_incl_vat", num(pr, "priceInclVat"));
            custom.put("system", sys);
            custom.put("input", cq); // for the Custom quote builder link
            @SuppressWarnings("unchecked") List<String> warnings = (List<String>) r.get("warnings");
            custom.put("warnings", warnings == null ? List.of() : warnings.stream().filter(w -> !w.contains("has no cost")).toList());
        } else notes.add("Items has no active inverter or battery to build a custom system from.");
        out.put("custom", custom);

        // standard packages: the cheapest that covers the inverter, battery and (with solar) panel needs
        Map<String, Double> prices = service.packagePrices();
        List<Map<String, Object>> bom = d.getOrDefault("Package_BOM", List.of());
        Map<String, Object> best = null, biggest = null;
        double panelKwNeeded = panel == null ? 0 : panelsNeeded * (double) panel[1] / 1000;
        for (JsonNode p : schema.packages()) {
            String name = p.path("name").asText(), key = p.path("bomKey").asText();
            double price = prices.getOrDefault(name, 0d);
            if (price <= 0 || key.isEmpty()) continue;
            double pKva = 0, pKwh = 0, pPanelW = 0; int pPanels = 0;
            for (Map<String, Object> b : bom) {
                double q = num(b, key);
                if (q <= 0) continue;
                Map<String, Object> it = items.getOrDefault(str(b, "item_code"), Map.of());
                double c = num(it, "capacity_w_kva_kwh");
                switch (str(it, "category")) {
                    case "Inverter" -> pKva += q * c;
                    case "Battery" -> pKwh += q * c;
                    case "Panel" -> { pPanelW += q * c; pPanels += (int) q; }
                    default -> { }
                }
            }
            if ((pPanels > 0) != solar) continue; // solar homes get the Home Series, backup-only the Basic Series
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name); m.put("price", price); m.put("maint_year", p.path("maintFee").asDouble(0));
            m.put("inverter_kva", round2(pKva)); m.put("battery_kwh", round2(pKwh)); m.put("panels", pPanels); m.put("panel_kwp", round2(pPanelW / 1000));
            boolean fits = pKva >= kva - 1e-9 && pKwh >= kwh - 1e-9 && (!solar || pPanelW / 1000 >= panelKwNeeded - 1e-9);
            m.put("fits", fits);
            if (fits && (best == null || price < num(best, "price"))) best = m;
            if (biggest == null || price > num(biggest, "price")) biggest = m;
        }
        out.put("package", best);
        if (best == null && biggest != null) {
            List<String> short_ = new ArrayList<>();
            if (num(biggest, "inverter_kva") < kva) short_.add("inverter " + fmt(num(biggest, "inverter_kva")) + " of " + fmt(round2(kva)) + " kVA");
            if (num(biggest, "battery_kwh") < kwh) short_.add("battery " + fmt(num(biggest, "battery_kwh")) + " of " + fmt(round2(kwh)) + " kWh");
            if (solar && num(biggest, "panel_kwp") < panelKwNeeded) short_.add("panels " + fmt(num(biggest, "panel_kwp")) + " of " + fmt(round2(panelKwNeeded)) + " kWp");
            notes.add("No standard package covers this load. The largest, " + biggest.get("name") + ", falls short on " + String.join(", ", short_) + ".");
        }

        // which to offer: always the custom system first (company policy); the standard package is the alternative
        String pick, why;
        boolean owns = cq.containsKey("ownInverter") || cq.containsKey("ownBattery") || cq.containsKey("ownPanels");
        if (custom != null) {
            pick = "custom";
            why = owns ? "It is sized to this load and uses the customer's own equipment."
                    : best == null ? "It is sized to this load; no standard package is big enough."
                    : "It is sized to this load. " + best.get("name") + " is the standard alternative.";
        } else if (best != null) { pick = "package"; why = "It covers the load."; }
        else { pick = ""; why = ""; }
        out.put("recommend", pick);
        out.put("why", why);
        out.put("notes", notes);
        out.put("basis", "Inverter: every load at once × " + fmt(HEADROOM) + " headroom ÷ " + fmt(POWER_FACTOR) + " power factor. Battery: "
                + Math.round(share * 100) + "% of the day's energy ÷ " + fmt(BATTERY_USABLE) + " usable. Panels: a day's energy over "
                + fmt(SUN_HOURS) + " sun hours at " + Math.round(CHARGE_EFF * 100) + "% charging. The same rules as a site assessment.");
        // VAT on solar equipment suspended today (Nigeria Tax Act 2025): prices are shown as carrying none
        out.put("vatSuspended", OpsCalculator.vatSuspendedOn(settings, java.time.LocalDate.now(java.time.ZoneId.of("Africa/Lagos"))));
        return out;
    }

    private static String desc(Map<String, Map<String, Object>> items, String code) {
        Map<String, Object> it = items.get(code);
        String d = it == null ? "" : str(it, "description");
        return d.isEmpty() ? code : d;
    }

    private static double n(Object o) {
        if (o == null) return 0;
        if (o instanceof Number x) return x.doubleValue();
        try { return Double.parseDouble(String.valueOf(o).replaceAll("[^0-9.]", "")); } catch (Exception e) { return 0; }
    }

    private static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }
}
