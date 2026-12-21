package com.empire.investments.audit;

import com.empire.investments.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Writes the audit log: every sign-in (and failed attempt), sign-out, and every request that changes something
 * (add, change, delete, approve, upload...), plus file downloads and exports, by any signed-in user.
 * Reading pages is not logged. Passwords and request bodies are never stored.
 */
@Component
public class AuditInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AuditInterceptor.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");
    private static final Pattern DOWNLOAD = Pattern.compile(".*/(file|download|export|csv)(/.*)?$|.*\\.(csv|zip|pdf)$");
    /** Public site traffic, not user actions. */
    private static final Set<String> SKIP = Set.of("/api/visit");

    private final AuditRepository repo;
    private final UserRepository users;

    public AuditInterceptor(AuditRepository repo, UserRepository users) {
        this.repo = repo;
        this.users = users;
    }

    @Override
    public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
        try {
            String method = req.getMethod(), path = req.getRequestURI();
            if (SKIP.contains(path) || path.startsWith("/api/public/")) return;
            boolean read = READS.contains(method);
            if (read && !DOWNLOAD.matcher(path).matches()) return;

            boolean login = path.equals("/api/auth/login");
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            String username = auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken) ? auth.getName() : null;
            if (login) username = (String) req.getAttribute(Audit.USER);
            if (username == null && !login) return; // anonymous requests are refused anyway; not a user action

            int status = res.getStatus();
            boolean ok = status < 400 && ex == null;
            AuditEntry a = new AuditEntry();
            a.setAt(LocalDateTime.now(LAGOS));
            a.setUsername(username);
            a.setMethod(method);
            a.setPath(cut(path + (read && req.getQueryString() != null ? "?" + req.getQueryString() : ""), 300));
            a.setStatus(status);
            a.setIp(cut(ip(req), 45));
            if (username != null) users.findByUsername(username).ifPresent(u -> {
                a.setRole(u.getRole() == null ? null : u.getRole().name());
                a.setDepartment(u.getDepartment() == null ? null : u.getDepartment().name());
            });

            String action = (String) req.getAttribute(Audit.ACTION);
            String target = (String) req.getAttribute(Audit.TARGET);
            if (login) action = ok ? "Signed in" : "Failed sign-in";
            else if (path.equals("/api/auth/logout")) action = "Signed out";
            else if (path.equals("/api/account/password")) action = "Changed own password";
            else if (action == null) {
                action = switch (method) {
                    case "POST" -> "Created / sent";
                    case "PUT", "PATCH" -> "Changed";
                    case "DELETE" -> "Deleted";
                    default -> "Downloaded";
                };
                target = path.startsWith("/api/") ? path.substring(5) : path;
            }
            if (!ok && !login) action = "Refused (" + status + "): " + action;
            a.setAction(cut(action, 200));
            a.setTarget(cut(target, 200));
            Object details = req.getAttribute(Audit.DETAILS);
            if (details != null) a.setDetails(cut(String.valueOf(details), 20000));
            repo.save(a);
        } catch (Exception e) {
            log.warn("Could not write the audit log: {}", e.getMessage());
        }
    }

    private static String ip(HttpServletRequest r) {
        String ip = r.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) ip = r.getHeader("X-Real-IP");
        if (ip == null || ip.isBlank()) ip = r.getRemoteAddr();
        return ip.contains(",") ? ip.substring(0, ip.indexOf(',')).trim() : ip;
    }

    private static String cut(String s, int n) {
        return s == null ? null : s.length() > n ? s.substring(0, n) : s;
    }
}
