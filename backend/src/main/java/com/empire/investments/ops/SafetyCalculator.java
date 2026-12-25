package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Health, Safety and Environment (both businesses): the status of inspections, permits to work, PPE and fire and
 * safety equipment, worked out from their dates. "safetyWarnDays" (default 14) is how early a due date is flagged.
 */
public class SafetyCalculator {

    private final Map<String, List<Map<String, Object>>> d;
    private final LocalDate today;
    private final int warn;

    public SafetyCalculator(Map<String, List<Map<String, Object>>> d, ObjectNode settings, LocalDate today) {
        this.d = d;
        this.today = today;
        JsonNode n = settings == null ? null : settings.get("safetyWarnDays");
        int w = 14;
        if (n != null && !n.isNull()) {
            try { w = n.isNumber() ? n.asInt() : (int) Double.parseDouble(n.asText()); } catch (NumberFormatException ignored) {}
        }
        this.warn = w;
    }

    private List<Map<String, Object>> rows(String sheet) { return d.computeIfAbsent(sheet, k -> new ArrayList<>()); }

    private static boolean yes(Map<String, Object> m, String k) { return "yes".equalsIgnoreCase(str(m, k)); }

    private long days(LocalDate to) { return ChronoUnit.DAYS.between(today, to); }

    public void run() {
        inspections();
        permits();
        preTask();
        ppe();
        equipment();
    }

    private void inspections() {
        for (Map<String, Object> r : rows("Safety_Inspections")) {
            String result = str(r, "result");
            LocalDate due = date(r, "action_due");
            boolean open = has(r, "actions_required") && !yes(r, "actions_done");
            String st;
            if (result.isEmpty()) st = "Enter the result";
            else if (result.startsWith("Fail") && !yes(r, "actions_done")) st = "Stop work: fix before work goes on";
            else if (open && due != null && due.isBefore(today)) st = "Actions overdue";
            else if (open) st = "Actions open" + (due == null ? "" : " (due " + due + ")");
            else st = "OK";
            r.put("status", st);
        }
    }

    private void permits() {
        for (Map<String, Object> r : rows("Permits_To_Work")) {
            LocalDate until = date(r, "valid_until");
            String st;
            if (yes(r, "work_closed")) st = "Closed";
            else if (!has(r, "controls")) st = "Add the controls before work starts";
            else if (until != null && until.isBefore(today)) st = "Expired: close or renew";
            else st = "Open";
            r.put("status", st);
        }
    }

    /** A pre-task check: the checklist done and "Safe to start" answered; No means stop until it is fixed. */
    private void preTask() {
        for (Map<String, Object> r : rows("Pre_Task_Assessments")) {
            String safe = str(r, "safe_to_start"), st;
            if ("no".equalsIgnoreCase(safe)) st = "STOP: not safe to start" + (has(r, "stop_reason") ? "" : " (say what must be fixed)");
            else if (!has(r, "checks_done")) st = "Do the checklist";
            else if (safe.isEmpty()) st = "Answer: safe to start?";
            else if (has(r, "other_hazards") && !has(r, "controls")) st = "Add the controls for the other hazards";
            else st = "Safe to start";
            r.put("status", st);
        }
    }

    private void ppe() {
        for (Map<String, Object> r : rows("PPE_Register")) {
            String cond = str(r, "condition");
            LocalDate by = date(r, "replace_by");
            String st;
            if (cond.startsWith("Damaged") || cond.equals("Lost")) st = "Replace now";
            else if (by != null && by.isBefore(today)) st = "Replace now (date passed)";
            else if (by != null && days(by) <= warn) st = "Replace by " + by;
            else st = has(r, "date_issued") ? "OK" : "Enter the date issued";
            r.put("status", st);
        }
    }

    private void equipment() {
        for (Map<String, Object> r : rows("Safety_Equipment")) {
            String cond = str(r, "condition");
            LocalDate next = date(r, "next_check");
            String st;
            if (cond.equals("Out of service")) st = "Out of service: replace";
            else if (cond.equals("Needs service")) st = "Needs service";
            else if (next == null) st = has(r, "last_checked") ? "Set the next check date" : "Never checked";
            else if (next.isBefore(today)) st = "Check overdue";
            else if (days(next) <= warn) st = "Check due " + next;
            else st = "OK";
            r.put("status", st);
        }
    }
}
