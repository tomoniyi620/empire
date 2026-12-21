package com.empire.investments.shutdown;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Callny G203 GSM relay's SMS commands, and what its replies mean for the home.
 * The home's supply runs through the relay's NO (normally open) contact: KPON (relay ON, kept) switches the home ON,
 * OFF (relay OFF) switches it OFF.
 * Setup runs in two steps: make the sending number (Simbase) the administrator, then turn on replies. The box keeps
 * its factory password (1234); a box saved earlier with a password of its own keeps using that one.
 */
public final class G203 {

    private G203() {}

    public static final String FACTORY_PASSWORD = "1234";
    public static final String HOME_OFF = "Home power OFF";
    public static final String HOME_ON = "Home power ON";
    public static final String SETUP_DONE = "Done";
    public static final int SETUP_STEPS = 2;

    private static final SecureRandom RANDOM = new SecureRandom();

    public static String admin() { return FACTORY_PASSWORD + "#ACTIVE#"; }
    public static String replies(String pwd) { return pwd + "#FBR#"; }
    public static String password(String newPwd) { return FACTORY_PASSWORD + "#PWD" + newPwd + "#PWD" + newPwd + "#"; }
    /** Changes a box's password from oldPwd back to the factory one (every box uses 1234). */
    public static String backToFactory(String oldPwd) { return oldPwd + "#PWD" + FACTORY_PASSWORD + "#PWD" + FACTORY_PASSWORD + "#"; }
    public static String homeOn(String pwd) { return pwd + "#KPON#"; }
    public static String homeOff(String pwd) { return pwd + "#OFF#"; }
    /** Asks the box its relay's state; it answers "Relay current state: ON" or "...: OFF". */
    public static String status(String pwd) { return pwd + "#RELAY?"; }

    private static final Pattern STATE = Pattern.compile("current\\s+state\\s*:?\\s*(on|off)\\b");
    private static final Pattern ON = Pattern.compile("keep\\s+on\\b|relay\\s+(?:is\\s+)?on\\b");
    private static final Pattern OFF = Pattern.compile("relay\\s+(?:is\\s+)?off\\b");

    /** A 4-digit password for one box, never the factory one. */
    public static String newPassword() {
        String p;
        do { p = String.format(Locale.ROOT, "%04d", RANDOM.nextInt(10_000)); } while (p.equals(FACTORY_PASSWORD));
        return p;
    }

    /** The password the app uses for a box: the one saved for it, else the factory one. */
    public static String passwordOf(Map<String, Object> b) {
        String p = s(b, "box_password");
        return p.isEmpty() ? FACTORY_PASSWORD : p;
    }

    /** The setup step the box needs next (1 or 2), or 0 when setup is done (a box past step 2 under the old 3-step setup is done). */
    public static int nextStep(String stage) {
        if (SETUP_DONE.equalsIgnoreCase(stage == null ? "" : stage.trim())) return 0;
        int done = 0;
        if (stage != null && stage.startsWith("Step ")) {
            try { done = Integer.parseInt(stage.substring(5, 6)); } catch (Exception ignored) { done = 0; }
        }
        return done >= SETUP_STEPS ? 0 : done + 1;
    }

    /** What a step does, as staff read it. */
    public static String stepLabel(int step) {
        return switch (step) {
            case 1 -> "Make Simbase the box's administrator";
            case 2 -> "Turn on the box's replies";
            default -> "";
        };
    }

    /** The state the box should be told, from the app's "Power should be": HOME_OFF, HOME_ON, or null (tell it nothing). */
    public static String wanted(String power) {
        if (power == null || power.isBlank() || power.startsWith("Not in use")) return null;
        if (power.startsWith("Off")) return HOME_OFF;
        if (power.startsWith("On") || power.startsWith("Unlocked")) return HOME_ON;
        return null;
    }

    /** What a reply from the box says about the home: HOME_OFF, HOME_ON, or null (another reply). */
    public static String meaning(String reply) {
        // after a power code the box says "relay keep on, until you off it" or "the relay is off" (older firmware:
        // "Relay ON (Keep)" / "Relay OFF"); after RELAY? it says "Relay current state: ON" / "...: OFF"
        String r = reply == null ? "" : reply.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        Matcher m = STATE.matcher(r);
        if (m.find()) return "on".equals(m.group(1)) ? HOME_ON : HOME_OFF;
        if (ON.matcher(r).find()) return HOME_ON; // before OFF: "keep on, until you off it" is ON
        if (OFF.matcher(r).find()) return HOME_OFF;
        return null;
    }

    /** The box's state in one line, from what the app last told it and the box's last reply. */
    public static String state(Map<String, Object> b) {
        int step = nextStep(s(b, "setup_stage"));
        String told = s(b, "last_state_sent"), at = s(b, "last_code_at"), replyAt = s(b, "last_reply_at");
        if (step > 0) return "Setup: step " + step + " of " + SETUP_STEPS + " next (" + stepLabel(step) + ")";
        String hold = s(b, "field_hold_until");
        if (!hold.isEmpty()) {
            String says0 = meaning(s(b, "last_box_reply"));
            boolean answered = !replyAt.isEmpty() && replyAt.compareTo(at) >= 0;
            if (ShutdownService.LOCK.equals(s(b, "field_hold_wo")))
                return "Locked OFF by " + s(b, "field_hold_by") + " until someone turns it on"
                        + (answered && says0 != null ? "; the box says " + says0 : "; waiting for the box's reply");
            if ("Set by the office".equals(s(b, "field_hold_wo")))
                return "Held by hand (" + s(b, "field_hold_by") + ") until " + hold + ": " + s(b, "last_code_sent").replaceFirst("^Turned \\w+ by [^:]*: ", "")
                        + (answered && says0 != null ? "; the box says " + says0 : "; waiting for the box's reply");
            return "Field test by " + s(b, "field_hold_by") + " until " + hold + ": " + s(b, "last_code_sent").replaceFirst("^Field test by [^:]*: ", "")
                    + (answered && says0 != null ? "; the box says " + says0 : "; waiting for the box's reply");
        }
        if (told.isEmpty()) return "Set up; no power code sent yet";
        String says = meaning(s(b, "last_box_reply"));
        boolean replied = !replyAt.isEmpty() && replyAt.compareTo(at) >= 0;
        if (replied && told.equals(says)) return told + " (the box confirmed it " + replyAt + ")";
        if (replied && says != null) return "The box says " + says + ", but it was told " + told + " at " + at;
        return "Told " + told + " at " + at + "; waiting for the box's reply";
    }

    private static String s(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }
}
