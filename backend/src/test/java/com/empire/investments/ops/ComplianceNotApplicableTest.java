package com.empire.investments.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Compliance register: an obligation marked N/A is never overdue or due soon; switched back to Applies it is tracked again. */
class ComplianceNotApplicableTest {

    private static Map<String, Object> row(String applicable, String due) {
        Map<String, Object> r = new HashMap<>();
        r.put("obligation", "Workplace health and safety review");
        r.put("frequency", "Yearly");
        r.put("next_due", due);
        if (applicable != null) r.put("applicable_now", applicable);
        return r;
    }

    private static Map<String, Object> run(Map<String, Object> r) {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Compliance_Register", new ArrayList<>(List.of(r)));
        new LegalCalculator(d, new ObjectMapper().createObjectNode(), LocalDate.of(2026, 12, 22)).run();
        return r;
    }

    @Test
    void notApplicableIsNeverOverdue() {
        Map<String, Object> na = run(row("N/A", "2026-11-30"));
        assertEquals(LegalCalculator.NOT_APPLICABLE, na.get("status"));
        assertFalse(na.containsKey("days_left"));
        assertEquals(LegalCalculator.NOT_APPLICABLE, run(row("N/A", null)).get("status"));
    }

    @Test
    void appliesOrBlankIsTrackedAsBefore() {
        assertEquals("Overdue", run(row("Applies", "2026-11-30")).get("status"));
        assertEquals("Overdue", run(row(null, "2026-11-30")).get("status"));
        assertEquals("Due soon", run(row(null, "2027-01-05")).get("status"));
        assertEquals("On track", run(row("Applies", "2027-06-30")).get("status"));
    }
}
