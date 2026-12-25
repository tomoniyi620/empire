package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SupplierPriceListTest {

    // lines as a supplier's PDF price list gives them (the naira sign comes out as a box)
    static final String TEXT = String.join("\n",
            "MERCY VIEW ENERGY & INVESTMENT LIMITED | SHOWROOM & SERVICE CENTER Page 1",
            "PRODUCT / DESCRIPTION MERCY VIEW PRICE",
            "LONGi Solar Panel – 620W Bi-Facial ■126,000",
            "ITEL Inverter – 6KVA, 48V ■550,000",
            "ITEL Lithium Battery – 10kWh, 48V ■1,830,000",
            "DC Breaker – 125A ■7,000",
            "DC 2-Pole Breaker – 63A / 100A ■4,800",
            "12-Way Empty Box ■4,900",
            "4mm AC Wire ■800 / yard",
            "Screws Price on request",
            "Palace Bus Stop / Afolabi Bus Stop, Afolabi Street (Off LASU–Isheri Road), Akesan / Egbe / Igando, Lagos 102213,");

    @Test
    void readsEachPricedLineAndNotSizesOrTheAddress() {
        List<SupplierPriceList.Line> l = SupplierPriceList.lines(TEXT);
        assertEquals(7, l.size(), l.toString());
        assertEquals("LONGi Solar Panel – 620W Bi-Facial", l.get(0).description());
        assertEquals(List.of(126000.0), l.get(0).prices());
        assertEquals(List.of(1830000.0), l.get(2).prices());
        assertEquals("DC Breaker – 125A", l.get(3).description());
        assertEquals(List.of(7000.0), l.get(3).prices());
        assertEquals(List.of(4800.0), l.get(4).prices());
        assertEquals(List.of(800.0), l.get(6).prices());
    }

    @Test
    void matchesALineToTheRightItemBySizeAndKind() {
        Map<String, Object> panel620 = Map.of("item_code", "PV-620Lm", "description", "620W bifacial solar panel", "make", "LONGi", "category", "Panel", "capacity_w_kva_kwh", 620);
        Map<String, Object> panel640 = Map.of("item_code", "PV-640Jm", "description", "640W bifacial solar panel", "make", "Jinko", "category", "Panel", "capacity_w_kva_kwh", 640);
        Map<String, Object> inverter = Map.of("item_code", "INV-6", "description", "6kVA hybrid inverter", "category", "Inverter", "capacity_w_kva_kwh", 6);
        String d = "LONGi Solar Panel – 620W Bi-Facial";
        assertTrue(SupplierPriceList.fit(d, panel620) > SupplierPriceList.fit(d, panel640));
        assertTrue(SupplierPriceList.fit(d, panel620) >= 1, "a good match");
        assertTrue(SupplierPriceList.fit(d, inverter) < 0.6, "an inverter is not a panel");
        assertTrue(SupplierPriceList.fit("ITEL Inverter – 6KVA, 48V", inverter) >= 0.6);
    }

    @Test
    void sizesMustAgree() {
        Map<String, Object> box12 = Map.of("item_code", "ACC-DB12Wm", "description", "Breaker box 12-way empty box", "category", "Accessory", "model_spec", "DB");
        Map<String, Object> box9 = Map.of("item_code", "ACC-DB9Wm", "description", "Breaker box 9-way empty box", "category", "Accessory", "model_spec", "DB");
        assertTrue(SupplierPriceList.fit("9-Way Empty Box", box9) > SupplierPriceList.fit("9-Way Empty Box", box12));
        assertTrue(SupplierPriceList.fit("12-Way Empty Box", box12) > SupplierPriceList.fit("12-Way Empty Box", box9));
        Map<String, Object> w4 = Map.of("item_code", "ACC-DCW-4m", "description", "4mm DC Wire- 2 Core wit Screen", "category", "Accessory");
        Map<String, Object> w25 = Map.of("item_code", "ACC-DCW-2.5m", "description", "2.5mm DC Wire- 2 Core wit Screen", "category", "Accessory");
        assertTrue(SupplierPriceList.fit("2.5mm DC Wire – 2-Core with Screen / yard", w25) > SupplierPriceList.fit("2.5mm DC Wire – 2-Core with Screen / yard", w4));
        assertTrue(OpsCalculator.perYard(Map.of("supplier_description", "10mm DC Wire – 2-Core with Screen / yard")));
        assertFalse(OpsCalculator.perYard(Map.of("supplier_description", "Profile Rail (20 pieces per bundle) / piece")));
    }
}
