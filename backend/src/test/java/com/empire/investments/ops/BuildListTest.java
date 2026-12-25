package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class BuildListTest {

    private static Map<String, Object> item(String code, String desc, String cat, Object cap) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("item_code", code); m.put("description", desc); m.put("category", cat); m.put("active", "Yes");
        if (cap != null) m.put("capacity_w_kva_kwh", cap);
        return m;
    }

    private static Map<String, Map<String, Object>> items() {
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : List.of(
                item("INV-CW-6K", "C-Worth inverter 6 kVA hybrid (48V)", "Inverter", 6),
                item("INV-IT-4K", "ITEL inverter 4 kVA hybrid (24V)", "Inverter", 4),
                item("PV-620", "620W bifacial solar panel (Grade A)", "Panel", 620),
                item("BAT-IT-10", "ITEL battery 10 kWh (48V)", "Battery", 10),
                item("ACC-DCBRK", "DC breaker (battery / PV)", "Accessory", null),
                item("ACC-ACBRK", "AC breaker", "Accessory", null),
                item("ACC-ACSPD", "AC surge protector (SPD)", "Accessory", null),
                item("ACC-DB", "Distribution / breaker box", "Accessory", null),
                item("ACC-RAIL", "Mounting rails, clamps, hooks (per panel)", "Accessory", null),
                item("ACC-PVCBL", "PV cable 10mm² (per metre)", "Accessory", null),
                item("ACC-PRm", "Profile Rail (20 pieces per bundle)", "Accessory", null),
                item("ACC- BN-Bm", "Bolts and Nuts- Big size", "Accessory", null),
                item("ACC-DCW-10m", "10mm DC Wire- 2 Core wit Screen", "Accessory", null),
                item("ACC-ACW-4m", "4mm AC Wire", "Accessory", null),
                item("ACC-DC2PBRKm", "DC 2-Pole breaker- 63A / 100A", "Accessory", null),
                item("ACC-DCBRK125m", "DC 2-Pole Breaker- 125A", "Accessory", null),
                item("ACC-MDCBRKm", "MCCB DC breaker- 125A", "Accessory", null),
                item("ACC-AC2PBRKm", "AC 2-Pole breaker- 63A", "Accessory", null),
                item("ACC-ACSPDm", "AC surge protector (SPD)", "Accessory", null),
                item("ACC-DB9Wm", "Breaker box 9-way empty box", "Accessory", null),
                item("ACC-DB12Wm", "Breaker box 12-way empty box", "Accessory", null)))
            items.put(((String) it.get("item_code")).toLowerCase(Locale.ROOT), it);
        return items;
    }

    private static Map<String, Object> rule(String no, String line, String mode, String part, double qty, String per) {
        return new HashMap<>(Map.of("rule_no", no, "package_line", line, "roof_type", "Any", "mode", mode, "part", part, "qty", qty, "per", per, "active", "Yes"));
    }

    @Test
    void starterSystemBecomesTheRealParts() {
        LinkedHashMap<String, Double> qty = new LinkedHashMap<>();
        Map<String, String> codeCase = new HashMap<>();
        for (Object[] p : new Object[][]{{"PV-620", 6}, {"INV-CW-6K", 1}, {"BAT-IT-10", 1}, {"ACC-RAIL", 1}, {"ACC-PVCBL", 30},
                {"ACC-DCBRK", 3}, {"ACC-ACBRK", 3}, {"ACC-ACSPD", 1}, {"ACC-DB", 1}}) {
            qty.put(((String) p[0]).toLowerCase(Locale.ROOT), ((Integer) p[1]).doubleValue());
            codeCase.put(((String) p[0]).toLowerCase(Locale.ROOT), (String) p[0]);
        }
        List<Map<String, Object>> rules = List.of(
                rule("BR-0001", "ACC-RAIL", "Replaces the package line", "ACC-PRm", 1, "panel"),
                rule("BR-0002", "ACC-RAIL", "Replaces the package line", "ACC- BN-Bm", 4, "panel"),
                rule("BR-0003", "ACC-PVCBL", "Replaces the package line", "ACC-DCW-10m", 1.2, "metre of cable run"),
                rule("BR-0004", "ACC-DB", "Adds to it", "ACC-ACW-4m", 10, "inverter"));
        Map<String, Object> assessment = Map.of("assessment_id", "SA-0001", "roof_type", "Concrete / flat", "cable_run_m", 20);

        Map<String, Double> got = new LinkedHashMap<>();
        for (BuildList.Line l : BuildList.expand(qty, codeCase, items(), rules, assessment))
            got.merge(l.code() + (l.size().isEmpty() ? "" : " " + l.size()), l.qty(), Double::sum);

        assertNull(got.get("ACC-RAIL"), "the general rails line is replaced");
        assertNull(got.get("ACC-PVCBL"));
        assertEquals(6, got.get("ACC-PRm"));
        assertEquals(24, got.get("ACC- BN-Bm"));
        assertEquals(24, got.get("ACC-DCW-10m"), "1.2 x the 20 m cable run");
        assertEquals(10, got.get("ACC-ACW-4m"));
        assertEquals(1, got.get("ACC-DCBRK 125A MCCB"), "battery breaker for a 6 kVA 48V inverter");
        assertEquals(2, got.get("ACC-DCBRK 63A"), "the other DC breakers are PV breakers");
        assertEquals(3, got.get("ACC-ACBRK 63A"));
        assertEquals(1, got.get("ACC-DB 9-way"), "3 AC breakers + 1 SPD = 8 ways");
        assertEquals(6, got.get("PV-620"));
    }

    @Test
    void noCableRunUsesThePackageQuantity() {
        LinkedHashMap<String, Double> qty = new LinkedHashMap<>(Map.of("acc-pvcbl", 30d));
        List<BuildList.Line> out = BuildList.expand(qty, Map.of("acc-pvcbl", "ACC-PVCBL"), items(),
                List.of(rule("BR-1", "ACC-PVCBL", "Replaces the package line", "ACC-DCW-10m", 1.2, "metre of cable run")), null);
        assertEquals(1, out.size());
        assertEquals(36, out.get(0).qty());
    }

    @Test
    void batteryBreakerByCurrentAndSizedItems() {
        assertEquals("100A", BuildList.batteryBreaker(new BuildList.Inverter(3, 48, 1)));
        assertEquals("125A MCCB", BuildList.batteryBreaker(new BuildList.Inverter(6.5, 48, 1)));
        assertEquals("over 125A", BuildList.batteryBreaker(new BuildList.Inverter(10, 48, 1)));
        assertEquals("over 125A", BuildList.batteryBreaker(new BuildList.Inverter(4, 24, 1)), "a 24V inverter draws twice the current");
        assertEquals(24, BuildList.volts(items().get("inv-it-4k")));

        Map<String, Map<String, Object>> items = items();
        assertEquals("ACC-MDCBRKm", BuildList.sizedItem(items, "ACC-DCBRK", "125A MCCB"));
        assertEquals("ACC-DCBRK125m", BuildList.sizedItem(items, "ACC-DCBRK", "125A"));
        assertEquals("ACC-DC2PBRKm", BuildList.sizedItem(items, "ACC-DCBRK", "63A"));
        assertEquals("ACC-DC2PBRKm", BuildList.sizedItem(items, "ACC-DCBRK", "100A"));
        assertEquals("ACC-AC2PBRKm", BuildList.sizedItem(items, "ACC-ACBRK", "63A"));
        assertEquals("ACC-DB9Wm", BuildList.sizedItem(items, "ACC-DB", "9-way"));
        assertNull(BuildList.sizedItem(items, "ACC-DB", "6-way"), "no 6-way box in these items");
        assertNull(BuildList.sizedItem(items, "ACC-DCBRK", "over 125A"));
    }

    @Test
    void aRoofRuleAddsToTheAnyRoofRules() {
        List<Map<String, Object>> rules = new ArrayList<>(List.of(
                rule("BR-1", "ACC-RAIL", "Replaces the package line", "ACC-PRm", 1, "panel"),
                rule("BR-2", "ACC-RAIL", "Replaces the package line", "ACC- BN-Bm", 4, "panel")));
        Map<String, Object> flash = rule("BR-3", "ACC-RAIL", "Adds to it", "ACC-FBm", 1, "system");
        flash.put("roof_type", "Long-span aluminium");
        Map<String, Object> bolts = rule("BR-4", "ACC-RAIL", "Replaces the package line", "ACC- BN-Bm", 6, "panel");
        bolts.put("roof_type", "Long-span aluminium");
        rules.add(flash); rules.add(bolts);
        List<String> got = BuildList.rulesFor(rules, "ACC-RAIL", "Long-span aluminium").stream().map(r -> (String) r.get("rule_no")).toList();
        assertEquals(List.of("BR-1", "BR-3", "BR-4"), got, "rails from any roof, flashband added, the roof's own bolts replace the any-roof bolts");
        assertEquals(List.of("BR-1", "BR-2"), BuildList.rulesFor(rules, "ACC-RAIL", "Concrete / flat").stream().map(r -> (String) r.get("rule_no")).toList());
    }

    @Test
    void eachPvStringIsItsOwnCableRun() {
        assertEquals(1, BuildList.strings(6, 1));
        assertEquals(2, BuildList.strings(10, 1), "10 panels: 2 strings of up to 8");
        assertEquals(2, BuildList.strings(16, 2));
        assertEquals(3, BuildList.strings(24, 2));
        assertEquals(2, BuildList.strings(4, 2), "at least one string an inverter");
        LinkedHashMap<String, Double> qty = new LinkedHashMap<>(Map.of("acc-pvcbl", 30.0));
        Map<String, String> codeCase = Map.of("acc-pvcbl", "ACC-PVCBL");
        List<Map<String, Object>> rules = List.of(rule("BR-1", "ACC-PVCBL", "Replaces the package line", "ACC-DCW-10m", 1, "metre of cable run"));
        List<BuildList.Line> out = BuildList.expand(qty, codeCase, items(), rules, Map.of("cable_run_m", 20, "pv_strings", 2));
        assertEquals(40, out.get(0).qty(), "20 m x 2 strings typed on the assessment");
    }
}
