package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.portal.PortalService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Fleet payment reminders. At 6 pm (Lagos) on a car's payment due day, if the payment has not come in, the fleet
 * operator gets a message in their portal; Automobile staff see the same cars under "Fleet payments overdue" on the
 * Automobile home screen. Each missed due date is sent once. When the server was off at 6 pm, the notice goes out
 * when it starts again (for due dates up to 3 days back).
 */
@Component
public class FleetReminderJob {

    private static final Logger log = LoggerFactory.getLogger(FleetReminderJob.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final LocalTime SEND_AT = LocalTime.of(18, 0);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final OpsService ops;
    private final PortalService portal;
    private final FleetReminderRepository repo;

    private final com.empire.investments.notify.Notifier notifier;

    public FleetReminderJob(OpsService ops, PortalService portal, FleetReminderRepository repo, com.empire.investments.notify.Notifier notifier) {
        this.notifier = notifier;
        this.ops = ops;
        this.portal = portal;
        this.repo = repo;
    }

    @Scheduled(cron = "0 0 18 * * *", zone = "Africa/Lagos")
    public void evening() {
        run(LocalDateTime.now(LAGOS));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() {
        run(LocalDateTime.now(LAGOS));
    }

    /** Sends what is due as of {@code now}; returns the number of cars reminded. */
    public synchronized int run(LocalDateTime now) {
        try {
            LocalDate today = now.toLocalDate();
            Map<String, List<Map<String, Object>>> d = ops.computedAll();
            Map<String, List<Map<String, Object>>> byVendor = new LinkedHashMap<>();
            Map<Map<String, Object>, LocalDate> dueOf = new IdentityHashMap<>(); // rows are shared: keep the date aside
            for (Map<String, Object> f : d.getOrDefault("Auto_Fleet_Cars", List.of())) {
                if (!has(f, "fleet_car_id") || !has(f, "vendor_fleet_operator")) continue;
                if (!"Active".equalsIgnoreCase(str(f, "status")) && has(f, "status")) continue;
                if (num(f, "overdue_amount") <= 0) continue;
                LocalDate due = lastDue(f, today);
                if (due == null) continue;
                // the due day itself counts from 6 pm; anything later than 3 days back was handled (or is too old to send now)
                if (due.equals(today) && now.toLocalTime().isBefore(SEND_AT)) continue;
                if (due.isBefore(today.minusDays(3))) continue;
                if (repo.existsByFleetCarIdAndDueDate(str(f, "fleet_car_id"), due)) continue;
                dueOf.put(f, due);
                byVendor.computeIfAbsent(str(f, "vendor_fleet_operator"), k -> new ArrayList<>()).add(f);
            }
            int cars = 0;
            for (Map.Entry<String, List<Map<String, Object>>> e : byVendor.entrySet()) {
                String vendor = e.getKey();
                StringBuilder b = new StringBuilder("Good day, ").append(vendor).append(".\n\nWe have not received the fleet payment due on ")
                        .append(dueOf.get(e.getValue().get(0)).format(DAY)).append(":\n");
                double total = 0;
                for (Map<String, Object> f : e.getValue()) {
                    b.append("• ").append(str(f, "fleet_car_id")).append(" ").append(str(f, "vehicle_year_make_model"))
                            .append(has(f, "plate_number") ? " (" + str(f, "plate_number") + ")" : "")
                            .append(": ").append(OpsReports.naira(num(f, "monthly_rate_from_vendor"))).append(" a month, ")
                            .append(OpsReports.naira(num(f, "overdue_amount"))).append(" now outstanding\n");
                    total += num(f, "overdue_amount");
                }
                b.append("\nTotal outstanding: ").append(OpsReports.naira(total)).append(".\n")
                        .append("Please pay as soon as possible and send your proof of payment from your portal (Send proof of payment). ")
                        .append("If you have already paid, please send the receipt so we can confirm it. Thank you.");
                int sent = portal.systemMessage(User.Role.AUTO_VENDOR, vendor, b.toString());
                for (Map<String, Object> f : e.getValue()) {
                    FleetReminder r = new FleetReminder();
                    r.setFleetCarId(str(f, "fleet_car_id"));
                    r.setDueDate(dueOf.get(f));
                    r.setVendor(vendor);
                    r.setAmount(num(f, "overdue_amount"));
                    r.setPortalMessages(sent);
                    r.setSentAt(now);
                    repo.save(r);
                    cars++;
                }
                Audit.note("Sent a fleet payment reminder", vendor, sent > 0
                        ? "Portal message to " + sent + " login(s); " + OpsReports.naira(total) + " outstanding"
                        : "No portal login: shown to Automobile staff only; " + OpsReports.naira(total) + " outstanding");
            }
            if (cars > 0) {
                log.info("Automobile: fleet payment reminders for {} cars", cars);
                notifier.send(notifier.staffOf(List.of(User.Department.AUTOMOBILE, User.Department.AUTO_FINANCE, User.Department.AUTO_OPERATIONS), true), null, "Fleet payments overdue",
                        (cars == 1 ? "1 car's payment is late" : cars + " cars' payments are late") + ". The operators were sent a reminder; follow up with them.", "/auto/");
            }
            return cars;
        } catch (Exception e) {
            log.error("Automobile: fleet payment reminders failed", e);
            return 0;
        }
    }

    /** The latest due date on or before today (same rule as the Next Payment Due column). */
    static LocalDate lastDue(Map<String, Object> f, LocalDate today) {
        LocalDate start = date(f, "start_date"), end = date(f, "end_date");
        if (start == null) return null;
        int day = (int) num(f, "payment_due_day");
        if (day < 1 || day > 31) day = start.getDayOfMonth();
        java.time.YearMonth m = java.time.YearMonth.from(today);
        for (int i = 0; i < 2; i++, m = m.minusMonths(1)) {
            LocalDate due = m.atDay(Math.min(day, m.lengthOfMonth()));
            if (due.isAfter(today) || due.isBefore(start) || (end != null && due.isAfter(end))) continue;
            return due;
        }
        return null;
    }
}
