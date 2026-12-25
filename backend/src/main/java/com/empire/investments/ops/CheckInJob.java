package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Two reminders: each working morning, everyone with follow-ups due (leads, quotes, prospects, maintenance) is told
 * how many, and Sales hears about the ones nobody is assigned to; on the 1st of each month the admins get the staff
 * check-in (who to encourage and who to watch). Each is sent once (a reminder key per day or month).
 */
@Component
public class CheckInJob {
    private static final Logger log = LoggerFactory.getLogger(CheckInJob.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final OpsService ops;
    private final OpsReports reports;
    private final Notifier notifier;
    private final UserRepository users;
    private final DueReminderRepository reminders;

    public CheckInJob(OpsService ops, OpsReports reports, Notifier notifier, UserRepository users, DueReminderRepository reminders) {
        this.ops = ops;
        this.reports = reports;
        this.notifier = notifier;
        this.users = users;
        this.reminders = reminders;
    }

    /** Monday to Saturday, 8:30. */
    @Scheduled(cron = "0 30 8 * * MON-SAT", zone = "Africa/Lagos")
    public void followUps() {
        try {
            if (!BusinessInsights.on(new OpsReports.Ctx(Map.of(), ops.settings(), LocalDate.now(LAGOS)), "followUpRemindersOn")) return;
            String key = "follow-ups-" + LocalDate.now(LAGOS);
            if (reminders.existsByReminderKey(key)) return;
            Map<String, Integer> due = reports.followUpsByPerson();
            Map<String, String> byName = new HashMap<>();
            for (User u : users.findAll())
                if (u.isActive() && u.getMergedInto() == null && u.getFullName() != null && !u.getFullName().isBlank()
                        && (u.getRole() == User.Role.STAFF || u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.TECHNICIAN))
                    byName.putIfAbsent(u.getFullName().trim().toLowerCase(Locale.ROOT), u.getUsername());
            int unassigned = 0, sent = 0;
            for (Map.Entry<String, Integer> e : due.entrySet()) {
                String user = byName.get(e.getKey().toLowerCase(Locale.ROOT));
                if (user == null) { unassigned += e.getValue(); continue; }
                notifier.send(List.of(user), null, "Follow-ups today: " + e.getValue(),
                        "You have " + e.getValue() + " follow-up" + (e.getValue() > 1 ? "s" : "") + " due (leads, quotes, prospects or maintenance). "
                                + "Update each record after the call.", "/staff/report/?r=follow_ups");
                sent++;
            }
            if (unassigned > 0)
                notifier.send(notifier.staffOf(List.of(User.Department.SALES), false), null, "Follow-ups nobody is assigned to: " + unassigned,
                        unassigned + " follow-up" + (unassigned > 1 ? "s are" : " is") + " due with no one assigned (or a name with no account). Assign them today.",
                        "/staff/report/?r=follow_ups");
            save(key);
            log.info("Follow-ups: told {} people, {} not assigned", sent, unassigned);
        } catch (Exception e) {
            log.warn("Follow-up reminder failed: {}", e.toString());
        }
    }

    /** The 1st of each month, 9:00: the staff check-in to the admins. */
    @Scheduled(cron = "0 0 9 1 * *", zone = "Africa/Lagos")
    public void monthly() {
        try {
            if (!BusinessInsights.on(new OpsReports.Ctx(Map.of(), ops.settings(), LocalDate.now(LAGOS)), "staffCheckInOn")) return;
            String key = "staff-checkin-" + LocalDate.now(LAGOS).withDayOfMonth(1);
            if (reminders.existsByReminderKey(key)) return;
            int[] n = StaffCheckIn.summary(reports.forSystem("staff_checkin"));
            notifier.send(notifier.staffOf(List.of(), true), null, "Staff check-in: " + n[0] + " to encourage, " + n[1] + " to watch",
                    "Who used the app and what they got done in the last 30 days, with who to thank and who to talk to.",
                    "/admin/insights/?v=staff");
            save(key);
            log.info("Staff check-in sent: {} to encourage, {} to watch", n[0], n[1]);
        } catch (Exception e) {
            log.warn("Staff check-in failed: {}", e.toString());
        }
    }

    private void save(String key) {
        DueReminder d = new DueReminder();
        d.setReminderKey(key);
        d.setSentAt(LocalDateTime.now(LAGOS));
        reminders.save(d);
    }
}
