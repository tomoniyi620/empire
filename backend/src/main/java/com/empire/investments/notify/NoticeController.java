package com.empire.investments.notify;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

/** The bell: a signed-in login's notices, and turning phone notifications on and off. */
@RestController
public class NoticeController {
    private final NoticeRepository notices;
    private final Notifier notifier;

    public NoticeController(NoticeRepository notices, Notifier notifier) {
        this.notices = notices;
        this.notifier = notifier;
    }

    @GetMapping("/api/notifications")
    public Map<String, Object> list(@AuthenticationPrincipal UserDetails p) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Notice n : notices.findTop50ByUsernameOrderByCreatedAtDescIdDesc(p.getUsername())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", n.getId());
            m.put("title", n.getTitle());
            m.put("body", n.getBody());
            m.put("url", n.getUrl());
            m.put("at", n.getCreatedAt().toString());
            m.put("read", n.getReadAt() != null);
            items.add(m);
        }
        return Map.of("items", items, "unread", notices.countByUsernameAndReadAtIsNull(p.getUsername()),
                "devices", notifier.devices(p.getUsername()));
    }

    @GetMapping("/api/notifications/count")
    public Map<String, Object> count(@AuthenticationPrincipal UserDetails p) {
        return Map.of("unread", notices.countByUsernameAndReadAtIsNull(p.getUsername()));
    }

    @PostMapping("/api/notifications/{id}/read")
    @Transactional
    public Map<String, Object> read(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        Notice n = notices.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!n.getUsername().equals(p.getUsername())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (n.getReadAt() == null) {
            n.setReadAt(LocalDateTime.now(Notifier.LAGOS));
            notices.save(n);
        }
        return count(p);
    }

    @PostMapping("/api/notifications/read-all")
    @Transactional
    public Map<String, Object> readAll(@AuthenticationPrincipal UserDetails p) {
        notices.readAll(p.getUsername(), LocalDateTime.now(Notifier.LAGOS));
        return count(p);
    }

    @GetMapping("/api/push/key")
    public Map<String, Object> key() {
        return Map.of("publicKey", notifier.publicKey());
    }

    @PostMapping("/api/push/subscribe")
    public Map<String, Object> subscribe(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p, HttpServletRequest req) {
        Object keys = body.get("keys");
        if (!(keys instanceof Map<?, ?> k)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing keys");
        try {
            notifier.subscribe(p.getUsername(), String.valueOf(body.get("endpoint")), String.valueOf(k.get("p256dh")),
                    String.valueOf(k.get("auth")), req.getHeader("User-Agent"));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This browser's notification details were not accepted");
        }
        return Map.of("ok", true, "devices", notifier.devices(p.getUsername()));
    }

    @PostMapping("/api/push/unsubscribe")
    public Map<String, Object> unsubscribe(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        notifier.unsubscribe(p.getUsername(), String.valueOf(body.get("endpoint")));
        return Map.of("ok", true, "devices", notifier.devices(p.getUsername()));
    }

    /** "Send me a test": checks this phone gets notifications. */
    @PostMapping("/api/push/test")
    public Map<String, Object> test(@RequestBody(required = false) Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        Object u = body == null ? null : body.get("url");
        String url = u instanceof String s && s.startsWith("/") && !s.startsWith("//") ? s : "/";
        notifier.send(List.of(p.getUsername()), null, "Notifications are on",
                "You will get a notice here when something needs you.", url);
        return Map.of("ok", true);
    }
}
