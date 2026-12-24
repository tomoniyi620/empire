package com.empire.investments.talk;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes walkie-talkie messages older than 90 days, every night and when the app starts. */
@Component
public class TalkPurgeJob {

    private final TalkService talk;

    public TalkPurgeJob(TalkService talk) {
        this.talk = talk;
    }

    @Scheduled(cron = "0 15 3 * * *", zone = "Africa/Lagos")
    public void nightly() {
        talk.purge();
    }

    /** Every minute: technicians' messages nobody has listened to in 5 minutes go to Sales too. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 90_000)
    public void escalate() {
        try { talk.escalate(); } catch (RuntimeException ignored) { /* next minute */ }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void atStart() {
        try { talk.purge(); } catch (RuntimeException ignored) { /* tried again tonight */ }
    }
}
