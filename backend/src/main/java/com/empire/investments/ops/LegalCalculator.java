package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Calculated columns of the Legal, HR and Compliance tabs (deadlines, leave balances, certificate
 * expiry, NSITF and NDPC reporting windows), and the website name of customer reviews in Feedback.
 * Runs after OpsCalculator on every read.
 */
public class LegalCalculator {

    /** Compliance register status for an obligation marked N/A (not applicable at the moment). */
    static final String NOT_APPLICABLE = "N/A (not applicable now)";

    private final Map<String, List<Map<String, Object>>> d;
    private final JsonNode settings;
    private final LocalDate today;

    public LegalCalculator(Map<String, List<Map<String, Object>>> data, JsonNode settings, LocalDate today) {
        this.d = data;
        this.settings = settings;
        this.today = today;
    }

    private List<Map<String, Object>> rows(String sheet) {
        return d.computeIfAbsent(sheet, k -> new ArrayList<>());
    }

    private int setting(String k, int dflt) {
        JsonNode n = settings.get(k);
        if (n == null || n.isNull()) return dflt;
        if (n.isNumber()) return n.asInt();
        try { return (int) Double.parseDouble(n.asText()); } catch (NumberFormatException e) { return dflt; }
    }

    private static boolean yes(Map<String, Object> m, String k) { return "yes".equalsIgnoreCase(str(m, k)); }

    private long days(LocalDate to) { return ChronoUnit.DAYS.between(today, to); }

    public void run() {
        compliance();
        contracts();
        matters();
        leave();
        discipline();
        training();
        incidents();
        dataProtection();
        reviews();
    }

    // ------------------------------------------------------------------ Compliance register

    private void compliance() {
        int warn = setting("complianceWarnDays", 30);
        for (Map<String, Object> r : rows("Compliance_Register")) {
            LocalDate due = date(r, "next_due"), done = date(r, "last_done");
            // marked N/A: not applicable at the moment, so never overdue or due soon (switch back to Applies to track it again)
            if ("N/A".equalsIgnoreCase(str(r, "applicable_now"))) {
                r.remove("days_left");
                r.put("status", NOT_APPLICABLE);
                continue;
            }
            if (due == null) {
                r.put("status", "Each time it happens".equals(str(r, "frequency")) ? "As needed" : "Set a due date");
                continue;
            }
            long left = days(due);
            r.put("days_left", left);
            if (done != null && !done.isBefore(due)) r.put("status", "Done: set next due date");
            else if (left < 0) r.put("status", "Overdue");
            else if (left <= warn) r.put("status", "Due soon");
            else r.put("status", "On track");
        }
    }

    // ------------------------------------------------------------------ Contracts

    private void contracts() {
        for (Map<String, Object> r : rows("Legal_Contracts")) {
            LocalDate end = date(r, "end_date");
            int notice = Math.max(30, (int) num(r, "renewal_notice_days"));
            if (end != null) r.put("days_to_end", days(end));
            String st;
            if (!yes(r, "signed_by_both")) st = "Not signed";
            else if (end == null) st = "Active (open-ended)";
            else if (end.isBefore(today)) st = "Expired";
            else if (days(end) <= notice) st = "Renewal due";
            else st = "Active";
            if (yes(r, "signed_by_both") && "No".equalsIgnoreCase(str(r, "stamp_duty_paid")) && !"Expired".equals(st))
                st += "; stamp duty unpaid";
            r.put("status", st);
        }
    }

    // ------------------------------------------------------------------ Legal matters

    private static final Set<String> CLOSED = Set.of("Settled", "Won", "Lost", "Closed");

    private void matters() {
        for (Map<String, Object> r : rows("Legal_Matters")) {
            LocalDate opened = date(r, "opened_date"), next = date(r, "next_date");
            boolean closed = CLOSED.contains(str(r, "matter_status"));
            if (opened != null && !closed) r.put("days_open", ChronoUnit.DAYS.between(opened, today));
            if (closed || next == null) r.put("alert", "");
            else if (next.isBefore(today)) r.put("alert", "Next date passed: update");
            else if (days(next) <= 7) r.put("alert", "Next date within 7 days");
            else r.put("alert", "");
        }
    }

    // ------------------------------------------------------------------ Leave

    /** Monday to Friday between two dates, both included. */
    static long workingDays(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from)) return 0;
        long n = 0;
        for (LocalDate x = from; !x.isAfter(to); x = x.plusDays(1))
            if (x.getDayOfWeek() != DayOfWeek.SATURDAY && x.getDayOfWeek() != DayOfWeek.SUNDAY) n++;
        return n;
    }

    private Integer entitlement(String type) {
        return switch (type) {
            case "Annual leave" -> setting("hrAnnualLeaveDays", 6);
            case "Sick leave" -> setting("hrSickLeaveDays", 12);
            case "Maternity leave" -> setting("hrMaternityLeaveDays", 60);
            case "Paternity leave" -> setting("hrPaternityLeaveDays", 14);
            default -> null;
        };
    }

    private void leave() {
        int year = setting("reportingYear", today.getYear());
        List<Map<String, Object>> list = rows("HR_Leave");
        Map<String, Double> used = new HashMap<>();
        for (Map<String, Object> r : list) {
            long wd = workingDays(date(r, "start_date"), date(r, "end_date"));
            r.put("working_days", wd);
            LocalDate start = date(r, "start_date");
            String st = str(r, "leave_status");
            boolean counts = "Approved".equals(st) || "Taken".equals(st) || "Requested".equals(st);
            String k = (str(r, "employee") + "|" + str(r, "leave_type")).toLowerCase(Locale.ROOT);
            if (counts && start != null && start.getYear() == year) used.merge(k, (double) wd, Double::sum);
            r.put("_usedSoFar", used.getOrDefault(k, 0d));
        }
        for (Map<String, Object> r : list) {
            Integer ent = entitlement(str(r, "leave_type"));
            double soFar = num(r, "_usedSoFar");
            r.remove("_usedSoFar");
            if (ent == null) { r.put("check", ""); continue; }
            r.put("entitlement", ent);
            r.put("used_this_year", soFar);
            r.put("balance", ent - soFar);
            String chk = "";
            if (soFar > ent) chk = "Over entitlement";
            if ("Sick leave".equals(str(r, "leave_type")) && num(r, "working_days") > 2 && !yes(r, "medical_certificate"))
                chk = chk.isEmpty() ? "Medical certificate needed" : chk + "; medical certificate needed";
            r.put("check", chk);
        }
    }

    // ------------------------------------------------------------------ Discipline and grievances

    private void discipline() {
        for (Map<String, Object> r : rows("HR_Discipline")) {
            String st;
            if (has(r, "outcome")) st = "Closed";
            else if (has(r, "hearing_date")) st = "Hearing set";
            else if (has(r, "query_date") && !yes(r, "response_received")) st = "Awaiting response";
            else st = "Open";
            r.put("status", st);
        }
    }

    // ------------------------------------------------------------------ Training and certificates

    private void training() {
        for (Map<String, Object> r : rows("HR_Training")) {
            LocalDate exp = date(r, "expiry_date");
            r.put("status", exp == null ? (has(r, "date_completed") ? "Valid (no expiry)" : "Planned")
                    : exp.isBefore(today) ? "Expired" : days(exp) <= 60 ? "Expires within 60 days" : "Valid");
        }
    }

    // ------------------------------------------------------------------ Health and safety

    private void incidents() {
        for (Map<String, Object> r : rows("HSE_Incidents")) {
            LocalDate dt = date(r, "date");
            String alert = "";
            if (yes(r, "injury") && !yes(r, "reported_to_nsitf") && dt != null) {
                long since = ChronoUnit.DAYS.between(dt, today);
                alert = since > 7 ? "Report to NSITF overdue (7 days)" : "Report to NSITF by " + dt.plusDays(7);
            } else if (!"Closed".equals(str(r, "incident_status")) && has(r, "description") && !has(r, "corrective_action")) {
                alert = "Corrective action needed";
            }
            r.put("alert", alert);
        }
    }

    // ------------------------------------------------------------------ Data protection (NDPA 2023)

    private void dataProtection() {
        int reqDays = setting("dataRequestDays", 30), breachHours = setting("dataBreachHours", 72);
        for (Map<String, Object> r : rows("Data_Protection_Log")) {
            LocalDate got = date(r, "date_received");
            if (got == null) { r.put("status", "Enter the date"); continue; }
            boolean breach = "Data breach".equals(str(r, "log_type"));
            LocalDate due = breach ? got.plusDays(Math.max(1, breachHours / 24)) : got.plusDays(reqDays);
            r.put("response_due", due.toString());
            String st;
            if (has(r, "date_closed")) st = "Closed";
            else if (breach && !yes(r, "reported_to_ndpc")) st = today.isAfter(due) ? "Overdue: notify NDPC" : "Notify NDPC by " + due;
            else st = today.isAfter(due) ? "Overdue" : "Open";
            r.put("status", st);
        }
    }

    // ------------------------------------------------------------------ Customer reviews for the website

    /** "Chinedu Okafor" becomes "Chinedu O.": first name and the initial of the last name. */
    static String websiteName(String full) {
        String[] parts = full == null ? new String[0] : full.trim().replaceAll("\\s+", " ").split(" ");
        if (parts.length == 0 || parts[0].isEmpty()) return "Customer";
        String first = parts[0].substring(0, 1).toUpperCase(Locale.ROOT) + parts[0].substring(1);
        if (parts.length == 1) return first;
        return first + " " + parts[parts.length - 1].substring(0, 1).toUpperCase(Locale.ROOT) + ".";
    }

    /** Who can be quoted on the home page: solar customers, and the Automobile business's car buyers and fleet clients. */
    /** Everyone outside the company may be quoted on the website (with consent): the same rules as customers. Employees never. */
    static final java.util.Set<String> REVIEW_FROM = java.util.Set.of("customer", "car buyer", "fleet client",
            "technician", "supplier", "marketer", "fleet operator", "automobile marketer");
    static final java.util.Set<String> AUTO_FROM = java.util.Set.of("car buyer", "fleet client", "fleet operator", "automobile marketer");

    static boolean isCustomerReview(Map<String, Object> f) {
        return REVIEW_FROM.contains(str(f, "from_type").toLowerCase(Locale.ROOT));
    }

    /** How the website names the reviewer, so a partner's review is never shown as a customer's. */
    static String reviewerLabel(Map<String, Object> f) {
        return switch (str(f, "from_type").toLowerCase(Locale.ROOT)) {
            case "car buyer" -> "Empire Automobile customer";
            case "fleet client" -> "Empire Automobile fleet client";
            case "fleet operator" -> "Empire Automobile fleet operator";
            case "automobile marketer" -> "Empire Automobile marketer";
            case "technician" -> "Empire installer partner";
            case "supplier" -> "Empire supplier";
            case "marketer" -> "Empire marketer";
            default -> "customer";
        };
    }

    /** "Automobile" for car buyers, fleet clients and operators and Automobile marketers; "Solar" for everyone else. */
    static String business(Map<String, Object> f) {
        return AUTO_FROM.contains(str(f, "from_type").toLowerCase(Locale.ROOT)) ? "Automobile" : "Solar";
    }

    /** Shown on the home page: a review from anyone outside the company (not an employee) of 3 stars or more, with consent, not hidden by staff. */
    static boolean showOnWebsite(Map<String, Object> f) {
        return isCustomerReview(f) && num(f, "overall_rating") >= 3
                && yes(f, "website_consent") && !"Hide".equalsIgnoreCase(str(f, "website"))
                && !str(f, "comments").isBlank();
    }

    private void reviews() {
        for (Map<String, Object> f : rows("Feedback")) {
            if (!isCustomerReview(f)) continue;
            f.put("website_name", websiteName(str(f, "from_name")));
            String why = showOnWebsite(f) ? "Yes"
                    : num(f, "overall_rating") < 3 ? "No: under 3 stars"
                    : !yes(f, "website_consent") ? "No: no consent"
                    : "Hide".equalsIgnoreCase(str(f, "website")) ? "No: hidden"
                    : "No: no comment";
            f.put("on_website", why);
        }
    }
}
