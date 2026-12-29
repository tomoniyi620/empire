package com.empire.investments.mail;

import com.empire.investments.notify.Notifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

/**
 * Every 2 minutes: each mailbox's inbox is checked for new mail, and the staff it belongs to get an app notice
 * (and a phone notification) for each new email, at most 5 at a time. The first check of a mailbox only notes
 * where its inbox is, so adding a mailbox never sends a flood of notices for old mail.
 */
@Component
public class MailPollJob {

    private static final Logger log = LoggerFactory.getLogger(MailPollJob.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final MailboxRepository boxes;
    private final MailService mail;
    private final Notifier notifier;

    public MailPollJob(MailboxRepository boxes, MailService mail, Notifier notifier) {
        this.boxes = boxes;
        this.mail = mail;
        this.notifier = notifier;
    }

    @Scheduled(fixedDelay = 120_000, initialDelay = 60_000)
    public void check() {
        for (Mailbox mb : boxes.findAll()) {
            if (!mb.isActive() || mb.getUsers().isEmpty()) continue;
            checkOne(mb);
        }
    }

    void checkOne(Mailbox mb) {
        MailService.Newest n = null;
        try {
            n = mail.newest(mb, mb.getLastSeenUid(), mb.getUidValidity());
            mb.setUidValidity(n.uidValidity());
            mb.setLastSeenUid(n.lastUid());
            mb.setUnreadInbox(n.unread());
            mb.setLastError(null);
        } catch (Exception e) {
            mb.setLastError(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            log.warn("Mailbox {}: could not check for new mail: {}", mb.getAddress(), e.toString());
        }
        mb.setLastCheckAt(LocalDateTime.now(LAGOS));
        boxes.save(mb);
        // told after the unread count is saved, so opening the app on the notice shows the new count
        if (n != null)
            for (Map<String, Object> m : n.fresh()) {
                String subject = String.valueOf(m.get("subject")), from = String.valueOf(m.get("from"));
                String body = (from + ": " + subject);
                notifier.send(mb.getUsers(), null, "New email to " + (mb.getLabel() == null || mb.getLabel().isBlank() ? mb.getAddress() : mb.getLabel()),
                        body.length() > 480 ? body.substring(0, 480) : body, "/staff/email/?m=" + mb.getId() + "&uid=" + m.get("uid"));
            }
    }
}
