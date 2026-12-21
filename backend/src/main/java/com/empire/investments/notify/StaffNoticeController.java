package com.empire.investments.notify;

import com.empire.investments.model.User;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;

/** Admins send one notice to every active staff member (all departments) and the admins. */
@RestController
public class StaffNoticeController {

    private final Notifier notifier;

    public StaffNoticeController(Notifier notifier) {
        this.notifier = notifier;
    }

    @PostMapping("/api/admin/notify-staff")
    public Map<String, Object> notifyStaff(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        String title = text(body.get("title"));
        String message = text(body.get("body"));
        if (title.isEmpty() || message.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Title and message are required");
        Object u = body.get("url");
        String url = link(u, "/staff/");
        Set<String> to = notifier.staffOf(Arrays.asList(User.Department.values()), true);
        notifier.send(to, null, title, message, url);
        return Map.of("ok", true, "sent", to.size());
    }

    /** One notice to every active portal login with this role (customers, marketers, technicians, ...). */
    @PostMapping("/api/admin/notify-portal")
    public Map<String, Object> notifyPortal(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        String title = text(body.get("title"));
        String message = text(body.get("body"));
        if (title.isEmpty() || message.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Title and message are required");
        User.Role role;
        try { role = User.Role.valueOf(text(body.get("role"))); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown role"); }
        if (!role.isPortal()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a portal role");
        Object u = body.get("url");
        String url = link(u, "/portal/");
        Set<String> to = notifier.portalUsers(role);
        notifier.send(to, null, title, message, url);
        return Map.of("ok", true, "sent", to.size());
    }

    /** Our own short links, or a full link to our main address (opens it even from an app installed on an old address). */
    static String link(Object u, String fallback) {
        if (!(u instanceof String s)) return fallback;
        if (s.startsWith("/") && !s.startsWith("//")) return s;
        if (s.equals(SITE) || s.startsWith(SITE + "/")) return s;
        return fallback;
    }

    static final String SITE = "https://www.empireinvestmentsintl.com";

    private static String text(Object o) {
        return o instanceof String s ? s.trim() : "";
    }
}
