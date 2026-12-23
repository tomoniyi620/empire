package com.empire.investments.ops;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;
import static com.empire.investments.ops.OpsReports.*;

/**
 * Lessons learnt: what slipped away (lost leads, leads left without a follow-up, quotes that never became a sale,
 * cancelled sales) next to the lessons staff have written in the Lessons Learnt tab. Anything without a lesson yet
 * is marked, so the team can write one.
 */
final class LessonsReport {

    private LessonsReport() { }

    static final int QUIET_DAYS = 14;
    private static final int MAX_ROWS = 150;

    static Map<String, Object> build(Ctx c) {
        Map<String, Object> r = report("Lessons learnt: missed leads, lost quotes and sales",
                "What slipped away and what we learnt from it. Lost leads, leads with no contact for " + QUIET_DAYS
                        + " days, quotes that expired or were rejected, and cancelled sales come in on their own. "
                        + "\"Lesson logged\" shows whether someone has written a lesson for it in the Lessons Learnt tab "
                        + "(its Related ID). Newest first.");
        LocalDate today = c.today;
        List<Map<String, Object>> lessons = c.rows("Lessons_Learnt");
        Set<String> logged = new HashSet<>();
        for (Map<String, Object> l : lessons)
            for (String id : str(l, "related_id").toUpperCase(Locale.ROOT).split("[,;\\s]+")) if (!id.isBlank()) logged.add(id.trim());
        java.util.function.Function<String, String> mark = id -> logged.contains(id.toUpperCase(Locale.ROOT)) ? "Yes" : "Not yet";

        // ---- leads lost, and leads gone quiet
        List<Map<String, Object>> lost = new ArrayList<>(), quiet = new ArrayList<>();
        Map<String, double[]> reasons = new TreeMap<>(String.CASE_INSENSITIVE_ORDER); // count, value
        Map<String, double[]> bySource = new TreeMap<>(String.CASE_INSENSITIVE_ORDER); // leads, lost, converted
        for (Map<String, Object> l : c.rows("Leads")) {
            String id = str(l, "lead_id"), status = str(l, "status"), source = str(l, "source").isEmpty() ? "Not recorded" : str(l, "source");
            double value = num(l, "est_value_used");
            double[] s = bySource.computeIfAbsent(source, k -> new double[3]);
            s[0]++;
            if ("Converted".equalsIgnoreCase(status)) s[2]++;
            if ("Lost".equalsIgnoreCase(status)) {
                s[1]++;
                String why = str(l, "lost_reason").isEmpty() ? "No reason written" : str(l, "lost_reason");
                double[] x = reasons.computeIfAbsent(why, k -> new double[2]);
                x[0]++;
                x[1] += value;
                lost.add(row("id", id, "date", str(l, "date_received"), "name", str(l, "lead_name"), "source", source,
                        "who", who(l), "reason", why, "value", value, "lesson", mark.apply(id)));
                continue;
            }
            if ("Converted".equalsIgnoreCase(status)) continue;
            LocalDate last = latest(date(l, "last_contact"), date(l, "date_received"));
            LocalDate next = date(l, "next_follow_up");
            boolean overdue = next != null && next.isBefore(today);
            long since = last == null ? -1 : ChronoUnit.DAYS.between(last, today);
            if (overdue || (next == null && since >= QUIET_DAYS)) {
                quiet.add(row("id", id, "date", str(l, "date_received"), "name", str(l, "lead_name"), "status", status.isEmpty() ? "New" : status,
                        "who", who(l), "last", last == null ? "" : last.toString(),
                        "why", overdue ? "Follow-up was due " + next : "No contact for " + since + " days and no follow-up date",
                        "value", value, "lesson", mark.apply(id)));
            }
        }

        // ---- quotes that did not become a sale
        List<Map<String, Object>> quotes = new ArrayList<>();
        for (Map<String, Object> q : c.rows("Quotations")) {
            String validity = str(q, "validity");
            if (!"Expired".equalsIgnoreCase(validity) && !"Rejected".equalsIgnoreCase(validity)) continue;
            if (has(q, "sale_id_when_accepted")) continue;
            String id = str(q, "quote_no");
            quotes.add(row("id", id, "date", str(q, "quote_date"), "customer", str(q, "customer"), "what", validity,
                    "who", str(q, "prepared_by"), "value", num(q, "total_incl_vat"), "viewed", str(q, "customer_viewed"),
                    "lesson", mark.apply(id)));
        }

        // ---- cancelled sales
        List<Map<String, Object>> cancelled = new ArrayList<>();
        for (Map<String, Object> s : c.rows("Sales")) {
            if (!"Cancelled".equalsIgnoreCase(str(s, "status"))) continue;
            String id = str(s, "sale_id");
            cancelled.add(row("id", id, "date", str(s, "sale_date"), "customer", str(s, "customer"),
                    "value", num(s, "net_price_excl_vat"), "notes", str(s, "notes"), "lesson", mark.apply(id)));
        }

        long open = lessons.stream().filter(l -> !"Done".equalsIgnoreCase(str(l, "status"))).count();
        long missing = java.util.stream.Stream.of(lost, quiet, quotes, cancelled).flatMap(List::stream)
                .filter(m -> "Not yet".equals(m.get("lesson"))).count();
        double lostValue = lost.stream().mapToDouble(m -> (double) m.get("value")).sum()
                + quotes.stream().mapToDouble(m -> (double) m.get("value")).sum();
        blocks(r).add(kv("Summary",
                "Leads lost", lost.size(), "number",
                "Leads left without a follow-up", quiet.size(), "number",
                "Quotes expired or rejected (no sale)", quotes.size(), "number",
                "Sales cancelled", cancelled.size(), "number",
                "Value of lost leads and quotes", lostValue, "money",
                "Lessons written", lessons.size(), "number",
                "Lessons still being acted on", (int) open, "number",
                "Missed items with no lesson yet", (int) missing, "number"));

        List<Map<String, Object>> why = new ArrayList<>();
        reasons.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue()[0], a.getValue()[0]))
                .forEach(e -> why.add(row("reason", e.getKey(), "count", (int) e.getValue()[0], "value", e.getValue()[1])));
        if (!why.isEmpty())
            blocks(r).add(table("Why leads were lost", List.of(col("reason", "Lost reason", "text"), col("count", "Leads", "number"),
                    col("value", "Estimated value (₦)", "money")), why, null));

        List<Map<String, Object>> src = new ArrayList<>();
        for (Map.Entry<String, double[]> e : bySource.entrySet()) {
            double[] v = e.getValue();
            src.add(row("source", e.getKey(), "leads", (int) v[0], "converted", (int) v[2], "lost", (int) v[1], "rate", v[0] == 0 ? 0.0 : v[2] / v[0]));
        }
        src.sort((a, b) -> Integer.compare((int) b.get("leads"), (int) a.get("leads")));
        if (!src.isEmpty())
            blocks(r).add(table("Leads by source: which sources win and which slip away", List.of(col("source", "Source", "text"),
                    col("leads", "Leads", "number"), col("converted", "Converted", "number"), col("lost", "Lost", "number"),
                    col("rate", "Converted (%)", "percent")), src, null));

        Comparator<Map<String, Object>> newest = (a, b) -> String.valueOf(b.get("date")).compareTo(String.valueOf(a.get("date")));
        quiet.sort(newest);
        lost.sort(newest);
        quotes.sort(newest);
        cancelled.sort(newest);
        blocks(r).add(table("Leads left without a follow-up (act on these now)", List.of(col("id", "Lead", "text"), col("date", "Received", "date"),
                col("name", "Name", "text"), col("status", "Status", "status"), col("who", "Assigned / marketer", "text"),
                col("last", "Last contact", "date"), col("why", "Why it is listed", "text"), col("value", "Est. value (₦)", "money"),
                col("lesson", "Lesson logged", "status")), cap(quiet), null));
        blocks(r).add(table("Leads lost", List.of(col("id", "Lead", "text"), col("date", "Received", "date"), col("name", "Name", "text"),
                col("source", "Source", "text"), col("who", "Assigned / marketer", "text"), col("reason", "Lost reason", "text"),
                col("value", "Est. value (₦)", "money"), col("lesson", "Lesson logged", "status")), cap(lost), null));
        blocks(r).add(table("Quotes that did not become a sale", List.of(col("id", "Quote", "text"), col("date", "Quote date", "date"),
                col("customer", "Customer", "text"), col("what", "What happened", "status"), col("who", "Prepared by", "text"),
                col("viewed", "Opened by the customer", "text"), col("value", "Total incl. VAT (₦)", "money"),
                col("lesson", "Lesson logged", "status")), cap(quotes), null));
        blocks(r).add(table("Sales cancelled", List.of(col("id", "Sale", "text"), col("date", "Sale date", "date"), col("customer", "Customer", "text"),
                col("value", "Price excl. VAT (₦)", "money"), col("notes", "Notes", "text"), col("lesson", "Lesson logged", "status")), cap(cancelled), null));

        List<Map<String, Object>> log = new ArrayList<>();
        for (Map<String, Object> l : lessons)
            log.add(row("id", str(l, "lesson_id"), "date", str(l, "date"), "area", str(l, "area"), "related", str(l, "related_id"),
                    "what", str(l, "what_happened"), "lesson", str(l, "lesson"), "action", str(l, "action"), "owner", str(l, "owner"),
                    "due", str(l, "due_date"), "status", str(l, "status").isEmpty() ? "Open" : str(l, "status")));
        log.sort(newest);
        blocks(r).add(table("Lessons learnt log", List.of(col("id", "Lesson", "text"), col("date", "Date", "date"), col("area", "Area", "text"),
                col("related", "Related ID", "text"), col("what", "What happened", "text"), col("lesson", "Lesson learnt", "text"),
                col("action", "What we will do differently", "text"), col("owner", "Owner", "text"), col("due", "Due by", "date"),
                col("status", "Status", "status")), cap(log), null));
        return r;
    }

    private static String who(Map<String, Object> l) {
        return String.join(" / ", List.of(str(l, "assigned_employee"), str(l, "marketer")).stream().filter(s -> !s.isBlank()).toList());
    }

    private static LocalDate latest(LocalDate a, LocalDate b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }

    private static List<Map<String, Object>> cap(List<Map<String, Object>> rows) {
        return rows.size() > MAX_ROWS ? new ArrayList<>(rows.subList(0, MAX_ROWS)) : rows;
    }
}
