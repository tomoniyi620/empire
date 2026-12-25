package com.empire.investments.signature;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Signatures: each login draws theirs once (staff, admins, customers, suppliers, technicians ...) and it is added to the
 * documents they sign: a receipt by whoever confirmed the payment, a purchase order by whoever raised it, a work order
 * by its technician once the job is done. Only staff see other people's signatures, to put them on documents.
 */
@RestController
public class SignatureController {
    static final int MAX_CHARS = 200_000; // a data URL; a finger-drawn PNG is far smaller
    private final SignatureRepository repo;
    private final UserRepository users;

    public SignatureController(SignatureRepository repo, UserRepository users) {
        this.repo = repo;
        this.users = users;
    }

    private User me(UserDetails p) {
        return users.findByUsername(p.getUsername()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    static String nameOf(User u) {
        if (u.getFullName() != null && !u.getFullName().isBlank()) return u.getFullName().trim();
        if (u.getPartyName() != null && !u.getPartyName().isBlank()) return u.getPartyName().trim();
        return u.getUsername();
    }

    @GetMapping("/api/account/signature")
    public Map<String, Object> mine(@AuthenticationPrincipal UserDetails p) {
        User u = me(p);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", nameOf(u));
        repo.findById(u.getUsername()).ifPresent(s -> { out.put("image", s.getImage()); out.put("savedAt", s.getSavedAt().toString()); });
        return out;
    }

    @PutMapping("/api/account/signature")
    @Transactional
    public Map<String, Object> save(@RequestBody Map<String, String> body, @AuthenticationPrincipal UserDetails p) {
        User u = me(p);
        String img = body.get("image") == null ? "" : body.get("image").trim();
        if (!img.startsWith("data:image/png;base64,") || img.length() > MAX_CHARS)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Draw your signature and save it again");
        try {
            byte[] png = Base64.getDecoder().decode(img.substring("data:image/png;base64,".length()));
            if (png.length < 8 || (png[0] & 0xff) != 0x89 || png[1] != 'P' || png[2] != 'N' || png[3] != 'G') throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is not a signature picture");
        }
        Signature s = repo.findById(u.getUsername()).orElseGet(Signature::new);
        s.setUsername(u.getUsername());
        s.setImage(img);
        s.setSavedAt(LocalDateTime.now(ZoneId.of("Africa/Lagos")));
        repo.save(s);
        Audit.note("Saved their signature", u.getUsername(), null);
        return mine(p);
    }

    @DeleteMapping("/api/account/signature")
    @Transactional
    public ResponseEntity<Void> remove(@AuthenticationPrincipal UserDetails p) {
        User u = me(p);
        repo.deleteById(u.getUsername());
        Audit.note("Removed their signature", u.getUsername(), null);
        return ResponseEntity.noContent().build();
    }

    /**
     * Staff: the signatures (and full names) to put on a document. users: logins (e.g. who confirmed a payment);
     * techs: technicians by name, as work orders name them. A person with no signature saved comes back with their name only.
     */
    @GetMapping("/api/signatures")
    public Map<String, Object> forDocument(@RequestParam(required = false) List<String> users, @RequestParam(required = false) List<String> techs,
                                           @AuthenticationPrincipal UserDetails p) {
        User u = me(p);
        if (u.getRole().isPortal()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Map<String, Object> out = new LinkedHashMap<>();
        for (String name : Optional.ofNullable(users).orElse(List.of())) {
            if (name == null || name.isBlank() || out.containsKey(name)) continue;
            this.users.findByUsername(name.trim()).ifPresent(x -> out.put(name, view(x)));
        }
        List<String> wanted = Optional.ofNullable(techs).orElse(List.of());
        if (!wanted.isEmpty())
            for (User x : this.users.findAll())
                for (String t : wanted)
                    if (t != null && !t.isBlank() && !out.containsKey("tech:" + t) && x.portalRoles().contains(User.Role.TECHNICIAN) && x.hasNameFor(User.Role.TECHNICIAN, t.trim()))
                        out.put("tech:" + t, view(x));
        return out;
    }

    private Map<String, Object> view(User x) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", nameOf(x));
        repo.findById(x.getUsername()).ifPresent(s -> m.put("image", s.getImage()));
        return m;
    }
}
