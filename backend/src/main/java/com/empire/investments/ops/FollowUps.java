package com.empire.investments.ops;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;
import static com.empire.investments.ops.OpsReports.*;

/**
 * Follow-ups due: the people to call today. Leads whose follow-up date has come (or new leads nobody has called),
 * quotes sent a week ago with no answer, prospects to approach, and maintenance visits and cover renewals coming up.
 * Each line names who it belongs to, so the morning reminder can go to that person.
 */
final class FollowUps {
    private FollowUps() {}

    static final int QUOTE_DAYS = 7;
    private static final Set<String> LEAD_CLOSED = Set.of("converted", "lost");
    private static final Set<String> PROSPECT_CLOSED = Set.of("not interested", "made a lead", "do not contact");

    record Item(String kind, String sheet, String key, String name, String phone, String who, LocalDate due, String todo) {}

    static List<Item> items(Ctx c) {
        List<Item> out = new ArrayList<>();
        for (Map<String, Object> l : c.rows("Leads")) {
            String st = str(l, "status").toLowerCase(Locale.ROOT);
            if (LEAD_CLOSED.contains(st)) continue;
            LocalDate nf = date(l, "next_follow_up"), got = date(l, "date_received");
            if (nf != null && !nf.isAfter(c.today))
                out.add(new Item("Lead", "Leads", str(l, "lead_id"), str(l, "lead_name"), str(l, "phone"), str(l, "assigned_employee"), nf,
                        "Call back" + (has(l, "package_interest") ? " about " + str(l, "package_interest") : "") + ", then set the next follow-up date"));
            else if (nf == null && "new".equals(st) && !has(l, "last_contact") && got != null && !got.isAfter(c.today.minusDays(1)))
                out.add(new Item("Lead", "Leads", str(l, "lead_id"), str(l, "lead_name"), str(l, "phone"), str(l, "assigned_employee"), got,
                        "New lead nobody has called yet: call today and book a site assessment"));
        }
        for (Map<String, Object> q : c.rows("Quotations")) {
            LocalDate d = date(q, "quote_date");
            if (!"Sent".equalsIgnoreCase(str(q, "status")) || d == null || d.isAfter(c.today.minusDays(QUOTE_DAYS))) continue;
            LocalDate valid = date(q, "valid_until");
            out.add(new Item("Quote", "Quotations", str(q, "quote_no"), str(q, "customer"), "", str(q, "prepared_by"), d.plusDays(QUOTE_DAYS),
                    "Sent " + ChronoUnit.DAYS.between(d, c.today) + " days ago with no answer: call to answer questions"
                            + (valid != null && !valid.isBefore(c.today) ? " before it runs out on " + valid : valid != null ? "; it has run out, so send a fresh quote" : "")));
        }
        for (Map<String, Object> p : c.rows("Prospects")) {
            String st = str(p, "status").toLowerCase(Locale.ROOT);
            if (PROSPECT_CLOSED.contains(st)) continue;
            LocalDate nf = date(p, "next_follow_up");
            boolean toContact = st.isEmpty() || "to contact".equals(st);
            if ((nf != null && !nf.isAfter(c.today)) || (nf == null && toContact))
                out.add(new Item("Prospect", "Prospects", str(p, "prospect_no"), str(p, "business_name"), str(p, "public_phone"), str(p, "assigned_employee"),
                        nf != null ? nf : date(p, "date_added"), toContact ? "Introduce Empire: " + str(p, "pitch") : "Follow up, then set the next date or make them a lead"));
        }
        for (Map<String, Object> m : c.rows("Maintenance")) {
            LocalDate v = date(m, "visit_date"), ends = date(m, "cover_ends");
            String vs = str(m, "visit_status");
            if (v != null && ("Scheduled".equalsIgnoreCase(vs) || "Rescheduled".equalsIgnoreCase(vs) || vs.isEmpty()) && !v.isAfter(c.today.plusDays(7)))
                out.add(new Item("Maintenance", "Maintenance", str(m, "maintenance_id"), str(m, "customer"), "", str(m, "technician"), v,
                        v.isBefore(c.today) ? "Visit date has passed: do the visit or reschedule it with the customer" : "Confirm the visit with the customer and the technician"));
            else if (ends != null && !ends.isBefore(c.today) && !ends.isAfter(c.today.plusDays(30)))
                out.add(new Item("Renewal", "Maintenance", str(m, "maintenance_id"), str(m, "customer"), "", "", ends,
                        "Maintenance cover ends on " + ends + ": offer the next year"));
        }
        out.sort(Comparator.comparing(Item::due));
        return out;
    }

    static Map<String, Object> build(Ctx c) {
        Map<String, Object> r = report("Follow-ups due",
                "Who to call: leads whose follow-up date has come and new leads not yet called, quotes sent " + QUOTE_DAYS
                        + "+ days ago with no answer, prospects to approach, maintenance visits in the next 7 days and cover ending in 30 days. "
                        + "Update the record after each call so it drops off this list.");
        List<Item> all = items(c);
        Map<String, Integer> kinds = new LinkedHashMap<>();
        for (String k : List.of("Lead", "Quote", "Prospect", "Maintenance", "Renewal")) kinds.put(k, 0);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Item i : all) {
            kinds.merge(i.kind(), 1, Integer::sum);
            long late = ChronoUnit.DAYS.between(i.due(), c.today);
            rows.add(row("kind", i.kind(), "record", i.key(), "name", i.name(), "phone", i.phone(), "who", i.who().isBlank() ? "Not assigned" : i.who(),
                    "due", i.due().toString(), "late", late > 0 ? late : 0, "todo", i.todo()));
        }
        blocks(r).add(kv("Summary", "Leads to call", kinds.get("Lead"), "number", "Quotes to chase", kinds.get("Quote"), "number",
                "Prospects to approach", kinds.get("Prospect"), "number", "Maintenance visits", kinds.get("Maintenance"), "number",
                "Cover renewals", kinds.get("Renewal"), "number"));
        blocks(r).add(table("To do", List.of(col("kind", "What", "text"), col("record", "Record", "text"), col("name", "Name", "text"),
                col("phone", "Phone", "text"), col("who", "Whose", "text"), col("due", "Due", "date"), col("late", "Days late", "number"),
                col("todo", "What to do", "longtext")), rows, null));
        return r;
    }

    /** How many follow-ups each person has today (by the name on the record; "" for not assigned). */
    static Map<String, Integer> byPerson(Ctx c) {
        Map<String, Integer> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Item i : items(c)) out.merge(i.who().trim(), 1, Integer::sum);
        return out;
    }
}
