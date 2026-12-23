package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Referral commission shows up in Referral Payments by itself. Commission is earned as the customer pays (tiered on the
 * marketer's all-time total, see OpsCalculator.referralTiers); whenever a marketer has earned more than Referral Payments
 * already lists for them, a "Due" row is added for each sale that earned it. Finance pays it by filling in the amount
 * paid. Runs when a payment or sale is saved, and every morning (see DueReminderJob) to catch edits and deletions.
 */
@Component
public class ReferralPayouts {

    private static final Logger log = LoggerFactory.getLogger(ReferralPayouts.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final OpsService ops;
    private final Notifier notifier;
    private final TransactionTemplate fresh;

    public ReferralPayouts(@Lazy OpsService ops, Notifier notifier, PlatformTransactionManager tm) {
        this.ops = ops;
        this.notifier = notifier;
        this.fresh = new TransactionTemplate(tm);
        this.fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Runs sync once the current save is committed, in its own transaction, so a problem here never undoes the payment. */
    public void syncAfterCommit(String by) {
        Runnable go = () -> {
            try { fresh.executeWithoutResult(s -> sync(by)); } catch (Exception e) { log.warn("Referral payouts: {}", e.toString()); }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { go.run(); }
            });
        else go.run();
    }

    /** What a Referral Payments row accounts for: the amount due on an automatic row, else the amount paid. */
    static double covered(Map<String, Object> r) {
        return has(r, "amount_due") ? num(r, "amount_due") : num(r, "amount_paid");
    }

    /**
     * The rows to add: for each marketer whose earned commission is more than Referral Payments accounts for, the
     * shortfall on each sale (oldest first), never more than the marketer's total shortfall (a lump sum paid without
     * a sale counts against it).
     */
    static List<Map<String, Object>> missing(Map<String, List<Map<String, Object>>> d) {
        // what each marketer earned on each sale: their own commission, and the override on sales of marketers they brought in
        Map<String, List<Map<String, Object>>> salesBy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, Object> s : d.getOrDefault("Sales", List.of())) {
            if ("Cancelled".equalsIgnoreCase(str(s, "status"))) continue;
            if (has(s, "referred_by_marketer"))
                salesBy.computeIfAbsent(str(s, "referred_by_marketer"), k -> new ArrayList<>()).add(earning(s, "Commission", "referral_earned_so_far"));
            if (has(s, "override_marketer") && num(s, "override_earned_so_far") > 0)
                salesBy.computeIfAbsent(str(s, "override_marketer"), k -> new ArrayList<>()).add(earning(s, "Override", "override_earned_so_far"));
        }
        Map<String, List<Map<String, Object>>> paysBy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Map<String, Object> p : d.getOrDefault("Referral_Payments", List.of()))
            // bonuses are owed on top of commission: they never cover it
            if (has(p, "marketer") && !OpsCalculator.isBonus(p)) paysBy.computeIfAbsent(str(p, "marketer"), k -> new ArrayList<>()).add(p);

        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : salesBy.entrySet()) {
            List<Map<String, Object>> pays = paysBy.getOrDefault(e.getKey(), List.of());
            double earned = 0, listed = 0;
            for (Map<String, Object> s : e.getValue()) earned += num(s, "earned");
            for (Map<String, Object> p : pays) listed += covered(p);
            double left = round0(earned - listed);
            if (left < 1) continue;
            List<Map<String, Object>> sales = new ArrayList<>(e.getValue());
            sales.sort(Comparator.comparing((Map<String, Object> s) -> str(s, "sale_date")).thenComparing(s -> str(s, "sale_id"))
                    .thenComparing(s -> str(s, "payment_for")));
            for (Map<String, Object> s : sales) {
                if (left < 1) break;
                String id = str(s, "sale_id");
                boolean ovr = "Override".equals(str(s, "payment_for"));
                double onSale = 0;
                for (Map<String, Object> p : pays)
                    if (id.equalsIgnoreCase(str(p, "sale_id_optional")) && OpsCalculator.isOverride(p) == ovr) onSale += covered(p);
                double add = Math.min(left, round0(num(s, "earned") - onSale));
                if (add < 1) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("marketer", e.getKey());
                row.put("sale_id_optional", id);
                if (ovr) row.put("payment_for", "Override");
                row.put("amount_due", add);
                row.put("customer", str(s, "customer"));
                out.add(row);
                left -= add;
            }
        }
        return out;
    }

    /** One thing a marketer earned on a sale, for missing(). */
    private static Map<String, Object> earning(Map<String, Object> s, String kind, String col) {
        Map<String, Object> m = new HashMap<>();
        m.put("sale_id", str(s, "sale_id"));
        m.put("sale_date", str(s, "sale_date"));
        m.put("customer", str(s, "customer"));
        m.put("payment_for", kind);
        m.put("earned", num(s, col));
        return m;
    }

    /** Adds the missing "Due" rows and tells Finance and the marketer. Returns how many rows were added. */
    public synchronized int sync(String by) {
        try {
            List<Map<String, Object>> rows = missing(ops.booksData()); // test accounts never earn payouts
            if (rows.isEmpty()) return 0;
            String today = LocalDate.now(LAGOS).toString();
            double total = 0;
            for (Map<String, Object> r : rows) {
                String customer = String.valueOf(r.remove("customer"));
                r.put("date_due", today);
                boolean ovr = "Override".equals(r.get("payment_for"));
                r.put("notes", "Added by the app: " + (ovr ? "override on a recruit's sale, " : "") + "earned as " + customer + " paid (" + r.get("sale_id_optional") + ")");
                String key = ops.systemCreate("Referral_Payments", r, by);
                double amt = num(r, "amount_due");
                total += amt;
                Audit.note("Referral commission due", "Referral_Payments " + key,
                        String.format(Locale.ROOT, "%s: ₦%,.0f on %s", r.get("marketer"), amt, r.get("sale_id_optional")));
                notifier.send(notifier.portalOf(User.Role.MARKETER, String.valueOf(r.get("marketer"))), null,
                        "Referral commission earned",
                        String.format(Locale.ROOT, ovr ? "You earned ₦%,.0f override as %s (a customer of a marketer you brought in) paid. Empire will pay it to your account."
                                : "You earned ₦%,.0f as %s paid. Empire will pay it to your account.", amt, customer),
                        "/portal/");
            }
            notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), by,
                    rows.size() == 1 ? "Referral payout due: " + rows.get(0).get("marketer") : rows.size() + " referral payouts due",
                    String.format(Locale.ROOT, "₦%,.0f of referral commission is due after customer payments. Open Referral Payments, pay it and fill in the amount paid.", total),
                    "/staff/sheet/?s=Referral_Payments");
            return rows.size();
        } catch (Exception e) {
            log.warn("Referral payouts: {}", e.toString());
            return 0;
        }
    }
}
