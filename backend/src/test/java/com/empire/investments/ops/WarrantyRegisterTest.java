package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** The Warranty Register a completed work order gets, and the customer check-in days. */
class WarrantyRegisterTest {

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void unitsItemsAndExtendedWarrantyGoOnTheRegisterOnce() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Items", List.of(
                row("item_code", "PV-620", "category", "Panel", "description", "620W panel", "serialised", "Yes"),
                row("item_code", "INV-6K", "category", "Inverter", "description", "6 kVA inverter", "serialised", "Yes", "warranty_months", 24),
                row("item_code", "ACC-MC4", "category", "Accessory", "description", "MC4 pair"),
                row("item_code", "ACC-SPD", "category", "Accessory", "description", "Surge protector", "warranty_months", 12)));
        d.put("Inventory", List.of(
                row("_key", "STK-00001", "stock_id", "STK-00001", "item_code", "PV-620", "serial_number", "P1", "work_order_no", "WO-0001", "status", "Issued to technician"),
                row("_key", "STK-00002", "stock_id", "STK-00002", "item_code", "PV-620", "serial_number", "P2", "work_order_no", "WO-0001", "status", "Issued to technician"),
                row("_key", "STK-00003", "stock_id", "STK-00003", "item_code", "PV-620", "serial_number", "P3", "work_order_no", "WO-0001", "status", "Returned to supplier")));
        d.put("WO_Lines", List.of(
                row("wo_no", "WO-0001", "item_code", "PV-620", "qty_required", 2),
                row("wo_no", "WO-0001", "item_code", "INV-6K", "qty_required", 1),   // serialised, but no unit recorded
                row("wo_no", "WO-0001", "item_code", "ACC-MC4", "qty_required", 4),  // no warranty
                row("wo_no", "WO-0001", "item_code", "ACC-SPD", "qty_required", 2)));
        d.put("Extended_Warranty", List.of(row("ew_no", "EW-0001", "sale_id", "SL-0001", "years_covered", 5,
                "description_on_quote_invoice", "Solarcare 5-year prepaid plan")));
        d.put("Warranty_Register", new ArrayList<>());
        Map<String, Object> wo = row("wo_no", "WO-0001", "sale_id", "SL-0001", "customer", "Ada", "status", "Completed");
        LocalDate on = LocalDate.of(2026, 12, 10);

        List<Map<String, Object>> rows = WarrantyRegister.missing(d, wo, on);
        assertEquals(5, rows.size());  // 2 panels, the inverter, the surge protectors, the extended warranty
        Map<String, Object> p1 = rows.get(0);
        assertEquals("P1", p1.get("serial_number"));
        assertEquals("2036-12-09", p1.get("warranty_ends"));  // panels: 10 years by default
        Map<String, Object> inv = rows.stream().filter(r -> "INV-6K".equals(r.get("item_code"))).findFirst().orElseThrow();
        assertEquals("2028-12-09", inv.get("warranty_ends"));  // Items says 24 months
        Map<String, Object> ew = rows.stream().filter(r -> "EW-0001".equals(r.get("ew_no"))).findFirst().orElseThrow();
        assertEquals("Extended warranty (Solarcare)", ew.get("cover"));
        assertEquals("2031-12-09", ew.get("warranty_ends"));

        d.get("Warranty_Register").addAll(rows);
        assertTrue(WarrantyRegister.missing(d, wo, on).isEmpty());  // nothing twice
    }

    @Test
    void checkInDaysFromSettings() {
        assertEquals(List.of(7, 30, 90, 180, 365), DueReminderJob.checkInDays("7,30,90,180,365"));
        assertEquals(List.of(14, 60), DueReminderJob.checkInDays(" 60; 14 , x"));
        assertTrue(DueReminderJob.checkInDays("").isEmpty());
    }
}
