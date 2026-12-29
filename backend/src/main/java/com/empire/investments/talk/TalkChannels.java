package com.empire.investments.talk;

import com.empire.investments.model.User;

import java.util.*;

/**
 * Who may talk in which walkie-talkie channel. Channel ids:
 * <ul>
 *   <li>{@code staff}: all staff and admins</li>
 *   <li>{@code dept-SALES} (any department): that department's staff and admins</li>
 *   <li>{@code field}: Operations staff, admins and technicians</li>
 *   <li>{@code help-<username>}: one portal user's private line to the helpdesk of their business (customers and
 *       marketers to Sales, technicians and suppliers to Operations, Automobile clients to Automobile sales)</li>
 *   <li>{@code dm-<a>~<b>}: two people (staff with staff, or a technician with an Operations person)</li>
 * </ul>
 */
public final class TalkChannels {

    private TalkChannels() {}

    /** A work order as the walkie-talkie needs it: open while the deposit is in and the job is not finished. */
    public record Job(String wo, String technician, String customer, boolean open) { }

    /** Facts from the books: who is a paid marketer, and the jobs approved to install. */
    public interface Facts {
        boolean paidMarketer(User u);
        Job job(String wo);
        List<Job> openJobs();
    }

    static final Facts NONE = new Facts() {
        public boolean paidMarketer(User u) { return false; }
        public Job job(String wo) { return null; }
        public List<Job> openJobs() { return List.of(); }
    };

    static final Map<User.Department, String> DEPT_LABEL = new EnumMap<>(Map.ofEntries(
            Map.entry(User.Department.SALES, "Sales"), Map.entry(User.Department.FINANCE, "Finance"),
            Map.entry(User.Department.OPERATIONS, "Operations"), Map.entry(User.Department.LEGAL_HR, "Legal and HR"),
            Map.entry(User.Department.AUTOMOBILE, "Automobile"), Map.entry(User.Department.ACCOUNTS, "Accounts and audit"),
            Map.entry(User.Department.AUTO_SALES, "Automobile sales"), Map.entry(User.Department.AUTO_FINANCE, "Automobile finance"),
            Map.entry(User.Department.AUTO_OPERATIONS, "Automobile operations"), Map.entry(User.Department.SAFETY, "Health and safety")));

    static final Map<User.Role, String> ROLE_LABEL = Map.of(User.Role.CUSTOMER, "Customer", User.Role.TECHNICIAN, "Technician",
            User.Role.SUPPLIER, "Supplier", User.Role.MARKETER, "Marketer", User.Role.AUTO_CUSTOMER, "Car buyer",
            User.Role.AUTO_CLIENT, "Fleet client", User.Role.AUTO_VENDOR, "Fleet operator", User.Role.AUTO_MARKETER, "Automobile marketer",
            User.Role.GUARANTOR, "Guarantor");

    /** The departments that answer a portal role's helpdesk line. */
    static Set<User.Department> helpDesk(User.Role r) {
        return switch (r) {
            case CUSTOMER, MARKETER -> EnumSet.of(User.Department.SALES);
            // technicians: Operations and Safety first; Sales is told if nobody has listened within 5 minutes
            case TECHNICIAN -> EnumSet.of(User.Department.OPERATIONS, User.Department.SAFETY, User.Department.SALES);
            case SUPPLIER -> EnumSet.of(User.Department.OPERATIONS);
            case GUARANTOR -> EnumSet.of(User.Department.FINANCE);
            case AUTO_CUSTOMER, AUTO_CLIENT, AUTO_VENDOR, AUTO_MARKETER -> EnumSet.of(User.Department.AUTO_SALES, User.Department.AUTOMOBILE);
            default -> EnumSet.noneOf(User.Department.class);
        };
    }

    /** The departments told first about a portal role's message (the rest only when nobody has listened). */
    static Set<User.Department> firstAnswer(User.Role r) {
        return r == User.Role.TECHNICIAN ? EnumSet.of(User.Department.OPERATIONS, User.Department.SAFETY) : helpDesk(r);
    }

    /** The roles of a portal user that may use the walkie-talkie (every portal role has a helpdesk line). */
    static Set<User.Role> talkingRoles(User portal, Facts f) {
        Set<User.Role> out = EnumSet.noneOf(User.Role.class);
        for (User.Role r : portal.portalRoles()) if (!helpDesk(r).isEmpty()) out.add(r);
        return out;
    }

    /** A paid (on salary) marketer: the only marketers who talk with each other. */
    static boolean paidMarketer(User u, Facts f) {
        return !staff(u) && u.portalRoles().contains(User.Role.MARKETER) && f.paidMarketer(u);
    }

    static Set<User.Department> helpDesk(User portal, Facts f) {
        Set<User.Department> out = EnumSet.noneOf(User.Department.class);
        for (User.Role r : talkingRoles(portal, f)) out.addAll(helpDesk(r));
        return out;
    }

    static boolean staff(User u) {
        return u.getRole() == User.Role.STAFF || admin(u);
    }

    static boolean admin(User u) {
        return u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN;
    }

    static boolean technician(User u) {
        return !staff(u) && u.portalRoles().contains(User.Role.TECHNICIAN);
    }

    static boolean live(User u) {
        return u != null && u.isActive() && u.getMergedInto() == null;
    }

    public static String dm(String a, String b) {
        String x = a.toLowerCase(Locale.ROOT), y = b.toLowerCase(Locale.ROOT);
        return x.compareTo(y) <= 0 ? "dm-" + x + "~" + y : "dm-" + y + "~" + x;
    }

    /** May these two people have a one-to-one channel? */
    static boolean pairAllowed(User a, User b) {
        return pairAllowed(a, b, NONE);
    }

    static boolean pairAllowed(User a, User b, Facts f) {
        if (a == null || b == null || a.getUsername().equalsIgnoreCase(b.getUsername()) || !live(a) || !live(b)) return false;
        if (staff(a) && staff(b)) return true;
        if (paidMarketer(a, f) && paidMarketer(b, f)) return true;
        return (technician(a) && opsSide(b)) || (technician(b) && opsSide(a));
    }

    private static boolean opsSide(User u) {
        return admin(u) || (u.getRole() == User.Role.STAFF && (u.hasDepartment(User.Department.OPERATIONS) || u.hasDepartment(User.Department.SAFETY)));
    }

    /**
     * May this person listen and talk in the channel? find looks a login up (for help and dm channels).
     */
    static boolean member(User u, String channel, java.util.function.Function<String, User> find) {
        return member(u, channel, find, NONE);
    }

    static boolean member(User u, String channel, java.util.function.Function<String, User> find, Facts f) {
        if (!live(u) || channel == null) return false;
        if (!staff(u) && talkingRoles(u, f).isEmpty()) return false;
        if (channel.startsWith("job-")) {
            Job j = f.job(channel.substring(4));
            if (j == null || !j.open()) return false;
            if (opsSide(u)) return true;
            return (u.portalRoles().contains(User.Role.TECHNICIAN) && u.hasNameFor(User.Role.TECHNICIAN, j.technician()))
                    || (u.portalRoles().contains(User.Role.CUSTOMER) && u.hasNameFor(User.Role.CUSTOMER, j.customer()));
        }
        if (channel.equals("staff")) return staff(u);
        if (channel.equals("field")) return opsSide(u) || technician(u);
        if (channel.equals("paid-marketers")) return paidMarketer(u, f) || admin(u) || (u.getRole() == User.Role.STAFF && u.hasDepartment(User.Department.SALES));
        if (channel.startsWith("dept-")) {
            User.Department d;
            try { d = User.Department.valueOf(channel.substring(5)); } catch (IllegalArgumentException e) { return false; }
            return admin(u) || (u.getRole() == User.Role.STAFF && u.hasDepartment(d));
        }
        if (channel.startsWith("help-")) {
            String who = channel.substring(5);
            if (who.equalsIgnoreCase(u.getUsername())) return !staff(u);
            if (!staff(u)) return false;
            User p = find.apply(who);
            if (!live(p) || staff(p) || helpDesk(p, f).isEmpty()) return false;
            if (admin(u)) return true;
            for (User.Department d : helpDesk(p, f)) if (u.hasDepartment(d)) return true;
            return false;
        }
        if (channel.startsWith("dm-")) {
            String[] two = channel.substring(3).split("~", 2);
            if (two.length != 2) return false;
            String me = u.getUsername().toLowerCase(Locale.ROOT);
            String other = two[0].equals(me) ? two[1] : two[1].equals(me) ? two[0] : null;
            return other != null && pairAllowed(u, find.apply(other), f);
        }
        return false;
    }

    /** The channels a person always sees (help and dm channels with activity are added by the service). */
    static List<String> fixed(User u) {
        return fixed(u, NONE);
    }

    static List<String> fixed(User u, Facts f) {
        List<String> out = new ArrayList<>();
        if (!live(u)) return out;
        if (staff(u)) {
            out.add("staff");
            if (opsSide(u)) out.add("field");
            if (admin(u) || u.hasDepartment(User.Department.SALES)) out.add("paid-marketers");
            for (User.Department d : User.Department.values())
                if (admin(u) ? d != User.Department.ACCOUNTS : u.hasDepartment(d)) out.add("dept-" + d.name());
        } else {
            if (!helpDesk(u, f).isEmpty()) out.add("help-" + u.getUsername().toLowerCase(Locale.ROOT));
            if (technician(u)) out.add("field");
            if (paidMarketer(u, f)) out.add("paid-marketers");
            for (Job j : f.openJobs())
                if ((u.portalRoles().contains(User.Role.TECHNICIAN) && u.hasNameFor(User.Role.TECHNICIAN, j.technician()))
                        || (u.portalRoles().contains(User.Role.CUSTOMER) && u.hasNameFor(User.Role.CUSTOMER, j.customer())))
                    out.add("job-" + j.wo());
        }
        return out;
    }

    static String nameOf(User u) {
        if (u == null) return "Someone";
        if (u.getFullName() != null && !u.getFullName().isBlank()) return u.getFullName().trim();
        if (u.getPartyName() != null && !u.getPartyName().isBlank()) return u.getPartyName().trim();
        return u.getUsername();
    }

    /** What a channel is called for this viewer. */
    static String groupTitle(String channel) {
        if (channel.equals("staff")) return "All staff";
        if (channel.equals("field")) return "Field team (Operations, Safety and technicians)";
        if (channel.equals("paid-marketers")) return "Paid marketers (with Sales)";
        if (channel.startsWith("dept-")) {
            try { return DEPT_LABEL.getOrDefault(User.Department.valueOf(channel.substring(5)), channel.substring(5)) + " team"; }
            catch (IllegalArgumentException e) { return channel; }
        }
        return channel;
    }

    static String title(User viewer, String channel, java.util.function.Function<String, User> find) {
        if (kind(channel).equals("group")) return groupTitle(channel);
        if (channel.startsWith("job-")) return "Installation " + channel.substring(4) + " (technician, customer and Operations)";
        if (channel.startsWith("help-")) {
            String who = channel.substring(5);
            if (who.equalsIgnoreCase(viewer.getUsername())) {
                Collection<User.Role> roles = viewer.portalRoles();
                String desk = roles.contains(User.Role.TECHNICIAN) || roles.contains(User.Role.SUPPLIER) ? "Operations"
                        : roles.stream().anyMatch(r -> r.name().startsWith("AUTO_")) && !roles.contains(User.Role.CUSTOMER) ? "Automobile sales" : "Sales";
                return "Empire helpdesk (" + desk + ")";
            }
            User p = find.apply(who);
            String role = p == null ? "" : p.portalRoles().stream().map(ROLE_LABEL::get).filter(Objects::nonNull).findFirst().orElse("");
            return "Helpdesk: " + nameOf(p) + (role.isEmpty() ? "" : " (" + role + ")");
        }
        if (channel.startsWith("dm-")) {
            String[] two = channel.substring(3).split("~", 2);
            String other = two.length == 2 && two[0].equalsIgnoreCase(viewer.getUsername()) ? two[1] : two.length == 2 ? two[0] : "";
            return nameOf(find.apply(other));
        }
        return channel;
    }

    static String kind(String channel) {
        return channel.startsWith("help-") ? "help" : channel.startsWith("dm-") ? "direct" : channel.startsWith("job-") ? "job" : "group";
    }
}
