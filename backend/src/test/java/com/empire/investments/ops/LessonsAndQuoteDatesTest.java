package com.empire.investments.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** A new quote's date and 3-week validity, and the lessons learnt report. */
class LessonsAndQuoteDatesTest {

    @Test
    void newQuoteIsValidForThreeWeeks() {
        Map<String, Object> q = new HashMap<>();
        OpsWorkflow.quoteDates(q, LocalDate.of(2026, 12, 23), 21);
        assertEquals("2026-12-23", q.get("quote_date"));
        assertEquals("2027-01-13", q.get("valid_until"));

        Map<String, Object> dated = new HashMap<>(Map.of("quote_date", "2026-12-01"));
        OpsWorkflow.quoteDates(dated, LocalDate.of(2026, 12, 23), 21);
        assertEquals("2026-12-22", dated.get("valid_until"), "valid from the quote's own date");

        Map<String, Object> typed = new HashMap<>(Map.of("quote_date", "2026-12-01", "valid_until", "2027-03-01"));
        OpsWorkflow.quoteDates(typed, LocalDate.of(2026, 12, 23), 21);
        assertEquals("2027-03-01", typed.get("valid_until"), "a typed date is kept");
    }

    @Test
    @SuppressWarnings("unchecked")
    void lessonsReportListsWhatSlippedAway() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Leads", List.of(
                lead("LD-0001", "Lost", "2026-11-01", "Price too high", null, null, 2_000_000),
                lead("LD-0002", "Contacted", "2026-11-01", "", "2026-11-05", null, 1_000_000),       // quiet for weeks
                lead("LD-0003", "Qualified", "2026-12-20", "", "2026-12-20", "2026-12-28", 500_000), // follow-up booked
                lead("LD-0004", "Converted", "2026-10-01", "", null, null, 3_000_000)));
        d.put("Quotations", List.of(
                new HashMap<>(Map.of("quote_no", "QT-0001", "quote_date", "2026-11-02", "validity", "Expired", "total_incl_vat", 2_500_000, "customer", "A")),
                new HashMap<>(Map.of("quote_no", "QT-0002", "quote_date", "2026-12-01", "validity", "Open", "total_incl_vat", 900_000, "customer", "B"))));
        d.put("Sales", List.of(new HashMap<>(Map.of("sale_id", "SL-0001", "status", "Cancelled", "sale_date", "2026-11-10", "net_price_excl_vat", 1_200_000))));
        d.put("Lessons_Learnt", List.of(new HashMap<>(Map.of("lesson_id", "LL-0001", "related_id", "QT-0001", "what_happened", "Quote expired", "status", "Open"))));

        Map<String, Object> r = LessonsReport.build(new OpsReports.Ctx(d, new ObjectMapper().createObjectNode(), LocalDate.of(2026, 12, 23)));
        List<Map<String, Object>> blocks = (List<Map<String, Object>>) r.get("blocks");
        Map<String, Object> sum = blocks.get(0);
        Map<String, Object> items = new LinkedHashMap<>();
        for (Map<String, Object> i : (List<Map<String, Object>>) sum.get("items")) items.put(String.valueOf(i.get("label")), i.get("value"));
        assertEquals(1, items.get("Leads lost"));
        assertEquals(1, items.get("Leads left without a follow-up"));
        assertEquals(1, items.get("Quotes expired or rejected (no sale)"));
        assertEquals(1, items.get("Sales cancelled"));
        assertEquals(4_500_000.0, items.get("Value of lost leads and quotes"));
        assertEquals(3, items.get("Missed items with no lesson yet"), "QT-0001 has a lesson; LD-0001, LD-0002 and SL-0001 do not");

        Map<String, Object> quotes = blocks.stream().filter(b -> String.valueOf(b.get("title")).startsWith("Quotes that did not")).findFirst().orElseThrow();
        Map<String, Object> q1 = ((List<Map<String, Object>>) quotes.get("rows")).get(0);
        assertEquals("Yes", q1.get("lesson"));
    }

    private static Map<String, Object> lead(String id, String status, String received, String reason, String lastContact, String next, double value) {
        Map<String, Object> m = new HashMap<>();
        m.put("lead_id", id);
        m.put("status", status);
        m.put("date_received", received);
        m.put("lost_reason", reason);
        if (lastContact != null) m.put("last_contact", lastContact);
        if (next != null) m.put("next_follow_up", next);
        m.put("est_value_used", value);
        m.put("source", "Website");
        return m;
    }
}
