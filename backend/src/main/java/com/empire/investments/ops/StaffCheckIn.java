package com.empire.investments.ops;

import com.empire.investments.audit.AuditEntry;

import java.time.LocalDate;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;
import static com.empire.investments.ops.OpsReports.*;

/**
 * The monthly staff check-in: who is working. For each staff member over the last 30 days: the days they used the
 * app, what they added or changed, and their results (leads followed up, assessments, quotes, sales), against the 30
 * days before; for technicians their jobs, and for marketers their leads and sales. Fixed rules say who to encourage
 * and who to watch; they are a prompt for a conversation, not a judgement.
 */
final class StaffCheckIn {
    private StaffCheckIn() {}

    static final int DAYS = 30;
    private static final Set<String> NOT_WORK = Set.of("Signed in", "Signed out", "Failed sign-in", "Downloaded", "Changed own password");
    private static final Set<String> CLOSED = Set.of("Converted", "Lost");

    /** One person's counts for a period. */
    static final class Tally {
        final Set<LocalDate> days = new HashSet<>();
        int signIns, changes, leadsTouched, assessments, quotes, accepted, sales, prospects;
        double salesValue;
        LocalDate lastSeen;

        int results() { return leadsTouched + assessments * 2 + quotes * 2 + sales * 5 + prospects; }
    }

    static Map<String, Object> build(Ctx c) {
        Map<String, Object> r = report("Staff check-in: who is working",
                "The last " + DAYS + " days (" + c.today.minusDays(DAYS - 1) + " to " + c.today + ") against the " + DAYS + " days before. "
                        + "Days in the app and changes come from the audit log; results from the records each person is named on "
                        + "(assigned employee, prepared by, assessor, employee credited). Work done outside the app does not show: "
                        + "use this to start a conversation, not to judge.");
        if (!BusinessInsights.on(c, "staffCheckInOn")) {
            blocks(r).add(kv("Switched off", "The staff check-in is switched off in Settings", "Off", "text"));
            return r;
        }
        LocalDate from = c.today.minusDays(DAYS - 1), prevFrom = from.minusDays(DAYS);
        int workingDays = 0;
        for (LocalDate d = from; !d.isAfter(c.today); d = d.plusDays(1))
            if (d.getDayOfWeek().getValue() <= 5) workingDays++;

        Map<String, Tally> now = new HashMap<>(), before = new HashMap<>();
        for (AuditEntry a : c.audit) {
            if (a.getUsername() == null || a.getAt() == null || a.getStatus() >= 400) continue;
            LocalDate d = a.getAt().toLocalDate();
            Tally t = !d.isBefore(from) ? now.computeIfAbsent(a.getUsername().toLowerCase(Locale.ROOT), k -> new Tally())
                    : !d.isBefore(prevFrom) ? before.computeIfAbsent(a.getUsername().toLowerCase(Locale.ROOT), k -> new Tally()) : null;
            if (t == null || d.isAfter(c.today)) continue;
            t.days.add(d);
            if (t.lastSeen == null || d.isAfter(t.lastSeen)) t.lastSeen = d;
            String act = Objects.toString(a.getAction(), "");
            if ("Signed in".equals(act)) t.signIns++;
            else if (!NOT_WORK.contains(act)) t.changes++;
        }

        // results, by the employee's full name
        Map<String, Tally> resNow = new HashMap<>(), resBefore = new HashMap<>();
        java.util.function.BiFunction<String, LocalDate, Tally> res = (name, d) -> {
            if (name.isBlank() || d == null || d.isAfter(c.today)) return null;
            String k = name.trim().toLowerCase(Locale.ROOT);
            return !d.isBefore(from) ? resNow.computeIfAbsent(k, x -> new Tally()) : !d.isBefore(prevFrom) ? resBefore.computeIfAbsent(k, x -> new Tally()) : null;
        };
        Map<String, Integer> overdue = new HashMap<>();
        for (Map<String, Object> l : c.rows("Leads")) {
            String who = str(l, "assigned_employee");
            Tally t = res.apply(who, date(l, "last_contact"));
            if (t != null) t.leadsTouched++;
            LocalDate nf = date(l, "next_follow_up");
            if (!who.isBlank() && nf != null && nf.isBefore(c.today) && !CLOSED.contains(str(l, "status")))
                overdue.merge(who.trim().toLowerCase(Locale.ROOT), 1, Integer::sum);
        }
        for (Map<String, Object> p : c.rows("Prospects")) {
            Tally t = res.apply(str(p, "assigned_employee"), date(p, "last_contact"));
            if (t != null) t.prospects++;
        }
        for (Map<String, Object> a : c.rows("Site_Assessments")) {
            Tally t = res.apply(str(a, "assessor_staff"), date(a, "date_done"));
            if (t != null) t.assessments++;
        }
        for (Map<String, Object> q : c.rows("Quotations")) {
            Tally t = res.apply(str(q, "prepared_by"), date(q, "quote_date"));
            if (t == null) continue;
            t.quotes++;
            if ("Accepted".equalsIgnoreCase(str(q, "status"))) t.accepted++;
        }
        for (Map<String, Object> s : c.rows("Sales")) {
            if ("Cancelled".equalsIgnoreCase(str(s, "status"))) continue;
            Tally t = res.apply(str(s, "employee_credited"), date(s, "sale_date"));
            if (t == null) continue;
            t.sales++;
            t.salesValue += num(s, "net_price_excl_vat");
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        List<String[]> encourage = new ArrayList<>(), watch = new ArrayList<>();
        int working = 0;
        for (Map.Entry<String, String[]> e : c.staff.entrySet()) {
            String user = e.getKey(), name = e.getValue()[0], depts = e.getValue()[1];
            String key = user.toLowerCase(Locale.ROOT), nk = name.toLowerCase(Locale.ROOT);
            Tally a = now.getOrDefault(key, new Tally()), b = before.getOrDefault(key, new Tally());
            Tally x = resNow.getOrDefault(nk, new Tally()), y = resBefore.getOrDefault(nk, new Tally());
            int od = overdue.getOrDefault(nk, 0);
            int days = a.days.size();
            String verdict, why;
            List<String> reasons = new ArrayList<>();
            if (days == 0) {
                verdict = "Watch";
                why = b.days.isEmpty() ? "Has not used the app in 60 days: check they still need the account, or why not" : "Not in the app at all this month (was in on " + b.days.size() + " days before)";
            } else {
                if (days < Math.max(4, workingDays / 3)) reasons.add("in the app on only " + days + " of " + workingDays + " working days");
                if (b.changes >= 20 && a.changes < b.changes / 2) reasons.add("changes down from " + b.changes + " to " + a.changes);
                if (od >= 5) reasons.add(od + " lead follow-ups overdue");
                if (y.results() >= 6 && x.results() < y.results() / 2) reasons.add("results down by more than half");
                boolean results = x.sales > 0 || x.accepted > 0 || x.quotes >= 3 || x.assessments >= 2 || x.prospects >= 10 || x.leadsTouched >= 10;
                boolean up = x.results() > y.results() && x.results() >= 4;
                if (!reasons.isEmpty()) { verdict = "Watch"; why = cap(String.join("; ", reasons)); }
                else if (results || up || (days >= workingDays * 2 / 3 && a.changes >= 40)) {
                    verdict = "Encourage";
                    List<String> good = new ArrayList<>();
                    if (x.sales > 0) good.add(x.sales + " sale" + (x.sales > 1 ? "s" : "") + " (" + money(x.salesValue) + ")");
                    if (x.accepted > 0) good.add(x.accepted + " quote" + (x.accepted > 1 ? "s" : "") + " accepted");
                    if (x.quotes > 0 && x.accepted == 0) good.add(x.quotes + " quotes prepared");
                    if (x.assessments > 0) good.add(x.assessments + " site assessment" + (x.assessments > 1 ? "s" : ""));
                    if (x.leadsTouched > 0) good.add(x.leadsTouched + " leads followed up");
                    if (x.prospects > 0) good.add(x.prospects + " prospects contacted");
                    if (up) good.add("results up on last month");
                    if (good.isEmpty()) good.add("in the app on " + days + " of " + workingDays + " working days, " + a.changes + " changes");
                    why = cap(String.join("; ", good));
                } else { verdict = "Steady"; why = "Working: in the app on " + days + " days; no results on their records this month yet"; }
            }
            if (days > 0) working++;
            if ("Encourage".equals(verdict)) encourage.add(new String[] {display(name, user), why});
            if ("Watch".equals(verdict)) watch.add(new String[] {display(name, user), why});
            rows.add(row("who", display(name, user), "dept", depts, "verdict", verdict, "days", days, "days_before", b.days.size(),
                    "changes", a.changes, "changes_before", b.changes, "last_seen", a.lastSeen == null ? (b.lastSeen == null ? "" : b.lastSeen.toString()) : a.lastSeen.toString(),
                    "leads", x.leadsTouched, "overdue", od, "assess", x.assessments, "quotes", x.quotes, "sales", x.sales, "value", x.salesValue,
                    "why", why));
        }
        rows.sort(Comparator.comparingInt((Map<String, Object> m) -> rank(String.valueOf(m.get("verdict"))))
                .thenComparing(m -> -((Number) m.get("days")).intValue()));

        blocks(r).add(kv("This month",
                "Staff and admins with an account", c.staff.size(), "number",
                "Used the app this month", working, "number",
                "Working days in the period", workingDays, "number",
                "To encourage", encourage.size(), "number",
                "To watch", watch.size(), "number"));

        List<Map<String, Object>> adv = new ArrayList<>();
        for (String[] w : watch) adv.add(row("priority", "Watch", "who", w[0], "advice", w[1] + ". Have a short check-in: ask what is in the way, agree what to do this month and look again in 30 days."));
        for (String[] w : encourage) adv.add(row("priority", "Encourage", "who", w[0], "advice", w[1] + ". Say thank you, and share what worked with the team."));
        if (adv.isEmpty()) adv.add(row("priority", "Info", "who", "", "advice", rows.isEmpty() ? "No staff accounts to check." : "Everyone is steady this month."));
        blocks(r).add(table("Who to encourage and who to watch", List.of(col("priority", "", "status"), col("who", "Who", "text"),
                col("advice", "Why, and what to do", "longtext")), adv, null));

        blocks(r).add(table("Staff: the last " + DAYS + " days", List.of(col("who", "Who", "text"), col("dept", "Department", "text"),
                col("verdict", "Check-in", "status"), col("days", "Days in the app", "number"), col("days_before", "Days (30 days before)", "number"),
                col("changes", "Things added or changed", "number"), col("changes_before", "Changes (30 days before)", "number"),
                col("last_seen", "Last in the app", "date"), col("leads", "Leads followed up", "number"), col("overdue", "Follow-ups overdue now", "number"),
                col("assess", "Site assessments", "number"), col("quotes", "Quotes prepared", "number"), col("sales", "Sales credited", "number"),
                col("value", "Sales value (excl. VAT)", "money"), col("why", "Why", "longtext")), rows, null));

        technicians(c, r, from, prevFrom);
        marketers(c, r, from);
        return r;
    }

    private static void technicians(Ctx c, Map<String, Object> r, LocalDate from, LocalDate prevFrom) {
        Map<String, int[]> t = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);   // done, on time, late open, before, visits
        for (Map<String, Object> w : c.rows("Work_Orders")) {
            String who = str(w, "technician");
            if (who.isBlank() || "Cancelled".equalsIgnoreCase(str(w, "status"))) continue;
            int[] x = t.computeIfAbsent(who, k -> new int[5]);
            LocalDate done = date(w, "actual_completion"), target = date(w, "target_completion");
            if (done != null && !done.isBefore(from) && !done.isAfter(c.today)) {
                x[0]++;
                if (target == null || !done.isAfter(target)) x[1]++;
            } else if (done != null && !done.isBefore(prevFrom) && done.isBefore(from)) x[3]++;
            if (done == null && target != null && target.isBefore(c.today)) x[2]++;
        }
        for (Map<String, Object> m : c.rows("Maintenance")) {
            String who = str(m, "technician");
            LocalDate d = date(m, "visit_date");
            if (who.isBlank() || d == null || d.isBefore(from) || d.isAfter(c.today) || !"Completed".equalsIgnoreCase(str(m, "visit_status"))) continue;
            t.computeIfAbsent(who, k -> new int[5])[4]++;
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, int[]> e : t.entrySet()) {
            int[] x = e.getValue();
            if (x[0] + x[2] + x[3] + x[4] == 0) continue;
            String v = x[2] > 0 ? "Watch" : x[0] + x[4] > 0 && x[1] == x[0] ? "Encourage" : "Steady";
            String why = x[2] > 0 ? x[2] + " job" + (x[2] > 1 ? "s" : "") + " past the target date and not finished"
                    : x[0] + x[4] > 0 ? (x[0] > 0 ? x[1] + " of " + x[0] + " jobs finished on time" : "") + (x[4] > 0 ? (x[0] > 0 ? "; " : "") + x[4] + " maintenance visits" : "")
                    : "No jobs finished this month";
            rows.add(row("who", e.getKey(), "verdict", v, "done", x[0], "ontime", x[1], "late", x[2], "before", x[3], "visits", x[4], "why", why));
        }
        if (!rows.isEmpty()) blocks(r).add(table("Technicians", List.of(col("who", "Technician", "text"), col("verdict", "Check-in", "status"),
                col("done", "Jobs finished", "number"), col("ontime", "On time", "number"), col("late", "Past target, not finished", "number"),
                col("before", "Jobs finished (30 days before)", "number"), col("visits", "Maintenance visits", "number"),
                col("why", "Why", "longtext")), rows, null));
    }

    private static void marketers(Ctx c, Map<String, Object> r, LocalDate from) {
        Map<String, int[]> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);   // leads, sales
        Map<String, Double> value = new HashMap<>();
        for (Map<String, Object> mk : c.rows("Marketers")) {
            String n = str(mk, "name");
            if (!n.isBlank() && !"Inactive".equalsIgnoreCase(str(mk, "status"))) m.computeIfAbsent(n, k -> new int[2]);
        }
        for (Map<String, Object> l : c.rows("Leads")) {
            LocalDate d = date(l, "date_received");
            if (has(l, "marketer") && d != null && !d.isBefore(from) && !d.isAfter(c.today)) m.computeIfAbsent(str(l, "marketer"), k -> new int[2])[0]++;
        }
        for (Map<String, Object> s : c.rows("Sales")) {
            LocalDate d = date(s, "sale_date");
            if (!has(s, "referred_by_marketer") || d == null || d.isBefore(from) || d.isAfter(c.today) || "Cancelled".equalsIgnoreCase(str(s, "status"))) continue;
            m.computeIfAbsent(str(s, "referred_by_marketer"), k -> new int[2])[1]++;
            value.merge(str(s, "referred_by_marketer").toLowerCase(Locale.ROOT), num(s, "net_price_excl_vat"), Double::sum);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, int[]> e : m.entrySet()) {
            int[] x = e.getValue();
            String v = x[1] > 0 || x[0] >= 3 ? "Encourage" : x[0] == 0 ? "Watch" : "Steady";
            rows.add(row("who", e.getKey(), "verdict", v, "leads", x[0], "sales", x[1], "value", value.getOrDefault(e.getKey().toLowerCase(Locale.ROOT), 0d),
                    "why", x[0] == 0 && x[1] == 0 ? "No leads this month: send them new fliers or their referral link" : x[1] > 0 ? "Brought a sale: thank them" : "Bringing leads"));
        }
        if (!rows.isEmpty()) blocks(r).add(table("Marketers", List.of(col("who", "Marketer", "text"), col("verdict", "Check-in", "status"),
                col("leads", "Leads brought", "number"), col("sales", "Sales", "number"), col("value", "Sales value (excl. VAT)", "money"),
                col("why", "Why", "longtext")), rows, null));
    }

    /** Counts for the monthly message: encourage, watch, not in the app. */
    static int[] summary(Map<String, Object> report) {
        int enc = 0, watch = 0;
        for (Map<String, Object> b : blocks(report))
            if (String.valueOf(b.get("title")).startsWith("Who to encourage") && b.get("rows") instanceof List<?> rows)
                for (Object o : rows) if (o instanceof Map<?, ?> m) {
                    if ("Encourage".equals(m.get("priority"))) enc++;
                    if ("Watch".equals(m.get("priority"))) watch++;
                }
        return new int[] {enc, watch};
    }

    private static int rank(String v) { return "Watch".equals(v) ? 0 : "Encourage".equals(v) ? 1 : 2; }
    private static String display(String name, String user) { return name.isBlank() ? user : name; }
    private static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }
    private static String money(double v) { return "₦" + String.format(Locale.ENGLISH, "%,.0f", v); }
}
