package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * The website's guided chat (no AI): a visitor picks what they need and leaves their details, which become a row in
 * Leads (solar and construction, source "Website") or Automobile Leads. Public, so it is rate-limited per address,
 * has a hidden honeypot field for bots, needs consent, and never makes two rows for the same phone on the same day.
 */
@RestController
public class ChatLeadController {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final int PER_HOUR = 5;
    private static final Set<String> SOLAR_PACKAGES = Set.of("Starter (1 bed)", "Standard (2 bed)", "Premium (3 bed)", "Heavy (4 bed)",
            "Heavy (5 bed)", "Basic Lite", "Basic Plus", "Basic Max", "Custom");
    private static final Map<String, String> AUTO_INTEREST = Map.of(
            "buy", "Buy a car", "fleet_owner", "Fleet management (car owner)", "operator", "Operate fleet cars (vendor)", "other", "Other");

    private final OpsService ops;
    private final com.empire.investments.notify.Notifier notifier;
    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    public ChatLeadController(OpsService ops, com.empire.investments.notify.Notifier notifier) {
        this.notifier = notifier;
        this.ops = ops;
    }

    /**
     * Body: {business: SOLAR | CONSTRUCTION | AUTOMOBILE, name, phone, email, location, packageInterest, interest,
     * details, consent: true, website (honeypot, must be empty)}.
     */
    /**
     * A referral link's code (MKT-0001, CUST-0001, EMP-0001): the lead's source and who referred it. Unknown or
     * inactive codes are ignored (the lead stays "Website"). Returns who it credits, or "".
     */
    private String referral(String code, Map<String, Object> v) {
        if (!code.matches("(?i)(MKT|CUST|EMP)-\\d{1,6}")) return "";
        Map<String, List<Map<String, Object>>> d = ops.computedAll();
        String up = code.toUpperCase(Locale.ROOT);
        if (up.startsWith("MKT-")) for (Map<String, Object> m : d.getOrDefault("Marketers", List.of()))
            if (up.equalsIgnoreCase(str(m, "marketer_id")) && !"Inactive".equalsIgnoreCase(str(m, "status")) && !str(m, "name").isBlank()) {
                v.put("source", "Marketer referral");
                v.put("marketer", str(m, "name"));
                return str(m, "name") + " (" + up + ")";
            }
        if (up.startsWith("CUST-")) for (Map<String, Object> c : d.getOrDefault("Customers", List.of()))
            if (up.equalsIgnoreCase(str(c, "customer_id")) && !str(c, "full_name").isBlank()) {
                v.put("source", "Customer referral");
                return "customer " + str(c, "full_name") + " (" + up + ")";
            }
        if (up.startsWith("EMP-")) for (Map<String, Object> e : d.getOrDefault("Employees", List.of()))
            if (up.equalsIgnoreCase(str(e, "employee_id")) && !str(e, "full_name").isBlank() && !"Left".equalsIgnoreCase(str(e, "status"))) {
                v.put("source", "Employee referral");
                v.put("referring_employee", str(e, "full_name"));
                return str(e, "full_name") + " (" + up + ")";
            }
        return "";
    }

    @PostMapping("/api/public/chat-lead")
    public Map<String, Object> lead(@RequestBody Map<String, Object> b, HttpServletRequest req) {
        if (!blank(b.get("website"))) return Map.of("ok", true); // a bot filled the hidden field: say thanks, save nothing
        limit(clientIp(req));
        if (!Boolean.parseBoolean(String.valueOf(b.get("consent"))))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please agree that we may contact you");
        String business = text(b.get("business"), 20).toUpperCase(Locale.ROOT);
        String name = text(b.get("name"), 80), phone = text(b.get("phone"), 30), email = text(b.get("email"), 120),
                location = text(b.get("location"), 150);
        // what the visitor chose in the chat (e.g. "Business / commercial system", the generator figures) and what they typed
        String topic = text(b.get("topic"), 600), typed = text(b.get("details"), 1200);
        String details = topic.isEmpty() ? typed : typed.isEmpty() || typed.equals(topic) ? topic : topic + ". " + typed;
        if (name.length() < 2) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please type your name");
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.length() < 10 || digits.length() > 14) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please type a phone number we can call");
        if (!email.isEmpty() && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please check the email address");
        String today = LocalDate.now(LAGOS).toString();
        String via = text(b.get("via"), 20);
        boolean calculator = "calculator".equals(via) && !"AUTOMOBILE".equals(business);
        boolean contactForm = "contact".equals(via) && !"AUTOMOBILE".equals(business);
        String from = calculator ? "cost calculator" : contactForm ? "contact form" : "chat";

        String sheet = "AUTOMOBILE".equals(business) ? "Auto_Leads" : "Leads";
        boolean autoLead = "AUTOMOBILE".equals(business);
        String pkgAsked = autoLead ? "" : "CONSTRUCTION".equals(business) ? "Custom" : text(b.get("packageInterest"), 40);
        for (Map<String, Object> r : ops.computedAll().getOrDefault(sheet, List.of()))
            if (today.equals(str(r, "date_received")) && str(r, "phone").replaceAll("[^0-9]", "").equals(digits)) {
                // the same person again today: no second lead, but what they asked for now is added to today's one
                Map<String, Object> add = new LinkedHashMap<>();
                if (SOLAR_PACKAGES.contains(pkgAsked) && !pkgAsked.equals(str(r, "package_interest"))
                        && (!has(r, "package_interest") || "Custom".equals(str(r, "package_interest")) || "New".equalsIgnoreCase(str(r, "status"))))
                    add.put("package_interest", pkgAsked);
                String more = autoLead ? AUTO_INTEREST.getOrDefault(text(b.get("interest"), 20), "Other") + (details.isEmpty() ? "" : ": " + details)
                        : (SOLAR_PACKAGES.contains(pkgAsked) ? pkgAsked + (details.isEmpty() ? "" : ": " + details) : details);
                String field = autoLead ? "details" : "notes", before = str(r, field);
                if (!more.isEmpty() && !before.contains(more)) add.put(field, (before.isEmpty() ? "" : before + "\n") + "Later the same day (website " + from + "): " + more);
                if (!add.isEmpty() && ops.systemUpdate(sheet, str(r, "_key"), add, "website-chat"))
                    Audit.note("Website chat lead: asked again", str(r, "_key") + " (" + sheet + ")", String.join(", ", add.keySet()));
                return Map.of("ok", true, "already", true);
            }

        Map<String, Object> v = new LinkedHashMap<>();
        v.put("date_received", today);
        v.put("lead_name", name);
        v.put("phone", phone);
        if (!email.isEmpty()) v.put("email", email);
        v.put("status", "New");
        String id;
        if ("AUTOMOBILE".equals(business)) {
            v.put("location", location);
            v.put("interest", AUTO_INTEREST.getOrDefault(text(b.get("interest"), 20), "Other"));
            v.put("details", details);
            v.put("source", "Website chat");
            id = ops.systemCreate("Auto_Leads", v, "website-chat");
        } else {
            v.put("location_address", location);
            v.put("source", "Website");
            String credit = referral(text(b.get("ref"), 20), v);
            String pkg = pkgAsked;
            if (SOLAR_PACKAGES.contains(pkg)) v.put("package_interest", pkg);
            v.put("notes", ("CONSTRUCTION".equals(business) ? "Construction enquiry (website chat)"
                    : contactForm ? "Enquiry (website contact form)" : "Solar enquiry (website " + from + ")")
                    + (details.isEmpty() ? "" : ": " + details) + (credit.isEmpty() ? "" : ". Came by the referral link of " + credit));
            id = ops.systemCreate("Leads", v, "website-chat");
        }
        Audit.note("Website chat lead", id + " (" + sheet + ")", name + "; " + phone);
        boolean auto = "AUTOMOBILE".equals(business);
        notifier.send(notifier.staffOf(auto ? List.of(com.empire.investments.model.User.Department.AUTOMOBILE,
                        com.empire.investments.model.User.Department.AUTO_SALES) : List.of(com.empire.investments.model.User.Department.SALES), true), null,
                (auto ? "New car enquiry: " : "New website enquiry: ") + name,
                (location.isEmpty() ? "" : location + ". ") + "Call " + phone + " (" + id + ", from the website " + from + ").",
                auto ? "/auto/sheet/?s=Auto_Leads&k=" + id : "/staff/sheet/?s=Leads&k=" + id);
        return Map.of("ok", true);
    }

    private void limit(String ip) {
        long now = System.currentTimeMillis();
        Deque<Long> q = hits.computeIfAbsent(ip, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() > 3_600_000) q.pollFirst();
            if (q.size() >= PER_HOUR)
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Thank you, we have your details. Please call us if it is urgent.");
            q.addLast(now);
        }
        if (hits.size() > 10_000) hits.clear(); // keep memory bounded
    }

    private static String clientIp(HttpServletRequest req) {
        String f = req.getHeader("X-Forwarded-For");
        return f != null && !f.isBlank() ? f.split(",")[0].trim() : req.getRemoteAddr();
    }

    private static boolean blank(Object o) {
        return o == null || String.valueOf(o).trim().isEmpty();
    }

    private static String text(Object o, int max) {
        if (o == null) return "";
        String s = String.valueOf(o).replaceAll("[\\p{Cntrl}&&[^\\n]]", "").trim();
        return s.length() > max ? s.substring(0, max) : s;
    }
}
