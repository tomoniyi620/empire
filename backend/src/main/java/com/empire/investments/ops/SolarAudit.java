package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The existing-system audit on a site assessment: what the customer already has (inverter, batteries, panels, readings
 * and safety checks, kept as JSON in audit_json) turned into plain findings: battery and panel size, whether the
 * inverter carries the load, and what is unsafe. The sizes it works out also fill the "Customer already has" fields.
 */
public final class SolarAudit {

    private SolarAudit() {}

    private static final ObjectMapper JSON = new ObjectMapper();
    /** Sun hours a day used to estimate what panels make. */
    static final double SUN_HOURS = 4.5;

    public record Sizes(double inverterKva, double batteryKwh, int panels) {}

    public static JsonNode parse(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonNode n = JSON.readTree(json);
            return n != null && n.isObject() ? n : null;
        } catch (Exception e) {
            return null;
        }
    }

    static double num(JsonNode n, String k) {
        if (n == null) return 0;
        JsonNode v = n.path(k);
        if (v.isNumber()) return v.asDouble();
        try { return Double.parseDouble(v.asText("").replace(",", "").trim()); } catch (Exception e) { return 0; }
    }

    static String txt(JsonNode n, String k) {
        return n == null ? "" : n.path(k).asText("").trim();
    }

    static boolean lithium(String type) {
        String t = type.toLowerCase(Locale.ROOT);
        return t.contains("lithium") || t.contains("lifepo") || t.contains("li-ion");
    }

    /** Battery bank in kWh: count × volts × amp-hours. */
    public static double batteryKwh(JsonNode a) {
        JsonNode b = a == null ? null : a.path("batteries");
        double count = Math.max(1, num(b, "count")), v = num(b, "volts"), ah = num(b, "ah");
        if (v <= 0 || ah <= 0) return num(b, "kwh") > 0 ? num(b, "kwh") * Math.max(1, num(b, "count")) : 0;
        return round2(count * v * ah / 1000);
    }

    public static Sizes sizes(JsonNode a) {
        if (a == null) return new Sizes(0, 0, 0);
        return new Sizes(num(a.path("inverter"), "kva"), batteryKwh(a), (int) num(a.path("panels"), "count"));
    }

    /** Plain findings, one per line; peakW and dailyKwh come from the appliance list (0 when there is none). */
    public static String findings(JsonNode a, double peakW, double dailyKwh) {
        if (a == null) return "";
        List<String> out = new ArrayList<>();
        JsonNode inv = a.path("inverter"), bat = a.path("batteries"), pan = a.path("panels"), rd = a.path("readings"), sf = a.path("safety");

        double kva = num(inv, "kva");
        if (kva > 100) out.add("Inverter typed as " + fmt(kva) + " kVA: that looks like watts (" + fmt(round2(kva / 1000)) + " kVA?)");
        else if (kva > 0) {
            double carries = kva * 0.8 * 1000;
            if (peakW > 0) {
                if (peakW > carries) out.add("Inverter too small: " + fmt(kva) + " kVA carries about " + fmt(Math.round(carries)) + " W but the load is " + fmt(Math.round(peakW)) + " W");
                else out.add("Inverter OK for the load: " + fmt(kva) + " kVA carries about " + fmt(Math.round(carries)) + " W, load " + fmt(Math.round(peakW)) + " W");
            }
            if (num(rd, "load_w") > carries) out.add("The load read on the inverter (" + fmt(num(rd, "load_w")) + " W) is above what it carries");
        }
        String invStatus = txt(inv, "status");
        if (!invStatus.isEmpty() && !invStatus.equalsIgnoreCase("Working")) out.add("Inverter: " + invStatus.toLowerCase(Locale.ROOT));

        double kwh = batteryKwh(a);
        if (kwh > 0) {
            String type = txt(bat, "type");
            boolean li = lithium(type);
            double usable = round2(kwh * (li ? 0.9 : 0.5));
            String health = txt(bat, "health");
            double age = num(bat, "age_years");
            if (health.equalsIgnoreCase("Weak")) usable = round2(usable * 0.6);
            if (health.equalsIgnoreCase("Dead")) usable = 0;
            out.add("Battery bank " + fmt(kwh) + " kWh" + (type.isEmpty() ? "" : " (" + type + ")") + ", about " + fmt(usable) + " kWh usable");
            if (dailyKwh > 0 && usable > 0) {
                double hours = usable / dailyKwh * 24;
                out.add("Battery covers about " + fmt(Math.round(hours * 10) / 10.0) + " hours of the day's use");
            }
            if (!li && age >= 3) out.add("Lead-acid / tubular batteries " + fmt(age) + " years old: near the end of their life");
            else if (li && age >= 8) out.add("Lithium batteries " + fmt(age) + " years old: check their health");
            if (health.equalsIgnoreCase("Weak") || health.equalsIgnoreCase("Dead")) out.add("Batteries " + health.toLowerCase(Locale.ROOT) + ": replace them");
        }
        double v = num(rd, "battery_v"), nominal = num(bat, "volts") * Math.max(1, seriesGuess(bat));
        if (v > 0 && nominal > 0 && v < nominal * 0.92) out.add("Battery voltage low: " + fmt(v) + " V on a " + fmt(nominal) + " V bank");

        double pv = num(pan, "count") * num(pan, "watts") / 1000;
        if (pv > 0) {
            out.add("Panels " + fmt(round2(pv)) + " kWp, making about " + fmt(round2(pv * SUN_HOURS)) + " kWh on a sunny day");
            if (dailyKwh > 0 && pv * SUN_HOURS < dailyKwh * 0.8) out.add("Panels too few to recharge the day's use (" + fmt(round2(dailyKwh)) + " kWh)");
            double pvNow = num(rd, "pv_w");
            if (pvNow > 0 && pvNow < pv * 1000 * 0.3) out.add("Panels giving only " + fmt(pvNow) + " W now: check dirt, shade or wiring (if it is sunny)");
        }
        String pc = txt(pan, "condition");
        if (!pc.isEmpty() && !pc.equalsIgnoreCase("Good")) out.add("Panels: " + pc.toLowerCase(Locale.ROOT));

        String[][] checks = {{"dc_isolator", "DC isolator"}, {"ac_breaker", "AC breaker"}, {"surge", "Surge protection"}, {"earth", "Earthing"}, {"cables", "Cables"}};
        for (String[] c : checks) {
            String s = txt(sf, c[0]);
            if (s.equalsIgnoreCase("Fault")) out.add("Unsafe: " + c[1] + " faulty");
            else if (s.equalsIgnoreCase("None")) out.add("Unsafe: no " + c[1].toLowerCase(Locale.ROOT));
        }
        return String.join("\n", out);
    }

    /** How many batteries sit in series: a 48 V inverter on 12 V batteries means 4. */
    static double seriesGuess(JsonNode bat) {
        double per = num(bat, "volts"), bank = num(bat, "bank_volts");
        return per > 0 && bank > per ? Math.round(bank / per) : 1;
    }

    static double round2(double v) { return Math.round(v * 100) / 100.0; }

    static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(round2(v));
    }
}
