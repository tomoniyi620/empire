package com.empire.investments.broadcast;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Twice a day (morning, and the evening when the moon is looked for), while an Eid or Eid-el-Maulud date is still an
 * estimate, reads Nigerian news for the announced date and updates the holiday.
 */
@Component
public class EidNewsJob {

    private static final Logger log = LoggerFactory.getLogger(EidNewsJob.class);
    private final BroadcastService service;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build();

    public EidNewsJob(BroadcastService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 30 7,20 * * *", zone = "Africa/Lagos")
    public void run() {
        try {
            if (!service.waitingForMoon()) return;
            List<EidNews.Item> items = new ArrayList<>();
            for (Map.Entry<String, String> f : EidNews.FEEDS.entrySet()) {
                try {
                    HttpRequest req = HttpRequest.newBuilder(URI.create(f.getValue())).timeout(Duration.ofSeconds(30))
                            .header("User-Agent", "Mozilla/5.0 (compatible; NewsReader/1.0)").header("Accept", "application/rss+xml, application/xml, text/xml").GET().build();
                    HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
                    if (r.statusCode() == 200) items.addAll(EidNews.parse(r.body(), f.getKey()));
                } catch (Exception e) {
                    log.debug("Eid news: {} not read: {}", f.getKey(), e.getMessage());
                }
            }
            int n = service.applyNews(items);
            if (n > 0) log.info("Eid news: {} holiday date(s) updated from {} stories", n, items.size());
        } catch (Exception e) {
            log.warn("Eid news check failed: {}", e.getMessage());
        }
    }
}
