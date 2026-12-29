package com.empire.investments.mail;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/** Admins (the /api/admin/** rule): which address each topic sends from, and a test email from one. */
@RestController
@RequestMapping("/api/admin/email")
public class EmailAdminController {

    private final EmailService email;

    public EmailAdminController(EmailService email) { this.email = email; }

    @GetMapping("/status")
    public List<Map<String, Object>> status() { return email.status(); }

    public record Test(String to, String topic) {}

    @PostMapping("/test")
    public Map<String, Object> test(@RequestBody Test body, @AuthenticationPrincipal UserDetails p) {
        String to = body == null || body.to() == null ? "" : body.to().trim();
        if (!EmailService.validAddress(to)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type a valid email address");
        EmailService.Topic t;
        try { t = EmailService.Topic.valueOf(body.topic() == null ? "GENERAL" : body.topic()); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown topic"); }
        String why = email.send(t, to, "Test email from the Empire app",
                "This is a test email from the Empire app (" + t.name().toLowerCase() + " emails), sent by " + p.getUsername() + " on "
                        + LocalDateTime.now(ZoneId.of("Africa/Lagos")).withNano(0).toString().replace('T', ' ')
                        + ".\n\nIf you can read this, the app can send these emails.\n\nEmpire International Limited", List.of());
        if (why != null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, why);
        com.empire.investments.audit.Audit.note("Sent a test email", to, t.name());
        return Map.of("sent", true, "to", to);
    }
}
