package com.empire.investments.training;

import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Staff training videos: which videos each staff member must watch, how much of each they have actually played, and the
 * admins' report and alerts. A video counts as watched once 90% of it has been played; skipping ahead adds nothing.
 */
@Service
public class TrainingTracker {

    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final double WATCHED = 0.9;

    /**
     * A training item. depts: the departments that must take it ("*" everyone, "MANAGERS" admins and managers).
     * pages: 0 for a video; for slides read in the app, the number of slides (page images in
     * resources/training-private/&lt;key&gt;/page-01.jpg ...), each counting {@link #SECONDS_PER_SLIDE} seconds of reading.
     */
    public record Video(String key, String title, String group, Set<String> depts, int pages) {
        public Video(String key, String title, String group, Set<String> depts) { this(key, title, group, depts, 0); }
        public boolean slides() { return pages > 0; }
        /** Slides: the reading time that counts as done (the player's own length is not trusted). */
        public double readingSeconds() { return pages * (double) SECONDS_PER_SLIDE; }
    }

    public static final int SECONDS_PER_SLIDE = 20;

    /** Videos approved for the app, in the order shown. Add one here only after it has been reviewed and approved. */
    public static final List<Video> VIDEOS = List.of(
            new Video("onboarding", "Welcome to Empire (start here)", "Start here", Set.of("*")),
            new Video("solar_sales", "Solar Sales", "Solar", Set.of("SALES")),
            new Video("solar_finance", "Solar Finance", "Solar", Set.of("FINANCE")),
            new Video("solar_operations", "Solar Operations", "Solar", Set.of("OPERATIONS")),
            new Video("auto_sales", "Automobile Sales", "Automobile", Set.of("AUTOMOBILE", "AUTO_SALES")),
            new Video("auto_finance", "Automobile Finance", "Automobile", Set.of("AUTOMOBILE", "AUTO_FINANCE")),
            new Video("auto_operations", "Automobile Operations", "Automobile", Set.of("AUTOMOBILE", "AUTO_OPERATIONS")),
            new Video("company_legal_hr", "Legal, HR and Compliance", "Company-wide", Set.of("LEGAL_HR")),
            new Video("company_accounts", "Accounts and Audit", "Company-wide", Set.of("ACCOUNTS")),
            new Video("company_managers", "Managers and admins", "Company-wide", Set.of("MANAGERS")),
            new Video("construction", "Empire Construction", "Construction", Set.of("*")),
            new Video("hse_solar", "Health and safety: solar work", "Company-wide", Set.of("OPERATIONS", "SAFETY")),
            new Video("harassment", "Prevention of harassment", "Company-wide", Set.of("*")),
            new Video("safety", "Health, Safety and Environment department", "Company-wide", Set.of("SAFETY")),
            // owner, 2026-12-31: SCUML (EFCC) sensitization slides, compulsory for Solar and Automobile finance staff
            new Video("scuml_aml", "Anti-money laundering: SCUML sensitization (slides)", "Company-wide",
                    Set.of("FINANCE", "AUTO_FINANCE"), 40));

    public static Optional<Video> find(String key) { return VIDEOS.stream().filter(v -> v.key().equals(key)).findFirst(); }

    private final VideoWatchRepository watches;
    private final UserRepository users;

    public TrainingTracker(VideoWatchRepository watches, UserRepository users) {
        this.watches = watches;
        this.users = users;
    }

    static boolean staffOrAdmin(User u) {
        return u != null && u.isActive() && (u.getRole() == User.Role.STAFF || u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN);
    }

    /** The videos this person must watch. Super admins have none to watch (they can still open them all). */
    public static List<Video> required(User u) {
        if (u == null || u.getRole() == User.Role.SUPER_ADMIN || !staffOrAdmin(u)) return List.of();
        boolean admin = u.getRole() == User.Role.ADMIN;
        Set<String> mine = u.departments().stream().map(Enum::name).collect(Collectors.toSet());
        if (admin || u.manages()) mine.add("MANAGERS");
        return VIDEOS.stream().filter(v -> v.depts().contains("*") || v.depts().stream().anyMatch(mine::contains)).toList();
    }

    /** The videos shown to this person with their own progress: admins see every video, staff the ones they must watch. */
    public List<Map<String, Object>> mine(User u) {
        if (!staffOrAdmin(u)) return List.of();
        boolean admin = u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN;
        Set<String> req = required(u).stream().map(Video::key).collect(Collectors.toSet());
        Map<String, VideoWatch> w = watches.findByUsername(u.getUsername()).stream().collect(Collectors.toMap(VideoWatch::getVideoKey, x -> x, (a, b) -> a));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Video v : VIDEOS) {
            if (!admin && !req.contains(v.key())) continue;
            VideoWatch x = w.get(v.key());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", v.key());
            m.put("title", v.title());
            m.put("group", v.group());
            m.put("required", req.contains(v.key()));
            m.put("kind", v.slides() ? "slides" : "video");
            if (v.slides()) m.put("pages", v.pages());
            m.put("percent", x == null ? 0 : (int) Math.floor(x.share() * 100));
            m.put("watched", x != null && x.getCompletedAt() != null);
            out.add(m);
        }
        return out;
    }

    /**
     * Adds what was just played. seconds: played since the last report (a player reports every few seconds, so anything
     * over 30 is a skip or a bad clock and is capped); duration: the video's length.
     */
    @Transactional
    public Map<String, Object> progress(User u, String key, double seconds, double duration) {
        if (!staffOrAdmin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Staff only");
        Video video = find(key).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown video"));
        if (video.slides()) duration = video.readingSeconds();
        if (!(duration > 0) || duration > 4 * 3600) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bad video length");
        double add = Double.isFinite(seconds) ? Math.max(0, Math.min(30, seconds)) : 0;
        LocalDateTime now = LocalDateTime.now(LAGOS);
        VideoWatch w = watches.findByUsernameAndVideoKey(u.getUsername(), key).orElseGet(() -> {
            VideoWatch n = new VideoWatch();
            n.setUsername(u.getUsername());
            n.setVideoKey(key);
            n.setFirstPlayed(now);
            return n;
        });
        w.setDurationSeconds(duration);
        w.setWatchedSeconds(Math.min(duration, w.getWatchedSeconds() + add));
        w.setLastPlayed(now);
        if (w.getCompletedAt() == null && w.share() >= WATCHED) w.setCompletedAt(now);
        watches.save(w);
        return Map.of("percent", (int) Math.floor(w.share() * 100), "watched", w.getCompletedAt() != null);
    }

    // ------------------------------------------------------------------ report and alerts (admins)

    List<User> staff() {
        return users.findByRoleInOrderByUsernameAsc(List.of(User.Role.STAFF, User.Role.ADMIN)).stream().filter(User::isActive).toList();
    }

    public Map<String, Object> report() { return report(staff(), watches.findAll(), LocalDate.now(LAGOS)); }

    public List<String> alerts() { return alerts(staff(), watches.findAll()); }

    /** Each staff member who still has videos to watch, with those videos' titles (for the weekly reminder). */
    public Map<User, List<String>> stillToWatch() { return stillToWatch(staff(), watches.findAll()); }

    static Map<User, List<String>> stillToWatch(List<User> staff, List<VideoWatch> all) {
        Map<String, VideoWatch> w = index(all);
        Map<User, List<String>> out = new LinkedHashMap<>();
        for (User u : staff) {
            List<String> left = required(u).stream().filter(v -> {
                VideoWatch x = w.get(u.getUsername() + "|" + v.key());
                return x == null || x.getCompletedAt() == null;
            }).map(Video::title).toList();
            if (!left.isEmpty()) out.put(u, left);
        }
        return out;
    }

    static String name(User u) {
        String p = u.getPartyName();
        return p == null || p.isBlank() ? u.getUsername() : p;
    }

    static String depts(User u) {
        if (u.getRole() == User.Role.ADMIN) return "Admin";
        String d = u.departments().stream().map(x -> x.name().replace('_', ' ')).collect(Collectors.joining(", "));
        return (d.isEmpty() ? "Staff" : d) + (u.manages() ? " (manager)" : "");
    }

    static Map<String, VideoWatch> index(List<VideoWatch> all) {
        Map<String, VideoWatch> m = new HashMap<>();
        for (VideoWatch w : all) m.put(w.getUsername() + "|" + w.getVideoKey(), w);
        return m;
    }

    /** One admin alert: how many staff still have videos to watch, and the videos most often missed. Empty when all are watched. */
    static List<String> alerts(List<User> staff, List<VideoWatch> all) {
        Map<String, VideoWatch> w = index(all);
        Map<String, Integer> missing = new LinkedHashMap<>();
        int people = 0;
        for (User u : staff) {
            boolean behind = false;
            for (Video v : required(u)) {
                VideoWatch x = w.get(u.getUsername() + "|" + v.key());
                if (x == null || x.getCompletedAt() == null) { missing.merge(v.title(), 1, Integer::sum); behind = true; }
            }
            if (behind) people++;
        }
        if (people == 0) return List.of();
        String top = missing.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(3)
                .map(e -> e.getKey() + " (" + e.getValue() + ")").collect(Collectors.joining(", "));
        return List.of(people + " staff " + (people == 1 ? "has" : "have") + " training videos still to watch, most often missed: " + top
                + ". See Reports: Training videos: who has watched.");
    }

    static Map<String, Object> report(List<User> staff, List<VideoWatch> all, LocalDate today) {
        Map<String, VideoWatch> w = index(all);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("title", "Training videos: who has watched");
        r.put("note", "Each staff member must watch the onboarding, construction and harassment videos, plus the videos for their own "
                + "departments (admins and managers: Managers and admins). A video counts as watched once 90% of it has been played; "
                + "skipping ahead does not count. Watching was recorded from 23 December 2026: videos watched before then show as not started.");
        r.put("asOf", today.toString());
        List<Map<String, Object>> blocks = new ArrayList<>();
        r.put("blocks", blocks);

        int people = 0, complete = 0, due = 0, done = 0;
        List<Map<String, Object>> byStaff = new ArrayList<>(), detail = new ArrayList<>();
        Map<String, int[]> perVideo = new LinkedHashMap<>(); // due, watched, started
        for (Video v : VIDEOS) perVideo.put(v.key(), new int[3]);
        for (User u : staff) {
            List<Video> req = required(u);
            if (req.isEmpty()) continue;
            people++;
            int mineDone = 0;
            List<String> missing = new ArrayList<>();
            LocalDateTime last = null;
            for (Video v : req) {
                VideoWatch x = w.get(u.getUsername() + "|" + v.key());
                int[] c = perVideo.get(v.key());
                c[0]++;
                due++;
                String status;
                if (x != null && x.getCompletedAt() != null) { c[1]++; mineDone++; done++; status = "Watched"; }
                else if (x != null && x.getWatchedSeconds() > 0) { c[2]++; missing.add(v.title() + " (" + (int) Math.floor(x.share() * 100) + "%)"); status = "Started"; }
                else { missing.add(v.title()); status = "Not started"; }
                if (x != null && (last == null || x.getLastPlayed().isAfter(last))) last = x.getLastPlayed();
                detail.add(row("staff", name(u), "dept", depts(u), "video", v.title(), "status", status,
                        "percent", x == null ? 0.0 : x.share(),
                        "watched_on", x == null || x.getCompletedAt() == null ? "" : x.getCompletedAt().toLocalDate().toString(),
                        "last", x == null ? "" : x.getLastPlayed().toLocalDate().toString()));
            }
            if (mineDone == req.size()) complete++;
            byStaff.add(row("staff", name(u), "dept", depts(u), "done", mineDone + " of " + req.size(),
                    "status", mineDone == req.size() ? "All watched" : mineDone == 0 && missing.stream().noneMatch(s -> s.endsWith("%)")) ? "Not started" : "In progress",
                    "missing", String.join("; ", missing), "last", last == null ? "" : last.toLocalDate().toString()));
        }
        blocks.add(kv("Summary", "Staff who must watch videos", people, "number", "Staff who have watched all theirs", complete, "number",
                "Staff still to finish", people - complete, "number", "Videos watched (of all that must be watched)", due == 0 ? 0.0 : (double) done / due, "percent"));

        List<Map<String, Object>> vids = new ArrayList<>();
        for (Video v : VIDEOS) {
            int[] c = perVideo.get(v.key());
            if (c[0] == 0) continue;
            vids.add(row("video", v.title(), "due", c[0], "watched", c[1], "started", c[2], "not_started", c[0] - c[1] - c[2],
                    "share", (double) c[1] / c[0]));
        }
        blocks.add(table("By video", List.of(col("video", "Video", "text"), col("due", "Staff who must watch", "number"),
                col("watched", "Watched", "number"), col("started", "Started, not finished", "number"),
                col("not_started", "Not started", "number"), col("share", "Watched", "percent")), vids));
        byStaff.sort(Comparator.comparing((Map<String, Object> m) -> "All watched".equals(m.get("status"))).thenComparing(m -> String.valueOf(m.get("staff"))));
        blocks.add(table("By staff member (still to finish first)", List.of(col("staff", "Staff member", "text"), col("dept", "Department", "text"),
                col("done", "Watched", "text"), col("status", "Status", "status"), col("missing", "Still to watch", "text"),
                col("last", "Last watched", "date")), byStaff));
        blocks.add(table("Every video for every staff member", List.of(col("staff", "Staff member", "text"), col("dept", "Department", "text"),
                col("video", "Video", "text"), col("status", "Status", "status"), col("percent", "Played", "percent"),
                col("watched_on", "Watched on", "date"), col("last", "Last played", "date")), detail));
        return r;
    }

    static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    static Map<String, Object> col(String key, String label, String type) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        m.put("type", type);
        return m;
    }

    static Map<String, Object> table(String title, List<Map<String, Object>> cols, List<Map<String, Object>> rows) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("type", "table");
        t.put("title", title);
        t.put("columns", cols);
        t.put("rows", rows);
        return t;
    }

    static Map<String, Object> kv(String title, Object... lvt) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i + 2 < lvt.length; i += 3) items.add(new LinkedHashMap<>(Map.of("label", lvt[i], "value", lvt[i + 1], "type", lvt[i + 2])));
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("type", "kv");
        b.put("title", title);
        b.put("items", items);
        return b;
    }
}
