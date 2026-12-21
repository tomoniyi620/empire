package com.empire.investments.shutdown;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every 15 minutes: reads the replies of boxes waiting for one and, with automatic sending on, sends the codes due. */
@Component
public class ShutdownJob {

    private static final Logger log = LoggerFactory.getLogger(ShutdownJob.class);
    private final ShutdownService service;

    public ShutdownJob(ShutdownService service) { this.service = service; }

    @Scheduled(cron = "0 */15 * * * *", zone = "Africa/Lagos")
    public void run() {
        try {
            java.util.Map<String, Object> r = service.sync();
            if (r.values().stream().anyMatch(v -> v instanceof Number n ? n.intValue() > 0 : v != null && !(v instanceof Number)))
                log.info("Shutdown boxes job: {}", r);
        } catch (Exception e) {
            log.warn("Shutdown boxes job failed: {}", e.toString());
        }
    }
}
