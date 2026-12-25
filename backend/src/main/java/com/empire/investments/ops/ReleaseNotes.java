package com.empire.investments.ops;

import com.empire.investments.notify.Notifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;
import java.util.List;

/**
 * What changed in each update (resources/release-notes.json, newest first). The first time a new version starts,
 * every admin is told it is live (once per version); staff and admins can read all the notes on "What's new".
 */
@RestController
@Order(100)
public class ReleaseNotes implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(ReleaseNotes.class);

    private final JdbcTemplate jdbc;
    private final Notifier notifier;
    private final ObjectMapper mapper;

    public ReleaseNotes(JdbcTemplate jdbc, Notifier notifier, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.notifier = notifier;
        this.mapper = mapper;
    }

    JsonNode notes() {
        try (InputStream in = ReleaseNotes.class.getClassLoader().getResourceAsStream("release-notes.json")) {
            return in == null ? mapper.createArrayNode() : mapper.readTree(in);
        } catch (Exception e) {
            return mapper.createArrayNode();
        }
    }

    @GetMapping("/api/ops/release-notes")
    public JsonNode list() { return notes(); }

    @Override
    public void run(ApplicationArguments args) {
        try {
            JsonNode latest = notes().path(0);
            String version = latest.path("version").asText("");
            if (version.isEmpty()) return;
            String name = "release-" + version;
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            var admins = notifier.staffOf(List.of(), true);
            StringBuilder body = new StringBuilder();
            for (JsonNode n : latest.path("notes")) body.append(body.length() == 0 ? "" : " • ").append(n.asText());
            notifier.send(admins, null, "Update live: " + latest.path("title").asText("new version"), body.toString(), "/staff/whats-new/");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, admins.size());
            log.info("Release {}: told {} admins it is live", version, admins.size());
        } catch (Exception e) {
            log.warn("Could not send the release notice: {}", e.toString());
        }
    }
}
