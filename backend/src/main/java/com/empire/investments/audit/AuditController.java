package com.empire.investments.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

/** The audit log, for super admins (the /api/super-admin path is limited to them in SecurityConfig). */
@RestController
@RequestMapping("/api/super-admin/audit")
public class AuditController {

    private final AuditRepository repo;

    public AuditController(AuditRepository repo) {
        this.repo = repo;
    }

    /** Newest first. user: exact username; q: words in the action, record, changes or path; from/to: dates (YYYY-MM-DD, to inclusive). */
    @GetMapping
    public Map<String, Object> list(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
                                    @RequestParam(required = false) String user, @RequestParam(required = false) String q,
                                    @RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        String u = user == null || user.isBlank() ? null : user.trim();
        String text = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        Page<AuditEntry> p = repo.search(u, text, day(from, 0), day(to, 1), PageRequest.of(Math.max(0, page), Math.min(200, Math.max(1, size))));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("entries", p.getContent());
        out.put("page", p.getNumber());
        out.put("pages", p.getTotalPages());
        out.put("total", p.getTotalElements());
        out.put("users", repo.usernames());
        return out;
    }

    private static java.time.LocalDateTime day(String s, int plusDays) {
        try {
            return s == null || s.isBlank() ? null : LocalDate.parse(s.trim()).plusDays(plusDays).atStartOfDay();
        } catch (Exception e) {
            return null;
        }
    }
}
