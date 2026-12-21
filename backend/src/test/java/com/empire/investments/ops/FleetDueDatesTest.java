package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FleetDueDatesTest {

    private static Map<String, Object> car(String start, Object dueDay) {
        Map<String, Object> f = new HashMap<>();
        f.put("start_date", start);
        f.put("monthly_rate_from_vendor", 250000);
        f.put("status", "Active");
        if (dueDay != null) f.put("payment_due_day", dueDay);
        return f;
    }

    @Test
    void dueDayDefaultsToStartDayAndPaidUpCarIsNotOverdue() {
        Map<String, Object> f = car("2026-12-01", null);
        AutoCalculator.dueDates(f, LocalDate.parse("2026-12-01"), null, LocalDate.parse("2026-12-11"), 250000);
        assertEquals("2027-01-01", f.get("next_due_date"));
        assertEquals(0d, f.get("overdue_amount"));
        assertNull(f.get("overdue_since"));
    }

    @Test
    void unpaidDueDateIsOverdueFromThatDay() {
        Map<String, Object> f = car("2026-10-01", 5);
        // dues on 5 Oct, 5 Nov, 5 Dec; one month paid
        AutoCalculator.dueDates(f, LocalDate.parse("2026-10-01"), null, LocalDate.parse("2026-12-05"), 250000);
        assertEquals(500000d, f.get("overdue_amount"));
        assertEquals("2026-11-05", f.get("overdue_since"));
        assertEquals("2027-01-05", f.get("next_due_date"));
        assertEquals(LocalDate.parse("2026-12-05"), FleetReminderJob.lastDue(f, LocalDate.parse("2026-12-05")));
    }

    @Test
    void day31UsesTheLastDayOfShortMonths() {
        Map<String, Object> f = car("2027-01-31", 31);
        AutoCalculator.dueDates(f, LocalDate.parse("2027-01-31"), null, LocalDate.parse("2027-02-10"), 250000);
        assertEquals("2027-02-28", f.get("next_due_date"));
        assertEquals(0d, f.get("overdue_amount"));
    }
}
