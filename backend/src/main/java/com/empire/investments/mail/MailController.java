package com.empire.investments.mail;

import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Staff email in the app: the mailboxes given to this login (an admin gives them), their folders and mail,
 * reading, replying, forwarding, new mail with attachments, flags, moving and deleting.
 */
@RestController
@RequestMapping("/api/mail")
public class MailController {

    private static final long MAX_ATTACH = 20L * 1024 * 1024;

    private final MailboxRepository boxes;
    private final MailService mail;
    private final UserRepository users;

    public MailController(MailboxRepository boxes, MailService mail, UserRepository users) {
        this.boxes = boxes;
        this.mail = mail;
        this.users = users;
    }

    private User staff(UserDetails p) {
        User u = users.findByUsername(p.getUsername()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        if (u.getRole() != User.Role.STAFF && u.getRole() != User.Role.ADMIN && u.getRole() != User.Role.SUPER_ADMIN)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Email is for staff");
        return u;
    }

    /** The mailbox, if it is given to this login (admins too: nobody reads a mailbox not given to them). */
    private Mailbox box(Long id, UserDetails p) {
        User u = staff(p);
        Mailbox mb = boxes.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mailbox not found"));
        if (!mb.isActive() || mb.getUsers().stream().noneMatch(x -> x.equalsIgnoreCase(u.getUsername())))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This mailbox is not given to you");
        return mb;
    }

    @GetMapping("/mailboxes")
    public List<Map<String, Object>> mine(@AuthenticationPrincipal UserDetails p) {
        User u = staff(p);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Mailbox mb : boxes.findAllByOrderByAddressAsc()) {
            if (!mb.isActive() || mb.getUsers().stream().noneMatch(x -> x.equalsIgnoreCase(u.getUsername()))) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", mb.getId());
            m.put("address", mb.getAddress());
            m.put("label", mb.getLabel() == null || mb.getLabel().isBlank() ? mb.getAddress() : mb.getLabel());
            m.put("unread", mb.getUnreadInbox());
            m.put("problem", mb.getLastError());
            out.add(m);
        }
        return out;
    }

    /** This login's email signature: the saved one (empty: none), or, if never saved, the suggested one. */
    @GetMapping("/signature")
    public Map<String, Object> signature(@AuthenticationPrincipal UserDetails p) {
        User u = staff(p);
        String suggested = suggestedSignature(u);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("signature", u.getEmailSignature() == null ? suggested : u.getEmailSignature());
        m.put("saved", u.getEmailSignature() != null);
        m.put("suggested", suggested);
        return m;
    }

    public record Signature(String signature) {}

    @PutMapping("/signature")
    public Map<String, Object> saveSignature(@RequestBody Signature body, @AuthenticationPrincipal UserDetails p) {
        User u = staff(p);
        String v = body.signature() == null ? "" : body.signature().replace("\r\n", "\n").replace('\r', '\n').strip();
        if (v.length() > 2000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The signature is too long (2,000 characters at most)");
        u.setEmailSignature(v);
        users.save(u);
        return signature(p);
    }

    static final String COMPANY = "Empire International Limited", ADDRESS = "11 Crescent C Close, House 7, Kado Estate, Abuja",
            PHONE = "+234 906 605 9936", WEBSITE = "www.empireinvestmentsintl.com";

    /** Name, department, company, address, phone and website. */
    static String suggestedSignature(User u) {
        List<String> lines = new ArrayList<>();
        String name = u.getFullName() == null || u.getFullName().isBlank() ? u.getUsername() : u.getFullName().trim();
        lines.add(name);
        String dept = department(u.getDepartment());
        if (dept != null) lines.add(dept);
        lines.add(COMPANY);
        lines.add(ADDRESS);
        lines.add(PHONE + " | " + WEBSITE);
        return String.join("\n", lines);
    }

    static String department(User.Department d) {
        if (d == null) return null;
        return switch (d) {
            case SALES -> "Sales";
            case FINANCE -> "Finance";
            case OPERATIONS -> "Operations";
            case LEGAL_HR -> "Legal & HR";
            case AUTOMOBILE -> "Automobile";
            case ACCOUNTS -> "Accounts";
            case AUTO_SALES -> "Automobile Sales";
            case AUTO_FINANCE -> "Automobile Finance";
            case AUTO_OPERATIONS -> "Automobile Operations";
            case SAFETY -> "Health, Safety & Environment";
        };
    }

    @GetMapping("/unread")
    public Map<String, Object> unread(@AuthenticationPrincipal UserDetails p) {
        int n = 0, boxesN = 0;
        for (Map<String, Object> m : mine(p)) { n += (int) m.get("unread"); boxesN++; }
        return Map.of("unread", n, "mailboxes", boxesN);
    }

    @GetMapping("/{id}/folders")
    public List<Map<String, Object>> folders(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        return mail.folders(box(id, p));
    }

    @GetMapping("/{id}/messages")
    public Map<String, Object> list(@PathVariable Long id, @RequestParam(defaultValue = "INBOX") String folder,
                                    @RequestParam(defaultValue = "0") int page, @RequestParam(required = false) String q,
                                    @AuthenticationPrincipal UserDetails p) {
        Mailbox mb = box(id, p);
        Map<String, Object> out = mail.list(mb, folder, Math.max(0, page), q);
        if ("INBOX".equalsIgnoreCase(String.valueOf(out.get("folder")))) {
            mb.setUnreadInbox((Integer) out.get("unread"));
            boxes.save(mb);
        }
        return out;
    }

    @GetMapping("/{id}/messages/{uid}")
    public Map<String, Object> read(@PathVariable Long id, @PathVariable long uid, @RequestParam(defaultValue = "INBOX") String folder,
                                    @RequestParam(defaultValue = "false") boolean images, @AuthenticationPrincipal UserDetails p) {
        Mailbox mb = box(id, p);
        Map<String, Object> m = mail.read(mb, folder, uid, images);
        if ("INBOX".equalsIgnoreCase(folder) && mb.getUnreadInbox() > 0) { mb.setUnreadInbox(mb.getUnreadInbox() - 1); boxes.save(mb); }
        return m;
    }

    @GetMapping("/{id}/messages/{uid}/attachments/{n}")
    public ResponseEntity<byte[]> attachment(@PathVariable Long id, @PathVariable long uid, @PathVariable int n,
                                             @RequestParam(defaultValue = "INBOX") String folder, @AuthenticationPrincipal UserDetails p) {
        MailService.File f = mail.attachment(box(id, p), folder, uid, n);
        MediaType type;
        try { type = MediaType.parseMediaType(f.type()); } catch (Exception e) { type = MediaType.APPLICATION_OCTET_STREAM; }
        // only plain pictures and PDFs open in the browser; everything else downloads (an HTML file could carry a script)
        boolean show = Set.of("image/png", "image/jpeg", "image/gif", "image/webp", "application/pdf").contains(f.type());
        return ResponseEntity.ok().contentType(show ? type : MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, (show ? ContentDisposition.inline() : ContentDisposition.attachment())
                        .filename(f.name(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; img-src 'self' data:; style-src 'unsafe-inline'; sandbox")
                .body(f.bytes());
    }

    public record Flag(String folder, String flag, Boolean on) {}

    @PostMapping("/{id}/messages/{uid}/flag")
    public Map<String, Object> flag(@PathVariable Long id, @PathVariable long uid, @RequestBody Flag body, @AuthenticationPrincipal UserDetails p) {
        mail.setFlag(box(id, p), body.folder(), uid, body.flag() == null ? "" : body.flag(), Boolean.TRUE.equals(body.on()));
        return Map.of("ok", true);
    }

    public record Move(String folder, String to) {}

    @PostMapping("/{id}/messages/{uid}/move")
    public Map<String, Object> move(@PathVariable Long id, @PathVariable long uid, @RequestBody Move body, @AuthenticationPrincipal UserDetails p) {
        return Map.of("message", mail.move(box(id, p), body.folder(), uid, body.to()));
    }

    @DeleteMapping("/{id}/messages/{uid}")
    public Map<String, Object> delete(@PathVariable Long id, @PathVariable long uid, @RequestParam(defaultValue = "INBOX") String folder,
                                      @AuthenticationPrincipal UserDetails p) {
        Mailbox mb = box(id, p);
        String done = mail.delete(mb, folder, uid);
        com.empire.investments.audit.Audit.note("Deleted an email", mb.getAddress() + " " + folder + " #" + uid, done);
        return Map.of("message", done);
    }

    /** New mail, a reply or a forward (forwardUid: the original's attachments go too). Files: up to 20 MB in all. */
    @PostMapping(value = "/{id}/send", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> send(@PathVariable Long id,
                                    @RequestParam(defaultValue = "") String to, @RequestParam(defaultValue = "") String cc,
                                    @RequestParam(defaultValue = "") String bcc, @RequestParam(defaultValue = "") String subject,
                                    @RequestParam(defaultValue = "") String text,
                                    @RequestParam(required = false) String inReplyTo, @RequestParam(required = false) String references,
                                    @RequestParam(required = false) String forwardFolder, @RequestParam(required = false) Long forwardUid,
                                    @RequestParam(value = "files", required = false) List<MultipartFile> files,
                                    @AuthenticationPrincipal UserDetails p) throws java.io.IOException {
        Mailbox mb = box(id, p);
        User u = staff(p);
        if (text.length() > 200_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The message is too long");
        List<EmailService.Attachment> att = new ArrayList<>();
        long size = 0;
        if (files != null) for (MultipartFile f : files) {
            if (f.isEmpty()) continue;
            size += f.getSize();
            String name = f.getOriginalFilename() == null ? "attachment" : f.getOriginalFilename().replaceAll("[\\\\/:*?\"<>|\\r\\n]+", "_");
            att.add(new EmailService.Attachment(name, f.getBytes(), f.getContentType()));
        }
        if (forwardUid != null) {
            Map<String, Object> orig = mail.read(mb, forwardFolder, forwardUid, false);
            @SuppressWarnings("unchecked") List<Map<String, Object>> list = (List<Map<String, Object>>) orig.get("attachments");
            for (Map<String, Object> a : list) {
                MailService.File f = mail.attachment(mb, forwardFolder, forwardUid, (int) a.get("index"));
                size += f.bytes().length;
                att.add(new EmailService.Attachment(f.name(), f.bytes(), f.type()));
            }
        }
        if (size > MAX_ATTACH) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Attachments come to more than 20 MB: send fewer, or share a link");
        String name = u.getFullName() == null || u.getFullName().isBlank() ? null : u.getFullName().trim();
        if (mb.getLabel() != null && !mb.getLabel().isBlank() && mb.getUsers().size() > 1) name = "Empire International " + mb.getLabel().trim();
        String messageId = mail.send(mb, name, new MailService.Outgoing(to, cc, bcc, subject, text, inReplyTo, references, att));
        com.empire.investments.audit.Audit.note("Sent an email", mb.getAddress() + " to " + (to + " " + cc).trim(), subject);
        return Map.of("sent", true, "messageId", messageId == null ? "" : messageId);
    }
}
