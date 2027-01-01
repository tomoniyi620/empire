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
import java.util.Map;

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
    @org.springframework.beans.factory.annotation.Autowired
    private IdCounter idCounter;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private com.empire.investments.notify.Notifier notifier;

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
        scumlObligationsOnce();
        privateEntriesOnce();
        autoPartiesOnce();
        autoEmailOnce();
        cashFlierOnce();
        websiteEmailOnce();
        letterheadEmailOnce();
        testPortalNoticesOnce();
        orphanLoginDataOnce();
        kadoAddressOnce();
        autoCompanyNameOnce();
        portalNamesOnce();
        rowNumbersOnce();
        yakubuSpellingOnce();
        missionVisionOnce();
        companyPictureOnce();
        constructionPictureOnce();
        contactHoursNoEstOnce();
        buildRulesOnce();
        mercyViewItemsOnce();
        notOrderedAndLongiOnce();
        itemWeightsOnce();
    }

    /**
     * Once (approved by the owner on 2026-12-25): weight and size of the heavy items, for delivery quotes. Packed
     * (shipping) weight and size where the source gives them, else the unit's. Each says where it comes from:
     * OFFICIAL (maker's datasheet or manual), SELLER LISTINGS (retailers agree, not the maker) or ESTIMATE (best guess
     * from the nearest models; check by weighing one). Only items with no weight yet; the "m" (Mercy View) item too.
     */
    private void itemWeightsOnce() {
        String name = "item-weights-2026-12-25";
        String by = "app (owner's item weights)";
        String[][] w = {
                {"PV-620", "33.5", "2382 x 1134 x 30", "SELLER LISTINGS: LONGi Hi-MO 7 LR7-72HGD-620M, unit weight"},
                {"PV-620L", "33.5", "2382 x 1134 x 30", "SELLER LISTINGS: LONGi Hi-MO 7 LR7-72HGD-620M, unit weight"},
                {"PV-650A", "33.5", "2382 x 1134 x 30", "ESTIMATE: AIKO 650W bifacial (Stellar 1N+ listings), unit weight; exact model not known"},
                {"INV-IT-4K", "11.4", "140 x 365 x 463", "OFFICIAL: itel user guide IPV-4K24U, packed (net 9.2 kg, unit 120 x 345 x 443 mm)"},
                {"INV-IT-6K", "15", "140 x 365 x 463", "OFFICIAL: itel user guide IPV-6K48U, packed (net 13 kg, unit 120 x 345 x 443 mm)"},
                {"INV-IT-8K", "20", "125 x 420 x 520", "ESTIMATE: official itel datasheet IPV-8K48U, unit weight (the IPV-8K48T is 19 kg); which model Mercy View sells is not known"},
                {"INV-IT-11K", "20", "560 x 556 x 205", "ESTIMATE: itel IPV-11K48T, distributor lists 18-20 kg; no itel datasheet found"},
                {"INV-CW-6K", "14.6", "443 x 347 x 120", "SELLER LISTINGS: Cworth CE-GP6KL1 / CE-H6K, packed (net 12.4 kg); size is the unit's"},
                {"INV-CW-10K", "25", "125 x 525 x 680", "ESTIMATE: no Cworth 10kVA figures found; the 11kVA is 25 kg net, the 12kVA case is 125 x 525 x 680 mm"},
                {"INV-MV-12K", "16.3", "141 x 322 x 497", "ESTIMATE: Katrina EKS 12KW spec sheet (Mercy View inverter data), unit weight; same model not confirmed"},
                {"INV-MV-65K", "10", "120 x 300 x 440", "ESTIMATE: Katrina EKS 6.2kW spec sheet, the nearest model to 6.5kVA, unit weight"},
                {"BAT-IT-10", "95", "880 x 560 x 175", "ESTIMATE: itel IPL-51200, retailers agree on 95 kg (one says 85 kg); unit weight"},
                {"BAT-IT-16", "120", "230 x 548 x 840", "OFFICIAL: itel datasheet IPL-51314H (indoor), net weight; packed is more"},
                {"BAT-CW-10", "98.2", "850 x 630 x 400", "SELLER LISTINGS: Cworth 10kWh (LBW-48200C), packed (net about 80 kg, unit 800 x 580 x 245 mm)"},
                {"BAT-CW-15", "145.2", "650 x 323 x 725", "ESTIMATE: Cworth CE-LBF-48300C retailer spec table, packed (net 126.5 kg); size is the unit's"},
        };
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            java.util.Map<String, String[]> byCode = new java.util.HashMap<>();
            for (String[] x : w) {
                byCode.put(x[0].toLowerCase(java.util.Locale.ROOT), x);
                byCode.put((x[0] + "m").toLowerCase(java.util.Locale.ROOT), x);
            }
            int n = 0;
            for (java.util.Map<String, Object> it : service.computedAll().getOrDefault("Items", List.of())) {
                String[] x = byCode.get(OpsCalculator.str(it, "item_code").toLowerCase(java.util.Locale.ROOT));
                if (x == null || OpsCalculator.has(it, "weight_kg")) continue;
                java.util.Map<String, Object> v = new java.util.LinkedHashMap<>();
                v.put("weight_kg", Double.parseDouble(x[1]));
                v.put("size_mm", x[2]);
                v.put("size_source", x[3]);
                service.systemUpdate("Items", OpsCalculator.str(it, "_key"), v, by);
                n++;
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Item weights and sizes for delivery quotes: {} item(s)", n);
        } catch (Exception e) {
            log.warn("Item weights failed: {}", e.getMessage());
        }
    }

    /**
     * Once (asked for by the owner on 2026-12-25): SD-CTRL is made by Empire, ACC-CONS consumables are bought locally
     * by the technician and ACC-BMS is built into the batteries, so none goes onto a purchase order by itself; quotes always use LONGi panels, so the
     * package panel PV-620 is LONGi and the LONGi item says so in its name; test suppliers price their purchase orders
     * from Mercy View's price list. Only rows still as they were are changed.
     */
    private void notOrderedAndLongiOnce() {
        String name = "not-ordered-longi-2026-12-25";
        String by = "app (owner's item rules)";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            for (java.util.Map<String, Object> it : service.computedAll().getOrDefault("Items", List.of())) {
                String code = OpsCalculator.str(it, "item_code"), key = OpsCalculator.str(it, "_key");
                java.util.Map<String, Object> v = new java.util.LinkedHashMap<>();
                if (code.toUpperCase(java.util.Locale.ROOT).startsWith("SD-CTRL") && !OpsCalculator.has(it, "not_ordered")) v.put("not_ordered", "Made by Empire");
                if (code.equalsIgnoreCase("ACC-CONS") && !OpsCalculator.has(it, "not_ordered")) v.put("not_ordered", "Technician buys locally");
                // batteries ship with their BMS built in
                if (code.equalsIgnoreCase("ACC-BMS") && !OpsCalculator.has(it, "not_ordered")) v.put("not_ordered", "Not needed (built into another part)");
                String make = OpsCalculator.str(it, "make"), desc = OpsCalculator.str(it, "description");
                boolean pkgPanel = code.equalsIgnoreCase("PV-620") && "Panel".equalsIgnoreCase(OpsCalculator.str(it, "category"));
                if (pkgPanel && !make.equalsIgnoreCase("Longi")) v.put("make", "Longi");
                if ((pkgPanel || (make.equalsIgnoreCase("Longi") && "Panel".equalsIgnoreCase(OpsCalculator.str(it, "category"))))
                        && !desc.toLowerCase(java.util.Locale.ROOT).contains("longi") && !desc.isEmpty())
                    v.put("description", "LONGi " + desc);
                if (v.isEmpty()) continue;
                service.systemUpdate("Items", key, v, by);
                n++;
            }
            // the logistics and delivery line on every purchase order: its Items cost is the estimate
            java.util.Map<String, java.util.Map<String, Object>> byCode = new java.util.HashMap<>();
            for (java.util.Map<String, Object> it : service.computedAll().getOrDefault("Items", List.of()))
                byCode.putIfAbsent(OpsCalculator.str(it, "item_code").toLowerCase(java.util.Locale.ROOT), it);
            n += newItem(byCode, OpsCalculator.LOGISTICS_CODE, "Logistics and delivery (estimated cost: update when the actual cost is known)", "Service", null,
                    "Logistics", null, "trip", 20000, "Estimate for each purchase order: set your usual figure here", by);
            // test suppliers price their POs from Mercy View's price list (purchase orders only; customer prices never change)
            List<java.util.Map<String, Object>> sups = service.computedAll().getOrDefault("Suppliers", List.of());
            String mercy = "";
            for (java.util.Map<String, Object> x : sups)
                if (OpsCalculator.str(x, "supplier_name").toLowerCase(java.util.Locale.ROOT).contains("mercy view") && !"Yes".equalsIgnoreCase(OpsCalculator.str(x, "test_account"))) {
                    mercy = OpsCalculator.str(x, "supplier_name");
                    break;
                }
            if (!mercy.isEmpty()) for (java.util.Map<String, Object> x : sups)
                if ("Yes".equalsIgnoreCase(OpsCalculator.str(x, "test_account")) && !OpsCalculator.has(x, "prices_from")) {
                    service.systemUpdate("Suppliers", OpsCalculator.str(x, "_key"), java.util.Map.of("prices_from", mercy), by);
                    n++;
                }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Item rules (not ordered on POs, LONGi panels, test suppliers priced from {}): {} change(s)", mercy.isEmpty() ? "no Mercy View supplier" : mercy, n);
        } catch (Exception e) {
            log.warn("Item rules (not ordered, LONGi) failed: {}", e.getMessage());
        }
    }

    /**
     * Items from the Mercy View price list (once, asked for by the owner on 2026-12-25): the 200A knife changeover switch
     * described as 200A, the 100A one there, the Aiko 650W and Solar Plus 640W panels (the 620W Aiko and Solar Plus rows
     * set to not in use: Mercy View does not sell those), cable locks, cable ties, cello tape and flashband, and build rules
     * that use them. Each change is made only while the item is still as it was, so nothing typed in since is overwritten.
     */
    private void mercyViewItemsOnce() {
        String name = "mercy-view-items-2026-12-25";
        String by = "app (Mercy View items)";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            java.util.Map<String, java.util.Map<String, Object>> items = new java.util.HashMap<>();
            for (java.util.Map<String, Object> it : service.computedAll().getOrDefault("Items", List.of()))
                items.putIfAbsent(OpsCalculator.str(it, "item_code").toLowerCase(java.util.Locale.ROOT), it);
            java.util.function.Function<String, java.util.Map<String, Object>> item = c -> items.get(c.toLowerCase(java.util.Locale.ROOT));
            int n = 0;
            String src = "Mercy View Price Provided";

            // knife changeover switches
            java.util.Map<String, Object> cs200 = item.apply("ACC-CS200m");
            if (cs200 != null && OpsCalculator.str(cs200, "description").contains("100A")) {
                service.systemUpdate("Items", OpsCalculator.str(cs200, "_key"), java.util.Map.of("description", "Knife Changeover Switch- 200A"), by);
                n++;
            }
            n += newItem(items, "ACC-CS100m", "Knife Changeover Switch- 100A", "Accessory", null, "Knife changeover 100A", null, "pc", 7000, src, by);

            // panels: Mercy View sells the Aiko as 650W and the Solar Plus as 640W
            java.util.Map<String, Object> aiko = item.apply("PV-620Am"), plus = item.apply("PV-620Sm");
            n += newItem(items, "PV-650Am", "650W bifacial solar panel, anti-shading (Grade A)", "Panel", "Aiko", "650W bifacial anti-shading", 650, "pc", 126500, src, by, aiko);
            n += newItem(items, "PV-640Sm", "640W bifacial solar panel (Grade A)", "Panel", "Solar Plus", "640W bifacial", 640, "pc", 122500, src, by, plus);
            for (Object[] old : new Object[][]{{aiko, "Aiko", "PV-650Am"}, {plus, "Solar Plus", "PV-640Sm"}}) {
                @SuppressWarnings("unchecked") java.util.Map<String, Object> o = (java.util.Map<String, Object>) old[0];
                if (o == null || OpsCalculator.num(o, "capacity_w_kva_kwh") != 620 || "No".equalsIgnoreCase(OpsCalculator.str(o, "active"))) continue;
                service.systemUpdate("Items", OpsCalculator.str(o, "_key"), java.util.Map.of("active", "No",
                        "notes_source", (OpsCalculator.str(o, "notes_source") + " Not in use: Mercy View sells the " + old[1] + " panel as " + old[2] + ".").trim()), by);
                n++;
            }

            // other accessories (Mercy View's price as listed; check the pack size)
            String pack = src + " (price as listed: check the pack size)";
            n += newItem(items, "ACC-CL16m", "Cable locks 16mm", "Accessory", null, "Cable lock 16mm", null, "pc", 11000, pack, by);
            n += newItem(items, "ACC-CL25m", "Cable locks 25mm", "Accessory", null, "Cable lock 25mm", null, "pc", 15000, pack, by);
            n += newItem(items, "ACC-CTm", "Cable ties", "Accessory", null, "Cable ties", null, "pc", 5500, pack, by);
            n += newItem(items, "ACC-CTPm", "Cello tape", "Accessory", null, "Cello tape", null, "pc", 450, pack, by);
            n += newItem(items, "ACC-FBm", "Flashband (roof sealing tape)", "Accessory", null, "Flashband", null, "pc", 10500, pack, by);

            // build rules that use them (added to the package lines; starting numbers for the technician to check)
            List<java.util.Map<String, Object>> rules = service.computedAll().getOrDefault("Build_Rules", List.of());
            String adds = "Adds to it";
            Object[][] start = {
                    {"ACC-PVCBL", "Any", "ACC-CL16m", 1, "Cable locks for the PV cable"},
                    {"ACC-BATCBL", "Any", "ACC-CL25m", 1, "Cable locks for the battery cables"},
                    {"ACC-CONS", "Any", "ACC-CTm", 1, "Cable ties"},
                    {"ACC-CONS", "Any", "ACC-CTPm", 2, "Cello tape"},
                    {"ACC-RAIL", "Long-span aluminium", "ACC-FBm", 1, "Flashband to seal the roof where fixings and cables go through"},
                    {"ACC-RAIL", "Stone-coated", "ACC-FBm", 1, "Flashband to seal the roof where fixings and cables go through"},
                    {"ACC-RAIL", "Asbestos", "ACC-FBm", 1, "Flashband to seal the roof where fixings and cables go through"},
            };
            for (Object[] r : start) {
                String line = (String) r[0], roof = (String) r[1], part = (String) r[2];
                if (item.apply(line) == null || (item.apply(part) == null && !createdNow.contains(part.toLowerCase(java.util.Locale.ROOT)))) continue;
                boolean have = rules.stream().anyMatch(x -> line.equalsIgnoreCase(OpsCalculator.str(x, "package_line")) && part.equalsIgnoreCase(OpsCalculator.str(x, "part"))
                        && roof.equalsIgnoreCase(OpsCalculator.str(x, "roof_type").isEmpty() ? "Any" : OpsCalculator.str(x, "roof_type")));
                if (have) continue;
                java.util.Map<String, Object> v = new java.util.LinkedHashMap<>();
                v.put("package_line", line); v.put("roof_type", roof); v.put("mode", adds); v.put("part", part);
                v.put("qty", r[3]); v.put("per", "system"); v.put("active", "Yes");
                v.put("notes", r[4] + ". Starting number: check with the technician before relying on it");
                service.systemCreate("Build_Rules", v, by);
                n++;
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Staff app: Mercy View items and build rules: {} change(s)", n);
        } catch (Exception e) {
            log.error("Staff app: could not add the Mercy View items", e);
        }
    }

    private final java.util.Set<String> createdNow = new java.util.HashSet<>();

    private int newItem(java.util.Map<String, java.util.Map<String, Object>> items, String code, String desc, String cat, String make, String spec,
                        Integer cap, String unit, double cost, String src, String by) {
        return newItem(items, code, desc, cat, make, spec, cap, unit, cost, src, by, null);
    }

    /** Adds an item unless its code is already in Items (warranty, reorder level and supplier copied from a like item). */
    private int newItem(java.util.Map<String, java.util.Map<String, Object>> items, String code, String desc, String cat, String make, String spec,
                        Integer cap, String unit, double cost, String src, String by, java.util.Map<String, Object> like) {
        if (items.containsKey(code.toLowerCase(java.util.Locale.ROOT))) return 0;
        java.util.Map<String, Object> v = new java.util.LinkedHashMap<>();
        v.put("item_code", code); v.put("description", desc); v.put("category", cat);
        if (make != null) v.put("make", make);
        v.put("model_spec", spec);
        if (cap != null) v.put("capacity_w_kva_kwh", cap);
        v.put("unit", unit);
        v.put("serialised", "Panel".equals(cat) ? "Yes" : "No");
        v.put("standard_unit_cost", cost);
        for (String k : List.of("warranty_months", "reorder_level_set_yours", "preferred_supplier"))
            if (like != null && !OpsCalculator.str(like, k).isEmpty()) v.put(k, like.get(k));
        // consumables (cable ties, tape ...) carry no warranty; a switch has the usual 12 months
        if (!v.containsKey("warranty_months")) v.put("warranty_months", "Panel".equals(cat) || src.contains("pack size") ? 0 : 12);
        v.put("active", "Yes");
        v.put("notes_source", src);
        service.systemCreate("Items", v, by);
        createdNow.add(code.toLowerCase(java.util.Locale.ROOT));
        return 1;
    }

    /**
     * Starting build rules (once, only while the Build rules tab is empty): rails, clamps and bolts per panel, DC wire for the
     * cable run measured on site (else the package's PV cable metres), AC wire per inverter. Starting numbers only, marked for the technician to check; a rule whose items
     * are not in Items is left out.
     */
    private void buildRulesOnce() {
        String name = "build-rules-start-2026-12-25";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            if (repo.findBySheetOrderByRowNoAsc("Build_Rules").isEmpty()) {
                java.util.Set<String> codes = new java.util.HashSet<>();
                for (java.util.Map<String, Object> it : service.computedAll().getOrDefault("Items", List.of())) {
                    String c = OpsCalculator.str(it, "item_code");
                    if (!c.isEmpty()) codes.add(c.toLowerCase(java.util.Locale.ROOT));
                }
                String replace = "Replaces the package line", adds = "Adds to it";
                Object[][] start = {
                        {"ACC-RAIL", replace, "ACC-PRm", 1, "panel"},
                        {"ACC-RAIL", replace, "ACC-EC", 1, "panel"},
                        {"ACC-RAIL", replace, "ACC- BN-FMm", 1, "panel"},
                        {"ACC-RAIL", replace, "ACC- BN-Bm", 4, "panel"},
                        {"ACC-PVCBL", replace, "ACC-DCW-10m", 1, "metre of cable run", "The cable run measured on the site assessment; with none measured, the package's PV cable metres (30, 40, 50, 60, 70 m from Starter to Heavy 5 bed). Set by the owner"},
                        {"ACC-DB", adds, "ACC-ACW-4m", 10, "inverter"},
                };
                for (Object[] r : start) {
                    if (!codes.contains(String.valueOf(r[0]).toLowerCase(java.util.Locale.ROOT)) || !codes.contains(String.valueOf(r[2]).toLowerCase(java.util.Locale.ROOT))) continue;
                    java.util.Map<String, Object> v = new java.util.LinkedHashMap<>();
                    v.put("package_line", r[0]);
                    v.put("roof_type", "Any");
                    v.put("mode", r[1]);
                    v.put("part", r[2]);
                    v.put("qty", r[3]);
                    v.put("per", r[4]);
                    v.put("active", "Yes");
                    v.put("notes", r.length > 5 ? r[5] : "Starting number: check with the technician before relying on it");
                    service.systemCreate("Build_Rules", v, "app (starting build rules)");
                    n++;
                }
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Staff app: {} starting build rules added", n);
        } catch (Exception e) {
            log.error("Staff app: could not add the starting build rules", e);
        }
    }

    /**
     * The website's opening hours said "EST" (American Eastern time): this is a Nigerian website, so the time zone word is
     * taken out once (owner, 2026-12-31). The hours themselves are kept, and can still be changed in Site Content.
     */
    private void contactHoursNoEstOnce() {
        String name = "contact-hours-no-est-2026-12-31";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT, done_at DATETIME)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            for (Map<String, Object> r : jdbc.queryForList("SELECT id, value FROM site_content WHERE content_key = 'hours' AND value IS NOT NULL")) {
                String v = String.valueOf(r.get("value"));
                String fixed = withoutEst(v);
                if (!fixed.equals(v)) n += jdbc.update("UPDATE site_content SET value = ? WHERE id = ?", fixed, r.get("id"));
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Website: EST taken out of the opening hours ({} rows)", n);
        } catch (Exception e) {
            log.error("Website: could not take EST out of the opening hours", e);
        }
    }

    /** "8:00 AM - 6:00 PM EST" -> "8:00 AM - 6:00 PM"; also "(EST)", "EST," and "Eastern Time". Other words are kept. */
    static String withoutEst(String v) {
        return v.replaceAll("\\s*\\(\\s*(?:EST|EDT|ET)\\s*\\)", "")
                .replaceAll("(?i)\\s*\\beastern(?:\\s+standard)?\\s+time\\b", "")
                .replaceAll("\\s*\\b(?:EST|EDT)\\b", "")
                .replaceAll("\\s{2,}", " ")
                .replaceAll("\\s+([,.;])", "$1")
                .trim();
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

    /** Every letterhead on printed documents (solar and Automobile) shows info@empireinvestmentsintl.com (once; owner, 2026-12-28). */
    private void letterheadEmailOnce() {
        String name = "letterhead-email-info-2026-12-28";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            com.fasterxml.jackson.databind.ObjectMapper m = new com.fasterxml.jackson.databind.ObjectMapper();
            for (Map<String, Object> r : jdbc.queryForList("SELECT id, data_json FROM ops_records WHERE sheet = '_Settings' AND record_key = 'settings'")) {
                com.fasterxml.jackson.databind.node.ObjectNode s = (com.fasterxml.jackson.databind.node.ObjectNode) m.readTree(String.valueOf(r.get("data_json")));
                boolean changed = false;
                for (String k : List.of("email", "autoEmail"))
                    if (s.has(k) && !"info@empireinvestmentsintl.com".equalsIgnoreCase(s.path(k).asText())) { s.put(k, "info@empireinvestmentsintl.com"); changed = true; }
                if (changed) n += jdbc.update("UPDATE ops_records SET data_json = ? WHERE id = ?", m.writeValueAsString(s), r.get("id"));
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Letterheads: email now info@empireinvestmentsintl.com ({} settings changed)", n);
        } catch (Exception e) {
            log.error("Letterheads: could not change the email", e);
        }
    }

    /**
     * The portal notices a test supplier and a test technician missed (they were skipped when the portal belonged to the
     * login that made the change) are sent once (owner, 2026-12-28): sent test purchase orders, open test work orders.
     * Only test rows to test parties; nothing is emailed.
     */
    private void testPortalNoticesOnce() {
        String name = "test-portal-notices-2026-12-28";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            Map<String, List<Map<String, Object>>> d = service.computedAll();
            int n = 0;
            for (Map<String, Object> po : d.getOrDefault("Purchase_Orders", List.of())) {
                String no = OpsCalculator.str(po, "po_no"), sup = OpsCalculator.str(po, "supplier"), st = OpsCalculator.str(po, "order_state");
                if (no.isEmpty() || sup.isEmpty() || st.isEmpty() || "Draft".equalsIgnoreCase(st) || "Cancelled".equalsIgnoreCase(st)) continue;
                if (!service.testRow("Purchase_Orders", "po_no", no) || !service.testRow("Suppliers", "supplier_name", sup)) continue;
                java.util.Set<String> to = notifier.portalOf(com.empire.investments.model.User.Role.SUPPLIER, sup);
                if (to.isEmpty()) continue;
                notifier.send(to, null, "New purchase order " + no,
                        "Empire International Limited sent you purchase order " + no + ". Open your portal to see it and confirm.", "/portal/?as=SUPPLIER");
                n++;
            }
            for (Map<String, Object> wo : d.getOrDefault("Work_Orders", List.of())) {
                String no = OpsCalculator.str(wo, "wo_no"), tech = OpsCalculator.str(wo, "technician"), st = OpsCalculator.str(wo, "status");
                if (no.isEmpty() || tech.isEmpty() || WarrantyRegister.done(wo) || "Cancelled".equalsIgnoreCase(st)) continue;
                if (!service.testRow("Work_Orders", "wo_no", no) || !service.testRow("Technicians", "name", tech)) continue;
                java.util.Set<String> to = notifier.portalOf(com.empire.investments.model.User.Role.TECHNICIAN, tech);
                if (to.isEmpty()) continue;
                String start = OpsCalculator.str(wo, "scheduled_start");
                notifier.send(to, null, "New work order " + no,
                        "Empire assigned you a job" + (start.isEmpty() ? "" : ", starting " + start) + ". Open your portal for the details.", "/portal/?as=TECHNICIAN");
                n++;
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Test portal notices sent again: {}", n);
        } catch (Exception e) {
            log.error("Test portal notices: could not send", e);
        }
    }

    /**
     * Logins deleted before 2026-12-28 left their notices, saved signature, portal forms and messages under their username,
     * so a new login given the same username would have seen them. Once: what only that login saw is deleted; portal forms,
     * documents, messages and training records are kept for staff, marked deleted#username (a username no one can take).
     */
    private void orphanLoginDataOnce() {
        String name = "orphan-login-data-2026-12-28";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            String gone = " NOT IN (SELECT username FROM users)";
            int n = 0;
            for (String[] t : new String[][]{{"notifications", "username"}, {"push_subscriptions", "username"}, {"signatures", "username"},
                    {"talk_heard", "username"}, {"mailbox_users", "username"}})
                n += orphanSql("DELETE FROM " + t[0] + " WHERE " + t[1] + gone);
            // a login that already got a deleted login's username: notices and a signature from before it existed are not its own
            // (notices are stamped in Lagos time, logins in the server's: 3 hours' allowance; notices are never moved between logins)
            n += orphanSql("DELETE n FROM notifications n JOIN users u ON u.username = n.username WHERE u.created_at IS NOT NULL"
                    + " AND n.created_at < u.created_at - INTERVAL 3 HOUR");
            n += orphanSql("DELETE s FROM signatures s JOIN users u ON u.username = s.username WHERE u.created_at IS NOT NULL"
                    + " AND s.saved_at < u.created_at - INTERVAL 1 MINUTE");
            for (String[] t : new String[][]{{"portal_submissions", "owner_username"}, {"portal_documents", "owner_username"},
                    {"portal_messages", "thread_username"}, {"training_video_watches", "username"}})
                n += orphanSql("UPDATE " + t[0] + " SET " + t[1] + " = LEFT(CONCAT('deleted#', " + t[1] + "), 50) WHERE " + t[1] + gone
                        + " AND " + t[1] + " NOT LIKE 'deleted#%' AND " + t[1] + " <> ''");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Deleted logins' left-over data: {} rows deleted or marked", n);
        } catch (Exception e) {
            log.error("Deleted logins' left-over data: could not clean up", e);
        }
    }

    private int orphanSql(String q) {
        try { return jdbc.update(q); }
        catch (Exception e) { log.warn("{}: {}", q, e.getMessage()); return 0; }   // a table not made yet (feature never used)
    }

    /** Automobile documents are headed "Empire International Limited" like the solar ones (once; only if the name was still
     *  "Empire Investments International Limited"; the bank account name is not changed). */
    /**
     * Portal logins are matched to their tab by name (owner, 2026-12-31): the training rows named "Test" take the
     * names on the test logins: "Test Technician (training)" and "Test Supplier (training)". Once. (The same day, a
     * technician's row was renamed back to the name on their login; that ran on the live server and is not kept here.)
     */
    private void portalNamesOnce() {
        String name = "portal-names-2026-12-31";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = testRowName("Technicians", "name", "Test Technician (training)");
            n += testRowName("Suppliers", "supplier_name", "Test Supplier (training)");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Portal names matched to their tabs ({} changes)", n);
        } catch (Exception e) {
            log.error("Portal names: could not change", e);
        }
    }

    /**
     * Row numbers are never given twice (owner, 2026-12-31: a new site assessment showed the old one's form). Once:
     * each numbered tab's count starts from the highest number it has ever used (its rows, the audit log, portal forms,
     * label readings and site photos filed under a number), and forms, label readings and site photos filed under a
     * site assessment or work order number before that row was made (left from a deleted row with the same number) are
     * moved off it, marked "(deleted row)", so they no longer show on the new one.
     */
    private void rowNumbersOnce() {
        String name = "row-numbers-2026-12-31";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int seeded = 0;
            for (String sheet : schema.sheetNames()) {
                String prefix = schema.prefix(sheet);
                if (prefix == null || prefix.isEmpty()) continue;
                List<String> seen = new java.util.ArrayList<>(jdbc.queryForList("SELECT record_key FROM ops_records WHERE sheet = ?", String.class, sheet));
                for (String t : jdbc.queryForList("SELECT target FROM audit_log WHERE target LIKE ?", String.class, sheet + " " + prefix + "%"))
                    seen.add(t.substring(sheet.length() + 1));
                if ("Site_Assessments".equals(sheet)) {
                    seen.addAll(jdbc.queryForList("SELECT ref_key FROM portal_submissions WHERE type = 'SITE_ASSESSMENT' AND ref_key IS NOT NULL", String.class));
                    seen.addAll(tableList("SELECT assessment_id FROM label_reads WHERE assessment_id IS NOT NULL"));
                }
                if ("Work_Orders".equals(sheet)) {
                    seen.addAll(jdbc.queryForList("SELECT ref_key FROM portal_submissions WHERE type IN ('QAQC', 'SCHEDULE_C_INSTALLER') AND ref_key IS NOT NULL", String.class));
                    seen.addAll(tableList("SELECT wo_no FROM site_photos"));
                }
                if ("Purchase_Orders".equals(sheet))
                    seen.addAll(jdbc.queryForList("SELECT ref_key FROM portal_submissions WHERE type = 'PO_CONFIRMATION' AND ref_key IS NOT NULL", String.class));
                java.util.regex.Pattern num = java.util.regex.Pattern.compile("^" + java.util.regex.Pattern.quote(prefix) + "(\\d+)\\b");
                int max = 0;
                for (String k : seen) {
                    java.util.regex.Matcher m = num.matcher(k == null ? "" : k.trim());
                    if (m.find()) try { max = Math.max(max, Integer.parseInt(m.group(1))); } catch (NumberFormatException ignored) { }
                }
                if (max > 0) { idCounter.used(sheet, max); seeded++; }
            }
            int moved = 0;
            for (Map<String, Object> r : jdbc.queryForList("SELECT sheet, record_key, created_at FROM ops_records WHERE sheet IN ('Site_Assessments', 'Work_Orders') AND created_at IS NOT NULL")) {
                String sheet = String.valueOf(r.get("sheet")), key = String.valueOf(r.get("record_key"));
                Object made = r.get("created_at");
                String types = "Site_Assessments".equals(sheet) ? "('SITE_ASSESSMENT')" : "('QAQC', 'SCHEDULE_C_INSTALLER')";
                moved += jdbc.update("UPDATE portal_submissions SET ref_key = ? WHERE ref_key = ? AND type IN " + types
                        + " AND created_at < DATE_SUB(?, INTERVAL 2 MINUTE)", key + " (deleted row)", key, made);
                if ("Site_Assessments".equals(sheet))
                    moved += tableUpdate("UPDATE label_reads SET assessment_id = ? WHERE assessment_id = ? AND at < DATE_SUB(?, INTERVAL 2 MINUTE)", key + " (deleted)", key, made);
                else
                    moved += tableUpdate("UPDATE site_photos SET wo_no = ? WHERE wo_no = ? AND at < DATE_SUB(?, INTERVAL 2 MINUTE)", key + " (deleted)", key, made);
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, moved);
            log.info("Row numbers: counts set for {} tabs; {} leftover forms, readings and photos moved off reused numbers", seeded, moved);
        } catch (Exception e) {
            log.error("Row numbers: could not set the counts", e);
        }
    }

    /** A list from a table that may not exist yet on a new install (empty then). */
    private List<String> tableList(String sql) {
        try { return jdbc.queryForList(sql, String.class); } catch (Exception e) { return List.of(); }
    }

    private int tableUpdate(String sql, Object... args) {
        try { return jdbc.update(sql, args); } catch (Exception e) { return 0; }
    }

    /** The training row named exactly "Test" in this tab takes the test login's name (only a test row, only if no other row has it). */
    private int testRowName(String sheet, String col, String to) {
        List<Map<String, Object>> rows = service.computedAll().getOrDefault(sheet, List.of());
        if (rows.stream().anyMatch(r -> to.equalsIgnoreCase(OpsCalculator.str(r, col)))) return 0;
        List<Map<String, Object>> named = rows.stream().filter(r -> "Test".equals(OpsCalculator.str(r, col))).toList();
        if (named.size() != 1 || !service.testRow(sheet, col, "Test")) return 0;
        boolean ok = service.systemUpdate(sheet, OpsCalculator.str(named.get(0), "_key"), Map.of(col, to), "owner-request");
        if (ok) com.empire.investments.audit.Audit.note("Renamed a training row", sheet + " " + OpsCalculator.str(named.get(0), "_key"), "Test → " + to);
        return ok ? 1 : 0;
    }

    private void autoCompanyNameOnce() {
        String name = "auto-company-name-2026-12-29";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            com.fasterxml.jackson.databind.ObjectMapper m = new com.fasterxml.jackson.databind.ObjectMapper();
            for (Map<String, Object> r : jdbc.queryForList("SELECT id, data_json FROM ops_records WHERE sheet = '_Settings' AND record_key = 'settings'")) {
                com.fasterxml.jackson.databind.node.ObjectNode s = (com.fasterxml.jackson.databind.node.ObjectNode) m.readTree(String.valueOf(r.get("data_json")));
                if ("Empire Investments International Limited".equalsIgnoreCase(s.path("autoCompanyName").asText().trim())) {
                    s.put("autoCompanyName", "Empire International Limited");
                    n += jdbc.update("UPDATE ops_records SET data_json = ? WHERE id = ?", m.writeValueAsString(s), r.get("id"));
                }
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Automobile: company name now Empire International Limited ({} settings changed)", n);
        } catch (Exception e) {
            log.error("Automobile: could not change the company name", e);
        }
    }

    /** The website's address said "Kano Estate": Empire is in Kado Estate, Abuja (once; in any website setting that has it). */
    private void kadoAddressOnce() {
        String name = "kado-address-2026-12-28";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            for (String wrong : new String[]{"Kano Estate", "Kano estate", "kano estate", "KANO ESTATE"})
                n += jdbc.update("UPDATE site_content SET value = REPLACE(value, ?, ?) WHERE value LIKE BINARY ?",
                        wrong, wrong.replace("Kano", "Kado").replace("kano", "kado").replace("KANO", "KADO"), "%" + wrong + "%");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Website: address corrected to Kado Estate ({} settings changed)", n);
        } catch (Exception e) {
            log.error("Website: could not correct the address to Kado Estate", e);
        }
    }

    /** The website's contact email becomes info@empireinvestmentsintl.com (once; only if it was still a Gmail address). */
    private void websiteEmailOnce() {
        String name = "website-email-info-2026-12-27";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = jdbc.update("UPDATE site_content SET value = ? WHERE section = 'contact' AND content_key = 'email' AND LOWER(TRIM(value)) LIKE ?",
                    "info@empireinvestmentsintl.com", "%@gmail.com");
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Website: contact email now info@empireinvestmentsintl.com ({} settings changed)", n);
        } catch (Exception e) {
            log.error("Website: could not change the contact email", e);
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
     * One-time entries the owner gives that carry real names or figures (a director's loan, the expense it paid for):
     * each file in one-time-private/ (bundled in the jar, kept out of git) is added once, under its "name". A row is
     * skipped when its tab already has a row matching every "same_if" field, so it is never entered twice. In a later
     * row of the same file, {{row1}} is the ID the first row was given (e.g. the loan an expense was paid with).
     */
    private void privateEntriesOnce() {
        org.springframework.core.io.Resource[] files;
        try {
            files = new org.springframework.core.io.support.PathMatchingResourcePatternResolver().getResources("classpath*:one-time-private/*.json");
        } catch (Exception e) { return; }
        ObjectMapper om = new ObjectMapper();
        for (org.springframework.core.io.Resource f : files) {
            String name = f.getFilename();
            try (InputStream in = f.getInputStream()) {
                JsonNode doc = om.readTree(in);
                name = doc.path("name").asText(name);
                jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                        "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
                Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
                if (done != null && done > 0) continue;
                int n = 0;
                List<String> keys = new java.util.ArrayList<>();
                for (JsonNode r : doc.path("rows")) {
                    String sheet = r.path("sheet").asText();
                    Map<String, Object> same = om.convertValue(r.path("same_if"), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { });
                    String existing = null;
                    for (com.empire.investments.ops.OpsRecord x : repo.findBySheetOrderByRowNoAsc(sheet)) {
                        Map<String, Object> v = om.readValue(x.getDataJson() == null ? "{}" : x.getDataJson(),
                                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { });
                        if (!same.isEmpty() && same.entrySet().stream().allMatch(e -> sameValue(e.getValue(), v.get(e.getKey())))) { existing = x.getRecordKey(); break; }
                    }
                    if (existing != null) { keys.add(existing); continue; }
                    Map<String, Object> values = om.convertValue(r.path("values"), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() { });
                    for (Map.Entry<String, Object> e : values.entrySet())
                        if (e.getValue() instanceof String t && t.contains("{{row1}}") && !keys.isEmpty()) e.setValue(t.replace("{{row1}}", keys.get(0)));
                    keys.add(service.systemCreate(sheet, values, "owner-entry"));
                    n++;
                }
                jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
                log.info("One-time entries {}: {} rows added ({})", name, n, String.join(", ", keys));
            } catch (Exception e) {
                log.error("One-time entries {}: could not add them", name, e);
            }
        }
    }

    /** Same text (case and spaces ignored) or the same number. */
    static boolean sameValue(Object want, Object have) {
        if (want == null || have == null) return want == have;
        String a = String.valueOf(want).trim(), b = String.valueOf(have).trim();
        if (a.equalsIgnoreCase(b)) return true;
        try { return Math.abs(Double.parseDouble(a) - Double.parseDouble(b)) < 0.005; } catch (NumberFormatException e) { return false; }
    }

    /**
     * SCUML (EFCC) anti-money laundering obligations for the Compliance register, once (owner, 2026-12-31), from SCUML's
     * sensitization slides and AML/CFT compliance checklist for DNFBPs (automotive dealers and construction companies are
     * designated). Fines quoted are the checklist's figures for businesses. Skipped if the register already has SCUML rows.
     */
    static final String[][] SCUML_ROWS = {
        // obligation, frequency, when it is due, notes
        {"SCUML registration certificate", "Once",
         "Register online at scuml.org (free); declare any new business line to SCUML",
         "Automotive dealers (ML(P&P)A 2022 s.30) and construction companies (EFCC DNFBP regulations) are designated businesses; the declaration is under s.6. Keep the certificate displayed; upload it to this entry. Checklist fine: N100,000."},
        {"Compliance Officer for anti-money laundering, at management level", "Once", "Appoint, with written AML/CFT/CPF duties",
         "ML(P&P)A 2022 s.10. Checklist fine: N150,000 where there is no evidence of the appointment; N500,000 a month after six months."},
        {"Written anti-money laundering (AML/CFT/CPF) policy and procedures", "Once", "Write it, and tell every employee",
         "ML(P&P)A 2022 s.10. Checklist fine: N1,000,000 (no policy and controls); N100,000 (not communicated to employees)."},
        {"Review and update the AML/CFT/CPF policy", "Every 3 years", "Every three years",
         "Checklist item 23. Fine: N100,000. Set the next due date three years after the policy is approved."},
        {"Register with the Nigeria Sanctions Committee alert system", "Once", "Register at nigsac.com (free) and watch its alerts",
         "Checklist item 9. Fine: N300,000 for failure to register."},
        {"Screen customers against the UN and Nigeria sanctions lists", "Each time it happens", "Before taking on a customer, and for their transactions",
         "Checklist item 8. Fine: N500,000 per violation."},
        {"Identify and verify each customer (KYC), and the beneficial owner", "Each time it happens", "Before any transaction, with valid official ID; keep copies",
         "ML(P&P)A 2022 s.4. Also classify customers by risk and apply enhanced checks to politically exposed persons (PEPs). Checklist fine: N1,000,000."},
        {"No cash payment above N10,000,000 (company) or N5,000,000 (individual)", "Each time it happens", "Larger amounts only through a bank or other licensed financial institution",
         "ML(P&P)A 2022 s.2; splitting a payment to avoid the limit is also an offence. Checklist fine: N2,000,000."},
        {"Report cash transactions above US$1,000 (or the Naira equivalent) to SCUML", "Each time it happens", "Within 7 days of the transaction",
         "ML(P&P)A 2022 s.6. Checklist fine: N50,000 per unreported transaction."},
        {"Report a transaction above N10,000,000 (company) or N5,000,000 (individual) to SCUML", "Each time it happens", "Within 7 days, online at scuml.org",
         "ML(P&P)A 2022 s.11. Checklist fine: N100,000 per unreported transaction."},
        {"Report a transfer to or from abroad above US$10,000", "Each time it happens", "Within 1 day, in writing, to SCUML, the CBN and the SEC",
         "ML(P&P)A 2022 s.3: the nature and amount, and the names and addresses of the sender and receiver."},
        {"Suspicious transaction reports to the NFIU", "Each time it happens", "Promptly, to dnfbp@nfiu.gov.ng, through the Compliance Officer",
         "ML(P&P)A 2022 s.7: unusual frequency or complexity, or no economic or lawful purpose. Keep a record of every report filed. Checklist fine: N1,000,000."},
        {"Keep customer (KYC) and transaction records", "Each time it happens", "At least 5 years after the business relationship ends",
         "ML(P&P)A 2022 s.8; give them to law enforcement on demand (s.9). Checklist fine: N200,000."},
        {"Anti-money laundering training for staff", "Each time it happens", "Every new Finance staff member; all staff periodically",
         "ML(P&P)A 2022 s.10. Finance staff must read the SCUML sensitization slides in the app (Training); the training report shows who has. Checklist fine: N150,000."},
        {"Periodic AML/CFT/CPF compliance review by internal audit", "Yearly", "Yearly (SCUML asks for periodic reviews; change if needed)",
         "Checklist items 18, 21 and 22: record the gaps found and the fixes made. Fines: N50,000 to N150,000."},
    };

    private void scumlObligationsOnce() {
        String name = "scuml-obligations-2026-12-31";
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS ops_one_time_imports (name VARCHAR(100) PRIMARY KEY, " +
                    "rows_added INT NOT NULL, done_at DATETIME NOT NULL)");
            Integer done = jdbc.queryForObject("SELECT COUNT(*) FROM ops_one_time_imports WHERE name = ?", Integer.class, name);
            if (done != null && done > 0) return;
            int n = 0;
            boolean has = repo.findBySheetOrderByRowNoAsc("Compliance_Register").stream()
                    .anyMatch(r -> r.getDataJson() != null && r.getDataJson().contains("SCUML"));
            if (!has) {
                for (String[] r : SCUML_ROWS) {
                    Map<String, Object> v = new java.util.LinkedHashMap<>();
                    v.put("obligation", r[0]);
                    v.put("area", "Anti-money laundering (SCUML)");
                    v.put("regulator", r[0].contains("abroad") ? "SCUML, CBN and SEC" : r[0].contains("NFIU") ? "NFIU" : r[0].contains("sanctions") || r[0].contains("Sanctions") ? "Nigeria Sanctions Committee / SCUML" : "SCUML (EFCC)");
                    v.put("applies_to", "Whole company");
                    v.put("applicable_now", "Applies");
                    v.put("frequency", r[1]);
                    v.put("due_rule", r[2]);
                    v.put("notes", r[3]);
                    service.systemCreate("Compliance_Register", v, "scuml-obligations");
                    n++;
                }
            }
            jdbc.update("INSERT INTO ops_one_time_imports (name, rows_added, done_at) VALUES (?, ?, NOW())", name, n);
            log.info("Compliance register: {} SCUML obligations added", n);
        } catch (Exception e) {
            log.error("Compliance register: could not add the SCUML obligations", e);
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
