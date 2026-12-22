package com.empire.investments.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SafetyCalculatorTest {

    static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    void statusesFromDates() throws Exception {
        LocalDate today = LocalDate.of(2026, 12, 21);
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Safety_Inspections", new ArrayList<>(List.of(
                row("result", "Fail: stop work", "actions_required", "Fix roof anchor"),
                row("result", "Pass with actions", "actions_required", "Label isolator", "action_due", "2026-12-01"),
                row("result", "Pass with actions", "actions_required", "Label isolator", "action_due", "2026-12-01", "actions_done", "Yes"),
                row("result", "Pass"))));
        d.put("Permits_To_Work", new ArrayList<>(List.of(
                row("controls", "Harness", "valid_until", "2026-12-20"),
                row("controls", "Harness", "valid_until", "2026-12-22"),
                row("valid_until", "2026-12-22"),
                row("controls", "Harness", "valid_until", "2026-12-01", "work_closed", "Yes"))));
        d.put("PPE_Register", new ArrayList<>(List.of(
                row("date_issued", "2026-01-01", "condition", "Damaged: replace"),
                row("date_issued", "2026-01-01", "replace_by", "2026-12-30"),
                row("date_issued", "2026-01-01", "replace_by", "2027-06-30"))));
        d.put("Safety_Equipment", new ArrayList<>(List.of(
                row("last_checked", "2026-06-01", "next_check", "2026-12-01"),
                row("last_checked", "2026-06-01", "next_check", "2026-12-28"),
                row("condition", "Out of service"),
                row())));
        new SafetyCalculator(d, new ObjectMapper().createObjectNode(), today).run();
        List<Object> ins = d.get("Safety_Inspections").stream().map(r -> r.get("status")).toList();
        assertEquals(List.of("Stop work: fix before work goes on", "Actions overdue", "OK", "OK"), ins);
        List<Object> ptw = d.get("Permits_To_Work").stream().map(r -> r.get("status")).toList();
        assertEquals(List.of("Expired: close or renew", "Open", "Add the controls before work starts", "Closed"), ptw);
        List<Object> ppe = d.get("PPE_Register").stream().map(r -> r.get("status")).toList();
        assertEquals(List.of("Replace now", "Replace by 2026-12-30", "OK"), ppe);
        List<Object> kit = d.get("Safety_Equipment").stream().map(r -> r.get("status")).toList();
        assertEquals(List.of("Check overdue", "Check due 2026-12-28", "Out of service: replace", "Never checked"), kit);
    }

    @Test
    void safetyDepartmentAndTabsLoad() throws Exception {
        OpsSchema schema = new OpsSchema(new ObjectMapper());
        for (String s : List.of("Safety_Inspections", "Permits_To_Work", "Toolbox_Talks", "PPE_Register", "Safety_Equipment"))
            assertTrue(schema.exists(s), s);
        assertEquals("Health, Safety and Environment", schema.departments().path("SAFETY").path("label").asText());
        assertEquals("SAFETY", com.empire.investments.model.User.Department.valueOf("SAFETY").name());
    }
}
