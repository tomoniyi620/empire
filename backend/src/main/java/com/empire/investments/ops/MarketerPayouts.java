package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.paydocs.PaymentDocRepository;
import com.empire.investments.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Money owed to marketers (commission, override and bonuses), for Finance to pay with proof; and bonuses awarded to
 * every eligible marketer at once (e.g. ₦10,000 to those who signed in to the portal and gave their bank details).
 */
@RestController
@RequestMapping("/api/ops")
public class MarketerPayouts {

    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final String PAID_TYPE = "Paid (on salary)";

    private final OpsService ops;
    private final OpsAccess access;
    private final UserRepository users;
    private final Notifier notifier;
    private final PaymentDocRepository paymentDocs;

    public MarketerPayouts(OpsService ops, OpsAccess access, UserRepository users, Notifier notifier, PaymentDocRepository paymentDocs) {
        this.ops = ops;
        this.access = access;
        this.users = users;
        this.notifier = notifier;
        this.paymentDocs = paymentDocs;
    }

    static boolean paidMarketer(Map<String, Object> m) {
        return PAID_TYPE.equalsIgnoreCase(str(m, "marketer_type"));
    }

    /** Still to pay on a Referral Payments row. */
    static double stillDue(Map<String, Object> r) {
        return Math.max(0, round0(num(r, "amount_due") - num(r, "amount_paid")));
    }

    /* ---------- the report: marketers owed money ---------- */

    @GetMapping("/marketer-payouts")
    public Map<String, Object> owed(@AuthenticationPrincipal UserDetails p) {
        User u = ops.user(p.getUsername());
        if (!access.canView(u, "Referral_Payments")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Map<String, List<Map<String, Object>>> d = ops.booksData();
        Map<String, List<Map<String, Object>>> rowsBy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, Object> r : d.getOrDefault("Referral_Payments", List.of()))
            if (has(r, "marketer")) rowsBy.computeIfAbsent(str(r, "marketer"), k -> new ArrayList<>()).add(r);
        List<Map<String, Object>> out = new ArrayList<>();
        double total = 0, bonusTotal = 0;
        for (Map<String, Object> m : d.getOrDefault("Marketers", List.of())) {
            String name = str(m, "name");
            if (name.isEmpty()) continue;
            List<Map<String, Object>> open = new ArrayList<>();
            double bonusOwed = 0;
            for (Map<String, Object> r : rowsBy.getOrDefault(name, List.of())) {
                double left = stillDue(r);
                if (left < 1) continue;
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("payment_no", str(r, "payment_no"));
                x.put("payment_for", has(r, "payment_for") ? str(r, "payment_for") : "Commission");
                x.put("date_due", str(r, "date_due"));
                x.put("amount_due", num(r, "amount_due"));
                x.put("amount_paid", num(r, "amount_paid"));
                x.put("still_due", left);
                x.put("sale_id", str(r, "sale_id_optional"));
                x.put("notes", str(r, "notes"));
                x.put("payout_status", str(r, "payout_status"));
                x.put("proof", paymentDocs != null && !paymentDocs.findByLinkedSheetAndLinkedKey("Referral_Payments", str(r, "payment_no")).isEmpty());
                if (isBonus(r)) bonusOwed += left;
                open.add(x);
            }
            double owed = Math.max(0, num(m, "balance_owed"));
            if (open.isEmpty() && owed < 1) continue;
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("marketer_id", str(m, "marketer_id"));
            x.put("name", name);
            x.put("type", paidMarketer(m) ? PAID_TYPE : "Freelance");
            x.put("phone", str(m, "phone"));
            x.put("bank_name", str(m, "bank_name"));
            x.put("account_name", str(m, "account_name"));
            x.put("account_no", str(m, "account_no"));
            x.put("balance_owed", owed);
            x.put("bonus_owed", bonusOwed);
            x.put("rows", open);
            total += owed;
            bonusTotal += bonusOwed;
            out.add(x);
        }
        out.sort(Comparator.comparing((Map<String, Object> x) -> -num(x, "balance_owed")).thenComparing(x -> str(x, "name")));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("marketers", out);
        res.put("total", round0(total));
        res.put("bonusTotal", round0(bonusTotal));
        res.put("canPay", access.canEdit(u, "Referral_Payments"));
        res.put("canAward", access.isAdmin(u));
        return res;
    }

    /* ---------- bonuses ---------- */

    record Check(Map<String, Object> marketer, String reason) { }

    /** Who gets a bonus: active marketers with a portal login they have signed in with and bank details on file. */
    List<Check> eligibility(boolean includePaid) {
        Map<String, LocalDateTime> lastSignIn = new HashMap<>();
        for (User u : users.findAll()) {
            if (!u.isActive() || u.getMergedInto() != null || !u.portalRoles().contains(User.Role.MARKETER)) continue;
            for (String n : u.namesFor(User.Role.MARKETER)) {
                String k = n.trim().toLowerCase(Locale.ROOT);
                LocalDateTime t = u.getLastLoginAt();
                if (!lastSignIn.containsKey(k) || (t != null && (lastSignIn.get(k) == null || t.isAfter(lastSignIn.get(k))))) lastSignIn.put(k, t);
            }
        }
        List<Check> out = new ArrayList<>();
        for (Map<String, Object> m : ops.booksData().getOrDefault("Marketers", List.of())) {
            String name = str(m, "name");
            if (name.isEmpty()) continue;
            String k = name.trim().toLowerCase(Locale.ROOT);
            String why = null;
            if ("Inactive".equalsIgnoreCase(str(m, "status"))) why = "Inactive";
            else if (!includePaid && paidMarketer(m)) why = "Paid marketer (on salary)";
            else if (!lastSignIn.containsKey(k)) why = "No portal login";
            else if (lastSignIn.get(k) == null) why = "Has never signed in";
            else if (str(m, "account_no").replaceAll("\\s", "").isEmpty() || str(m, "bank_name").isBlank()) why = "No bank details";
            out.add(new Check(m, why));
        }
        return out;
    }

    static String bonusTag(String reason) {
        return "Bonus: " + reason;
    }

    @GetMapping("/marketer-bonus/preview")
    public Map<String, Object> preview(@RequestParam(defaultValue = "false") boolean includePaid, @RequestParam(defaultValue = "") String reason,
                                       @AuthenticationPrincipal UserDetails p) {
        admin(p);
        Set<String> already = alreadyGot(reason);
        List<Map<String, Object>> yes = new ArrayList<>(), no = new ArrayList<>();
        for (Check c : eligibility(includePaid)) {
            Map<String, Object> x = new LinkedHashMap<>();
            String name = str(c.marketer(), "name");
            x.put("name", name);
            x.put("marketer_id", str(c.marketer(), "marketer_id"));
            x.put("type", paidMarketer(c.marketer()) ? PAID_TYPE : "Freelance");
            boolean got = already.contains(name.toLowerCase(Locale.ROOT));
            x.put("already", got);
            if (c.reason() == null) yes.add(x);
            else { x.put("reason", c.reason()); no.add(x); }
        }
        return Map.of("eligible", yes, "notEligible", no);
    }

    private Set<String> alreadyGot(String reason) {
        Set<String> out = new HashSet<>();
        if (reason == null || reason.isBlank()) return out;
        String tag = bonusTag(reason.trim());
        for (Map<String, Object> r : ops.booksData().getOrDefault("Referral_Payments", List.of()))
            if (isBonus(r) && str(r, "notes").equalsIgnoreCase(tag)) out.add(str(r, "marketer").toLowerCase(Locale.ROOT));
        return out;
    }

    /**
     * Awards a bonus to each eligible marketer named: a "Bonus" row in Referral Payments with the amount due, which
     * shows in their portal account as owed to them. A marketer who already has this bonus is skipped.
     */
    @PostMapping("/marketer-bonus")
    public Map<String, Object> award(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        User u = admin(p);
        double amount = body.get("amount") instanceof Number n ? n.doubleValue() : 0;
        if (amount < 1 || amount > 1_000_000) throw bad("Give the bonus amount");
        String reason = body.get("reason") == null ? "" : body.get("reason").toString().trim();
        if (reason.isEmpty() || reason.length() > 120) throw bad("Say what the bonus is for (up to 120 characters)");
        String due = body.get("dateDue") == null || body.get("dateDue").toString().isBlank() ? LocalDate.now(LAGOS).toString() : LocalDate.parse(body.get("dateDue").toString()).toString();
        boolean includePaid = Boolean.TRUE.equals(body.get("includePaid"));
        Set<String> wanted = new HashSet<>();
        if (body.get("marketers") instanceof Collection<?> c) for (Object o : c) wanted.add(String.valueOf(o).trim().toLowerCase(Locale.ROOT));
        if (wanted.isEmpty()) throw bad("Choose the marketers");
        Set<String> already = alreadyGot(reason);
        List<String> awarded = new ArrayList<>(), skipped = new ArrayList<>();
        for (Check c : eligibility(includePaid)) {
            String name = str(c.marketer(), "name");
            String k = name.toLowerCase(Locale.ROOT);
            if (!wanted.contains(k)) continue;
            if (c.reason() != null || already.contains(k)) { skipped.add(name); continue; }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("marketer", name);
            row.put("payment_for", "Bonus");
            row.put("date_due", due);
            row.put("amount_due", amount);
            row.put("notes", bonusTag(reason));
            String key = ops.systemCreate("Referral_Payments", row, u.getUsername());
            Audit.note("Marketer bonus awarded", "Referral_Payments " + key, String.format(Locale.ROOT, "%s: ₦%,.0f (%s)", name, amount, reason));
            notifier.send(notifier.portalOf(User.Role.MARKETER, name), null, String.format(Locale.ROOT, "₦%,.0f bonus for you", amount),
                    String.format(Locale.ROOT, "%s. It is in your account under \"Owed to you\", and Empire will pay it to your bank account.", reason),
                    "/portal/");
            awarded.add(name);
        }
        if (!awarded.isEmpty())
            notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), u.getUsername(),
                    String.format(Locale.ROOT, "%d marketer bonuses to pay (₦%,.0f)", awarded.size(), amount * awarded.size()),
                    "Open Marketers owed money, pay each one and upload the transfer receipt.", "/staff/marketer-payouts/");
        return Map.of("awarded", awarded, "skipped", skipped);
    }

    private User admin(UserDetails p) {
        User u = ops.user(p.getUsername());
        if (!access.isAdmin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admins award bonuses");
        return u;
    }

    private static ResponseStatusException bad(String m) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, m);
    }
}
