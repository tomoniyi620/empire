package com.empire.investments.training;

import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Every Monday at 9 (Lagos): a notification to each staff member who still has training videos to watch, naming them.
 * Staff who have watched all theirs get nothing. Videos open from the staff home page (the Automobile page for staff
 * who work only in Automobile).
 */
@Component
public class TrainingReminderJob {

    private static final Logger log = LoggerFactory.getLogger(TrainingReminderJob.class);

    private final TrainingTracker tracker;
    private final Notifier notifier;

    public TrainingReminderJob(TrainingTracker tracker, Notifier notifier) {
        this.tracker = tracker;
        this.notifier = notifier;
    }

    @Scheduled(cron = "0 0 9 * * MON", zone = "Africa/Lagos")
    public void weekly() {
        try {
            int sent = 0;
            for (Map.Entry<User, List<String>> e : tracker.stillToWatch().entrySet()) {
                notifier.send(Set.of(e.getKey().getUsername()), null, title(e.getValue()), body(e.getValue()), url(e.getKey()));
                sent++;
            }
            log.info("Training video reminders sent: {}", sent);
        } catch (Exception ex) {
            log.warn("Training video reminders failed: {}", ex.toString());
        }
    }

    static String title(List<String> left) {
        return left.size() == 1 ? "1 training video to watch this week" : left.size() + " training videos to watch this week";
    }

    static String body(List<String> left) {
        String names = left.size() <= 3 ? String.join(", ", left)
                : String.join(", ", left.subList(0, 3)) + " and " + (left.size() - 3) + " more";
        return "Still to watch: " + names + ". Open Training videos on your home page and watch to the end.";
    }

    static String url(User u) {
        Set<User.Department> d = u.departments();
        return !d.isEmpty() && d.stream().allMatch(User.Department::isAuto) ? "/auto/" : "/staff/";
    }
}
