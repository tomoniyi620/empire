package com.empire.investments.bankcharges;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/** Charges new transfers every hour and when the server starts; the statement reminder goes out at 9 (Lagos). */
@Component
public class BankChargeJob {

    private static final Logger log = LoggerFactory.getLogger(BankChargeJob.class);
    private final BankChargeService service;

    public BankChargeJob(BankChargeService service) { this.service = service; }

    @Scheduled(cron = "0 15 * * * *", zone = "Africa/Lagos")
    public void hourly() { run(false); }

    @Scheduled(cron = "0 5 9 * * *", zone = "Africa/Lagos")
    public void morning() { run(true); }

    @EventListener(ApplicationReadyEvent.class)
    public void onStart() { run(false); }

    void run(boolean remind) {
        try {
            service.sync();
            if (remind) service.remind(LocalDate.now(BankChargeService.LAGOS));
        } catch (Exception e) {
            log.warn("Bank charges job failed: {}", e.toString());
        }
    }
}
