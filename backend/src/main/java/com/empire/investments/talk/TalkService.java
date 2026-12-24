package com.empire.investments.talk;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.portal.PrivateStorage;
import com.empire.investments.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** The walkie-talkie: voice clips sent to a channel, played by its members, kept 90 days. */
@Service
public class TalkService {

    private static final Logger log = LoggerFactory.getLogger(TalkService.class);
    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final int KEEP_DAYS = 90;
    static final long MAX_BYTES = 6L * 1024 * 1024;
    static final int MAX_MS = 180_000;
    /** One push notification per person per channel at most every 2 minutes, so a busy channel does not flood phones. */
    static final Duration NOTIFY_GAP = Duration.ofMinutes(2);

    private final TalkClipRepository clips;
    private final TalkHeardRepository heard;
    private final UserRepository users;
    private final PrivateStorage storage;
    private final Notifier notifier;
    private final Map<String, LocalDateTime> lastNotified = new ConcurrentHashMap<>();
    private final Set<Long> escalated = ConcurrentHashMap.newKeySet();
    private final com.empire.investments.ops.OpsService ops;

    public TalkService(TalkClipRepository clips, TalkHeardRepository heard, UserRepository users, PrivateStorage storage, Notifier notifier,
                       @org.springframework.beans.factory.annotation.Autowired(required = false) com.empire.investments.ops.OpsService ops) {
        this.clips = clips;
        this.heard = heard;
        this.users = users;
        this.storage = storage;
        this.notifier = notifier;
        this.ops = ops;
    }

    static final Set<String> JOB_OPEN = Set.of("Planned", "Equipment issued", "In progress");

    /** Paid marketers and the jobs approved to install (deposit in, not finished), read from the books. */
    TalkChannels.Facts facts() {
        Map<String, List<Map<String, Object>>> d;
        try { d = ops == null ? Map.of() : ops.booksData(); } catch (RuntimeException e) { d = Map.of(); }
        List<String> paid = new ArrayList<>();
        for (Map<String, Object> m : d.getOrDefault("Marketers", List.of()))
            if ("Paid (on salary)".equalsIgnoreCase(s(m, "marketer_type")) && !"Inactive".equalsIgnoreCase(s(m, "status"))) paid.add(s(m, "name"));
        Map<String, TalkChannels.Job> jobs = new LinkedHashMap<>();
        for (Map<String, Object> w : d.getOrDefault("Work_Orders", List.of())) {
            String wo = s(w, "wo_no");
            if (wo.isEmpty()) continue;
            boolean open = JOB_OPEN.contains(s(w, "status")) && "Deposit received".equalsIgnoreCase(s(w, "deposit_status"));
            jobs.put(wo.toUpperCase(Locale.ROOT), new TalkChannels.Job(wo, s(w, "technician"), s(w, "customer"), open));
        }
        List<TalkChannels.Job> openJobs = jobs.values().stream().filter(TalkChannels.Job::open).toList();
        return new TalkChannels.Facts() {
            public boolean paidMarketer(User u) { return paid.stream().anyMatch(n -> !n.isEmpty() && u.hasNameFor(User.Role.MARKETER, n)); }
            public TalkChannels.Job job(String wo) { return wo == null ? null : jobs.get(wo.toUpperCase(Locale.ROOT)); }
            public List<TalkChannels.Job> openJobs() { return openJobs; }
        };
    }

    private static String s(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null ? "" : v.toString().trim();
    }

    static LocalDateTime now() { return LocalDateTime.now(LAGOS); }

    User me(String username) {
        return users.findByUsername(username).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private User find(String username) {
        if (username == null || username.isBlank()) return null;
        Optional<User> u = users.findByUsername(username);
        if (u.isPresent()) return u.get();
        for (User x : users.findAll()) if (x.getUsername().equalsIgnoreCase(username)) return x;
        return null;
    }

    private void require(User u, String channel) {
        if (!TalkChannels.member(u, channel, this::find, facts())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not in this channel");
    }

    /* ---------------------------------------------------------------- channels */

    public List<Map<String, Object>> channels(User u) {
        TalkChannels.Facts f = facts();
        LinkedHashSet<String> ids = new LinkedHashSet<>(TalkChannels.fixed(u, f));
        String me = u.getUsername().toLowerCase(Locale.ROOT);
        // help lines and one-to-one channels show once they have been used
        LocalDateTime since = now().minusDays(KEEP_DAYS);
        List<TalkClip> recent = new ArrayList<>();
        recent.addAll(clips.findByChannelStartingWith("help-"));
        recent.addAll(clips.findByChannelStartingWith("dm-"));
        recent.addAll(clips.findByChannelStartingWith("job-"));
        for (TalkClip c : recent) {
            if (c.getCreatedAt().isBefore(since) || ids.contains(c.getChannel())) continue;
            if (c.getChannel().startsWith("dm-") && !c.getChannel().substring(3).matches("(^|.*~)" + java.util.regex.Pattern.quote(me) + "($|~.*)")) continue;
            if (TalkChannels.member(u, c.getChannel(), this::find, f)) ids.add(c.getChannel());
        }
        List<TalkClip> all = ids.isEmpty() ? List.of() : clips.findByChannelIn(ids);
        Map<String, List<TalkClip>> by = new HashMap<>();
        for (TalkClip c : all) by.computeIfAbsent(c.getChannel(), k -> new ArrayList<>()).add(c);
        Set<Long> heardByMe = new HashSet<>();
        List<Long> others = all.stream().filter(c -> !c.getFromUser().equalsIgnoreCase(u.getUsername())).map(TalkClip::getId).toList();
        if (!others.isEmpty()) for (TalkHeard h : heard.findByUsernameAndClipIdIn(u.getUsername(), others)) heardByMe.add(h.getClipId());
        List<Map<String, Object>> out = new ArrayList<>();
        for (String id : ids) {
            List<TalkClip> cs = by.getOrDefault(id, List.of());
            TalkClip last = cs.stream().max(Comparator.comparing(TalkClip::getId)).orElse(null);
            long unread = cs.stream().filter(c -> !c.getFromUser().equalsIgnoreCase(u.getUsername()) && !heardByMe.contains(c.getId())).count();
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", id);
            x.put("title", TalkChannels.title(u, id, this::find));
            x.put("kind", TalkChannels.kind(id));
            x.put("unread", unread);
            x.put("lastAt", last == null ? null : last.getCreatedAt().toString());
            x.put("lastFrom", last == null ? null : last.getFromName());
            out.add(x);
        }
        // groups first in their fixed order; help and one-to-one by latest activity
        List<Map<String, Object>> groups = out.stream().filter(x -> "group".equals(x.get("kind"))).toList();
        List<Map<String, Object>> rest = new ArrayList<>(out.stream().filter(x -> !"group".equals(x.get("kind"))).toList());
        rest.sort(Comparator.comparing((Map<String, Object> x) -> String.valueOf(x.get("lastAt"))).reversed());
        List<Map<String, Object>> sorted = new ArrayList<>();
        // a portal user's helpdesk line comes first for them
        for (Map<String, Object> x : out) if ("help".equals(x.get("kind")) && x.get("id").equals("help-" + u.getUsername().toLowerCase(Locale.ROOT))) sorted.add(x);
        for (Map<String, Object> x : groups) sorted.add(x);
        for (Map<String, Object> x : rest) if (!sorted.contains(x)) sorted.add(x);
        return sorted;
    }

    /** People this person can start a one-to-one channel with, and portal users whose helpdesk line they answer. */
    public Map<String, Object> people(User u) {
        List<Map<String, Object>> direct = new ArrayList<>(), help = new ArrayList<>();
        boolean isStaff = TalkChannels.staff(u);
        TalkChannels.Facts f = facts();
        for (User x : users.findAll()) {
            if (!TalkChannels.live(x) || x.getUsername().equalsIgnoreCase(u.getUsername())) continue;
            if (TalkChannels.pairAllowed(u, x, f)) direct.add(Map.of("channel", TalkChannels.dm(u.getUsername(), x.getUsername()), "name", TalkChannels.nameOf(x),
                    "about", TalkChannels.staff(x) ? x.departments().stream().map(d -> TalkChannels.DEPT_LABEL.getOrDefault(d, d.name())).reduce((a, b) -> a + ", " + b).orElse(TalkChannels.admin(x) ? "Admin" : "Staff") : TalkChannels.technician(x) ? "Technician" : "Paid marketer"));
            if (isStaff && !TalkChannels.staff(x)) {
                String ch = "help-" + x.getUsername().toLowerCase(Locale.ROOT);
                if (TalkChannels.member(u, ch, this::find, f))
                    help.add(Map.of("channel", ch, "name", TalkChannels.nameOf(x),
                            "about", x.portalRoles().stream().map(TalkChannels.ROLE_LABEL::get).filter(Objects::nonNull).reduce((a, b) -> a + ", " + b).orElse("")));
            }
        }
        Comparator<Map<String, Object>> byName = Comparator.comparing(m -> String.valueOf(m.get("name")).toLowerCase(Locale.ROOT));
        direct.sort(byName);
        help.sort(byName);
        return Map.of("direct", direct, "help", help);
    }

    /* ---------------------------------------------------------------- clips */

    public Map<String, Object> clips(User u, String channel, long after) {
        require(u, channel);
        List<TalkClip> list = after > 0 ? clips.findByChannelAndIdGreaterThanOrderByIdAsc(channel, after)
                : new ArrayList<>(clips.findTop60ByChannelOrderByIdDesc(channel));
        if (after <= 0) Collections.reverse(list);
        LocalDateTime since = now().minusDays(KEEP_DAYS);
        list = list.stream().filter(c -> !c.getCreatedAt().isBefore(since)).toList();
        Map<Long, List<TalkHeard>> h = heardOf(list);
        List<Map<String, Object>> out = new ArrayList<>();
        for (TalkClip c : list) {
            List<TalkHeard> hs = h.getOrDefault(c.getId(), List.of());
            Map<String, Object> x = view(c);
            x.put("mine", c.getFromUser().equalsIgnoreCase(u.getUsername()));
            x.put("heardByMe", x.get("mine").equals(true) || hs.stream().anyMatch(t -> t.getUsername().equalsIgnoreCase(u.getUsername())));
            x.put("heardBy", hs.stream().filter(t -> !t.getUsername().equalsIgnoreCase(c.getFromUser())).count());
            out.add(x);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("channel", channel);
        r.put("title", TalkChannels.title(u, channel, this::find));
        r.put("clips", out);
        r.put("keepDays", KEEP_DAYS);
        return r;
    }

    private Map<Long, List<TalkHeard>> heardOf(Collection<TalkClip> list) {
        Map<Long, List<TalkHeard>> h = new HashMap<>();
        if (list.isEmpty()) return h;
        for (TalkHeard t : heard.findByClipIdIn(list.stream().map(TalkClip::getId).toList())) h.computeIfAbsent(t.getClipId(), k -> new ArrayList<>()).add(t);
        return h;
    }

    private static Map<String, Object> view(TalkClip c) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", c.getId());
        x.put("channel", c.getChannel());
        x.put("from", c.getFromName());
        x.put("fromUser", c.getFromUser());
        x.put("at", c.getCreatedAt().toString());
        x.put("seconds", Math.round(c.getDurationMs() / 100.0) / 10.0);
        return x;
    }

    static String cleanType(String t) {
        String ct = t == null ? "" : t.toLowerCase(Locale.ROOT).split(";")[0].trim();
        if (ct.equals("video/webm")) ct = "audio/webm"; // some browsers label an audio-only recording this way
        if (!Set.of("audio/webm", "audio/ogg", "audio/mp4", "audio/mpeg", "audio/aac", "audio/x-m4a", "audio/wav").contains(ct))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is not a voice recording");
        return ct;
    }

    public Map<String, Object> send(User u, String channel, byte[] bytes, String contentType, int durationMs) throws IOException {
        require(u, channel);
        if (bytes == null || bytes.length < 200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The recording is empty: hold the button while you talk");
        if (bytes.length > MAX_BYTES) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Keep each message under 3 minutes");
        String ct = cleanType(contentType);
        TalkClip c = new TalkClip();
        c.setChannel(channel);
        c.setFromUser(u.getUsername());
        c.setFromName(TalkChannels.nameOf(u));
        c.setCreatedAt(now());
        c.setDurationMs(Math.max(0, Math.min(MAX_MS, durationMs)));
        c.setContentType(ct);
        c.setSizeBytes(bytes.length);
        c = clips.save(c);
        String key = "talk/" + c.getCreatedAt().toLocalDate() + "/" + c.getId() + "-" + UUID.randomUUID().toString().substring(0, 8);
        storage.put(key, bytes, ct);
        c.setStorageKey(key);
        c = clips.save(c);
        heard.save(new TalkHeard(c.getId(), u.getUsername(), now()));
        tell(u, c);
        return view(c);
    }

    /** Push a notice to the channel's other members, at most once every 2 minutes per person and channel. */
    private void tell(User from, TalkClip c) {
        tell(from.getUsername(), c, false);
    }

    /**
     * escalate: a technician's message nobody has listened to after 5 minutes goes to Sales too. Before that, a
     * technician's helpdesk line rings Operations and Safety only.
     */
    private void tell(String fromUser, TalkClip c, boolean escalate) {
        try {
            TalkChannels.Facts f = facts();
            User owner = c.getChannel().startsWith("help-") ? find(c.getChannel().substring(5)) : null;
            boolean techLine = owner != null && !TalkChannels.staff(owner) && owner.portalRoles().contains(User.Role.TECHNICIAN);
            List<String> staffTo = new ArrayList<>(), portalTo = new ArrayList<>();
            LocalDateTime t = now();
            for (User x : users.findAll()) {
                if (x.getUsername().equalsIgnoreCase(fromUser) || !TalkChannels.member(x, c.getChannel(), this::find, f)) continue;
                if (techLine && TalkChannels.staff(x) && !TalkChannels.admin(x) && !x.getUsername().equalsIgnoreCase(owner.getUsername())) {
                    boolean first = x.hasDepartment(User.Department.OPERATIONS) || x.hasDepartment(User.Department.SAFETY);
                    if (escalate ? first : !first) continue;
                }
                if (escalate && !TalkChannels.staff(x)) continue;
                String k = x.getUsername() + "|" + c.getChannel();
                LocalDateTime last = lastNotified.get(k);
                if (last != null && last.plus(NOTIFY_GAP).isAfter(t)) continue;
                lastNotified.put(k, t);
                (TalkChannels.staff(x) ? staffTo : portalTo).add(x.getUsername());
            }
            String secs = String.format(Locale.ROOT, "%.0f", c.getDurationMs() / 1000.0);
            String enc = java.net.URLEncoder.encode(c.getChannel(), java.nio.charset.StandardCharsets.UTF_8);
            for (String to : staffTo) {
                User x = find(to);
                // Automobile-only staff work in /auto, everyone else in /staff
                boolean autoOnly = x != null && x.getRole() == User.Role.STAFF && !x.departments().isEmpty() && x.departments().stream().allMatch(User.Department::isAuto);
                notifier.send(List.of(to), null, (escalate ? "🎙 Not answered: " : "🎙 ") + c.getFromName(), "Voice message (" + secs + "s) in " + TalkChannels.title(x, c.getChannel(), this::find) + ". Tap to listen.",
                        (autoOnly ? "/auto/talk/?c=" : "/staff/talk/?c=") + enc);
            }
            for (String to : portalTo)
                notifier.send(List.of(to), null, "🎙 " + c.getFromName(), "Voice message (" + secs + "s) in " + TalkChannels.title(find(to), c.getChannel(), this::find) + ". Tap to listen.", "/portal/talk/?c=" + enc);
        } catch (RuntimeException e) {
            log.warn("Walkie-talkie notice not sent: {}", e.getMessage());
        }
    }

    /** Technicians' helpdesk messages nobody has played for 5 minutes: tell Sales as well. */
    public int escalate() {
        LocalDateTime t = now();
        int n = 0;
        for (TalkClip c : clips.findByChannelStartingWith("help-")) {
            if (escalated.contains(c.getId()) || c.getCreatedAt().isAfter(t.minusMinutes(5)) || c.getCreatedAt().isBefore(t.minusMinutes(30))) continue;
            User owner = find(c.getChannel().substring(5));
            if (owner == null || TalkChannels.staff(owner) || !owner.portalRoles().contains(User.Role.TECHNICIAN)
                    || !c.getFromUser().equalsIgnoreCase(owner.getUsername())) continue;
            escalated.add(c.getId());
            boolean listened = heardOf(List.of(c)).getOrDefault(c.getId(), List.of()).stream().anyMatch(h -> !h.getUsername().equalsIgnoreCase(c.getFromUser()));
            if (listened) continue;
            tell(c.getFromUser(), c, true);
            n++;
        }
        return n;
    }

    public TalkClip clipFor(User u, long id) {
        TalkClip c = clips.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That message has been deleted"));
        if (!TalkChannels.admin(u)) require(u, c.getChannel());
        if (c.getCreatedAt().isBefore(now().minusDays(KEEP_DAYS)) && !(c.isKept() && TalkChannels.admin(u)))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That message has been deleted");
        return c;
    }

    public byte[] audio(User u, long id) throws IOException {
        TalkClip c = clipFor(u, id);
        if (c.getStorageKey() == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That message has no sound");
        // an admin playing a clip from the log is not counted as a listener of a channel they are not in
        if (TalkChannels.member(u, c.getChannel(), this::find, facts()) && !heard.existsByClipIdAndUsername(c.getId(), u.getUsername()))
            heard.save(new TalkHeard(c.getId(), u.getUsername(), now()));
        return storage.get(c.getStorageKey());
    }

    public void markHeard(User u, long id) {
        TalkClip c = clipFor(u, id);
        if (!heard.existsByClipIdAndUsername(c.getId(), u.getUsername())) heard.save(new TalkHeard(c.getId(), u.getUsername(), now()));
    }

    /* ---------------------------------------------------------------- log and deleting */

    /** Every clip in the period, for admins: channel, who spoke, when, how long, who has heard it. */
    public Map<String, Object> log(User u, LocalDateTime from, LocalDateTime to, boolean keptOnly) {
        if (!TalkChannels.admin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The walkie-talkie log is for admins");
        List<TalkClip> list = keptOnly ? clips.findByKeptTrueOrderByIdDesc() : clips.findByCreatedAtBetweenOrderByIdDesc(from, to);
        Map<Long, List<TalkHeard>> h = heardOf(list);
        Map<String, String> names = new HashMap<>();
        List<Map<String, Object>> out = new ArrayList<>();
        for (TalkClip c : list) {
            Map<String, Object> x = view(c);
            x.put("channelTitle", channelTitleForLog(c.getChannel()));
            List<String> who = new ArrayList<>();
            for (TalkHeard t : h.getOrDefault(c.getId(), List.of()))
                if (!t.getUsername().equalsIgnoreCase(c.getFromUser()))
                    who.add(names.computeIfAbsent(t.getUsername(), k -> TalkChannels.nameOf(find(k))));
            x.put("heardBy", who);
            x.put("deletesOn", c.isKept() ? null : c.getCreatedAt().plusDays(KEEP_DAYS).toLocalDate().toString());
            x.put("kept", c.isKept());
            x.put("keptReason", c.getKeptReason());
            x.put("keptBy", c.getKeptBy() == null ? null : names.computeIfAbsent(c.getKeptBy(), k -> TalkChannels.nameOf(find(k))));
            x.put("keptAt", c.getKeptAt() == null ? null : c.getKeptAt().toString());
            x.put("contentType", c.getContentType());
            out.add(x);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("clips", out);
        r.put("canDelete", u.getRole() == User.Role.SUPER_ADMIN);
        r.put("keepDays", KEEP_DAYS);
        return r;
    }

    private String channelTitleForLog(String channel) {
        if (channel.startsWith("help-")) {
            User p = find(channel.substring(5));
            return "Helpdesk: " + TalkChannels.nameOf(p);
        }
        if (channel.startsWith("dm-")) {
            String[] two = channel.substring(3).split("~", 2);
            return two.length == 2 ? TalkChannels.nameOf(find(two[0])) + " and " + TalkChannels.nameOf(find(two[1])) : channel;
        }
        return TalkChannels.groupTitle(channel);
    }

    /** An admin saves a message (kept past 90 days, with the reason), or lets it go again. */
    public Map<String, Object> keep(User u, long id, boolean keep, String reason) {
        if (!TalkChannels.admin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an admin can save a voice message");
        TalkClip c = clips.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That message has been deleted"));
        String why = reason == null ? "" : reason.trim();
        if (keep && why.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say why this message is being saved");
        if (why.length() > 300) why = why.substring(0, 300);
        c.setKept(keep);
        c.setKeptBy(keep ? u.getUsername() : null);
        c.setKeptAt(keep ? now() : null);
        c.setKeptReason(keep ? why : null);
        clips.save(c);
        Audit.note(keep ? "Saved a walkie-talkie message" : "Stopped saving a walkie-talkie message", "Voice message #" + id,
                c.getFromName() + " in " + channelTitleForLog(c.getChannel()) + " on " + c.getCreatedAt().toLocalDate() + (keep ? ". Reason: " + why : ""));
        return Map.of("kept", keep);
    }

    public void delete(User u, long id) {
        if (u.getRole() != User.Role.SUPER_ADMIN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a super admin can delete a voice message");
        TalkClip c = clips.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        remove(List.of(c));
        Audit.note("Deleted a walkie-talkie message", "Voice message #" + id,
                c.getFromName() + " in " + channelTitleForLog(c.getChannel()) + " on " + c.getCreatedAt().toLocalDate());
    }

    /** Removes clips older than 90 days, sound and all. */
    public int purge() {
        List<TalkClip> old = clips.findByCreatedAtBefore(now().minusDays(KEEP_DAYS)).stream().filter(c -> !c.isKept()).toList();
        if (!old.isEmpty()) {
            remove(old);
            log.info("Walkie-talkie: deleted {} voice messages older than {} days", old.size(), KEEP_DAYS);
        }
        return old.size();
    }

    private void remove(List<TalkClip> list) {
        for (TalkClip c : list) {
            try { if (c.getStorageKey() != null) storage.delete(c.getStorageKey()); }
            catch (IOException | RuntimeException e) { log.warn("Walkie-talkie: sound of message {} not deleted: {}", c.getId(), e.getMessage()); }
        }
        heard.deleteByClipIdIn(list.stream().map(TalkClip::getId).toList());
        clips.deleteAll(list);
    }
}
