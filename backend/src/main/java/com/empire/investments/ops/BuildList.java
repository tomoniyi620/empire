package com.empire.investments.ops;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Turns a system's package lines into the parts that are actually bought and fitted, for work orders and purchase orders.
 * <ul>
 * <li>Build rules (the Build_Rules tab, kept by Operations) replace or add to a general package line, e.g. "Mounting rails,
 * clamps, hooks" becomes profile rails, end clamps and bolts for that roof, and "PV cable" becomes 10mm DC wire for the
 * measured cable run.</li>
 * <li>Breakers and breaker boxes keep their general item code and get a size worked out from the inverters: battery DC
 * breakers by the inverter's battery current, PV DC breakers 63A, AC breakers 63A up to 12 kVA, and the smallest box that
 * holds the AC breakers and surge protector.</li>
 * </ul>
 * Client prices are never touched: this is only what gets ordered and issued.
 */
final class BuildList {

    static final String DC_BREAKER = "ACC-DCBRK", AC_BREAKER = "ACC-ACBRK", BOX = "ACC-DB", AC_SPD = "ACC-ACSPD";
    static final int[] BOX_WAYS = {4, 6, 9, 12};
    private static final Pattern VOLTS = Pattern.compile("(\\d{2})\\s*V\\b", Pattern.CASE_INSENSITIVE);

    private BuildList() {}

    /** One part to order or issue. size is blank unless the general item needs one (breakers, boxes). */
    record Line(String code, String size, double qty, String why) {}

    /** An inverter on the system: its size, its battery voltage, how many. */
    record Inverter(double kva, double volts, int count) {}

    /** The sizes offered for an item that is sized on the line (blank list: not a sized item). */
    static List<String> sizesFor(String code) {
        String c = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        return switch (c) {
            case DC_BREAKER -> List.of("63A", "100A", "125A", "125A MCCB", "over 125A");
            case AC_BREAKER -> List.of("63A", "over 63A");
            case BOX -> List.of("4-way", "6-way", "9-way", "12-way");
            default -> List.of();
        };
    }

    /** Panels on one string, when the assessment does not say how many strings (check with the technician). */
    static final int PANELS_PER_STRING = 8;

    /** PV strings: panels / 8 rounded up, at least one per inverter (and 1 for any panels at all). */
    static int strings(int panels, int inverters) {
        if (panels <= 0) return 1;
        return Math.max(Math.max(1, inverters), (int) Math.ceil(panels / (double) PANELS_PER_STRING));
    }

    /**
     * Expands the parts of a system. qty: item code (lower case) to quantity, in the order they were added; codeCase gives
     * each code as written; items by lower-case code; rules = Build_Rules rows; assessment = the site assessment (or null).
     */
    static List<Line> expand(LinkedHashMap<String, Double> qty, Map<String, String> codeCase, Map<String, Map<String, Object>> items,
                             List<Map<String, Object>> rules, Map<String, Object> assessment) {
        int panels = 0, batteries = 0;
        List<Inverter> inverters = new ArrayList<>();
        for (Map.Entry<String, Double> e : qty.entrySet()) {
            Map<String, Object> it = items.getOrDefault(e.getKey(), Map.of());
            String cat = str(it, "category");
            int n = (int) Math.round(e.getValue());
            if ("Panel".equalsIgnoreCase(cat)) panels += n;
            else if ("Battery".equalsIgnoreCase(cat)) batteries += n;
            else if ("Inverter".equalsIgnoreCase(cat) && n > 0) inverters.add(new Inverter(num(it, "capacity_w_kva_kwh"), volts(it), n));
        }
        int invCount = inverters.stream().mapToInt(Inverter::count).sum();
        String roof = assessment == null ? "" : str(assessment, "roof_type");
        double run = assessment == null ? 0 : num(assessment, "cable_run_m");
        // each PV string is its own cable run: the strings typed on the assessment, else worked out from the panels
        int typed = assessment == null ? 0 : (int) Math.round(num(assessment, "pv_strings"));
        int strings = typed > 0 ? typed : strings(panels, invCount);

        LinkedHashMap<String, Line> out = new LinkedHashMap<>();
        for (Map.Entry<String, Double> e : qty.entrySet()) {
            String code = codeCase.getOrDefault(e.getKey(), e.getKey());
            double q = e.getValue();
            List<Map<String, Object>> use = rulesFor(rules, code, roof);
            boolean replaced = false;
            for (Map<String, Object> r : use) {
                String per = str(r, "per");
                double basis;
                String why;
                switch (per) {
                    case "panel" -> { basis = panels; why = panels + " panel(s)"; }
                    case "inverter" -> { basis = invCount; why = invCount + " inverter(s)"; }
                    case "battery" -> { basis = batteries; why = batteries + " battery(ies)"; }
                    case "metre of cable run" -> {
                        if (run > 0) {
                            basis = run * strings;
                            why = fmt(run) + " m cable run (site assessment) x " + strings + " string" + (strings > 1 ? "s" : "")
                                    + (typed > 0 ? " (on the assessment)" : " (" + panels + " panels, up to " + PANELS_PER_STRING + " a string, at least 1 an inverter)");
                        }
                        else { basis = q; why = "no cable run measured: the package's " + fmt(q) + " used"; }
                    }
                    case "system" -> { basis = 1; why = "per system"; }
                    default -> { basis = q; why = fmt(q) + " on the package"; }
                }
                double n = Math.ceil(num(r, "qty") * basis - 1e-9);
                if (n <= 0) continue;
                if ("Replaces the package line".equalsIgnoreCase(str(r, "mode")) || !has(r, "mode")) replaced = true;
                String part = str(r, "part");
                String partCase = codeCase.getOrDefault(part.toLowerCase(Locale.ROOT), part);
                add(out, partCase, str(r, "size"), n, "Build rule " + str(r, "rule_no") + " for " + code + ": " + fmt(num(r, "qty")) + " per " + per + ", " + why);
            }
            if (!replaced) add(out, code, "", q, "");
        }
        return sizeBreakers(new ArrayList<>(out.values()), inverters);
    }

    /**
     * The active rules for a package line: the rules for any roof plus those for this roof; a rule for this roof replaces
     * an any-roof rule for the same part (e.g. more bolts on long-span), and adds a part only this roof needs (flashband).
     */
    static List<Map<String, Object>> rulesFor(List<Map<String, Object>> rules, String code, String roof) {
        List<Map<String, Object>> mine = new ArrayList<>(), any = new ArrayList<>();
        for (Map<String, Object> r : rules) {
            if (!code.equalsIgnoreCase(str(r, "package_line")) || !has(r, "part") || "No".equalsIgnoreCase(str(r, "active"))) continue;
            String rr = str(r, "roof_type");
            if (rr.isEmpty() || "Any".equalsIgnoreCase(rr)) any.add(r);
            else if (!roof.isEmpty() && rr.equalsIgnoreCase(roof)) mine.add(r);
        }
        Set<String> roofParts = new HashSet<>();
        for (Map<String, Object> r : mine) roofParts.add(str(r, "part").toLowerCase(Locale.ROOT));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : any) if (!roofParts.contains(str(r, "part").toLowerCase(Locale.ROOT))) out.add(r);
        out.addAll(mine);
        return out;
    }

    private static void add(LinkedHashMap<String, Line> out, String code, String size, double q, String why) {
        String k = (code + "|" + size).toLowerCase(Locale.ROOT);
        Line was = out.get(k);
        out.put(k, was == null ? new Line(code, size, q, why) : new Line(was.code(), size, was.qty() + q, join(was.why(), why)));
    }

    private static String join(String a, String b) {
        return a.isEmpty() ? b : b.isEmpty() || a.contains(b) ? a : a + "; " + b;
    }

    /** Splits the general breaker and box lines (no size yet) into sized lines. */
    static List<Line> sizeBreakers(List<Line> lines, List<Inverter> inverters) {
        double acBreakers = 0, acSpd = 0;
        for (Line l : lines) {
            if (l.code().equalsIgnoreCase(AC_BREAKER)) acBreakers += l.qty();
            if (l.code().toUpperCase(Locale.ROOT).startsWith(AC_SPD)) acSpd += l.qty();
        }
        double maxKva = inverters.stream().mapToDouble(Inverter::kva).max().orElse(0);
        LinkedHashMap<String, Line> out = new LinkedHashMap<>();
        for (Line l : lines) {
            if (!l.size().isEmpty()) { add(out, l.code(), l.size(), l.qty(), l.why()); continue; }
            if (l.code().equalsIgnoreCase(DC_BREAKER)) {
                int left = (int) Math.round(l.qty());
                for (Inverter inv : inverters)
                    for (int i = 0; i < inv.count() && left > 0; i++, left--)
                        add(out, l.code(), batteryBreaker(inv), 1, "battery breaker for the " + fmt(inv.kva()) + " kVA " + fmt(inv.volts()) + "V inverter");
                if (left > 0) add(out, l.code(), "63A", left, "PV breakers");
            } else if (l.code().equalsIgnoreCase(AC_BREAKER)) {
                add(out, l.code(), maxKva <= 12 ? "63A" : "over 63A", l.qty(), maxKva > 0 ? "inverter " + fmt(maxKva) + " kVA" : "");
            } else if (l.code().equalsIgnoreCase(BOX)) {
                int boxes = (int) Math.max(1, Math.round(l.qty()));
                int ways = (int) Math.ceil((acBreakers * 2 + acSpd * 2) / boxes);
                String size = "12-way";
                for (int w : BOX_WAYS) if (w >= ways) { size = w + "-way"; break; }
                add(out, l.code(), size, l.qty(), ways > 12 ? ways + " ways needed in each box: more than 12, check" : ways + " ways needed in each box");
            } else add(out, l.code(), "", l.qty(), l.why());
        }
        return new ArrayList<>(out.values());
    }

    /** Battery-side DC breaker: by the inverter's size at 48V (a 24V inverter draws twice the current). */
    static String batteryBreaker(Inverter inv) {
        double at48 = inv.kva() * 48 / (inv.volts() > 0 ? inv.volts() : 48);
        return at48 <= 4 + 1e-9 ? "100A" : at48 <= 6.5 + 1e-9 ? "125A MCCB" : "over 125A";
    }

    static double volts(Map<String, Object> inverter) {
        Matcher m = VOLTS.matcher(str(inverter, "description") + " " + str(inverter, "model_spec"));
        return m.find() ? Double.parseDouble(m.group(1)) : 48;
    }

    /**
     * The Items row that is this general item in this size, e.g. ACC-DCBRK 125A MCCB = "MCCB DC breaker- 125A"; used to
     * price a sized line from the supplier's price list. Null when there is none.
     */
    static String sizedItem(Map<String, Map<String, Object>> items, String code, String size) {
        if (size == null || size.isBlank() || sizesFor(code).isEmpty()) return null;
        String c = code.toUpperCase(Locale.ROOT), s = size.toLowerCase(Locale.ROOT).trim();
        boolean mccb = s.contains("mccb");
        String token = s.replace("mccb", "").trim();
        if (token.startsWith("over")) return null;
        String best = null;
        for (Map<String, Object> it : items.values()) {
            String ic = str(it, "item_code");
            if (ic.equalsIgnoreCase(code) || "No".equalsIgnoreCase(str(it, "active"))) continue;
            String d = (str(it, "description") + " " + str(it, "model_spec")).toLowerCase(Locale.ROOT);
            Set<String> words = new HashSet<>(Arrays.asList(d.split("[^a-z0-9]+")));
            boolean family = switch (c) {
                case DC_BREAKER -> words.contains("dc") && d.contains("breaker") && !d.contains("spd") && !d.contains("surge");
                case AC_BREAKER -> words.contains("ac") && d.contains("breaker") && !d.contains("spd") && !d.contains("surge");
                default -> d.contains("box") && d.contains("way");
            };
            if (!family) continue;
            String flat = d.replaceAll("\\s+", "");
            if (!flat.contains(token.replaceAll("\\s+", ""))) continue;
            if (c.equals(DC_BREAKER) && mccb != d.contains("mccb")) continue;
            if (best == null || ic.compareToIgnoreCase(best) < 0) best = ic;
        }
        return best;
    }

    /** The inverters among these item quantities (item code, lower or any case -> qty). */
    static List<Inverter> inverters(Map<String, Map<String, Object>> anyItems, Map<String, Double> qty) {
        Map<String, Map<String, Object>> items = lower(anyItems);
        List<Inverter> out = new ArrayList<>();
        qty.forEach((code, q) -> {
            Map<String, Object> it = items.getOrDefault(code.toLowerCase(Locale.ROOT), Map.of());
            if ("Inverter".equalsIgnoreCase(str(it, "category")) && q > 0) out.add(new Inverter(num(it, "capacity_w_kva_kwh"), volts(it), (int) Math.round(q)));
        });
        return out;
    }

    /** Items by lower-case code, whichever way the given map is keyed. */
    private static Map<String, Map<String, Object>> lower(Map<String, Map<String, Object>> items) {
        Map<String, Map<String, Object>> m = new HashMap<>();
        for (Map<String, Object> it : items.values()) m.putIfAbsent(str(it, "item_code").toLowerCase(Locale.ROOT), it);
        return m;
    }

    static String fmt(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 100) / 100.0); }
}
