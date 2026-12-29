package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class QuoteControlSwitchTest {

    private static Map<String, Object> line(String code, Object qty, String vat) {
        Map<String, Object> m = new HashMap<>();
        m.put("item_code_optional", code);
        if (qty != null) m.put("qty", qty);
        if (vat != null) m.put("vat_applies", vat);
        m.put("_key", "L-" + code);
        return m;
    }

    private static final Map<String, Map<String, Object>> ITEMS = Map.of(
            "INV-CW-6K", Map.of("item_code", "INV-CW-6K", "category", "Inverter"),
            "BAT-CW-10", Map.of("item_code", "BAT-CW-10", "category", "Battery"),
            "SD-CTRL", Map.of("item_code", "SD-CTRL", "category", "Shut-off device"));

    @Test
    void oneInverterNoSwitch_addsOne() {
        var p = QuoteControlSwitch.plan(List.of(line("INV-CW-6K", 1, "Yes"), line("BAT-CW-10", 2, "Yes")), ITEMS);
        assertNotNull(p);
        assertNull(p.existing());
        assertEquals(1, p.qty());
        assertEquals("Yes", p.vat());
    }

    @Test
    void twoInverters_addsTwo_andCopiesVat() {
        var p = QuoteControlSwitch.plan(List.of(line("inv-cw-6k", 2, "No")), ITEMS);
        assertEquals(2, p.qty());
        assertEquals("No", p.vat());
    }

    @Test
    void enoughSwitches_nothingToDo() {
        assertNull(QuoteControlSwitch.plan(List.of(line("INV-CW-6K", 1, "Yes"), line("SD-CTRL", 1, "Yes")), ITEMS));
        assertNull(QuoteControlSwitch.plan(List.of(line("INV-CW-6K", 1, "Yes"), line("SD-CTRL", 3, "Yes")), ITEMS));
    }

    @Test
    void tooFewSwitches_raisesTheExistingLine() {
        var p = QuoteControlSwitch.plan(List.of(line("INV-CW-6K", 3, "Yes"), line("SD-CTRL", 1, "Yes")), ITEMS);
        assertNotNull(p.existing());
        assertEquals(3, p.qty());
    }

    @Test
    void noInverter_noSwitch() {
        // a package quote (one line, no item code) or a battery-only quote (customer keeps their inverter)
        assertNull(QuoteControlSwitch.plan(List.of(line("", 1, "Yes")), ITEMS));
        assertNull(QuoteControlSwitch.plan(List.of(line("BAT-CW-10", 1, "Yes")), ITEMS));
        assertNull(QuoteControlSwitch.plan(List.of(), ITEMS));
    }

    @Test
    void blankQty_countsAsOne() {
        assertEquals(1, QuoteControlSwitch.plan(List.of(line("INV-CW-6K", null, null)), ITEMS).qty());
    }
}
