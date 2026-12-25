package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.paydocs.PaymentDocRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Technician performance bonuses: each technician's record over a period (jobs finished, QC results, finishing on
 * time, customer ratings, callbacks), so an admin can award a bonus; and the bonuses still owed, for Finance to pay
 * with proof. A bonus is a row in the app-only Technician Bonuses tab.
 */
@RestController
@RequestMapping("/api/ops")
public class TechnicianBonuses {

    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final Set<String> DONE = Set.of("Completed", "QC passed", "Closed");

    private final OpsService ops;
    private final OpsAccess access;
    private final Notifier notifier;
    private final PaymentDocRepository paymentDocs;

    public TechnicianBonuses(OpsService ops, OpsAccess access, Notifier notifier, PaymentDocRepository paymentDocs) {
        this.ops = ops;
        this.access = access;
        this.notifier = notifier;
        this.paymentDocs = paymentDocs;
    }

    @GetMapping("/technician-performance")
    public Map<String, Object> performance(@RequestParam(defaultValue = "") String from, @RequestParam(defaultValue = "") String to,
                                           @AuthenticationPrincipal UserDetails p) {
        User u = ops.user(p.getUsername());
        if (!access.isAdmin(u) && !access.canView(u, "Technician_Bonuses")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        LocalDate today = LocalDate.now(LAGOS);
        LocalDate f = from.isBlank() ? today.withDayOfYear(1) : LocalDate.parse(from);
        LocalDate t = to.isBlank() ? today : LocalDate.parse(to);
        if (t.isBefore(f)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The end date is before the start date");
        Map<String, Object> res = build(ops.booksData(), f, t);
        Map<String, List<Map<String, Object>>> d = ops.booksData();
        boolean canPay = access.canEdit(u, "Technician_Bonuses");
        Map<String, Map<String, Object>> techs = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, Object> tech : d.getOrDefault("Technicians", List.of())) techs.putIfAbsent(str(tech, "name"), tech);
        List<Map<String, Object>> owed = new ArrayList<>();
        for (Map<String, Object> b : d.getOrDefault("Technician_Bonuses", List.of())) {
            if (num(b, "still_owed") < 1) continue;
            Map<String, Object> x = new LinkedHashMap<>(b);
            x.put("proof", paymentDocs != null && !paymentDocs.findByLinkedSheetAndLinkedKey("Technician_Bonuses", str(b, "bonus_no")).isEmpty());
            x.putAll(bank(techs.get(str(b, "technician")), canPay));
            owed.add(x);
        }
        owed.sort(Comparator.comparing((Map<String, Object> x) -> str(x, "date_due")).thenComparing(x -> str(x, "bonus_no")));
        res.put("owed", owed);
        res.put("owedTotal", round0(owed.stream().mapToDouble(x -> num(x, "still_owed")).sum()));
        res.put("canAward", access.isAdmin(u));
        res.put("canPay", canPay);
        // the Edit button on a bonus still to pay: the bonus (Technician Bonuses tab) and the bank details (Technicians tab)
        res.put("canEditBank", access.canEdit(u, "Technicians"));
        return res;
    }

    /**
     * The technician's bank details for paying a bonus, from the Technicians tab. Whoever records the payment sees
     * the full account number; anyone else only its last 4 digits.
     */
    static Map<String, Object> bank(Map<String, Object> tech, boolean full) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (tech != null) m.put("technician_id", str(tech, "technician_id"));
        String no = tech == null ? "" : str(tech, "account_no").replaceAll("\\s", "");
        String bank = tech == null ? "" : str(tech, "bank_name");
        m.put("bank_name", bank);
        m.put("account_name", tech == null ? "" : str(tech, "account_name"));
        m.put("account_no", full || no.length() <= 4 ? no : "•".repeat(no.length() - 4) + no.substring(no.length() - 4));
        m.put("bank_ok", !bank.isBlank() && no.matches("\\d{10}"));
        return m;
    }

    /** The scorecard for every active technician over [from, to] (also used by the tests). */
    static Map<String, Object> build(Map<String, List<Map<String, Object>>> d, LocalDate from, LocalDate to) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> tech : d.getOrDefault("Technicians", List.of())) {
            String name = str(tech, "name");
            if (name.isEmpty() || "Inactive".equalsIgnoreCase(str(tech, "status"))) continue;
            int jobs = 0, clean = 0, punch = 0, rejected = 0, timed = 0, onTime = 0, ratings = 0, callbacks = 0;
            double ratingTotal = 0, bonuses = 0;
            List<String> jobNos = new ArrayList<>();
            for (Map<String, Object> w : d.getOrDefault("Work_Orders", List.of())) {
                if (!name.equalsIgnoreCase(str(w, "technician")) || !DONE.contains(str(w, "status"))) continue;
                LocalDate done = date(w, "actual_completion");
                if (done == null || done.isBefore(from) || done.isAfter(to)) continue;
                jobs++;
                jobNos.add(str(w, "wo_no"));
                String qc = str(w, "qc_result_qc_01");
                if ("Accepted".equalsIgnoreCase(qc)) clean++;
                else if (qc.toLowerCase(Locale.ROOT).contains("punch")) punch++;
                else if ("Rejected".equalsIgnoreCase(qc)) rejected++;
                LocalDate target = date(w, "target_completion");
                if (target != null) { timed++; if (!done.isAfter(target)) onTime++; }
            }
            for (Map<String, Object> fb : d.getOrDefault("Feedback", List.of())) {
                if (!name.equalsIgnoreCase(str(fb, "technician"))) continue;
                LocalDate dt = date(fb, "date");
                double v = num(fb, "technician_rating");
                if (dt == null || dt.isBefore(from) || dt.isAfter(to) || v < 1 || v > 5) continue;
                ratings++;
                ratingTotal += v;
            }
            for (Map<String, Object> wc : d.getOrDefault("Warranty_Claims", List.of())) {
                if (!name.equalsIgnoreCase(str(wc, "technician"))) continue;
                LocalDate dt = date(wc, "date_reported");
                if (dt != null && !dt.isBefore(from) && !dt.isAfter(to)) callbacks++;
            }
            for (Map<String, Object> b : d.getOrDefault("Technician_Bonuses", List.of())) {
                if (!name.equalsIgnoreCase(str(b, "technician"))) continue;
                LocalDate dt = date(b, "date_awarded");
                if (dt != null && !dt.isBefore(from) && !dt.isAfter(to)) bonuses += num(b, "amount_awarded");
            }
            Double rating = ratings == 0 ? null : Math.round(ratingTotal / ratings * 10) / 10.0;
            Integer score = score(jobs, clean, punch, timed, onTime, rating, callbacks);
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("technician_id", str(tech, "technician_id"));
            x.put("name", name);
            x.put("role", str(tech, "role"));
            x.put("jobs", jobs);
            x.put("qc_clean", clean);
            x.put("qc_punch", punch);
            x.put("qc_rejected", rejected);
            x.put("on_time", onTime);
            x.put("timed", timed);
            x.put("rating", rating);
            x.put("ratings", ratings);
            x.put("callbacks", callbacks);
            x.put("score", score);
            x.put("bonuses_in_period", bonuses);
            x.put("work_orders", jobNos);
            x.put("suggested", score != null && score >= 80);
            out.add(x);
        }
        out.sort(Comparator.comparing((Map<String, Object> x) -> x.get("score") == null ? -1 : (Integer) x.get("score")).reversed()
                .thenComparing(x -> str(x, "name")));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("from", from.toString());
        r.put("to", to.toString());
        r.put("technicians", out);
        return r;
    }

    /**
     * 0 to 100 over the jobs finished in the period: QC accepted first time 40 (a punch list counts half), finished by
     * the target date 30, customer rating 30 (out of 5; no ratings counts as neutral, 3.5). Each callback (warranty
     * claim) takes off 10. No finished jobs gives no score.
     */
    static Integer score(int jobs, int clean, int punch, int timed, int onTime, Double rating, int callbacks) {
        if (jobs == 0) return null;
        double qc = (clean + punch * 0.5) / jobs;
        double time = timed == 0 ? 1 : (double) onTime / timed;
        double rate = (rating == null ? 3.5 : rating) / 5;
        double s = qc * 40 + time * 30 + rate * 30 - callbacks * 10;
        return (int) Math.round(Math.max(0, Math.min(100, s)));
    }

    /** Awards a performance bonus to each technician named: a row in Technician Bonuses, shown in their portal. */
    @PostMapping("/technician-bonus")
    public Map<String, Object> award(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        User u = ops.user(p.getUsername());
        if (!access.isAdmin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins award bonuses");
        double amount = body.get("amount") instanceof Number n ? n.doubleValue() : 0;
        if (amount < 1 || amount > 5_000_000) throw bad("Give the bonus amount");
        String reason = text(body.get("reason"));
        if (reason.isEmpty()) throw bad("Choose what the bonus is for");
        String details = text(body.get("details"));
        if (details.length() > 300) throw bad("Keep the details under 300 characters");
        String wo = text(body.get("wo"));
        LocalDate today = LocalDate.now(LAGOS);
        String due = text(body.get("dateDue")).isEmpty() ? today.toString() : LocalDate.parse(text(body.get("dateDue"))).toString();
        Set<String> wanted = new LinkedHashSet<>();
        if (body.get("technicians") instanceof Collection<?> c) for (Object o : c) if (!text(o).isEmpty()) wanted.add(text(o));
        if (wanted.isEmpty()) throw bad("Choose the technicians");
        Map<String, Map<String, Object>> known = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, Object> t : ops.booksData().getOrDefault("Technicians", List.of())) known.put(str(t, "name"), t);
        List<String> awarded = new ArrayList<>(), skipped = new ArrayList<>();
        for (String w : wanted) {
            Map<String, Object> t = known.get(w);
            if (t == null || "Inactive".equalsIgnoreCase(str(t, "status"))) { skipped.add(w); continue; }
            String name = str(t, "name");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date_awarded", today.toString());
            row.put("technician", name);
            if (!wo.isEmpty()) row.put("wo_no_optional", wo);
            row.put("reason", reason);
            if (!details.isEmpty()) row.put("details", details);
            row.put("amount_awarded", amount);
            row.put("date_due", due);
            String key = ops.systemCreate("Technician_Bonuses", row, u.getUsername());
            Audit.note("Technician bonus awarded", "Technician_Bonuses " + key, String.format(Locale.ROOT, "%s: ₦%,.0f (%s)", name, amount, reason));
            notifier.send(notifier.portalOf(User.Role.TECHNICIAN, name), null, String.format(Locale.ROOT, "₦%,.0f performance bonus for you", amount),
                    reason + (details.isEmpty() ? "" : ": " + details) + ". Well done. Empire will pay it to you; it is in your portal.",
                    "/portal/?as=TECHNICIAN");
            awarded.add(name);
        }
        if (!awarded.isEmpty())
            notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), u.getUsername(),
                    String.format(Locale.ROOT, "%d technician bonus%s to pay (₦%,.0f)", awarded.size(), awarded.size() == 1 ? "" : "es", amount * awarded.size()),
                    "Open Technician performance and bonuses, pay each one and upload the transfer receipt.", "/staff/technician-bonus/");
        return Map.of("awarded", awarded, "skipped", skipped);
    }

    private static String text(Object o) {
        return o == null ? "" : o.toString().trim();
    }

    private static ResponseStatusException bad(String m) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, m);
    }
}
