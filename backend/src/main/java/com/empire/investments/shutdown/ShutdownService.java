package com.empire.investments.shutdown;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Talks to the shutdown boxes (Callny G203 relays) through Simbase: the three setup steps, the power codes and the
 * box's replies. Staff with payment approval (super admins, admins, managers, Finance) send codes by hand; with the setting
 * "Send power codes to the boxes automatically" on, the app also sends them every 15 minutes, whenever what a box
 * should be differs from what it was last told, and resends (up to 3 times, 2 hours apart) when the box does not confirm.
 */
@Service
public class ShutdownService {

    private static final Logger log = LoggerFactory.getLogger(ShutdownService.class);
    static final String SHEET = "Shutdown_Boxes";
    static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    static final String BY = "Shutdown boxes";
    static final int MAX_TRIES = 3;
    static final int RESEND_HOURS = 2;
    /** Replies are read only for boxes told something in this many hours, to stay within Simbase's daily calls. */
    static final int LISTEN_HOURS = 24;
    /** The daily state check (RELAY?) goes out from this hour, Lagos time. */
    static final int CHECK_HOUR = 9;
    /** A technician's field test (ON/OFF on site) holds the box for at most this long, then the app sets it right. */
    static final int HOLD_HOURS = 4;
    /** How long the office's own ON/OFF holds the box before the app takes over again (unless "Back to automatic" first). */
    static final int MANUAL_HOURS = 24;
    /** field_hold_wo of a switch made in the office (not a technician's field test). */
    static final String MANUAL = "Set by the office";
    /** field_hold_wo of the office's OFF: the box stays OFF until someone with approval turns it ON or presses
     *  "Back to automatic". Nothing else (payments, the job, a technician) turns it back on. */
    static final String LOCK = "Locked OFF by the office";
    static final String LOCK_UNTIL = "Until someone turns it on";
    /** Work order statuses that end a technician's control of the box. */
    static final List<String> JOB_DONE = List.of("Completed", "QC passed", "Closed", "Cancelled");

    private final OpsService ops;
    private final OpsAccess access;
    private final SimbaseClient sim;
    private final Notifier notifier;

    public ShutdownService(OpsService ops, OpsAccess access, SimbaseClient sim, Notifier notifier) {
        this.ops = ops;
        this.access = access;
        this.sim = sim;
        this.notifier = notifier;
    }

    static String now() { return LocalDateTime.now(LAGOS).format(STAMP); }

    static String s(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    static double num(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(s(m, k)); } catch (Exception e) { return 0; }
    }

    boolean autoOn() {
        return "yes".equalsIgnoreCase(ops.settings().path("boxAutoSend").asText("No").trim());
    }

    // ------------------------------------------------------------------ staff

    public Map<String, Object> status(User user) {
        if (!access.canView(user, SHEET)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No access to shutdown boxes");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("configured", sim.configured());
        out.put("auto", autoOn());
        out.put("canSend", ops.paymentApprover(user));
        return out;
    }

    Map<String, Object> box(String key) {
        return ops.computedAll().getOrDefault(SHEET, List.of()).stream()
                .filter(b -> key.equalsIgnoreCase(String.valueOf(b.get("_key")))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, key + " not found"));
    }

    /**
     * action: "setup" (the next setup step, or the step given), "send" (the power code for what the box should be now)
     * or "replies" (read the box's replies now).
     */
    public Map<String, Object> act(User user, String key, String action, Integer step) {
        return act(user, key, action, step, null);
    }

    /** old: for "factory", the password the box may still have (e.g. one set by the old setup's step 3). */
    public Map<String, Object> act(User user, String key, String action, Integer step, String old) {
        if (!ops.paymentApprover(user))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Finance, a manager or an admin sends codes to the shutdown boxes");
        Map<String, Object> b = box(key);
        String by = user.getUsername();
        try {
            switch (action) {
                case "setup" -> setup(b, step, by);
                case "send" -> {
                    if (G203.nextStep(s(b, "setup_stage")) > 0) throw bad("Finish the box setup first (2 steps)");
                    if (locked(b)) throw bad("The box is locked OFF by the office. Press Turn power ON or Back to automatic to release it.");
                    if (!"OK".equals(s(b, "check"))) throw bad("Fix this first: " + s(b, "check"));
                    String want = G203.wanted(s(b, "power"));
                    if (want == null) throw bad("This box is not in use, so there is nothing to send");
                    tell(b, want, 1, by);
                }
                case "replies" -> readReplies(b);
                case "factory" -> factory(b, by, old);
                case "check" -> {
                    if (G203.nextStep(s(b, "setup_stage")) > 0) throw bad("Finish the box setup first (2 steps)");
                    ask(b, by);
                }
                case "on", "off" -> manualCode(b, "on".equals(action), user);
                case "auto" -> {
                    if (s(b, "field_hold_until").isEmpty()) throw bad("The box is already automatic");
                    endHold(b, by);
                }
                default -> throw bad("Unknown action " + action);
            }
        } catch (SimbaseClient.SimbaseException e) {
            ops.systemSet(SHEET, key, Map.of("send_error", now() + ": " + e.getMessage()), by);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
        Map<String, Object> after = box(key);
        Map<String, Object> out = new LinkedHashMap<>();
        for (String k : List.of("setup_stage", "box_state", "last_state_sent", "last_code_sent", "last_code_at", "last_box_reply", "last_reply_at", "last_check_at", "send_error",
                "field_hold_until", "field_hold_by", "field_hold_wo", "state_alert"))
            out.put(k, after.getOrDefault(k, ""));
        return out;
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }

    void setup(Map<String, Object> b, Integer step, String by) throws SimbaseClient.SimbaseException {
        String key = String.valueOf(b.get("_key"));
        if (s(b, "sim_iccid").isEmpty()) throw bad("Enter the SIM ICCID first");
        int n = step != null ? step : G203.nextStep(s(b, "setup_stage"));
        if (n < 1 || n > G203.SETUP_STEPS) throw bad("The box setup is done. Pick a step to repeat it.");
        String pwd = s(b, "box_password");
        String text, what;
        switch (n) {
            case 1 -> { text = G203.admin(); what = "ACTIVE (make Simbase the administrator)"; }
            case 2 -> { text = G203.replies(G203.FACTORY_PASSWORD); what = "FBR (turn on replies)"; }
            default -> { text = G203.replies(G203.FACTORY_PASSWORD); what = "FBR (turn on replies)"; }
        }
        sim.send(s(b, "sim_iccid"), text);
        Map<String, Object> set = new HashMap<>();
        set.put("setup_stage", n == G203.SETUP_STEPS ? G203.SETUP_DONE : "Step " + n + " sent " + now());
        if (n == G203.SETUP_STEPS && pwd.isEmpty()) set.put("box_password", G203.FACTORY_PASSWORD); // the box keeps 1234
        set.put("last_code_sent", "Setup step " + n + ": " + what);
        set.put("last_code_at", now());
        set.put("send_error", null);
        ops.systemSet(SHEET, key, set, by);
        Audit.note("Sent a setup code to a shutdown box", SHEET + " " + key, "Step " + n + ": " + what);
    }

    /**
     * Every box uses the factory password 1234. A box saved with another one (the old setup's step 3) is told to
     * change back (old#PWD1234#PWD1234#; if it never took the other one it just answers "Password Error"), and the
     * app uses 1234 for it from now on. Its setup counts as done.
     */
    void factory(Map<String, Object> b, String by) throws SimbaseClient.SimbaseException {
        factory(b, by, null);
    }

    /** given: the password the box may still have, when the app's record already says 1234 (it never heard back). */
    void factory(Map<String, Object> b, String by, String given) throws SimbaseClient.SimbaseException {
        String g = given == null ? "" : given.trim();
        if (!g.isEmpty() && !g.matches("\\d{4,8}")) throw bad("The box's old password is 4 to 8 digits");
        String key = String.valueOf(b.get("_key")), old = g.isEmpty() ? s(b, "box_password") : g;
        boolean send = !old.isEmpty() && !old.equals(G203.FACTORY_PASSWORD) && !s(b, "sim_iccid").isEmpty();
        if (send) sim.send(s(b, "sim_iccid"), G203.backToFactory(old));
        Map<String, Object> set = new HashMap<>();
        if (send) {
            set.put("last_code_sent", "PWD (back to the factory password 1234)");
            set.put("last_code_at", now());
        }
        set.put("box_password", G203.FACTORY_PASSWORD);
        set.put("setup_stage", G203.SETUP_DONE);
        set.put("send_error", null);
        ops.systemSet(SHEET, key, set, by);
        Audit.note("Set a shutdown box back to its factory password", SHEET + " " + key, send ? "Told the box to change back to " + G203.FACTORY_PASSWORD : "The box kept " + G203.FACTORY_PASSWORD);
    }

    /** Sends the power code for want (G203.HOME_OFF or HOME_ON). Tells the customer when the state changes. */
    void tell(Map<String, Object> b, String want, int tries, String by) throws SimbaseClient.SimbaseException {
        tell(b, want, tries, by, false);
    }

    /** keepHold: a resend under the office's hold or lock, which stays in place. */
    void tell(Map<String, Object> b, String want, int tries, String by, boolean keepHold) throws SimbaseClient.SimbaseException {
        String key = String.valueOf(b.get("_key")), pwd = G203.passwordOf(b);
        if (pwd.isEmpty()) throw bad("The box has no password yet: repeat setup step 3");
        boolean off = G203.HOME_OFF.equals(want);
        sim.send(s(b, "sim_iccid"), off ? G203.homeOff(pwd) : G203.homeOn(pwd));
        boolean changed = !want.equals(s(b, "last_state_sent"));
        Map<String, Object> set = new HashMap<>();
        set.put("last_state_sent", want);
        set.put("last_code_sent", (off ? "OFF" : "KPON") + " (" + want + ")" + (tries > 1 ? ", try " + tries : ""));
        set.put("last_code_at", now());
        set.put("send_tries", tries);
        set.put("send_error", null);
        set.put("no_answer_noted", null);
        if (!keepHold) {
            set.put("field_hold_until", null); // a power code from the app or an approver ends a field test or the office's hold
            set.put("field_hold_by", null);
            set.put("field_hold_wo", null);
        }
        ops.systemSet(SHEET, key, set, by);
        Audit.note("Sent a power code to a shutdown box", SHEET + " " + key, want + " (" + s(b, "power") + ")");
        if (changed) noticeCustomer(b, off);
    }

    // ------------------------------------------------------------------ technicians in the field

    static boolean onHold(Map<String, Object> b, LocalDateTime now) {
        if (locked(b)) return true;
        LocalDateTime until = at(s(b, "field_hold_until"));
        return until != null && now.isBefore(until);
    }

    /** The field test is over: its time is up, the job it was for is completed, or the admin's grant has ended. */
    boolean holdOver(Map<String, Object> b, LocalDateTime now) {
        if (!onHold(b, now)) return true;
        String via = s(b, "field_hold_wo");
        if (LOCK.equals(via)) return false; // only Turn power ON or "Back to automatic" ends it
        if (MANUAL.equals(via)) return false; // only its time, or "Back to automatic", ends it
        if (GRANT.equals(via)) return !granted(b, s(b, "field_hold_by"), now.toLocalDate());
        Map<String, Object> wo = workOrder(via);
        return wo == null || jobDone(wo);
    }

    static boolean locked(Map<String, Object> b) { return LOCK.equals(s(b, "field_hold_wo")); }

    /** The office's own ON/OFF (a hold or the lock), as opposed to a technician's field test. */
    static boolean officeHold(Map<String, Object> b) { return LOCK.equals(s(b, "field_hold_wo")) || MANUAL.equals(s(b, "field_hold_wo")); }

    static boolean techHold(Map<String, Object> b, LocalDateTime now) { return onHold(b, now) && !officeHold(b); }

    /**
     * What the box must be now: the office's ON/OFF while it holds, otherwise what the payments say. null while a
     * technician is testing it, or when it is not in use.
     */
    static String target(Map<String, Object> b, LocalDateTime now) {
        if (techHold(b, now)) return null;
        if (officeHold(b) && onHold(b, now)) return s(b, "last_state_sent").isEmpty() ? null : s(b, "last_state_sent");
        return G203.wanted(s(b, "power"));
    }

    Map<String, Object> workOrder(String woNo) {
        if (woNo.isEmpty()) return null;
        return ops.computedAll().getOrDefault("Work_Orders", List.of()).stream()
                .filter(w -> woNo.equalsIgnoreCase(s(w, "wo_no"))).findFirst().orElse(null);
    }

    static boolean jobDone(Map<String, Object> wo) {
        return JOB_DONE.stream().anyMatch(st -> st.equalsIgnoreCase(s(wo, "status")));
    }

    /** An admin let this technician work on the box, until a date. */
    static boolean granted(Map<String, Object> b, String techName, java.time.LocalDate today) {
        String until = s(b, "tech_access_until");
        if (techName.isEmpty() || !techName.equalsIgnoreCase(s(b, "tech_access_for")) || until.length() < 10) return false;
        try { return !today.isAfter(java.time.LocalDate.parse(until.substring(0, 10))); } catch (Exception e) { return false; }
    }

    /** Ends a field test: the box is told what it should be now (or, if not in use, only the hold is cleared). */
    void endHold(Map<String, Object> b, String by) throws SimbaseClient.SimbaseException {
        String key = String.valueOf(b.get("_key")), tech = s(b, "field_hold_by");
        String want = G203.wanted(s(b, "power"));
        boolean ready = G203.nextStep(s(b, "setup_stage")) == 0 && !s(b, "sim_iccid").isEmpty();
        if (want != null && ready) tell(b, want, 1, by);
        else {
            Map<String, Object> set = new HashMap<>();
            set.put("field_hold_until", null); set.put("field_hold_by", null); set.put("field_hold_wo", null);
            ops.systemSet(SHEET, key, set, by);
        }
        Audit.note("Ended a field test on a shutdown box", SHEET + " " + key, "Tested by " + tech + (want == null ? "" : "; box told " + want));
    }

    /** The boxes of a work order: those on that work order and those on its sale (a sale may have more than one). */
    static List<Map<String, Object>> boxesFor(Map<String, List<Map<String, Object>>> d, Map<String, Object> wo) {
        String woNo = s(wo, "wo_no"), sale = s(wo, "sale_id");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> b : d.getOrDefault(SHEET, List.of()))
            if ((!woNo.isEmpty() && woNo.equalsIgnoreCase(s(b, "wo_no"))) || (!sale.isEmpty() && sale.equalsIgnoreCase(s(b, "sale_id")))) out.add(b);
        return out;
    }

    static final String GRANT = "Granted by an admin";

    /**
     * Why this technician may work on the box: one of their open work orders (its number), an admin's grant (GRANT),
     * or null. Their control ends when the job is completed, unless an admin grants it.
     */
    static String access(Map<String, List<Map<String, Object>>> d, Map<String, Object> b, String techName, java.time.LocalDate today) {
        String key = String.valueOf(b.get("_key"));
        for (Map<String, Object> wo : d.getOrDefault("Work_Orders", List.of())) {
            if (!techName.equalsIgnoreCase(s(wo, "technician")) || jobDone(wo)) continue;
            for (Map<String, Object> mine : boxesFor(d, wo))
                if (key.equals(String.valueOf(mine.get("_key")))) return s(wo, "wo_no");
        }
        return granted(b, techName, today) ? GRANT : null;
    }

    /** The boxes a technician may work on now, as they see them. */
    public List<Map<String, Object>> fieldBoxes(Map<String, List<Map<String, Object>>> d, String techName) {
        java.time.LocalDate today = LocalDate.now(LAGOS);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> b : d.getOrDefault(SHEET, List.of())) {
            String via = access(d, b, techName, today);
            if (via != null) out.add(fieldView(b, via, sim.configured()));
        }
        return out;
    }

    /** What the technician sees of a box (no payment details: only whether the home should be on or off). */
    static Map<String, Object> fieldView(Map<String, Object> b, String via, boolean configured) {
        Map<String, Object> v = new LinkedHashMap<>();
        for (String k : List.of("_key", "box_serial", "sim_iccid", "customer", "setup_stage", "box_state", "last_code_sent", "last_code_at",
                "last_box_reply", "last_reply_at", "last_check_at", "field_hold_until", "field_hold_by", "send_error", "tech_access_until"))
            v.put(k.equals("_key") ? "key" : k, b.getOrDefault(k, ""));
        int step = G203.nextStep(s(b, "setup_stage"));
        v.put("next_step", step);
        v.put("next_step_label", G203.stepLabel(step));
        v.put("should_be", G203.wanted(s(b, "power")));
        v.put("configured", configured);
        v.put("via", via);
        v.put("locked", locked(b));
        return v;
    }

    /**
     * A technician on a box they may work on (see access): setup steps, replies, the state check, "the box kept 1234",
     * and ON/OFF for testing and safety. ON/OFF holds the box (no automatic codes, no customer message) until they
     * press "Done testing", the job is completed (or the admin's grant ends), or HOLD_HOURS pass.
     */
    public Map<String, Object> fieldAct(User tech, String key, String action, Integer step) {
        if (tech.getRole() != User.Role.TECHNICIAN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "For technicians");
        Map<String, List<Map<String, Object>>> d = ops.computedAll();
        Map<String, Object> b = d.getOrDefault(SHEET, List.of()).stream()
                .filter(x -> key.equalsIgnoreCase(String.valueOf(x.get("_key")))).findFirst().orElse(null);
        String name = String.valueOf(tech.getPartyName()).trim();
        String via = b == null ? null : access(d, b, name, LocalDate.now(LAGOS));
        if (via == null)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can work on this box only while its job is open, or when an admin allows it");
        if (s(b, "sim_iccid").isEmpty()) throw bad("The office has not entered the box's SIM number yet");
        String by = tech.getUsername();
        if (locked(b) && List.of("on", "off", "done").contains(action))
            throw bad("The office has locked this box OFF. Ask the office to release it before you test it.");
        try {
            switch (action) {
                case "setup" -> setup(b, step, by);
                case "replies" -> readReplies(b);
                case "factory" -> factory(b, by);
                case "check" -> {
                    if (G203.nextStep(s(b, "setup_stage")) > 0) throw bad("Finish the box setup first (2 steps)");
                    ask(b, by);
                }
                case "on", "off" -> fieldCode(b, "on".equals(action), tech, via);
                case "done" -> {
                    if (s(b, "field_hold_until").isEmpty()) throw bad("The box is not on a field test");
                    endHold(b, by);
                }
                default -> throw bad("Unknown action " + action);
            }
        } catch (SimbaseClient.SimbaseException e) {
            ops.systemSet(SHEET, key, Map.of("send_error", now() + ": " + e.getMessage()), by);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage());
        }
        return fieldView(box(key), via, sim.configured());
    }

    /** A technician switches the home ON or OFF on site: the box is held for HOLD_HOURS; the customer is not messaged. */
    void fieldCode(Map<String, Object> b, boolean on, User tech, String via) throws SimbaseClient.SimbaseException {
        String key = String.valueOf(b.get("_key")), pwd = G203.passwordOf(b);
        if (G203.nextStep(s(b, "setup_stage")) > 0 || pwd.isEmpty()) throw bad("Finish the box setup first (2 steps)");
        sim.send(s(b, "sim_iccid"), on ? G203.homeOn(pwd) : G203.homeOff(pwd));
        String name = String.valueOf(tech.getPartyName());
        Map<String, Object> set = new HashMap<>();
        set.put("last_code_sent", "Field test by " + name + ": " + (on ? "KPON (home ON)" : "OFF (home OFF)"));
        set.put("last_code_at", now());
        set.put("field_hold_until", LocalDateTime.now(LAGOS).plusHours(HOLD_HOURS).format(STAMP));
        set.put("field_hold_by", name);
        set.put("field_hold_wo", via);
        set.put("send_error", null);
        ops.systemSet(SHEET, key, set, tech.getUsername());
        Audit.note("Technician switched a shutdown box " + (on ? "ON" : "OFF") + " on site", SHEET + " " + key, name + ", " + via);
        try {
            Set<String> to = new LinkedHashSet<>(notifier.approvers());
            to.addAll(notifier.staffOf(List.of(User.Department.OPERATIONS), false));
            notifier.send(to, tech.getUsername(), "Field test: " + key + " switched " + (on ? "ON" : "OFF"),
                    name + " (" + via + ", " + s(b, "customer") + "). Automatic codes are paused until they press Done testing, the job is completed, or "
                            + HOLD_HOURS + " hours pass; then the box is set back to what it should be.",
                    "/staff/sheet/?s=" + SHEET + "&k=" + key);
        } catch (Exception e) {
            log.warn("Field test notice failed: {}", e.toString());
        }
    }

    /**
     * Finance, a manager or an admin switches the home ON or OFF by hand (e.g. for safety, or a decision on the account).
     * OFF locks the box: it stays OFF, whatever the payments say, until someone with approval turns it ON or presses
     * "Back to automatic"; the app keeps telling the box OFF if it reports otherwise. ON holds for MANUAL_HOURS (or until
     * "Back to automatic"); then the box is set back to what the payments say. The customer is not messaged.
     */
    void manualCode(Map<String, Object> b, boolean on, User user) throws SimbaseClient.SimbaseException {
        String key = String.valueOf(b.get("_key")), pwd = G203.passwordOf(b);
        if (G203.nextStep(s(b, "setup_stage")) > 0) throw bad("Finish the box setup first (2 steps)");
        if (s(b, "sim_iccid").isEmpty()) throw bad("Enter the SIM ICCID first");
        sim.send(s(b, "sim_iccid"), on ? G203.homeOn(pwd) : G203.homeOff(pwd));
        String who = user.getUsername();
        Map<String, Object> set = new HashMap<>();
        set.put("last_code_sent", "Turned " + (on ? "ON" : "OFF") + " by " + who + ": " + (on ? "KPON (home ON)" : "OFF (home OFF)"));
        set.put("last_code_at", now());
        set.put("last_state_sent", on ? G203.HOME_ON : G203.HOME_OFF);
        set.put("field_hold_until", on ? LocalDateTime.now(LAGOS).plusHours(MANUAL_HOURS).format(STAMP) : LOCK_UNTIL);
        set.put("field_hold_by", who);
        set.put("field_hold_wo", on ? MANUAL : LOCK);
        set.put("send_tries", 1);
        set.put("no_answer_noted", null);
        set.put("send_error", null);
        ops.systemSet(SHEET, key, set, user.getUsername());
        Audit.note(on ? "Turned a shutdown box ON by hand" : "Locked a shutdown box OFF", SHEET + " " + key,
                who + (on ? "; held " + MANUAL_HOURS + " hours" : "; locked until someone turns it on"));
        try {
            Set<String> to = new LinkedHashSet<>(notifier.approvers());
            to.addAll(notifier.staffOf(List.of(User.Department.OPERATIONS), false));
            notifier.send(to, user.getUsername(), on ? key + " turned ON by " + who : key + " locked OFF by " + who,
                    s(b, "customer") + ". " + (on
                            ? "Automatic codes are paused for " + MANUAL_HOURS + " hours, or until someone presses Back to automatic; then the box is set back to what the payments say."
                            : "The power stays OFF until someone with approval presses Turn power ON or Back to automatic. Payments do not turn it back on, and the app tells the box OFF again if it reports ON."),
                    "/staff/sheet/?s=" + SHEET + "&k=" + key);
        } catch (Exception e) {
            log.warn("Manual switch notice failed: {}", e.toString());
        }
    }

    /** Asks the box its relay's state (RELAY?). The answer is read like any reply. */
    void ask(Map<String, Object> b, String by) throws SimbaseClient.SimbaseException {
        String key = String.valueOf(b.get("_key")), pwd = G203.passwordOf(b);
        if (s(b, "sim_iccid").isEmpty()) throw bad("Enter the SIM ICCID first");
        if (pwd.isEmpty()) pwd = G203.FACTORY_PASSWORD;
        sim.send(s(b, "sim_iccid"), G203.status(pwd));
        Map<String, Object> set = new HashMap<>();
        set.put("last_check_at", now());
        set.put("send_error", null);
        ops.systemSet(SHEET, key, set, by);
    }

    /**
     * The daily check is due for a box in use (set up, told a state) once a day from CHECK_HOUR: a box that lost its
     * power forgets the relay's state, so the home stays off until it is told again.
     */
    static boolean checkDue(Map<String, Object> b, LocalDateTime now) {
        if (now.getHour() < CHECK_HOUR) return false;
        if (!"Installed".equalsIgnoreCase(s(b, "status")) || !"OK".equals(s(b, "check"))) return false;
        if (G203.nextStep(s(b, "setup_stage")) > 0 || s(b, "sim_iccid").isEmpty()) return false;
        if (target(b, now) == null || s(b, "last_state_sent").isEmpty()) return false; // not in use, or a technician's field test
        return !s(b, "last_check_at").startsWith(now.toLocalDate().toString());
    }

    /** True when the box was asked its state and has not answered since. */
    static boolean awaitingCheck(Map<String, Object> b) {
        String asked = s(b, "last_check_at");
        return !asked.isEmpty() && s(b, "last_reply_at").compareTo(asked) < 0;
    }

    boolean dailyCheckOn() {
        return !"no".equalsIgnoreCase(ops.settings().path("boxDailyCheck").asText("Yes").trim());
    }

    private void noticeCustomer(Map<String, Object> b, boolean off) {
        String customer = s(b, "customer");
        try {
            if (!customer.isEmpty()) {
                String title = off ? "Your solar power has been paused" : "Your solar power is on";
                String body = off
                        ? "An instalment is overdue (" + s(b, "power").replace("Off: ", "") + "). Pay the amount due on your portal, by Paystack or to our UBA account, and your power comes back on once it is confirmed."
                        : "Thank you. Your solar system's power is on.";
                notifier.send(notifier.portalOf(User.Role.CUSTOMER, customer), null, title, body, "/portal/");
            }
            notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), null,
                    (off ? "Power switched off: " : "Power switched on: ") + b.get("_key"),
                    (customer.isEmpty() ? "" : customer + ". ") + s(b, "power"),
                    "/staff/sheet/?s=" + SHEET + "&k=" + b.get("_key"));
        } catch (Exception e) {
            log.warn("Shutdown box notice failed: {}", e.toString());
        }
    }

    /** Reads the box's newest reply since the last one recorded. Returns true if a new reply came in. */
    boolean readReplies(Map<String, Object> b) throws SimbaseClient.SimbaseException {
        String key = String.valueOf(b.get("_key"));
        if (s(b, "sim_iccid").isEmpty()) throw bad("Enter the SIM ICCID first");
        String since = s(b, "last_reply_at");
        SimbaseClient.Sms newest = null;
        String newestAt = "";
        for (SimbaseClient.Sms m : sim.replies(s(b, "sim_iccid"))) {
            String at = lagos(m.timestamp());
            if (at.isEmpty() || (!since.isEmpty() && at.compareTo(since) <= 0)) continue;
            if (newest == null || at.compareTo(newestAt) > 0) { newest = m; newestAt = at; }
        }
        if (newest == null) return false;
        String says = G203.meaning(newest.message());
        String text = newest.message().length() > 120 ? newest.message().substring(0, 120) : newest.message();
        Map<String, Object> set = new HashMap<>();
        set.put("last_box_reply", says == null ? text : text + " (" + says + ")");
        set.put("last_reply_at", newestAt);
        if (says != null && says.equals(s(b, "last_state_sent"))) set.put("send_tries", null);
        // the wrong-state alert: the box was told what it must be and says otherwise (power loss, or tampering)
        String want = target(b, LocalDateTime.now(LAGOS));
        boolean resolved = false;
        if (says != null && want != null && want.equals(s(b, "last_state_sent"))) {
            if (!says.equals(want)) {
                int n = (int) num(b, "state_alert_count") + 1;
                String from = s(b, "state_alert_since").isEmpty() ? newestAt : s(b, "state_alert_since");
                set.put("state_alert_count", n);
                set.put("state_alert_since", from);
                set.put("state_alert", "Since " + from + ": the box says " + says + ", it should be " + want + " (wrong " + n + (n == 1 ? " time)" : " times)"));
            } else if (!s(b, "state_alert").isEmpty()) {
                set.put("state_alert", null);
                set.put("state_alert_since", null);
                set.put("state_alert_count", null);
                resolved = true;
            }
        }
        ops.systemSet(SHEET, key, set, BY);
        if (resolved) {
            try {
                notifier.send(alertTo(), null, "Shutdown box back in the right state: " + key,
                        s(b, "customer") + ". The box now says " + says + ", as it should (the wrong-state alert since " + s(b, "state_alert_since") + " is cleared).",
                        "/staff/sheet/?s=" + SHEET + "&k=" + key);
            } catch (Exception e) {
                log.warn("Shutdown box notice failed: {}", e.toString());
            }
        }
        return true;
    }

    static String lagos(String iso) {
        if (iso == null || iso.isBlank()) return "";
        try { return OffsetDateTime.parse(iso).atZoneSameInstant(LAGOS).toLocalDateTime().format(STAMP); }
        catch (Exception e) {
            try { return LocalDateTime.parse(iso.replace("Z", "")).atZone(ZoneId.of("UTC")).withZoneSameInstant(LAGOS).toLocalDateTime().format(STAMP); }
            catch (Exception e2) { return ""; }
        }
    }

    // ------------------------------------------------------------------ the 15-minute job

    /** What the job should do with one box: "send", "resend", "give up" (tell staff), or "" (nothing). */
    static String decide(Map<String, Object> b, LocalDateTime now) {
        if (!"Installed".equalsIgnoreCase(s(b, "status")) || !"OK".equals(s(b, "check"))) return "";
        if (G203.nextStep(s(b, "setup_stage")) > 0 || s(b, "sim_iccid").isEmpty()) return "";
        String want = target(b, now);
        if (want == null) return ""; // not in use, or a technician is testing it on site
        boolean office = officeHold(b) && onHold(b, now);
        if (!office && !want.equals(s(b, "last_state_sent"))) return "send";
        if (confirmed(b)) return "";
        LocalDateTime at = at(s(b, "last_code_at"));
        // the box answered since, and says otherwise (it lost power and forgot): no need to wait before telling it again
        String replyAt = s(b, "last_reply_at");
        boolean contradicted = !replyAt.isEmpty() && replyAt.compareTo(s(b, "last_code_at")) >= 0 && G203.meaning(s(b, "last_box_reply")) != null;
        if (!contradicted && (at == null || now.isBefore(at.plusHours(RESEND_HOURS)))) return "";
        int tries = (int) num(b, "send_tries");
        if (tries < MAX_TRIES) return "resend";
        if (!s(b, "no_answer_noted").isEmpty()) {
            // staff were told; if the box still says otherwise at its daily check, tell it once more (every day)
            String asked = s(b, "last_check_at");
            boolean answeredCheck = !asked.isEmpty() && asked.compareTo(s(b, "last_code_at")) > 0 && replyAt.compareTo(asked) >= 0;
            return contradicted && answeredCheck ? "enforce" : "";
        }
        return "give up";
    }

    static boolean confirmed(Map<String, Object> b) {
        String at = s(b, "last_code_at"), replyAt = s(b, "last_reply_at");
        return !replyAt.isEmpty() && replyAt.compareTo(at) >= 0 && s(b, "last_state_sent").equals(G203.meaning(s(b, "last_box_reply")));
    }

    static LocalDateTime at(String v) {
        try { return v.length() < 16 ? null : LocalDateTime.parse(v.substring(0, 16).replace(' ', 'T')); } catch (Exception e) { return null; }
    }

    /**
     * After a new reply: if the box says the home is not what it should be (it lost power and forgot, or a code went
     * missing), tell the approvers. With automatic sending on, the job also resends the code (decide sees it unconfirmed).
     */
    private void wrongState(Map<String, Object> b, boolean auto) {
        String says = G203.meaning(s(b, "last_box_reply")), want = target(b, LocalDateTime.now(LAGOS));
        if (says == null || want == null || says.equals(want) || s(b, "last_state_sent").isEmpty()) return;
        if ((int) num(b, "state_alert_count") != 1) return; // told once when it starts; after the resends, "tampering suspected"
        String key = String.valueOf(b.get("_key"));
        boolean bypass = G203.HOME_OFF.equals(want); // power on when it must be off: the box may be bypassed
        notifier.send(alertTo(), null,
                (bypass ? "Possible tampering: " : "Shutdown box in the wrong state: ") + key,
                s(b, "customer") + ". The box says " + says + ", but it should be " + want
                        + (locked(b) ? " (locked OFF by the office)" : " (" + s(b, "power") + ")") + ". "
                        + (bypass ? "It may have been tampered with or bypassed. " : "It may have lost power and forgotten its state. ")
                        + (auto || locked(b) ? "The app is sending the code again." : "Open the box and press \"Send the power code now\"."),
                "/staff/sheet/?s=" + SHEET + "&k=" + key);
    }

    /** Who hears about a box in the wrong state: approvers (Finance, managers), Operations and the admins. */
    private Set<String> alertTo() {
        Set<String> to = new LinkedHashSet<>(notifier.approvers());
        to.addAll(notifier.staffOf(List.of(User.Department.OPERATIONS, User.Department.FINANCE), true));
        return to;
    }

    /** The box did not answer the last daily check: it may have no power or no signal. Operations is told. */
    private void noAnswerToCheck(Map<String, Object> b) {
        String key = String.valueOf(b.get("_key"));
        notifier.send(notifier.staffOf(List.of(User.Department.OPERATIONS, User.Department.FINANCE), true), null,
                "Shutdown box did not answer its daily check: " + key,
                s(b, "customer") + ". It was asked its state at " + s(b, "last_check_at") + " and has not answered. Check the box's power and signal on site.",
                "/staff/sheet/?s=" + SHEET + "&k=" + key);
    }

    /** Reads replies of boxes waiting for one, then (with automatic sending on) sends the codes that are due. */
    public Map<String, Object> sync() {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!sim.configured()) { out.put("skipped", "no Simbase key"); return out; }
        LocalDateTime now = LocalDateTime.now(LAGOS);
        boolean auto = autoOn(), daily = dailyCheckOn();
        int read = 0, sent = 0, failed = 0, checked = 0;
        for (Map<String, Object> b : ops.computedAll().getOrDefault(SHEET, List.of())) {
            String key = String.valueOf(b.get("_key"));
            try {
                LocalDateTime told = at(s(b, "last_code_at"));
                LocalDateTime asked = at(s(b, "last_check_at"));
                boolean listen = (told != null && !now.isAfter(told.plusHours(LISTEN_HOURS)) && !confirmed(b))
                        || (asked != null && !now.isAfter(asked.plusHours(LISTEN_HOURS)) && awaitingCheck(b));
                boolean got = listen && !s(b, "sim_iccid").isEmpty() && readReplies(b);
                if (got) read++;
                Map<String, Object> fresh = got ? box(key) : b;
                if (!s(fresh, "field_hold_until").isEmpty() && holdOver(fresh, now)) {
                    endHold(fresh, BY);
                    sent++;
                    continue;
                }
                if (got) wrongState(fresh, auto);
                if (daily && checkDue(fresh, now)) {
                    if (awaitingCheck(fresh)) noAnswerToCheck(fresh);
                    ask(fresh, BY);
                    checked++;
                    fresh = box(key);
                }
                if (!auto && !locked(fresh)) continue; // the office's lock is kept even with automatic sending off
                String what = decide(fresh, now);
                boolean keep = officeHold(fresh) && onHold(fresh, now);
                switch (what) {
                    case "send" -> { tell(fresh, G203.wanted(s(fresh, "power")), 1, BY); sent++; }
                    case "resend", "enforce" -> { tell(fresh, s(fresh, "last_state_sent"), (int) num(fresh, "send_tries") + 1, BY, keep); sent++; }
                    case "give up" -> {
                        ops.systemSet(SHEET, key, Map.of("no_answer_noted", now()), BY);
                        boolean wrong = !s(fresh, "state_alert").isEmpty();
                        String says = G203.meaning(s(fresh, "last_box_reply"));
                        notifier.send(alertTo(), null,
                                wrong ? "Tampering suspected: " + key : "Shutdown box not answering: " + key,
                                wrong
                                        ? s(fresh, "customer") + ". The box keeps saying " + says + " although it was told " + s(fresh, "last_state_sent")
                                                + " " + (int) num(fresh, "send_tries") + " times (" + s(fresh, "state_alert") + "). Visit the site and inspect the box and its wiring. "
                                                + "The app tells the box again after each daily check and tells you again while it stays wrong."
                                        : s(fresh, "customer") + ". It was told " + s(fresh, "last_state_sent") + " " + MAX_TRIES
                                                + " times and has not confirmed. Check the box's power and signal on site.",
                                "/staff/sheet/?s=" + SHEET + "&k=" + key);
                    }
                    default -> { }
                }
            } catch (SimbaseClient.SimbaseException e) {
                failed++;
                String was = s(b, "send_error");
                ops.systemSet(SHEET, key, Map.of("send_error", now() + ": " + e.getMessage()), BY);
                if (!was.endsWith(e.getMessage())) // tell Finance once per new problem
                    notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), null,
                            "Shutdown box code not sent: " + key, e.getMessage(), "/staff/sheet/?s=" + SHEET + "&k=" + key);
            } catch (Exception e) {
                failed++;
                log.warn("Shutdown box {} failed: {}", key, e.toString());
            }
        }
        out.put("repliesRead", read);
        out.put("sent", sent);
        out.put("checked", checked);
        out.put("failed", failed);
        return out;
    }
}
