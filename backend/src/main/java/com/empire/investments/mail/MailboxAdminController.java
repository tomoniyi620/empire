package com.empire.investments.mail;

import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Admins (the /api/admin/** rule): the company mailboxes in the app and which staff logins use each. The password
 * is checked with the mail server before it is kept, stored encrypted, and never sent back.
 */
@RestController
@RequestMapping("/api/admin/mailboxes")
public class MailboxAdminController {

    private final MailboxRepository boxes;
    private final MailService mail;
    private final MailCrypto crypto;
    private final UserRepository users;
    private final MailPollJob poll;

    public MailboxAdminController(MailboxRepository boxes, MailService mail, MailCrypto crypto, UserRepository users, MailPollJob poll) {
        this.boxes = boxes;
        this.mail = mail;
        this.crypto = crypto;
        this.users = users;
        this.poll = poll;
    }

    private static Map<String, Object> view(Mailbox mb) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", mb.getId());
        m.put("address", mb.getAddress());
        m.put("label", mb.getLabel() == null ? "" : mb.getLabel());
        m.put("users", new ArrayList<>(mb.getUsers()));
        m.put("active", mb.isActive());
        m.put("unread", mb.getUnreadInbox());
        m.put("lastCheckAt", mb.getLastCheckAt() == null ? null : mb.getLastCheckAt().toString());
        m.put("problem", mb.getLastError());
        return m;
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        return boxes.findAllByOrderByAddressAsc().stream().map(MailboxAdminController::view).toList();
    }

    /** Staff logins a mailbox can be given to. */
    @GetMapping("/staff")
    public List<Map<String, Object>> staff() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (User u : users.findAll()) {
            if (!u.isActive() || u.getMergedInto() != null) continue;
            if (u.getRole() != User.Role.STAFF && u.getRole() != User.Role.ADMIN && u.getRole() != User.Role.SUPER_ADMIN) continue;
            out.add(Map.of("username", u.getUsername(), "name", u.getFullName() == null ? "" : u.getFullName()));
        }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("username"))));
        return out;
    }

    public record Box(String address, String label, String password, List<String> users, Boolean active) {}

    private Set<String> checkedUsers(List<String> names) {
        Set<String> out = new LinkedHashSet<>();
        if (names == null) return out;
        Set<String> ok = new HashSet<>();
        for (Map<String, Object> s : staff()) ok.add(String.valueOf(s.get("username")).toLowerCase(Locale.ROOT));
        for (String n : names) {
            if (n == null || n.isBlank()) continue;
            if (!ok.contains(n.trim().toLowerCase(Locale.ROOT))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, n + " is not a staff login");
            out.add(n.trim());
        }
        return out;
    }

    @PostMapping
    public Map<String, Object> add(@RequestBody Box b, @AuthenticationPrincipal UserDetails p) {
        String address = b.address() == null ? "" : b.address().trim().toLowerCase(Locale.ROOT);
        if (!EmailService.validAddress(address)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type the full email address");
        if (b.password() == null || b.password().isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type the mailbox password");
        if (boxes.findByAddressIgnoreCase(address).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT, address + " is already in the app");
        Set<String> who = checkedUsers(b.users());
        mail.check(address, b.password());  // a wrong password is refused here, before anything is kept
        Mailbox mb = new Mailbox();
        mb.setAddress(address);
        mb.setLabel(b.label() == null ? null : b.label().trim());
        mb.setPasswordEnc(crypto.encrypt(b.password()));
        mb.setUsers(who);
        mb.setActive(true);
        mb.setCreatedAt(LocalDateTime.now(ZoneId.of("Africa/Lagos")));
        mb.setCreatedBy(p.getUsername());
        boxes.save(mb);
        poll.checkOne(mb);  // notes where the inbox is now, so only mail from now on is announced
        com.empire.investments.audit.Audit.note("Added a mailbox to the app", address, "for " + String.join(", ", who));
        return view(mb);
    }

    @PutMapping("/{id}")
    public Map<String, Object> change(@PathVariable Long id, @RequestBody Box b, @AuthenticationPrincipal UserDetails p) {
        Mailbox mb = boxes.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mailbox not found"));
        List<String> what = new ArrayList<>();
        if (b.label() != null) { mb.setLabel(b.label().trim()); what.add("name"); }
        if (b.users() != null) { mb.setUsers(checkedUsers(b.users())); what.add("staff: " + String.join(", ", mb.getUsers())); }
        if (b.active() != null) { mb.setActive(b.active()); what.add(b.active() ? "switched on" : "switched off"); }
        if (b.password() != null && !b.password().isEmpty()) {
            mail.check(mb.getAddress(), b.password());
            mb.setPasswordEnc(crypto.encrypt(b.password()));
            mb.setLastError(null);
            what.add("new password");
        }
        boxes.save(mb);
        com.empire.investments.audit.Audit.note("Changed a mailbox in the app", mb.getAddress(), String.join("; ", what));
        return view(mb);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> remove(@PathVariable Long id) {
        Mailbox mb = boxes.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mailbox not found"));
        boxes.delete(mb);
        com.empire.investments.audit.Audit.note("Took a mailbox out of the app", mb.getAddress(), "the mail itself stays on the mail server");
        return Map.of("removed", true);
    }
}
