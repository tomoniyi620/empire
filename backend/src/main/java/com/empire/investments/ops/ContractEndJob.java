package com.empire.investments.ops;

import com.empire.investments.audit.AuditEntry;
import com.empire.investments.audit.AuditRepository;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.notify.PushSubscriptionRepository;
import com.empire.investments.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Contract and consultant sign-ins end with the contract: each morning (and at start-up), anyone on the Employees tabs
 * (solar and Automobile) whose employment type is Contract or Consultant and whose end date has passed has their staff
 * sign-in switched off, and the super admins are told. The sign-in is found by the employee's email, else their phone;
 * it is never an admin's or super admin's. Their records stay. Each is done once per end date, so a super admin can
 * switch a sign-in back on (after moving the end date on, for a renewed contract) without it being switched off again.
 */
@Component
public class ContractEndJob {
    private static final Logger log = LoggerFactory.getLogger(ContractEndJob.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final Set<String> TYPES = Set.of("contract", "consultant");

    private final OpsService ops;
    private final UserRepository users;
    private final PushSubscriptionRepository pushes;
    private final Notifier notifier;
    private final DueReminderRepository done;
    private final AuditRepository audit;

    public ContractEndJob(OpsService ops, UserRepository users, PushSubscriptionRepository pushes, Notifier notifier, DueReminderRepository done,
                          AuditRepository audit) {
        this.ops = ops;
        this.users = users;
        this.pushes = pushes;
        this.notifier = notifier;
        this.done = done;
        this.audit = audit;
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "Africa/Lagos")
    public void daily() { run(LocalDate.now(LAGOS)); }

    @EventListener(ApplicationReadyEvent.class)
    public void atStart() { run(LocalDate.now(LAGOS)); }

    /** A contract or consultant whose contract ended. */
    record Ended(String name, String email, String phone, LocalDate end, String type) { }

    static String str(Map<String, Object> r, String k) { return r.get(k) == null ? "" : String.valueOf(r.get(k)).trim(); }

    static LocalDate date(String v) {
        if (v == null || v.isBlank()) return null;
        try { return LocalDate.parse(v.length() >= 10 ? v.substring(0, 10) : v); } catch (RuntimeException e) { return null; }
    }

    static String longDate(LocalDate d) { return d.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)); }

    /** The last 10 digits of a phone number (0803..., +234803... and 234803... match). */
    static String phoneKey(String p) {
        String d = p == null ? "" : p.replaceAll("\\D", "");
        return d.length() < 10 ? "" : d.substring(d.length() - 10);
    }

    /** Contract and consultant employees whose end date is before today. */
    static List<Ended> ended(Map<String, List<Map<String, Object>>> d, LocalDate today) {
        List<Ended> out = new ArrayList<>();
        for (String sheet : List.of("Employees", "Auto_Employees"))
            for (Map<String, Object> r : d.getOrDefault(sheet, List.of())) {
                String type = str(r, "employment_type");
                LocalDate end = date(str(r, "end_date"));
                if (!TYPES.contains(type.toLowerCase(Locale.ROOT)) || end == null || !end.isBefore(today)) continue;
                out.add(new Ended(str(r, "full_name"), str(r, "email"), str(r, "phone"), end, type));
            }
        return out;
    }

    /** The staff sign-in for the employee: by email, else by phone; never an admin's. */
    static Optional<User> signIn(Ended e, Collection<User> all) {
        List<User> staff = all.stream().filter(u -> u.getRole() == User.Role.STAFF && u.getMergedInto() == null).toList();
        if (!e.email().isBlank()) {
            Optional<User> m = staff.stream().filter(u -> u.getEmail() != null && u.getEmail().trim().equalsIgnoreCase(e.email())).findFirst();
            if (m.isPresent()) return m;
        }
        String p = phoneKey(e.phone());
        if (p.isEmpty()) return Optional.empty();
        List<User> byPhone = staff.stream().filter(u -> p.equals(phoneKey(u.getPhone()))).toList();
        return byPhone.size() == 1 ? Optional.of(byPhone.get(0)) : Optional.empty();   // two staff on one phone: not guessed
    }

    void run(LocalDate today) {
        try {
            List<Ended> list = ended(ops.computedAll(), today);
            if (list.isEmpty()) return;
            List<User> all = users.findAll();
            for (Ended e : list) {
                Optional<User> u = signIn(e, all);
                String who = e.name().isEmpty() ? "An employee" : e.name();
                String key = "contract-end-" + (u.map(User::getUsername).orElse("none-" + (e.email().isBlank() ? phoneKey(e.phone()) : e.email()))) + "-" + e.end();
                if (key.length() > 120) key = key.substring(0, 120);
                if (done.existsByReminderKey(key)) continue;
                if (u.isEmpty()) {
                    notifier.send(notifier.superAdmins(), null, "Contract ended: " + who,
                            who + "'s contract (" + e.type() + ") ended on " + longDate(e.end()) + ". No staff sign-in matches their email or phone"
                                    + " on the Employees tab, so nothing was switched off. If they have one, switch it off in Users.", "/admin/users/");
                } else if (u.get().isActive()) {
                    User x = u.get();
                    x.setActive(false);
                    users.save(x);
                    pushes.deleteAll(pushes.findByUsername(x.getUsername()));
                    AuditEntry a = new AuditEntry();
                    a.setAt(LocalDateTime.now(LAGOS));
                    a.setUsername("system");
                    a.setAction("Switched off a sign-in: contract ended");
                    a.setTarget(x.getUsername());
                    a.setDetails(e.type() + " " + who + ", end date " + e.end());
                    audit.save(a);
                    notifier.send(notifier.superAdmins(), null, "Sign-in switched off: " + who,
                            who + "'s contract (" + e.type() + ") ended on " + longDate(e.end()) + ", so their sign-in (" + x.getUsername()
                                    + ") has been switched off. Their records stay. For a renewed contract, move the end date on and switch it back on in Users.",
                            "/admin/users/");
                    log.info("Contract ended: sign-in {} switched off (end date {})", x.getUsername(), e.end());
                }
                DueReminder d = new DueReminder();
                d.setReminderKey(key);
                d.setSentAt(LocalDateTime.now(LAGOS));
                done.save(d);
            }
        } catch (Exception ex) {
            log.error("Contract end check failed", ex);
        }
    }
}
