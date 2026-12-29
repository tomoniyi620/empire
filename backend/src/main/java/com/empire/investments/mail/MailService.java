package com.empire.investments.mail;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import jakarta.mail.search.FromStringTerm;
import jakarta.mail.search.OrTerm;
import jakarta.mail.search.SearchTerm;
import jakarta.mail.search.SubjectTerm;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.*;

/**
 * Reads and sends a company mailbox over IMAP and SMTP (the same server Roundcube uses), so what staff do in the
 * app shows in Roundcube and on their phones too. One connection per request; nothing is copied into the database
 * except the new-mail counters (MailPollJob).
 */
@Service
public class MailService {

    static final int PAGE = 25;
    private static final long INLINE_IMAGE_MAX = 2_000_000;

    private final MailCrypto crypto;
    private final String host;
    private final int imapPort, smtpPort;
    private final boolean smtpSsl;
    /** Only for tests against a local test mail server with its own certificate; empty (the default) trusts nothing extra. */
    private final String trust;
    /** The address the app connects to (on the live server the mail server is on the same machine), and pinned certificates. */
    private final String connectHost;
    private final java.util.Set<String> pins;

    public MailService(MailCrypto crypto,
                       @Value("${empire.mail.host:mail.empireinvestmentsintl.com}") String host,
                       @Value("${empire.mail.imap-port:993}") int imapPort,
                       @Value("${empire.mail.port:465}") int smtpPort,
                       @Value("${empire.mail.ssl:true}") boolean smtpSsl,
                       @Value("${empire.mail.trust:}") String trust,
                       @Value("${empire.mail.connect-host:127.0.0.1}") String connectHost,
                       @Value("${empire.mail.pins:c41b80ea5ccd11d39ee11c46815863f804627962c23f6bbaec84d3db38689d22}") String pins) {
        this.trust = trust;
        this.connectHost = connectHost == null || connectHost.isBlank() ? host : connectHost.trim();
        java.util.Set<String> ps = new java.util.HashSet<>();
        for (String x : (pins == null ? "" : pins).split("[,\\s]+")) if (!x.isBlank()) ps.add(x.replace(":", "").toLowerCase(java.util.Locale.ROOT));
        this.pins = ps;
        this.crypto = crypto;
        this.host = host;
        this.imapPort = imapPort;
        this.smtpPort = smtpPort;
        this.smtpSsl = smtpSsl;
    }

    // ------------------------------------------------------------------ connecting

    private Session session() {
        Properties p = new Properties();
        p.put("mail.imaps.host", connectHost);
        p.put("mail.imaps.port", String.valueOf(imapPort));
        p.put("mail.imaps.connectiontimeout", "15000");
        p.put("mail.imaps.timeout", "30000");
        p.put("mail.imaps.writetimeout", "30000");
        p.put("mail.smtp.host", connectHost);
        p.put("mail.smtp.port", String.valueOf(smtpPort));
        p.put("mail.smtp.auth", "true");
        if (smtpSsl) p.put("mail.smtp.ssl.enable", "true");
        else p.put("mail.smtp.starttls.enable", "true");
        p.put("mail.smtp.connectiontimeout", "15000");
        p.put("mail.smtp.timeout", "30000");
        p.put("mail.smtp.writetimeout", "30000");
        if (trust != null && !trust.isBlank()) {
            // tests only (a local test mail server): its own certificate, which names no host
            p.put("mail.imaps.ssl.trust", trust);
            p.put("mail.smtp.ssl.trust", trust);
            p.put("mail.imaps.ssl.checkserveridentity", "false");
            p.put("mail.smtp.ssl.checkserveridentity", "false");
        } else {
            // the certificate must be valid and name the mail server (or be pinned): checked in MailTls, because the
            // app may connect by another address (127.0.0.1) than the name on the certificate
            javax.net.ssl.SSLSocketFactory f = MailTls.factory(host, pins);
            p.put("mail.imaps.ssl.socketFactory", f);
            p.put("mail.smtp.ssl.socketFactory", f);
            p.put("mail.imaps.socketFactory.fallback", "false");
            p.put("mail.imaps.ssl.checkserveridentity", "false");
            p.put("mail.smtp.ssl.checkserveridentity", "false");
        }
        return Session.getInstance(p);
    }

    /** Signs in to the mailbox. A wrong password comes back as a plain message. */
    Store open(String address, String password) {
        try {
            Store s = session().getStore("imaps");
            s.connect(connectHost, imapPort, address, password);
            return s;
        } catch (AuthenticationFailedException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The mail server refused the password for " + address);
        } catch (MessagingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not reach the mail server: " + short200(e.getMessage()));
        }
    }

    Store open(Mailbox mb) { return open(mb.getAddress(), crypto.decrypt(mb.getPasswordEnc())); }

    /** Checks an address and password work, without keeping anything. */
    public void check(String address, String password) {
        try (Store s = open(address, password)) { /* signed in: fine */ } catch (MessagingException ignored) { }
    }

    private static String short200(String s) { return s == null ? "" : s.length() > 200 ? s.substring(0, 200) : s; }

    private static void close(Folder f) {
        try { if (f != null && f.isOpen()) f.close(false); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ folders

    /** The usual folder for a role (sent, trash ...), whatever the server calls it. */
    static Folder special(Store s, String role) throws MessagingException {
        List<String> names = switch (role) {
            case "sent" -> List.of("sent", "sent items", "sent messages", "inbox.sent");
            case "trash" -> List.of("trash", "deleted items", "deleted messages", "inbox.trash");
            case "drafts" -> List.of("drafts", "inbox.drafts");
            case "spam" -> List.of("spam", "junk", "junk e-mail", "inbox.spam", "inbox.junk");
            default -> List.of(role);
        };
        for (Folder f : s.getDefaultFolder().list("*")) {
            String full = f.getFullName().toLowerCase(Locale.ROOT), name = f.getName().toLowerCase(Locale.ROOT);
            if (names.contains(full) || names.contains(name)) return f;
        }
        return null;
    }

    public List<Map<String, Object>> folders(Mailbox mb) {
        try (Store s = open(mb)) {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Folder f : s.getDefaultFolder().list("*")) {
                if ((f.getType() & Folder.HOLDS_MESSAGES) == 0) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", f.getFullName());
                m.put("label", label(f));
                int unread = 0;
                try { unread = Math.max(0, f.getUnreadMessageCount()); } catch (MessagingException ignored) { }
                m.put("unread", unread);
                out.add(m);
            }
            out.sort(Comparator.comparingInt((Map<String, Object> m) -> order(String.valueOf(m.get("label")))).thenComparing(m -> String.valueOf(m.get("label"))));
            return out;
        } catch (MessagingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not read the folders: " + short200(e.getMessage()));
        }
    }

    private static String label(Folder f) {
        String n = f.getFullName();
        if (n.equalsIgnoreCase("INBOX")) return "Inbox";
        if (n.toUpperCase(Locale.ROOT).startsWith("INBOX.")) n = n.substring(6);
        return n.replace('.', '/');
    }

    private static int order(String label) {
        String l = label.toLowerCase(Locale.ROOT);
        if (l.equals("inbox")) return 0;
        if (l.startsWith("sent")) return 1;
        if (l.startsWith("draft")) return 2;
        if (l.equals("spam") || l.startsWith("junk")) return 3;
        if (l.equals("trash") || l.startsWith("deleted")) return 4;
        return 5;
    }

    private static Folder folder(Store s, String name) throws MessagingException {
        Folder f = s.getFolder(name == null || name.isBlank() ? "INBOX" : name);
        if (!f.exists()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That folder is not there");
        return f;
    }

    // ------------------------------------------------------------------ the list

    public Map<String, Object> list(Mailbox mb, String folderName, int page, String query) {
        try (Store s = open(mb)) {
            Folder f = folder(s, folderName);
            f.open(Folder.READ_ONLY);
            try {
                UIDFolder uf = (UIDFolder) f;
                int total = f.getMessageCount();
                Message[] msgs;
                boolean searching = query != null && !query.isBlank();
                if (searching) {
                    SearchTerm t = new OrTerm(new SubjectTerm(query.trim()), new FromStringTerm(query.trim()));
                    Message[] found = f.search(t);
                    msgs = Arrays.copyOfRange(found, Math.max(0, found.length - 100), found.length);
                    total = found.length;
                } else {
                    int to = total - page * PAGE, from = Math.max(1, to - PAGE + 1);
                    msgs = to < 1 ? new Message[0] : f.getMessages(from, to);
                }
                FetchProfile fp = new FetchProfile();
                fp.add(FetchProfile.Item.ENVELOPE);
                fp.add(FetchProfile.Item.FLAGS);
                fp.add(FetchProfile.Item.CONTENT_INFO);
                fp.add(UIDFolder.FetchProfileItem.UID);
                f.fetch(msgs, fp);
                List<Map<String, Object>> items = new ArrayList<>();
                for (int i = msgs.length - 1; i >= 0; i--) {
                    Message m = msgs[i];
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("uid", uf.getUID(m));
                    x.put("from", who(m.getFrom()));
                    x.put("to", who(m.getRecipients(Message.RecipientType.TO)));
                    x.put("subject", m.getSubject() == null ? "(no subject)" : m.getSubject());
                    Date d = m.getSentDate() != null ? m.getSentDate() : m.getReceivedDate();
                    x.put("date", d == null ? null : d.toInstant().toString());
                    x.put("seen", m.isSet(Flags.Flag.SEEN));
                    x.put("flagged", m.isSet(Flags.Flag.FLAGGED));
                    x.put("attachments", m.isMimeType("multipart/mixed"));
                    items.add(x);
                }
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("folder", f.getFullName());
                out.put("total", total);
                out.put("page", page);
                out.put("pages", searching ? 1 : Math.max(1, (total + PAGE - 1) / PAGE));
                out.put("unread", Math.max(0, f.getUnreadMessageCount()));
                out.put("items", items);
                return out;
            } finally {
                close(f);
            }
        } catch (MessagingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not read the mail: " + short200(e.getMessage()));
        }
    }

    static String who(Address[] a) {
        if (a == null || a.length == 0) return "";
        List<String> out = new ArrayList<>();
        for (Address x : a) {
            if (x instanceof InternetAddress ia) out.add(ia.getPersonal() != null && !ia.getPersonal().isBlank()
                    ? ia.getPersonal() + " <" + ia.getAddress() + ">" : ia.getAddress());
            else out.add(x.toString());
        }
        return String.join(", ", out);
    }

    // ------------------------------------------------------------------ one message

    /** Parts of a message, in a fixed order, so an attachment is found again by its number. */
    private static final class Parts {
        String text, html;
        final List<Part> attachments = new ArrayList<>();
        final Map<String, Part> inline = new LinkedHashMap<>();
    }

    private static void walk(Part p, Parts out) throws Exception {
        String disp = p.getDisposition();
        String file = p.getFileName();
        if (p.isMimeType("multipart/*")) {
            Multipart mp = (Multipart) p.getContent();
            for (int i = 0; i < mp.getCount(); i++) walk(mp.getBodyPart(i), out);
            return;
        }
        boolean attached = Part.ATTACHMENT.equalsIgnoreCase(disp) || (file != null && !file.isBlank());
        if (!attached && p.isMimeType("text/plain") && out.text == null) { out.text = String.valueOf(p.getContent()); return; }
        if (!attached && p.isMimeType("text/html") && out.html == null) { out.html = String.valueOf(p.getContent()); return; }
        String[] cid = p instanceof MimePart mp2 ? mp2.getHeader("Content-ID") : null;
        if (p.isMimeType("image/*") && cid != null && cid.length > 0 && !Part.ATTACHMENT.equalsIgnoreCase(disp)) {
            out.inline.put(cid[0].replaceAll("[<>]", "").trim(), p);
            return;
        }
        if (attached || !p.isMimeType("text/*")) out.attachments.add(p);
    }

    private static byte[] bytes(Part p, long max) throws Exception {
        try (InputStream in = p.getInputStream(); ByteArrayOutputStream b = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > max) return null;
                b.write(buf, 0, n);
            }
            return b.toByteArray();
        }
    }

    private static String baseType(Part p) throws MessagingException {
        String t = p.getContentType();
        if (t == null) return "application/octet-stream";
        int semi = t.indexOf(';');
        return (semi < 0 ? t : t.substring(0, semi)).trim().toLowerCase(Locale.ROOT);
    }

    private static String fileName(Part p, int i) throws MessagingException {
        String n = p.getFileName();
        try { if (n != null) n = MimeUtility.decodeText(n); } catch (Exception ignored) { }
        if (n == null || n.isBlank()) n = p.isMimeType("message/rfc822") ? "attached-email.eml" : "attachment-" + (i + 1);
        return n.replaceAll("[\\\\/:*?\"<>|\\r\\n]+", "_");
    }

    private static Message byUid(Folder f, long uid) throws MessagingException {
        Message m = ((UIDFolder) f).getMessageByUID(uid);
        if (m == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That email is not there any more");
        return m;
    }

    public Map<String, Object> read(Mailbox mb, String folderName, long uid, boolean images) {
        try (Store s = open(mb)) {
            Folder f = folder(s, folderName);
            f.open(Folder.READ_WRITE);
            try {
                Message m = byUid(f, uid);
                Parts parts = new Parts();
                walk(m, parts);
                if (!m.isSet(Flags.Flag.SEEN)) m.setFlag(Flags.Flag.SEEN, true);
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("uid", uid);
                out.put("folder", f.getFullName());
                out.put("subject", m.getSubject() == null ? "(no subject)" : m.getSubject());
                out.put("from", who(m.getFrom()));
                out.put("fromAddress", m.getFrom() != null && m.getFrom().length > 0 && m.getFrom()[0] instanceof InternetAddress ia ? ia.getAddress() : "");
                out.put("replyTo", who(m.getReplyTo()));
                out.put("to", who(m.getRecipients(Message.RecipientType.TO)));
                out.put("cc", who(m.getRecipients(Message.RecipientType.CC)));
                Date d = m.getSentDate() != null ? m.getSentDate() : m.getReceivedDate();
                out.put("date", d == null ? null : d.toInstant().toString());
                String[] mid = m.getHeader("Message-ID"), refs = m.getHeader("References");
                out.put("messageId", mid == null ? "" : mid[0]);
                out.put("references", refs == null ? "" : refs[0]);
                out.put("text", parts.text == null ? "" : parts.text);
                boolean remote = false;
                if (parts.html != null) {
                    Clean c = clean(parts.html, parts.inline, images);
                    out.put("html", c.html);
                    remote = c.blockedRemote;
                } else {
                    out.put("html", "");
                }
                out.put("remoteImagesBlocked", remote);
                List<Map<String, Object>> att = new ArrayList<>();
                for (int i = 0; i < parts.attachments.size(); i++) {
                    Part p = parts.attachments.get(i);
                    att.add(Map.of("index", i, "name", fileName(p, i), "type", baseType(p), "size", Math.max(0, p.getSize())));
                }
                out.put("attachments", att);
                return out;
            } finally {
                close(f);
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not open the email: " + short200(e.getMessage()));
        }
    }

    record Clean(String html, boolean blockedRemote) {}

    /**
     * Email HTML made safe to show: no scripts, forms, frames or event handlers; pictures sent inside the email are
     * shown; pictures from the internet (often used to track opening) only when the reader asks; links open in a new tab.
     */
    static Clean clean(String html, Map<String, Part> inline, boolean images) {
        Safelist safe = Safelist.relaxed()
                .addTags("span", "font", "center", "hr", "div", "section", "header", "footer", "small", "big")
                .addAttributes(":all", "style", "align", "valign", "bgcolor", "color", "width", "height", "border", "dir", "class")
                .addAttributes("table", "cellpadding", "cellspacing")
                .addAttributes("font", "face", "size")
                .addProtocols("img", "src", "http", "https", "cid", "data")
                .preserveRelativeLinks(false);
        String cleaned = Jsoup.clean(html, "https://invalid.example/", safe, new Document.OutputSettings().prettyPrint(false));
        Document doc = Jsoup.parseBodyFragment(cleaned);
        boolean blocked = false;
        for (Element img : doc.select("img[src]")) {
            String src = img.attr("src").trim();
            String low = src.toLowerCase(Locale.ROOT);
            if (low.startsWith("cid:")) {
                Part p = inline.get(src.substring(4).trim());
                String data = null;
                try {
                    if (p != null) {
                        byte[] b = bytes(p, INLINE_IMAGE_MAX);
                        if (b != null) data = "data:" + baseType(p) + ";base64," + Base64.getEncoder().encodeToString(b);
                    }
                } catch (Exception ignored) { }
                if (data == null) img.remove(); else img.attr("src", data);
            } else if ((low.startsWith("http:") || low.startsWith("https:")) && !images) {
                img.removeAttr("src");
                img.attr("alt", img.hasAttr("alt") && !img.attr("alt").isBlank() ? img.attr("alt") : "[picture]");
                blocked = true;
            }
        }
        if (!images) for (Element e : doc.select("[style]")) {
            String st = e.attr("style");
            if (st.toLowerCase(Locale.ROOT).contains("url(")) { e.attr("style", st.replaceAll("(?i)url\\([^)]*\\)", "none")); blocked = true; }
        }
        for (Element a : doc.select("a[href]")) {
            a.attr("target", "_blank");
            a.attr("rel", "noopener noreferrer nofollow");
        }
        return new Clean(doc.body().html(), blocked);
    }

    public record File(String name, String type, byte[] bytes) {}

    public File attachment(Mailbox mb, String folderName, long uid, int index) {
        try (Store s = open(mb)) {
            Folder f = folder(s, folderName);
            f.open(Folder.READ_ONLY);
            try {
                Parts parts = new Parts();
                walk(byUid(f, uid), parts);
                if (index < 0 || index >= parts.attachments.size()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That attachment is not there");
                Part p = parts.attachments.get(index);
                byte[] b = bytes(p, 40_000_000);
                if (b == null) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The attachment is too big to open here: open it in Roundcube");
                return new File(fileName(p, index), baseType(p), b);
            } finally {
                close(f);
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not open the attachment: " + short200(e.getMessage()));
        }
    }

    // ------------------------------------------------------------------ changing messages

    public void setFlag(Mailbox mb, String folderName, long uid, String flag, boolean on) {
        Flags.Flag fl = switch (flag) {
            case "seen" -> Flags.Flag.SEEN;
            case "flagged" -> Flags.Flag.FLAGGED;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown flag");
        };
        try (Store s = open(mb)) {
            Folder f = folder(s, folderName);
            f.open(Folder.READ_WRITE);
            try { byUid(f, uid).setFlag(fl, on); } finally { close(f); }
        } catch (MessagingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not change the email: " + short200(e.getMessage()));
        }
    }

    /** Into Trash (as in Roundcube); deleting from Trash itself removes it for good. */
    public String delete(Mailbox mb, String folderName, long uid) {
        try (Store s = open(mb)) {
            Folder f = folder(s, folderName);
            Folder trash = special(s, "trash");
            f.open(Folder.READ_WRITE);
            try {
                Message m = byUid(f, uid);
                boolean inTrash = trash != null && trash.getFullName().equals(f.getFullName());
                if (trash != null && !inTrash) f.copyMessages(new Message[]{m}, trash);
                m.setFlag(Flags.Flag.DELETED, true);
                f.expunge();
                return trash != null && !inTrash ? "Moved to " + label(trash) : "Deleted";
            } finally {
                close(f);
            }
        } catch (MessagingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not delete the email: " + short200(e.getMessage()));
        }
    }

    public String move(Mailbox mb, String folderName, long uid, String toFolder) {
        try (Store s = open(mb)) {
            Folder f = folder(s, folderName), to = folder(s, toFolder);
            if (f.getFullName().equals(to.getFullName())) return "Already in " + label(to);
            f.open(Folder.READ_WRITE);
            try {
                Message m = byUid(f, uid);
                f.copyMessages(new Message[]{m}, to);
                m.setFlag(Flags.Flag.DELETED, true);
                f.expunge();
                return "Moved to " + label(to);
            } finally {
                close(f);
            }
        } catch (MessagingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not move the email: " + short200(e.getMessage()));
        }
    }

    // ------------------------------------------------------------------ sending

    public record Outgoing(String to, String cc, String bcc, String subject, String text, String inReplyTo, String references,
                           List<EmailService.Attachment> attachments) {}

    static InternetAddress[] addresses(String list, String what) {
        if (list == null || list.isBlank()) return new InternetAddress[0];
        try {
            InternetAddress[] a = InternetAddress.parse(list.replace(';', ','), false);
            for (InternetAddress x : a) {
                x.validate();
                if (!EmailService.validAddress(x.getAddress())) throw new AddressException(x.getAddress());
            }
            return a;
        } catch (AddressException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check the " + what + " addresses: " + short200(e.getMessage()));
        }
    }

    /** Sends from the mailbox (signed in as it) and keeps a copy in its Sent folder, as Roundcube does. */
    public String send(Mailbox mb, String fromName, Outgoing o) {
        InternetAddress[] to = addresses(o.to(), "To"), cc = addresses(o.cc(), "Cc"), bcc = addresses(o.bcc(), "Bcc");
        if (to.length + cc.length + bcc.length == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add at least one address to send to");
        if (to.length + cc.length + bcc.length > 50) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Send to 50 people at most at a time");
        String password = crypto.decrypt(mb.getPasswordEnc());
        Session session = session();
        try {
            MimeMessage msg = new MimeMessage(session);
            msg.setFrom(new InternetAddress(mb.getAddress(), fromName == null || fromName.isBlank() ? mb.getAddress() : fromName, "UTF-8"));
            if (to.length > 0) msg.setRecipients(Message.RecipientType.TO, to);
            if (cc.length > 0) msg.setRecipients(Message.RecipientType.CC, cc);
            if (bcc.length > 0) msg.setRecipients(Message.RecipientType.BCC, bcc);
            msg.setSubject(o.subject() == null || o.subject().isBlank() ? "(no subject)" : o.subject().trim(), "UTF-8");
            msg.setSentDate(new Date());
            if (o.inReplyTo() != null && !o.inReplyTo().isBlank()) {
                msg.setHeader("In-Reply-To", o.inReplyTo().trim());
                String refs = ((o.references() == null ? "" : o.references().trim()) + " " + o.inReplyTo().trim()).trim();
                msg.setHeader("References", refs.length() > 900 ? refs.substring(refs.length() - 900) : refs);
            }
            String text = o.text() == null ? "" : o.text();
            if (o.attachments() == null || o.attachments().isEmpty()) {
                msg.setText(text, "UTF-8");
            } else {
                MimeMultipart mp = new MimeMultipart("mixed");
                MimeBodyPart body = new MimeBodyPart();
                body.setText(text, "UTF-8");
                mp.addBodyPart(body);
                for (EmailService.Attachment a : o.attachments()) {
                    MimeBodyPart att = new MimeBodyPart();
                    att.setDataHandler(new jakarta.activation.DataHandler(new jakarta.mail.util.ByteArrayDataSource(a.bytes(),
                            a.contentType() == null ? "application/octet-stream" : a.contentType())));
                    att.setFileName(MimeUtility.encodeText(a.fileName(), "UTF-8", null));
                    att.setDisposition(Part.ATTACHMENT);
                    mp.addBodyPart(att);
                }
                msg.setContent(mp);
            }
            msg.saveChanges();
            try (Transport t = session.getTransport("smtp")) {
                t.connect(connectHost, smtpPort, mb.getAddress(), password);
                t.sendMessage(msg, msg.getAllRecipients());
            }
            // a copy in Sent (not fatal if the server has no Sent folder)
            try (Store s = open(mb.getAddress(), password)) {
                Folder sent = special(s, "sent");
                if (sent != null) {
                    msg.setFlag(Flags.Flag.SEEN, true);
                    sent.appendMessages(new Message[]{msg});
                }
            } catch (Exception ignored) { }
            return msg.getMessageID();
        } catch (ResponseStatusException e) {
            throw e;
        } catch (AuthenticationFailedException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The mail server refused the mailbox password: ask an admin to update it");
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The email was not sent: " + short200(e.getMessage()));
        }
    }

    // ------------------------------------------------------------------ new mail (MailPollJob)

    public record Newest(long uidValidity, long lastUid, int unread, List<Map<String, Object>> fresh) {}

    /** The inbox's newest mail after a UID (at most 5, newest first), its unread count and its UID validity. */
    Newest newest(Mailbox mb, Long afterUid, Long knownValidity) throws MessagingException {
        try (Store s = open(mb)) {
            Folder f = s.getFolder("INBOX");
            f.open(Folder.READ_ONLY);
            try {
                UIDFolder uf = (UIDFolder) f;
                long validity = uf.getUIDValidity();
                int count = f.getMessageCount();
                long last = count == 0 ? 0 : uf.getUID(f.getMessage(count));
                int unread = Math.max(0, f.getUnreadMessageCount());
                List<Map<String, Object>> fresh = new ArrayList<>();
                if (afterUid != null && knownValidity != null && knownValidity == validity && last > afterUid) {
                    Message[] msgs = uf.getMessagesByUID(afterUid + 1, UIDFolder.LASTUID);
                    FetchProfile fp = new FetchProfile();
                    fp.add(FetchProfile.Item.ENVELOPE);
                    fp.add(FetchProfile.Item.FLAGS);
                    fp.add(UIDFolder.FetchProfileItem.UID);
                    f.fetch(msgs, fp);
                    for (int i = msgs.length - 1; i >= 0 && fresh.size() < 5; i--) {
                        Message m = msgs[i];
                        long uid = uf.getUID(m);
                        if (uid <= afterUid || m.isSet(Flags.Flag.SEEN)) continue;
                        fresh.add(Map.of("uid", uid, "from", who(m.getFrom()), "subject", m.getSubject() == null ? "(no subject)" : m.getSubject()));
                    }
                }
                return new Newest(validity, last, unread, fresh);
            } finally {
                close(f);
            }
        }
    }
}
