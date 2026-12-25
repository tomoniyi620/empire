package com.empire.investments.broadcast;

import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Company-wide messages (broadcasts) and holiday greetings. A greeting is drafted a week before each holiday and
 * the admins are told; it reaches people only after an admin approves it. Each person gets it addressed to them.
 */
@Service
public class BroadcastService {

    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    /** The groups a message can go to, with the words shown to admins. */
    public static final Map<String, String> GROUPS;
    static {
        Map<String, String> g = new LinkedHashMap<>();
        g.put("CUSTOMER", "Solar customers");
        g.put("TECHNICIAN", "Technicians");
        g.put("SUPPLIER", "Suppliers");
        g.put("MARKETER", "Solar marketers");
        g.put("AUTO_CUSTOMER", "Car buyers");
        g.put("AUTO_CLIENT", "Fleet clients (car owners)");
        g.put("AUTO_VENDOR", "Fleet operators (drivers)");
        g.put("AUTO_MARKETER", "Automobile marketers");
        g.put("STAFF", "Staff");
        g.put("ADMINS", "Admins");
        GROUPS = Collections.unmodifiableMap(g);
    }

    private final BroadcastRepository broadcasts;
    private final HolidayRepository holidays;
    private final UserRepository users;
    private final Notifier notifier;

    public BroadcastService(BroadcastRepository broadcasts, HolidayRepository holidays, UserRepository users, Notifier notifier) {
        this.broadcasts = broadcasts;
        this.holidays = holidays;
        this.users = users;
        this.notifier = notifier;
    }

    static LocalDate today() {
        return LocalDate.now(LAGOS);
    }

    /* ---------- who is in which group ---------- */

    static Set<String> groupsOf(User u) {
        Set<String> out = new LinkedHashSet<>();
        if (u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN) out.add("ADMINS");
        else if (u.getRole() == User.Role.STAFF) out.add("STAFF");
        for (User.Role r : u.portalRoles()) if (GROUPS.containsKey(r.name())) out.add(r.name());
        return out;
    }

    static boolean reachable(User u) {
        return u.isActive() && u.getMergedInto() == null;
    }

    List<User> recipients(Collection<String> groups) {
        List<User> out = new ArrayList<>();
        for (User u : users.findAll())
            if (reachable(u) && !Collections.disjoint(groupsOf(u), groups)) out.add(u);
        return out;
    }

    /** The first name to greet someone by: from their name in the records, else from their login. */
    static String firstName(User u) {
        // staff are greeted by their own name; portal users by their name in the records
        String n = u.getFullName() != null && !u.getFullName().isBlank() ? u.getFullName() : u.getPartyName();
        if (n == null || n.isBlank()) {
            n = u.getUsername() == null ? "" : u.getUsername().replaceAll("[._@\\d].*$", "");
            // a login like "superadmin" or "admin" is not a name
            if (n.matches("(?i)(super)?admin.*|staff.*|test.*|user.*|empire.*")) return "friend";
        }
        n = n.trim();
        // titles are not first names
        String[] parts = n.split("\\s+");
        int i = 0;
        while (i < parts.length - 1 && parts[i].replace(".", "").matches("(?i)mr|mrs|ms|miss|dr|chief|engr|pastor|alhaji|alhaja|prof|barr|hon")) i++;
        String f = parts.length == 0 ? "" : parts[i];
        if (f.isEmpty()) return "friend";
        return f.substring(0, 1).toUpperCase(Locale.ROOT) + f.substring(1).toLowerCase(Locale.ROOT);
    }

    static String personalise(String template, String firstName) {
        return template == null ? "" : template.replace("{first_name}", firstName);
    }

    static List<String> parseGroups(Object raw) {
        List<String> out = new ArrayList<>();
        if (raw instanceof Collection<?> c) for (Object o : c) out.add(String.valueOf(o).trim().toUpperCase(Locale.ROOT));
        else if (raw != null) for (String s : raw.toString().split(",")) if (!s.isBlank()) out.add(s.trim().toUpperCase(Locale.ROOT));
        out.removeIf(g -> !GROUPS.containsKey(g));
        return new ArrayList<>(new LinkedHashSet<>(out));
    }

    /* ---------- admin: drafts, approval ---------- */

    public Map<String, Object> overview() {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String g : GROUPS.keySet()) counts.put(g, 0);
        for (User u : users.findAll()) if (reachable(u)) for (String g : groupsOf(u)) counts.merge(g, 1, Integer::sum);
        List<Map<String, Object>> groups = new ArrayList<>();
        GROUPS.forEach((k, v) -> groups.add(Map.of("key", k, "label", v, "count", counts.get(k))));
        out.put("groups", groups);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Broadcast b : broadcasts.findAllByOrderByCreatedAtDesc()) list.add(view(b));
        out.put("broadcasts", list);
        List<Map<String, Object>> hs = new ArrayList<>();
        LocalDate t = today();
        for (Holiday h : holidays.findAllByOrderByDateAsc()) {
            if (h.getDate().isBefore(t.minusDays(7))) continue;
            Map<String, Object> x = holidayView(h);
            x.put("daysAway", ChronoUnit.DAYS.between(t, h.getDate()));
            broadcasts.findByHolidayId(h.getId()).stream().filter(b -> !"CANCELLED".equals(b.getStatus())).findFirst()
                    .ifPresent(b -> { x.put("broadcastId", b.getId()); x.put("broadcastStatus", b.getStatus()); });
            hs.add(x);
        }
        out.put("holidays", hs);
        return out;
    }

    @Transactional
    public Map<String, Object> save(String username, Long id, Map<String, Object> body) {
        Broadcast b = id == null ? new Broadcast() : broadcasts.findById(id).orElseThrow(() -> notFound());
        if (id != null && !"DRAFT".equals(b.getStatus()) && !"SCHEDULED".equals(b.getStatus())) throw bad("Only drafts and scheduled messages can be changed");
        String title = trim(body.get("title"), 150), message = trim(body.get("message"), 3000);
        if (title.isEmpty()) throw bad("Give it a title");
        if (message.isEmpty()) throw bad("Write the message");
        List<String> groups = parseGroups(body.get("audiences"));
        if (groups.isEmpty()) throw bad("Choose who it goes to");
        b.setTitle(title);
        b.setMessage(message);
        b.setAudiences(String.join(",", groups));
        Object until = body.get("showUntil");
        b.setShowUntil(until == null || until.toString().isBlank() ? null : LocalDate.parse(until.toString()));
        Object on = body.get("sendOn");
        LocalDate sendOn = on == null || on.toString().isBlank() ? null : LocalDate.parse(on.toString());
        if (sendOn != null && sendOn.isBefore(today()) && !Objects.equals(sendOn, b.getSendOn())) throw bad("The send-on date has passed");
        if (sendOn != null && b.getShowUntil() != null && b.getShowUntil().isBefore(sendOn)) throw bad("'Show until' is before the send-on date");
        b.setSendOn(sendOn);
        // a scheduled message moved to today or with no date goes back to a draft, to be approved again
        if ("SCHEDULED".equals(b.getStatus()) && (sendOn == null || !sendOn.isAfter(today()))) b.setStatus("DRAFT");
        if (id == null) {
            b.setStatus("DRAFT");
            b.setCreatedBy(username);
            b.setCreatedAt(LocalDateTime.now(LAGOS));
        }
        return view(broadcasts.save(b));
    }

    /**
     * An admin approves a draft: it goes to everyone in its groups, each addressed by their first name; with a
     * send-on date still to come it waits (SCHEDULED) and goes out at 8 a.m. that day.
     */
    @Transactional
    public Map<String, Object> approveAndSend(String username, long id) {
        Broadcast b = broadcasts.findById(id).orElseThrow(BroadcastService::notFound);
        if (!"DRAFT".equals(b.getStatus())) throw bad("This message was already " + b.getStatus().toLowerCase(Locale.ROOT));
        b.setApprovedBy(username);
        if (b.getSendOn() != null && b.getSendOn().isAfter(today())) {
            b.setStatus("SCHEDULED");
            return view(broadcasts.save(b));
        }
        return view(deliver(b));
    }

    /** Sends the approved messages whose send-on day has come. */
    @Transactional
    public int sendScheduled() {
        int n = 0;
        for (Broadcast b : broadcasts.findByStatusAndSendOnLessThanEqual("SCHEDULED", today())) { deliver(b); n++; }
        return n;
    }

    private Broadcast deliver(Broadcast b) {
        List<User> to = recipients(parseGroups(b.getAudiences()));
        for (User u : to) {
            String text = personalise(b.getMessage(), firstName(u));
            boolean portal = groupsOf(u).stream().noneMatch(g -> g.equals("STAFF") || g.equals("ADMINS"));
            notifier.send(Set.of(u.getUsername()), null, b.getTitle(), text, portal ? "/portal/#greeting" : "/staff/tabs/#greeting");
        }
        b.setStatus("SENT");
        b.setSentAt(LocalDateTime.now(LAGOS));
        b.setRecipients(to.size());
        if (b.getShowUntil() == null || b.getShowUntil().isBefore(today())) b.setShowUntil(today().plusDays(7));
        return broadcasts.save(b);
    }

    @Transactional
    public Map<String, Object> cancel(long id) {
        Broadcast b = broadcasts.findById(id).orElseThrow(BroadcastService::notFound);
        if ("SENT".equals(b.getStatus())) {
            // already sent: only stop showing it on the portals
            b.setShowUntil(today().minusDays(1));
        } else b.setStatus("CANCELLED");
        return view(broadcasts.save(b));
    }

    /** A preview of how it will read for one person in each group. */
    public List<Map<String, Object>> preview(String message, Object audiences) {
        List<Map<String, Object>> out = new ArrayList<>();
        List<String> groups = parseGroups(audiences);
        for (String g : groups) {
            User sample = null;
            for (User u : users.findAll()) if (reachable(u) && groupsOf(u).contains(g)) { sample = u; break; }
            if (sample == null) continue;
            out.add(Map.of("group", GROUPS.get(g), "text", personalise(message, firstName(sample))));
        }
        return out;
    }

    /* ---------- everyone: what is showing for me ---------- */

    public List<Map<String, Object>> mine(String username) {
        User u = users.findByUsername(username).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        Set<String> mine = groupsOf(u);
        String name = firstName(u);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Broadcast b : broadcasts.findByStatusAndShowUntilGreaterThanEqualOrderBySentAtDesc("SENT", today())) {
            if (Collections.disjoint(parseGroups(b.getAudiences()), mine)) continue;
            out.add(Map.of("id", b.getId(), "title", b.getTitle(), "message", personalise(b.getMessage(), name),
                    "sentAt", b.getSentAt() == null ? "" : b.getSentAt().toString()));
        }
        return out;
    }

    /* ---------- holidays ---------- */

    @Transactional
    public Map<String, Object> saveHoliday(Long id, Map<String, Object> body) {
        Holiday h = id == null ? new Holiday() : holidays.findById(id).orElseThrow(BroadcastService::notFound);
        String name = trim(body.get("name"), 80);
        if (name.isEmpty()) throw bad("Give the holiday a name");
        Object d = body.get("date");
        if (d == null || d.toString().isBlank()) throw bad("Give the date");
        h.setName(name);
        LocalDate nd = LocalDate.parse(d.toString());
        if (h.getDate() != null && !h.getDate().equals(nd)) h.setSource("Date set by an admin");
        h.setDate(nd);
        h.setExpected(Boolean.TRUE.equals(body.get("expected")));
        h.setYearly(Boolean.TRUE.equals(body.get("yearly")));
        String g = trim(body.get("greeting"), 2000);
        h.setGreeting(g.isEmpty() ? HolidayCalendar.greetingFor(name) : g);
        return holidayView(holidays.save(h));
    }

    @Transactional
    public void deleteHoliday(long id) {
        holidays.deleteById(id);
    }

    /** Makes the greeting draft for a holiday now (instead of waiting for the daily check). */
    @Transactional
    public Map<String, Object> draftFor(String username, long holidayId) {
        Holiday h = holidays.findById(holidayId).orElseThrow(BroadcastService::notFound);
        Optional<Broadcast> existing = broadcasts.findByHolidayId(h.getId()).stream().filter(b -> !"CANCELLED".equals(b.getStatus())).findFirst();
        return view(existing.orElseGet(() -> broadcasts.save(newDraft(h, username))));
    }

    Broadcast newDraft(Holiday h, String by) {
        Broadcast b = new Broadcast();
        b.setTitle(HolidayCalendar.titleFor(h.getName()));
        b.setMessage(h.getGreeting() == null || h.getGreeting().isBlank() ? HolidayCalendar.greetingFor(h.getName()) : h.getGreeting());
        b.setAudiences(String.join(",", GROUPS.keySet()));
        b.setStatus("DRAFT");
        b.setHolidayId(h.getId());
        b.setShowUntil(h.getDate().plusDays(3));
        // a greeting goes out on the day itself unless the admin clears the date
        if (!h.getDate().isBefore(today())) b.setSendOn(h.getDate());
        b.setCreatedBy(by);
        b.setCreatedAt(LocalDateTime.now(LAGOS));
        return b;
    }

    /**
     * The daily check: a week before a holiday its greeting is drafted and the admins are told; the day before, they
     * are reminded if it has not been sent. Fixed-date holidays are added again for next year once they pass.
     */
    @Transactional
    public int dailyCheck() {
        LocalDate t = today();
        if (holidays.count() == 0) for (Holiday h : HolidayCalendar.defaults()) holidays.save(h);
        int told = 0;
        Set<String> admins = notifier.staffOf(List.of(), true);
        DateTimeFormatter f = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK);
        for (Holiday h : holidays.findByDateBetweenOrderByDateAsc(t, t.plusDays(7))) {
            long days = ChronoUnit.DAYS.between(t, h.getDate());
            List<Broadcast> bs = broadcasts.findByHolidayId(h.getId());
            Optional<Broadcast> live = bs.stream().filter(b -> !"CANCELLED".equals(b.getStatus())).findFirst();
            if (bs.isEmpty()) {
                Broadcast b = broadcasts.save(newDraft(h, "system"));
                notifier.send(admins, null, h.getName() + " is " + when(days) + (h.isExpected() ? " (expected date)" : ""),
                        "A greeting for everyone is ready. Review it, change it if you like, then approve to send it to their portals. " + h.getDate().format(f) + ".",
                        "/admin/broadcast/?id=" + b.getId());
                told++;
            } else if (days <= 1 && live.isPresent() && "DRAFT".equals(live.get().getStatus()) && !live.get().isReminded()) {
                Broadcast b = live.get();
                b.setReminded(true);
                broadcasts.save(b);
                notifier.send(admins, null, "Reminder: " + h.getName() + " is " + when(days),
                        "The greeting has not been sent yet. Review and approve it to send it.", "/admin/broadcast/?id=" + b.getId());
                told++;
            }
        }
        // fixed-date holidays come back next year
        for (Holiday h : holidays.findAllByOrderByDateAsc()) {
            if (!h.isYearly() || !h.getDate().isBefore(t)) continue;
            LocalDate next = h.getDate().plusYears(1);
            boolean have = holidays.findByDateBetweenOrderByDateAsc(next, next).stream().anyMatch(x -> x.getName().equalsIgnoreCase(h.getName()));
            if (!have) {
                Holiday n = new Holiday();
                n.setName(h.getName());
                n.setDate(next);
                n.setYearly(true);
                n.setGreeting(h.getGreeting());
                holidays.save(n);
            }
        }
        return told;
    }

    /** Islamic holidays coming up whose date is still an estimate: the news watch only runs when there are some. */
    public boolean waitingForMoon() {
        LocalDate t = today();
        return holidays.findByDateBetweenOrderByDateAsc(t.minusDays(3), t.plusDays(45)).stream().anyMatch(h -> watching(h, t));
    }

    /** An Islamic holiday whose date is an estimate, or was taken from the news (a later story can still correct it). */
    static boolean watching(Holiday h, LocalDate today) {
        if (EidNews.kindOf(h.getName()) == null || h.getDate().isBefore(today)) return false;
        return h.isExpected() || (h.getSource() != null && !h.getSource().startsWith("Date set by an admin"));
    }

    /**
     * News about an Islamic holiday's date: when a story names the day (FG or the Sultan), the holiday is moved to it,
     * marked confirmed with the story as its source, and the admins are told. Returns how many holidays changed.
     */
    @Transactional
    public int applyNews(List<EidNews.Item> items) {
        LocalDate t = today();
        int changed = 0;
        DateTimeFormatter f = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK);
        for (Holiday h : holidays.findByDateBetweenOrderByDateAsc(t.minusDays(3), t.plusDays(45))) {
            String kind = EidNews.kindOf(h.getName());
            if (kind == null || !watching(h, t)) continue;
            EidNews.Item best = null;
            LocalDate day = null;
            for (EidNews.Item it : items) {
                if (it.date() != null && it.date().isBefore(t.minusDays(21))) continue;
                if (!h.isExpected() && h.getSourceDate() != null && (it.date() == null || it.date().isBefore(h.getSourceDate()))) continue;
                if (!EidNews.about(kind, it.title() + " " + it.text())) continue;
                LocalDate d = EidNews.announcedDate(it, h.getDate());
                if (d == null || d.isBefore(t.minusDays(1))) continue;
                // the newest story wins (a later announcement corrects an earlier one)
                if (best == null || (it.date() != null && best.date() != null && it.date().isAfter(best.date()))) { best = it; day = d; }
            }
            if (best == null || (!h.isExpected() && day.equals(h.getDate()))) continue;
            LocalDate old = h.getDate();
            h.setDate(day);
            h.setExpected(false);
            h.setSourceDate(best.date() == null ? t : best.date());
            h.setSource(trim(best.title() + " (" + best.source() + ") " + best.link(), 600));
            holidays.save(h);
            for (Broadcast b : broadcasts.findByHolidayId(h.getId()))
                if ("DRAFT".equals(b.getStatus())) { b.setShowUntil(day.plusDays(3)); broadcasts.save(b); }
            notifier.send(notifier.staffOf(List.of(), true), null,
                    h.getName() + ": " + day.format(f) + (day.equals(old) ? " confirmed" : " (date changed)"),
                    "From the news: \"" + best.title() + "\" (" + best.source() + "). Check it, and change the date under Broadcasts & greetings if it is wrong.",
                    "/admin/broadcast/");
            changed++;
        }
        return changed;
    }

    private static String when(long days) {
        return days == 0 ? "today" : days == 1 ? "tomorrow" : "in " + days + " days";
    }

    /* ---------- views ---------- */

    Map<String, Object> view(Broadcast b) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", b.getId());
        x.put("title", b.getTitle());
        x.put("message", b.getMessage());
        x.put("audiences", parseGroups(b.getAudiences()));
        x.put("status", b.getStatus());
        x.put("holidayId", b.getHolidayId());
        x.put("showUntil", b.getShowUntil() == null ? null : b.getShowUntil().toString());
        x.put("sendOn", b.getSendOn() == null ? null : b.getSendOn().toString());
        x.put("createdBy", b.getCreatedBy());
        x.put("createdAt", b.getCreatedAt() == null ? null : b.getCreatedAt().toString());
        x.put("approvedBy", b.getApprovedBy());
        x.put("sentAt", b.getSentAt() == null ? null : b.getSentAt().toString());
        x.put("recipients", b.getRecipients());
        return x;
    }

    static Map<String, Object> holidayView(Holiday h) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", h.getId());
        x.put("name", h.getName());
        x.put("date", h.getDate().toString());
        x.put("expected", h.isExpected());
        x.put("yearly", h.isYearly());
        x.put("greeting", h.getGreeting());
        x.put("source", h.getSource());
        return x;
    }

    private static String trim(Object o, int max) {
        String t = o == null ? "" : o.toString().trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static ResponseStatusException bad(String m) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, m);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
