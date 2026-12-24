package com.empire.investments.assistant;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LabelReaderTest {

    @Test
    void wattsFromVoltsAndAmps() {
        Map<String, Object> f = LabelReader.clean(Map.of("item", "Chest freezer", "volts", "220V", "amps", 1.2, "phone", "0800"));
        assertEquals(264L, f.get("watts"));
        assertEquals(220L, f.get("volts"));
        assertFalse(f.containsKey("phone"));
    }

    @Test
    void printedWattsKeptAndKwToKva() {
        Map<String, Object> f = LabelReader.clean(Map.of("watts", 150, "volts", 230, "amps", 2));
        assertEquals(150L, f.get("watts"));
        Map<String, Object> g = LabelReader.clean(Map.of("item", "Generator", "kw", 8));
        assertEquals(10.0, g.get("kva_from_kw"));
        assertEquals(8000L, g.get("watts"));
        assertTrue(LabelReader.clean(null).isEmpty());
    }

    @Test
    void toolBuilds() {
        assertEquals("fill_label", LabelReader.tool().name());
    }

    @Test
    void photoDeletionDates() {
        java.time.LocalDate a = java.time.LocalDate.of(2026, 1, 10), done = java.time.LocalDate.of(2026, 3, 1);
        assertEquals(a.plusDays(60), LabelReader.deleteOn(a, java.util.List.of()), "no installation: 60 days after the assessment");
        assertEquals(a.plusDays(60), LabelReader.deleteOn(a, java.util.List.of(new LabelReader.Install("Cancelled", null))), "only a cancelled one");
        assertNull(LabelReader.deleteOn(a, java.util.List.of(new LabelReader.Install("In progress", null))), "installation under way: kept");
        assertEquals(done.plusDays(30), LabelReader.deleteOn(a, java.util.List.of(new LabelReader.Install("QC passed", done))), "30 days after completion");
        assertNull(LabelReader.deleteOn(a, java.util.List.of(new LabelReader.Install("Completed", null))), "completed with no date: kept");
    }
}
