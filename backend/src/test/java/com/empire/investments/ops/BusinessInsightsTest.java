package com.empire.investments.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class BusinessInsightsTest {

    @Test
    void straightLineThroughMonthlySales() {
        double[] fit = BusinessInsights.line(new double[]{100, 200, 300, 400});
        assertEquals(100, fit[0], 1e-9);
        assertEquals(100, fit[1], 1e-9);
    }

    @SuppressWarnings("unchecked")
    @Test
    void switchesAndAdvice() {
        ObjectNode set = new ObjectMapper().createObjectNode();
        set.put("markup", 0.2).put("insightsMarketOn", "Yes").put("insightsProjectionsOn", "Yes");
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Sales", new ArrayList<>(List.of(
                new HashMap<>(Map.of("sale_id", "SL-0001", "sale_date", "2026-11-20", "package", "Starter (1 bed)", "net_price_excl_vat", 5000000)))));
        d.put("Items", new ArrayList<>(List.of(new HashMap<>(Map.of("item_code", "BAT-X", "description", "Battery", "standard_unit_cost", 1000000)))));
        d.put("Purchase_Orders", new ArrayList<>(List.of(new HashMap<>(Map.of("po_no", "PO-0001", "po_date", "2026-12-01")))));
        d.put("PO_Lines", new ArrayList<>(List.of(new HashMap<>(Map.of("po_no", "PO-0001", "item_code", "BAT-X", "unit_cost_used", 1200000)))));
        d.put("Market_Indicators", new ArrayList<>(List.of(
                new HashMap<>(Map.of("month", "2026-09-01", "usd_rate", 1500)),
                new HashMap<>(Map.of("month", "2026-12-01", "usd_rate", 1650)))));
        var c = new OpsReports.Ctx(d, set, LocalDate.of(2026, 12, 15));
        List<Map<String, Object>> bySale = List.of(Map.of("sale_id", "SL-0001", "sales", 5000000, "equipment", 0, "accessories", 0, "referral", 0));
        Map<String, Object> r = BusinessInsights.build(c, List.of(), bySale);
        List<Map<String, Object>> blocks = (List<Map<String, Object>>) r.get("blocks");
        assertEquals("Advice", blocks.get(0).get("title"));
        String advice = String.valueOf(blocks.get(0).get("rows"));
        assertTrue(advice.contains("BAT-X now costs 20% more"), advice);
        assertTrue(advice.contains("naira fell 10%"), advice);
        assertTrue(advice.contains("Focus marketing on Starter (1 bed)"), advice);
        assertTrue(String.valueOf(blocks).contains("Sales projections start once there are 6 full months"));

        set.put("insightsSolar", "No").put("insightsAuto", "No");
        r = BusinessInsights.build(c, List.of(), bySale);
        assertTrue(String.valueOf(r.get("blocks")).contains("Both businesses are switched off"));
        set.put("insightsOn", "No");
        r = BusinessInsights.build(c, List.of(), bySale);
        assertTrue(String.valueOf(r.get("blocks")).contains("switched off in Settings"));
    }

    @SuppressWarnings("unchecked")
    @Test
    void fleetCarPaybackKilometresAndDepreciation() {
        ObjectNode set = new ObjectMapper().createObjectNode();
        set.put("autoDepreciationPct", 0.2).put("autoNormalKmPerMonth", 3000).put("autoExtraKmCost", 30);
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        Map<String, Object> f = new HashMap<>(Map.of("fleet_car_id", "FLT-002", "client_car_owner", "Empire", "vehicle_year_make_model", "2011 Toyota Camry",
                "vendor_fleet_operator", "Femi Car Hire", "start_date", "2026-10-01", "end_date", "2027-01-01", "monthly_rate_from_vendor", 250000,
                "mgmt_fee", 0, "status", "Active", "car_value_optional", 4000000));
        f.put("client_share_due", 750000);
        d.put("Auto_Fleet_Cars", new ArrayList<>(List.of(f)));
        d.put("Auto_Odometer", new ArrayList<>(List.of(
                new HashMap<>(Map.of("fleet_car_id", "FLT-002", "date", "2026-10-01", "odometer_km", 150000)),
                new HashMap<>(Map.of("fleet_car_id", "FLT-002", "date", "2026-11-01", "odometer_km", 155000)),
                new HashMap<>(Map.of("fleet_car_id", "FLT-002", "date", "2026-12-01", "odometer_km", 162000)))));
        var c = new OpsReports.Ctx(d, set, LocalDate.of(2026, 12, 15));
        List<Map<String, Object>> blocks = new ArrayList<>();
        List<AutoInsights.Advice> adv = AutoInsights.build(c, blocks);
        Map<String, Object> pay = ((List<Map<String, Object>>) blocks.get(0).get("rows")).get(0);
        assertEquals(250000, OpsCalculator.num(pay, "net_month"), 0.01);
        assertEquals(13.0, OpsCalculator.num(pay, "months_left"), 0.01);          // (4,000,000 - 750,000) / 250,000
        assertTrue(String.valueOf(pay.get("by_end")).startsWith("No"));
        Map<String, Object> km = ((List<Map<String, Object>>) blocks.get(2).get("rows")).get(0);
        assertEquals(12000, OpsCalculator.num(km, "driven"), 0.01);
        assertTrue(OpsCalculator.num(km, "last_month") > 6800);                    // 7,000 km in 30 days
        String all = String.valueOf(adv);
        assertTrue(all.contains("pays back only by"), all);
        assertTrue(all.contains("book a service"), all);
        assertTrue(OpsCalculator.num(pay, "depreciation") > 0);
    }

    @SuppressWarnings("unchecked")
    @Test
    void trackerMileageAndAnEstimatedOdometer() {
        ObjectNode set = new ObjectMapper().createObjectNode();
        set.put("autoNormalKmPerMonth", 3000);
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Auto_Fleet_Cars", new ArrayList<>(List.of(new HashMap<>(Map.of("fleet_car_id", "FLT-002", "client_car_owner", "Empire",
                "vehicle_year_make_model", "2011 Toyota Camry", "start_date", "2026-10-01", "monthly_rate_from_vendor", 250000, "status", "Active",
                "odometer_at_start", 100000)))));
        // tracker months: September is before the contract and does not count toward the odometer
        d.put("Auto_Odometer", new ArrayList<>(List.of(
                new HashMap<>(Map.of("fleet_car_id", "FLT-002", "date", "2026-09-30", "km_driven_month", 500)),
                new HashMap<>(Map.of("fleet_car_id", "FLT-002", "date", "2026-10-31", "km_driven_month", 1000)),
                new HashMap<>(Map.of("fleet_car_id", "FLT-002", "date", "2026-11-30", "km_driven_month", 2184.14)))));
        var c = new OpsReports.Ctx(d, set, LocalDate.of(2026, 12, 16));
        List<Map<String, Object>> blocks = new ArrayList<>();
        List<AutoInsights.Advice> adv = AutoInsights.build(c, blocks);
        Map<String, Object> km = ((List<Map<String, Object>>) blocks.get(2).get("rows")).get(0);
        assertEquals(103184, OpsCalculator.num(km, "last_reading"), 0.5);           // 100,000 + 1,000 + 2,184
        assertEquals("Start reading + tracker km", km.get("how"));
        assertEquals(2213, OpsCalculator.num(km, "last_month"), 1);                 // November, to a 30.4-day month
        assertEquals(1592, OpsCalculator.num(km, "per_month"), 1);                  // (1,000 + 2,184) / 2
        assertFalse(String.valueOf(adv).contains("No odometer reading"), String.valueOf(adv));
    }
}
