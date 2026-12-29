package com.empire.investments.mail;

import com.icegreen.greenmail.user.GreenMailUser;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetupTest;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Staff email against a local test mail server (test addresses only): send, list, read, clean HTML, attachments, delete, new-mail check. */
class MailServiceTest {

    GreenMail server;
    MailService mail;
    MailCrypto crypto;
    Mailbox sales, client;
    GreenMailUser clientUser;

    @TempDir Path dir;

    @BeforeEach
    void start() throws Exception {
        server = new GreenMail(ServerSetupTest.SMTPS_IMAPS);
        server.start();
        server.setUser("sales@example.com", "sales@example.com", "pw-sales");
        clientUser = server.setUser("client@example.com", "client@example.com", "pw-client");
        crypto = new MailCrypto(dir.resolve("mail.key").toString());
        mail = new MailService(crypto, "127.0.0.1", ServerSetupTest.IMAPS.getPort(), ServerSetupTest.SMTPS.getPort(), true, "*", "", "");
        sales = box("sales@example.com", "pw-sales");
        client = box("client@example.com", "pw-client");
        for (Mailbox b : List.of(sales, client)) try (Store s = mail.open(b)) {
            for (String f : List.of("Sent", "Trash")) if (!s.getFolder(f).exists()) s.getFolder(f).create(Folder.HOLDS_MESSAGES);
        }
    }

    @AfterEach
    void stop() { server.stop(); }

    Mailbox box(String address, String pw) {
        Mailbox b = new Mailbox();
        b.setAddress(address);
        b.setPasswordEnc(crypto.encrypt(pw));
        return b;
    }

    @Test
    void passwordIsKeptEncrypted() {
        String enc = crypto.encrypt("secret-1");
        assertNotEquals("secret-1", enc);
        assertFalse(enc.contains("secret"));
        assertEquals("secret-1", crypto.decrypt(enc));
        assertNotEquals(enc, crypto.encrypt("secret-1"), "a fresh IV every time");
    }

    @Test
    void wrongPasswordIsRefused() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> mail.check("sales@example.com", "wrong"));
        assertEquals(400, e.getStatusCode().value());
        assertDoesNotThrow(() -> mail.check("sales@example.com", "pw-sales"));
    }

    @Test
    void sendListReadAttachmentAndSentCopy() {
        byte[] pdf = "%PDF-1.4 test".getBytes(StandardCharsets.US_ASCII);
        mail.send(sales, "Empire Sales", new MailService.Outgoing("client@example.com", "", "", "Your quotation QT-0001",
                "Hello,\n\nPlease find the quote attached.", null, null,
                List.of(new EmailService.Attachment("Quote QT-0001.pdf", pdf, "application/pdf"))));
        assertTrue(server.waitForIncomingEmail(5000, 1));

        Map<String, Object> list = mail.list(client, "INBOX", 0, null);
        @SuppressWarnings("unchecked") List<Map<String, Object>> items = (List<Map<String, Object>>) list.get("items");
        assertEquals(1, items.size());
        Map<String, Object> it = items.get(0);
        assertEquals("Your quotation QT-0001", it.get("subject"));
        assertEquals(false, it.get("seen"));
        assertEquals(true, it.get("attachments"));
        assertTrue(String.valueOf(it.get("from")).contains("Empire Sales <sales@example.com>"));
        assertEquals(1, list.get("unread"));

        long uid = ((Number) it.get("uid")).longValue();
        Map<String, Object> m = mail.read(client, "INBOX", uid, false);
        assertTrue(String.valueOf(m.get("text")).contains("Please find the quote attached."));
        @SuppressWarnings("unchecked") List<Map<String, Object>> att = (List<Map<String, Object>>) m.get("attachments");
        assertEquals(1, att.size());
        assertEquals("Quote QT-0001.pdf", att.get(0).get("name"));
        assertArrayEquals(pdf, mail.attachment(client, "INBOX", uid, 0).bytes());
        assertEquals(0, mail.list(client, "INBOX", 0, null).get("unread"), "reading marks it read");

        Map<String, Object> sent = mail.list(sales, "Sent", 0, null);
        assertEquals(1, sent.get("total"), "a copy is kept in Sent, as Roundcube does");
    }

    @Test
    void replyCarriesThreadHeaders() throws Exception {
        mail.send(client, "Client", new MailService.Outgoing("sales@example.com", "", "", "Question", "Hi", null, null, List.of()));
        server.waitForIncomingEmail(5000, 1);
        long uid = first(sales);
        Map<String, Object> q = mail.read(sales, "INBOX", uid, false);
        String mid = String.valueOf(q.get("messageId"));
        mail.send(sales, "Sales", new MailService.Outgoing("client@example.com", "", "", "Re: Question", "Answer", mid, "", List.of()));
        server.waitForIncomingEmail(5000, 2);
        try (Store s = mail.open(client)) {
            Folder f = s.getFolder("INBOX");
            f.open(Folder.READ_ONLY);
            Message r = f.getMessage(f.getMessageCount());
            assertEquals(mid, r.getHeader("In-Reply-To")[0]);
            assertTrue(r.getHeader("References")[0].contains(mid));
            f.close(false);
        }
    }

    @Test
    void htmlIsCleanedAndPicturesHandled() throws Exception {
        MimeMessage msg = new MimeMessage(Session.getInstance(new Properties()));
        msg.setFrom("someone@example.com");
        msg.setRecipients(Message.RecipientType.TO, "client@example.com");
        msg.setSubject("Newsletter");
        MimeMultipart related = new MimeMultipart("related");
        MimeBodyPart html = new MimeBodyPart();
        html.setContent("<p onclick=\"steal()\">Hello <b>there</b></p><script>alert(1)</script>"
                + "<img src=\"https://tracker.example.com/open.gif\"><img src=\"cid:logo1\"><a href=\"https://example.com\">link</a>"
                + "<iframe src=\"https://example.com\"></iframe><form action=\"https://example.com\"><input name=\"pw\"></form>"
                + "<div style=\"background:url(https://tracker.example.com/bg.png)\">x</div>", "text/html; charset=UTF-8");
        related.addBodyPart(html);
        MimeBodyPart logo = new MimeBodyPart();
        logo.setContent(new byte[]{(byte) 0x89, 'P', 'N', 'G'}, "image/png");
        logo.setHeader("Content-ID", "<logo1>");
        logo.setDisposition(Part.INLINE);
        related.addBodyPart(logo);
        msg.setContent(related);
        clientUser.deliver(msg);

        long uid = first(client);
        Map<String, Object> m = mail.read(client, "INBOX", uid, false);
        String out = String.valueOf(m.get("html"));
        assertFalse(out.contains("<script"), out);
        assertFalse(out.contains("onclick"), out);
        assertFalse(out.contains("<iframe"), out);
        assertFalse(out.contains("<form") || out.contains("<input"), out);
        assertFalse(out.contains("tracker.example.com"), "internet pictures hidden until asked: " + out);
        assertTrue(out.contains("data:image/png;base64,"), "the picture sent inside the email is shown: " + out);
        assertTrue(out.contains("target=\"_blank\"") && out.contains("noopener"), out);
        assertEquals(true, m.get("remoteImagesBlocked"));
        @SuppressWarnings("unchecked") List<Object> att = (List<Object>) m.get("attachments");
        assertTrue(att.isEmpty(), "an inline picture is not listed as an attachment");

        String shown = String.valueOf(mail.read(client, "INBOX", uid, true).get("html"));
        assertTrue(shown.contains("https://tracker.example.com/open.gif"), "shown when the reader asks");
        assertFalse(shown.contains("<script"));
    }

    @Test
    void deleteGoesToTrashThenForGood() {
        mail.send(sales, "Sales", new MailService.Outgoing("client@example.com", "", "", "Delete me", "x", null, null, List.of()));
        server.waitForIncomingEmail(5000, 1);
        long uid = first(client);
        assertEquals("Moved to Trash", mail.delete(client, "INBOX", uid));
        assertEquals(0, mail.list(client, "INBOX", 0, null).get("total"));
        Map<String, Object> trash = mail.list(client, "Trash", 0, null);
        assertEquals(1, trash.get("total"));
        @SuppressWarnings("unchecked") long tuid = ((Number) ((List<Map<String, Object>>) trash.get("items")).get(0).get("uid")).longValue();
        assertEquals("Deleted", mail.delete(client, "Trash", tuid));
        assertEquals(0, mail.list(client, "Trash", 0, null).get("total"));
    }

    @Test
    void newMailCheckAnnouncesOnlyNewOnes() throws Exception {
        mail.send(sales, "Sales", new MailService.Outgoing("client@example.com", "", "", "Old one", "x", null, null, List.of()));
        server.waitForIncomingEmail(5000, 1);
        MailService.Newest first = mail.newest(client, null, null);
        assertTrue(first.fresh().isEmpty(), "the first check only notes where the inbox is");
        mail.send(sales, "Sales", new MailService.Outgoing("client@example.com", "", "", "Brand new", "x", null, null, List.of()));
        server.waitForIncomingEmail(5000, 2);
        MailService.Newest next = mail.newest(client, first.lastUid(), first.uidValidity());
        assertEquals(1, next.fresh().size());
        assertEquals("Brand new", next.fresh().get(0).get("subject"));
        assertEquals(2, next.unread());
        assertTrue(mail.newest(client, next.lastUid(), next.uidValidity()).fresh().isEmpty(), "never announced twice");
    }

    @Test
    void badAddressesAreRefused() {
        assertThrows(ResponseStatusException.class, () -> mail.send(sales, "Sales",
                new MailService.Outgoing("not an address", "", "", "x", "x", null, null, List.of())));
        assertThrows(ResponseStatusException.class, () -> mail.send(sales, "Sales",
                new MailService.Outgoing("", "", "", "x", "x", null, null, List.of())));
    }

    long first(Mailbox b) {
        @SuppressWarnings("unchecked") List<Map<String, Object>> items = (List<Map<String, Object>>) mail.list(b, "INBOX", 0, null).get("items");
        return ((Number) items.get(0).get("uid")).longValue();
    }
}
