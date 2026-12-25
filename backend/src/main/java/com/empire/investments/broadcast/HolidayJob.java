package com.empire.investments.broadcast;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every morning (and when the app starts): drafts greetings for holidays in the coming week and tells the admins. */
@Component
public class HolidayJob {

    private static final Logger log = LoggerFactory.getLogger(HolidayJob.class);
    private final BroadcastService service;

    public HolidayJob(BroadcastService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 0 8 * * *", zone = "Africa/Lagos")
    public void daily() {
        run();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void atStart() {
        run();
    }

    /** Every hour from 8 a.m.: approved messages whose send-on day has come (also catches a restart). */
    @Scheduled(cron = "0 0 8-21 * * *", zone = "Africa/Lagos")
    public void scheduled() {
        try {
            int n = service.sendScheduled();
            if (n > 0) log.info("Broadcasts: sent {} scheduled message(s)", n);
        } catch (Exception e) {
            log.warn("Scheduled broadcasts failed: {}", e.getMessage());
        }
    }

    void run() {
        try {
            int n = service.dailyCheck();
            if (n > 0) log.info("Holiday greetings: {} notice(s) to admins", n);
        } catch (Exception e) {
            log.warn("Holiday greeting check failed: {}", e.getMessage());
        }
    }
}
