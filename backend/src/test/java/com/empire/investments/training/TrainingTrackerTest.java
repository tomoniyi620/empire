package com.empire.investments.training;

import com.empire.investments.model.User;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Who must watch which training video, the 90% rule, and the admins' report and alert. */
class TrainingTrackerTest {

    private static User staff(String name, User.Department d) {
        User u = new User();
        u.setUsername(name);
        u.setRole(User.Role.STAFF);
        u.setDepartment(d);
        u.setActive(true);
        return u;
    }

    private static VideoWatch watch(String user, String key, double played) {
        VideoWatch w = new VideoWatch();
        w.setUsername(user);
        w.setVideoKey(key);
        w.setDurationSeconds(100);
        w.setWatchedSeconds(played);
        w.setFirstPlayed(LocalDateTime.of(2026, 12, 23, 9, 0));
        w.setLastPlayed(LocalDateTime.of(2026, 12, 23, 9, 5));
        if (played >= 90) w.setCompletedAt(LocalDateTime.of(2026, 12, 23, 9, 5));
        return w;
    }

    @Test
    void requiredVideosFollowDepartments() {
        Set<String> safety = new HashSet<>(TrainingTracker.required(staff("bola", User.Department.SAFETY)).stream().map(TrainingTracker.Video::key).toList());
        assertTrue(safety.containsAll(Set.of("onboarding", "construction", "harassment", "hse_solar", "safety")));
        assertFalse(safety.contains("solar_sales"));
        User admin = staff("ngozi", null);
        admin.setRole(User.Role.ADMIN);
        assertTrue(TrainingTracker.required(admin).stream().anyMatch(v -> v.key().equals("company_managers")));
        User sa = staff("root", null);
        sa.setRole(User.Role.SUPER_ADMIN);
        assertTrue(TrainingTracker.required(sa).isEmpty());
    }

    @Test
    void scumlSlidesAreForFinanceStaffOnly() {
        TrainingTracker.Video v = TrainingTracker.find("scuml_aml").orElseThrow();
        assertTrue(v.slides());
        assertEquals(40 * TrainingTracker.SECONDS_PER_SLIDE, v.readingSeconds());
        for (User.Department d : List.of(User.Department.FINANCE, User.Department.AUTO_FINANCE))
            assertTrue(TrainingTracker.required(staff("fin", d)).contains(v), d + " must read the SCUML slides");
        assertFalse(TrainingTracker.required(staff("sam", User.Department.SALES)).contains(v));
        assertFalse(TrainingTracker.find("onboarding").orElseThrow().slides());
    }

    @Test
    @SuppressWarnings("unchecked")
    void reportAndAlert() {
        List<User> staff = List.of(staff("bola", User.Department.SAFETY), staff("chidi", User.Department.SALES));
        List<VideoWatch> w = new ArrayList<>();
        for (TrainingTracker.Video v : TrainingTracker.required(staff.get(0))) w.add(watch("bola", v.key(), 95));
        w.add(watch("chidi", "harassment", 40));
        Map<String, Object> r = TrainingTracker.report(staff, w, LocalDate.of(2026, 12, 23));
        List<Map<String, Object>> blocks = (List<Map<String, Object>>) r.get("blocks");
        Map<String, Object> byStaff = blocks.stream().filter(b -> String.valueOf(b.get("title")).startsWith("By staff")).findFirst().orElseThrow();
        List<Map<String, Object>> rows = (List<Map<String, Object>>) byStaff.get("rows");
        assertEquals("chidi", rows.get(0).get("staff"), "still to finish come first");
        assertEquals("In progress", rows.get(0).get("status"));
        assertTrue(String.valueOf(rows.get(0).get("missing")).contains("Prevention of harassment (40%)"));
        assertEquals("All watched", rows.get(1).get("status"));

        List<String> alerts = TrainingTracker.alerts(staff, w);
        assertEquals(1, alerts.size());
        assertTrue(alerts.get(0).startsWith("1 staff has training videos still to watch"));
        for (TrainingTracker.Video v : TrainingTracker.required(staff.get(1))) w.add(watch("chidi", v.key(), 100));
        assertTrue(TrainingTracker.alerts(staff, w).isEmpty());
    }

    @Test
    void weeklyReminderOnlyForThoseBehind() {
        User bola = staff("bola", User.Department.SAFETY), tunde = staff("tunde", User.Department.AUTOMOBILE);
        List<VideoWatch> w = new ArrayList<>();
        for (TrainingTracker.Video v : TrainingTracker.required(bola)) w.add(watch("bola", v.key(), 95));
        w.add(watch("tunde", "onboarding", 100));
        w.add(watch("tunde", "harassment", 50));
        Map<User, List<String>> left = TrainingTracker.stillToWatch(List.of(bola, tunde), w);
        assertEquals(Set.of(tunde), left.keySet(), "staff who watched all theirs get no reminder");
        List<String> t = left.get(tunde);
        assertTrue(t.contains("Prevention of harassment") && !t.contains("Welcome to Empire (start here)"));
        assertEquals(t.size() + " training videos to watch this week", TrainingReminderJob.title(t));
        assertEquals("1 training video to watch this week", TrainingReminderJob.title(List.of("A")));
        assertEquals("Still to watch: A, B, C and 2 more. Open Training videos on your home page and watch to the end.",
                TrainingReminderJob.body(List.of("A", "B", "C", "D", "E")));
        assertEquals("/auto/", TrainingReminderJob.url(tunde));
        assertEquals("/staff/", TrainingReminderJob.url(bola));
    }
}
