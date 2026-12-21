package com.empire.investments.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class MarketAndRunningCostsTest {

    private static Map<String, Double> read(String headline, LocalDate published) {
        Map<String, Double> m = new TreeMap<>();
        for (MarketHeadlines.Figure f : MarketHeadlines.read(headline, published)) m.put(f.month() + " " + f.field(), f.value());
        return m;
    }

    @Test
    void figuresFromHeadlines() {
        LocalDate apr28 = LocalDate.of(2026, 4, 28);
        assertEquals(Map.of("2026-03 diesel_price", 1648.0, "2026-03 petrol_price", 1288.0),
                read("Petrol price rises to N1,288, diesel hits N1,648 in March — NBS", apr28));
        assertEquals(Map.of("2026-05 petrol_price", 1596.0), read("NBS: Petrol price rises 55% to N1,596 per litre in May", LocalDate.of(2026, 6, 24)));
        assertEquals(Map.of("2025-12 inflation_pct", 0.1445), read("Nigeria's inflation rate eases to 14.45% in December", LocalDate.of(2026, 1, 15)));
        assertEquals(Map.of("2026-12 petrol_price", 1100.0), read("NNPC raises petrol pump price to N1,100 per litre in Abuja", LocalDate.of(2026, 12, 16)));
        // not clear enough, or not headline inflation: left for a person
        assertTrue(read("Petrol price may rise to N1,500 — marketers", apr28).isEmpty());
        assertTrue(read("Food inflation eases to 20.1% in March", apr28).isEmpty());
        assertTrue(read("Egypt's inflation hits 25% in March", apr28).isEmpty());
        assertTrue(read("Dangote cuts petrol price by N50", apr28).isEmpty());
        assertEquals(YearMonth.of(2025, 11), MarketHeadlines.month("Inflation eases in November", LocalDate.of(2026, 1, 3)));
    }

    @Test
    void runningCostsOnAQuote() {
        ObjectNode set = new ObjectMapper().createObjectNode();
        set.put("genHoursPerDay", 8).put("genPetrolLitresPerHour", 1.0).put("genServicePerMonth", 15000).put("gridTariffPerKwh", 200);
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Market_Indicators", new ArrayList<>(List.of(
                new HashMap<>(Map.of("month", "2026-11-01", "petrol_price", 1000, "diesel_price", 1500)),
                new HashMap<>(Map.of("month", "2026-12-01", "usd_rate", 1400)))));

        // no assessment: a petrol generator 8 hours a day at 1 litre an hour
        Map<String, Object> r = RunningCosts.build(d, set, 3_000_000, null, null, 0);
        assertEquals(true, r.get("available"));
        Map<?, ?> g = (Map<?, ?>) r.get("generator");
        assertEquals(243200.0, (double) g.get("fuel_month"), 1e-6);      // 1 × 8 × 30.4 × 1000
        assertEquals(258200.0, (double) g.get("month"), 1e-6);
        assertEquals(12L, r.get("payback_months"));                      // 3,000,000 / 258,200
        assertNull(r.get("grid"));

        // from the assessment: a 10 kVA diesel generator, 12 hours of grid, 10 kWh a day
        d.put("Site_Assessments", new ArrayList<>(List.of(new HashMap<>(Map.of("assessment_id", "SA-0001", "generator_kva", 10, "grid_hours_day", 12, "daily_kwh", 10)))));
        r = RunningCosts.build(d, set, 6_000_000, "SA-0001", "", 0);
        g = (Map<?, ?>) r.get("generator");
        assertTrue(String.valueOf(g.get("label")).contains("10 kVA diesel generator, 8 hours a day"), String.valueOf(g.get("label")));
        assertEquals(Math.round(2.2 * 8 * 30.4 * 1500 / 100.0) * 100.0, (double) g.get("fuel_month"), 1e-6);
        assertEquals(30400.0, (double) ((Map<?, ?>) r.get("grid")).get("month"), 1e-6);  // 10 × 12/24 × 30.4 × 200

        // left off: this quote, or no fuel price
        assertEquals(false, RunningCosts.build(d, set, 6_000_000, "SA-0001", "No", 0).get("available"));
        d.put("Market_Indicators", new ArrayList<>());
        assertEquals(false, RunningCosts.build(d, set, 3_000_000, null, null, 0).get("available"));
    }
}
