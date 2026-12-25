package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class TechnicianBonusTest {

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]);
        return r;
    }

    @Test
    void scoreRewardsCleanOnTimeWellRatedWork() {
        assertNull(TechnicianBonuses.score(0, 0, 0, 0, 0, null, 0));
        assertEquals(100, TechnicianBonuses.score(4, 4, 0, 4, 4, 5.0, 0));
        assertEquals(90, TechnicianBonuses.score(4, 4, 0, 4, 4, 5.0, 1));
        assertEquals(91, TechnicianBonuses.score(2, 2, 0, 0, 0, null, 0)); // no target dates, no ratings: neutral
        assertEquals(0, TechnicianBonuses.score(1, 0, 0, 1, 0, 1.0, 5));
    }

    @Test
    void bankDetailsAreFullOnlyForWhoeverPays() {
        Map<String, Object> t = m("technician_id", "TECH-0001", "name", "Test Tech", "bank_name", "Test Bank",
                "account_name", "Test Tech", "account_no", "01234 56789");
        Map<String, Object> full = TechnicianBonuses.bank(t, true);
        assertEquals("0123456789", full.get("account_no"));
        assertEquals(true, full.get("bank_ok"));
        assertEquals("TECH-0001", full.get("technician_id"));
        assertEquals("••••••6789", TechnicianBonuses.bank(t, false).get("account_no"));
        assertEquals(false, TechnicianBonuses.bank(m("name", "No Bank"), true).get("bank_ok"));
        assertEquals(false, TechnicianBonuses.bank(m("bank_name", "Test Bank", "account_no", "12345"), true).get("bank_ok"));
        assertEquals(false, TechnicianBonuses.bank(null, true).get("bank_ok"));
    }

    @Test
    void scorecardCountsOnlyThePeriod() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Technicians", List.of(m("technician_id", "TECH-0001", "name", "Test Tech", "status", "Active"),
                m("technician_id", "TECH-0002", "name", "Old Tech", "status", "Inactive")));
        d.put("Work_Orders", List.of(
                m("wo_no", "WO-1", "technician", "Test Tech", "status", "Closed", "actual_completion", "2026-12-10", "target_completion", "2026-12-12", "qc_result_qc_01", "Accepted"),
                m("wo_no", "WO-2", "technician", "Test Tech", "status", "QC passed", "actual_completion", "2026-12-20", "target_completion", "2026-12-15", "qc_result_qc_01", "Accepted with punch list"),
                m("wo_no", "WO-3", "technician", "Test Tech", "status", "Closed", "actual_completion", "2025-06-01", "qc_result_qc_01", "Rejected"),
                m("wo_no", "WO-4", "technician", "Test Tech", "status", "In progress", "actual_completion", "2026-12-21")));
        d.put("Feedback", List.of(m("technician", "Test Tech", "date", "2026-12-11", "technician_rating", 5d)));
        d.put("Technician_Bonuses", List.of(m("technician", "Test Tech", "date_awarded", "2026-12-22", "amount_awarded", 20000d)));
        Map<String, Object> r = TechnicianBonuses.build(d, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));
        @SuppressWarnings("unchecked") List<Map<String, Object>> t = (List<Map<String, Object>>) r.get("technicians");
        assertEquals(1, t.size(), "inactive technicians are left out");
        Map<String, Object> x = t.get(0);
        assertEquals(2, x.get("jobs"));
        assertEquals(1, x.get("qc_clean"));
        assertEquals(1, x.get("qc_punch"));
        assertEquals(1, x.get("on_time"));
        assertEquals(5.0, x.get("rating"));
        assertEquals(20000d, x.get("bonuses_in_period"));
        assertEquals(TechnicianBonuses.score(2, 1, 1, 2, 1, 5.0, 0), x.get("score"));
    }
}
