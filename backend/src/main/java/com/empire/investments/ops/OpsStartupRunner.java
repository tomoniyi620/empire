package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.List;

/**
 * Runs once at start-up:
 * 1. Makes sure users.role and users.department are plain text columns, so the new
 *    STAFF role and departments can be saved (Hibernate may have created role as a MySQL ENUM).
 * 2. Loads the current workbook data (ops/ops-seed.json) the first time the staff app starts.
 */
@Component
public class OpsStartupRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OpsStartupRunner.class);

    private final JdbcTemplate jdbc;
    private final OpsRecordRepository repo;
    private final OpsService service;
    private final ObjectMapper mapper;
    private final OpsSchema schema;

    public OpsStartupRunner(JdbcTemplate jdbc, OpsRecordRepository repo, OpsService service, ObjectMapper mapper,
                            OpsSchema schema) {
        this.schema = schema;
        this.jdbc = jdbc;
        this.repo = repo;
        this.service = service;
        this.mapper = mapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        widenEnumColumn("role", "VARCHAR(20) NOT NULL");
        widenEnumColumn("department", "VARCHAR(20) NULL");
        try (InputStream in = new ClassPathResource("ops/ops-seed.json").getInputStream()) {
            JsonNode seed = mapper.readTree(in);
            if (repo.count() == 0) {
                int n = service.importSeed(seed, "workbook-import");
                log.info("Staff app: imported {} rows from the operations workbook", n);
            } else {
                // A tab added in a later version (e.g. Payroll) gets the workbook rows once,
                // while it is still empty. Tabs that already have rows are never touched.
                com.fasterxml.jackson.databind.node.ObjectNode newTabs = mapper.createObjectNode();
                seed.fields().forEachRemaining(e -> {
                    if (e.getValue().size() > 0 && repo.findBySheetOrderByRowNoAsc(e.getKey()).isEmpty()
                            && NEW_TABS.contains(e.getKey())) newTabs.set(e.getKey(), e.getValue());
                });
                if (newTabs.size() > 0) {
                    int n = service.importSeed(newTabs, "workbook-import");
                    log.info("Staff app: imported {} rows into new tabs {}", n, newTabs.fieldNames());
                }
                for (java.util.Map.Entry<String, String> m : MERGE_ONCE.entrySet())
                    mergeOnce(m.getKey(), m.getValue(), seed);
            }
        } catch (Exception e) {
            log.error("Staff app: could not import workbook data", e);
        }
        importAutoWorkbookOnce();
        importLegalRegisterOnce();
        autoPartiesOnce();
        autoEmailOnce();
        cashFlierOnce();
        yakubuSpellingOnce();
        missionVisionOnce();
        companyPictureOnce();
        constructionPictureOnce();
    }

    /** The Construction page shows a copy of the Company page's buildings (Shelter) photo (once; changeable in Site Settings). */
    private void constructionPictureOnce() {
        String name = "construction-picture-2026-12-13";
        try {
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = jdbc.update("UPDATE site_content SET value = '/images/construction-buildings.webp' " +
                    "WHERE section = 'images' AND content_key = 'construction_page'");
            // the Automobile page had no picture: use the Company page's car photo (a picture set in Site Settings is kept)
            n += jdbc.update("UPDATE site_content SET value = '/images/automobile-cars.webp' " +
                    "WHERE section = 'images' AND content_key = 'automobile_page' AND (value IS NULL OR TRIM(value) = '')");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Website: Construction page picture set to the buildings photo ({} rows)", n);
        } catch (Exception e) {
            log.error("Website: could not set the Construction page picture", e);
        }
    }

    /** The homepage campaign uses the cash-only Own Your Power flier (once; a flier changed in Site Settings is kept). */
    private void cashFlierOnce() {
        String name = "campaign-cash-flier-2026-12-11";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            n += jdbc.update("UPDATE site_content SET value = ? WHERE section = 'campaign' AND content_key = 'flier_url' AND value = ?",
                    "/portal-docs/Own_Your_Power_Flier_Cash.pdf", "/portal-docs/Own_Your_Power_Flier.pdf");
            n += jdbc.update("UPDATE site_content SET value = ? WHERE section = 'campaign' AND content_key = 'preview_url' AND value = ?",
                    "/portal-docs/Own_Your_Power_Flier_Cash_preview.jpg", "/portal-docs/Own_Your_Power_Flier_preview.webp");
            n += jdbc.update("UPDATE site_content SET value = ? WHERE section = 'campaign' AND content_key = 'text' AND value LIKE ?",
                    "Our solar and battery packages, supplied and installed, with one clear price on every package. Download the flier, or share it with family and friends.",
                    "Our solar and battery packages with cash prices and 12-month payment plans.%");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Website: campaign now uses the cash flier ({} settings changed)", n);
        } catch (Exception e) {
            log.error("Website: could not switch the campaign to the cash flier", e);
        }
    }

    /** The Automobile business's contact email moved to empireinvestmentsinternational@gmail.com (once). */
    private void autoEmailOnce() {
        String name = "auto-email-2026-12-11";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            var saved = repo.findBySheetAndRecordKey(OpsService.SETTINGS_SHEET, OpsService.SETTINGS_KEY);
            if (saved.isPresent()) {
                var data = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(saved.get().getDataJson());
                if (data.has("autoEmail")) {
                    data.put("autoEmail", "empireinvestmentsinternational@gmail.com");
                    saved.get().setDataJson(mapper.writeValueAsString(data));
                    repo.save(saved.get());
                    n = 1;
                }
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Staff app: Automobile contact email updated");
        } catch (Exception e) {
            log.error("Staff app: could not update the Automobile contact email", e);
        }
    }

    /** The About page's mission and vision as Empire set them on 2026-12-13 (energy, mobility and shelter). Paragraphs are split by blank lines. */
    static final String MISSION = "To empower people, businesses, and communities by delivering dependable energy solutions, accessible mobility, and quality shelter.\n\nThrough innovation, strategic investments, and excellence in execution, Empire International develops and delivers essential products, services, and infrastructure that improve quality of life, create economic opportunities, and build lasting value.\n\nOur mission is to make modern living more accessible, sustainable, connected, and prosperous.";
    static final String VISION = "To become a leading African and globally recognized enterprise transforming the future of energy, mobility, and shelter.\n\nWe envision a future where every home and business has access to reliable power, every individual has the opportunity to move freely and efficiently, and every community has access to safe, quality, and sustainable places to live and work.\n\nWe aspire to build an integrated ecosystem that drives development, creates opportunities, and leaves a lasting legacy for generations.";

    private void missionVisionOnce() {
        String name = "mission-vision-2026-12-13";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            for (String[] kv : new String[][]{{"mission", MISSION, "Mission Statement"}, {"vision", VISION, "Vision Statement"}}) {
                int u = jdbc.update("UPDATE site_content SET value = ? WHERE section = 'about' AND content_key = ?", kv[1], kv[0]);
                if (u == 0) u = jdbc.update("INSERT INTO site_content (section, content_key, value, content_type, label) VALUES ('about', ?, ?, 'TEXT', ?)",
                        kv[0], kv[1], kv[2]);
                n += u;
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Staff app: About page mission and vision updated ({} rows)", n);
        } catch (Exception e) {
            log.error("Staff app: could not update the mission and vision", e);
        }
    }

    /**
     * The About ("Company") photo redone on 2026-12-13: Empire International logo, "Powering Progress. Moving Possibilities.
     * Building Legacies." and Energy, Mobility, Shelter. Only replaces the old Empire Investments picture (or no picture),
     * so a photo uploaded later in Admin is never overwritten.
     */
    private void companyPictureOnce() {
        String name = "company-picture-2026-12-13";
        try {
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = jdbc.update("UPDATE site_content SET value = '/images/about-company.webp' WHERE section = 'about' AND content_key = 'image' " +
                    "AND (value IS NULL OR value = '' OR value LIKE '%/0829313c-9e95-40d3-8916-11f2c7afc105.webp')");
            // the WhatsApp greeting still said "Hello Empire Investments"
            n += jdbc.update("UPDATE site_content SET value = REPLACE(value, 'Empire%20Investments', 'Empire%20International') " +
                    "WHERE section = 'footer' AND content_key = 'whatsapp_url' AND INSTR(value, 'Empire%20Investments') > 0");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Staff app: Company page picture updated ({} rows)", n);
        } catch (Exception e) {
            log.error("Staff app: could not update the Company page picture", e);
        }
    }

    /**
     * "Yakubo" was a misspelling of "Yakubu" (a marketer's first name). The name is corrected wherever it is stored as a name:
     * every tab's rows, the name each login has in its portals, and the portal forms, documents and messages.
     * Usernames are left as they are, so nobody's sign-in changes.
     */
    private void yakubuSpellingOnce() {
        String name = "yakubu-spelling-2026-12-13";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            String[][] cols = {{"ops_records", "data_json"}, {"users", "party_name"}, {"users", "role_party_names"},
                    {"portal_submissions", "party_name"}, {"portal_submissions", "data_json"},
                    {"portal_documents", "party_name"}, {"portal_messages", "party_name"}};
            for (String[] c : cols) {
                try {
                    n += jdbc.update("UPDATE " + c[0] + " SET " + c[1] + " = REPLACE(" + c[1] + ", 'Yakubo', 'Yakubu') WHERE "
                            + c[1] + " LIKE BINARY '%Yakubo%'");
                } catch (Exception e) {
                    log.warn("Staff app: Yakubu spelling: skipped {}.{} ({})", c[0], c[1], e.getMessage());
                }
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Staff app: corrected Yakubo to Yakubu in {} rows", n);
        } catch (Exception e) {
            log.error("Staff app: could not correct the Yakubu spelling", e);
        }
    }

    /**
     * Automobile Customers, Vendors, Clients and Suppliers tabs: filled once from the names already in the
     * Automobile tabs (ops/auto-seed.json) while they are empty; and supplier and client payments recorded
     * before payment vouchers existed get their voucher numbers (PS- / PC- and the row number).
     */
    private void autoPartiesOnce() {
        String name = "auto-parties-2026-12-11";
        try (InputStream in = new ClassPathResource("ops/auto-seed.json").getInputStream()) {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            JsonNode seed = mapper.readTree(in);
            com.fasterxml.jackson.databind.node.ObjectNode parties = mapper.createObjectNode();
            for (String t : java.util.List.of("Auto_Customers", "Auto_Vendors", "Auto_Clients", "Auto_Suppliers"))
                if (seed.has(t) && repo.findBySheetOrderByRowNoAsc(t).isEmpty()) parties.set(t, seed.get(t));
            int n = parties.size() > 0 ? service.importSeed(parties, "auto-parties") : 0;
            int v = 0;
            for (String[] t : new String[][]{{"Auto_Supplier_Payments", "PS-"}, {"Auto_Client_Payments", "PC-"}}) {
                for (com.empire.investments.ops.OpsRecord r : repo.findBySheetOrderByRowNoAsc(t[0])) {
                    com.fasterxml.jackson.databind.node.ObjectNode data = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(r.getDataJson());
                    if (data.hasNonNull("voucher_no") && !data.get("voucher_no").asText().isBlank()) continue;
                    data.put("voucher_no", t[1] + String.format("%04d", r.getRowNo()));
                    r.setDataJson(mapper.writeValueAsString(data));
                    repo.save(r);
                    v++;
                }
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n + v);
            log.info("Staff app: Automobile parties added ({}), voucher numbers given ({})", n, v);
        } catch (java.io.FileNotFoundException e) {
            // no auto-seed.json in this build
        } catch (Exception e) {
            log.error("Staff app: could not add Automobile parties", e);
        }
    }

    /**
     * The Legal, HR and Compliance department starts with a register of Nigerian obligations
     * (ops/legal-seed.json), added once while the register is empty.
     */
    private void importLegalRegisterOnce() {
        String name = "legal-register-2026-12-11";
        try (InputStream in = new ClassPathResource("ops/legal-seed.json").getInputStream()) {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            if (repo.findBySheetOrderByRowNoAsc("Compliance_Register").isEmpty())
                n = service.importSeed(mapper.readTree(in), "compliance-starter-list");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Staff app: added {} obligations to the Compliance register", n);
        } catch (java.io.FileNotFoundException e) {
            // no legal-seed.json in this build
        } catch (Exception e) {
            log.error("Staff app: could not add the Compliance register", e);
        }
    }

    /**
     * The Automobile tabs get the Empire Auto workbook's rows (ops/auto-seed.json) once, while they
     * are all still empty. Recorded in ops_one_time_imports, so rows deleted later do not come back.
     */
    private void importAutoWorkbookOnce() {
        String name = "auto-workbook-2026-12-10";
        try (InputStream in = new ClassPathResource("ops/auto-seed.json").getInputStream()) {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            JsonNode seed = mapper.readTree(in);
            java.util.Iterator<String> it = seed.fieldNames();
            while (it.hasNext()) {
                if (!repo.findBySheetOrderByRowNoAsc(it.next()).isEmpty()) {
                    log.info("Staff app: Automobile tabs already have rows; workbook import skipped");
                    jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, 0, NOW())", name);
                    return;
                }
            }
            int n = service.importSeed(seed, "auto-workbook-import");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Staff app: imported {} rows from the Empire Auto workbook", n);
        } catch (java.io.FileNotFoundException e) {
            // no auto-seed.json in this build
        } catch (Exception e) {
            log.error("Staff app: could not import the Empire Auto workbook", e);
        }
    }

    /** Tabs added after the first release, filled from ops-seed.json while they are empty. */
    private static final java.util.Set<String> NEW_TABS = java.util.Set.of("Payroll");

    /**
     * One-time top-ups of a tab that already has rows: adds the workbook rows whose ID is not
     * in the app yet (existing rows are never changed). Each runs once, recorded in
     * ops_one_time_imports, so a row deleted in the app later does not come back.
     */
    private static final java.util.Map<String, String> MERGE_ONCE = java.util.Map.of(
            "loans-2026-12-10", "Loans");

    private void mergeOnce(String name, String sheet, JsonNode seed) {
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            String idKey = schema.idKey(sheet);
            JsonNode rows = seed.path(sheet);
            if (idKey == null || !rows.isArray()) return;
            int nextRow = repo.findBySheetOrderByRowNoAsc(sheet).stream()
                    .mapToInt(OpsRecord::getRowNo).max().orElse(0) + 1;
            com.fasterxml.jackson.databind.node.ArrayNode add = mapper.createArrayNode();
            List<String> skipped = new java.util.ArrayList<>();
            for (JsonNode rec : rows) {
                String key = rec.path(idKey).asText("");
                if (key.isEmpty()) continue;
                if (repo.findBySheetAndRecordKey(sheet, key).isPresent()) { skipped.add(key); continue; }
                com.fasterxml.jackson.databind.node.ObjectNode copy = rec.deepCopy();
                copy.put("_row", nextRow++);   // after the rows already in the app, in workbook order
                add.add(copy);
            }
            com.fasterxml.jackson.databind.node.ObjectNode one = mapper.createObjectNode();
            one.set(sheet, add);
            int n = add.size() > 0 ? service.importSeed(one, "workbook-import") : 0;
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Staff app: added {} workbook rows to {}; IDs already in the app, left as they are: {}",
                    n, sheet, skipped);
        } catch (Exception e) {
            log.error("Staff app: one-time import {} failed", name, e);
        }
    }

    private void widenEnumColumn(String column, String definition) {
        try {
            List<String> type = jdbc.queryForList(
                    "SELECT DATA_TYPE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                            "AND TABLE_NAME = 'users' AND COLUMN_NAME = ?", String.class, column);
            if (!type.isEmpty() && "enum".equalsIgnoreCase(type.get(0))) {
                jdbc.execute("ALTER TABLE users MODIFY COLUMN " + column + " " + definition);
                log.info("Staff app: changed users.{} from ENUM to {}", column, definition);
            }
        } catch (Exception e) {
            log.warn("Staff app: could not check users.{} column: {}", column, e.getMessage());
        }
    }
}
