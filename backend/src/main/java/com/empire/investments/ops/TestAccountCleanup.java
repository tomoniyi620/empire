package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Admin page "Delete test data": pick a test account (a customer, supplier, technician, marketer, auto client, vendor,
 * vehicle ... marked "Test account") and, with one press, delete it and everything linked to it, from its lead to its
 * work and purchase orders (quotes, sale, invoices, payments, stock, warranties, shutdown box ...). The rows found are the
 * same ones the books already leave out (TestAccounts). Only rows of a test account are ever touched. Admins only.
 */
@Component
public class TestAccountCleanup {

    private static final Logger log = LoggerFactory.getLogger(TestAccountCleanup.class);

    private final OpsService service;
    private final OpsSchema schema;
    private final OpsAccess access;
    private final OpsRecordRepository repo;

    public TestAccountCleanup(OpsService service, OpsSchema schema, OpsAccess access, OpsRecordRepository repo) {
        this.service = service;
        this.schema = schema;
        this.access = access;
        this.repo = repo;
    }

    private void requireAdmin(User user) {
        if (!access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admins only");
    }

    private String title(String sheet) {
        String t = schema.exists(sheet) ? schema.sheet(sheet).path("title").asText("") : "";
        return t.isEmpty() ? sheet : t;
    }

    /** The test accounts, for the drop-down. */
    public Map<String, Object> list(User user) {
        requireAdmin(user);
        List<Map<String, Object>> accounts = TestAccounts.list(service.rawData(), schema);
        for (Map<String, Object> a : accounts) a.put("tab", a.get("business") + ": " + title((String) a.get("sheet")));
        return Map.of("accounts", accounts);
    }

    /** What would be deleted for one test account: tab by tab, the row keys. */
    public Map<String, Object> preview(String sheet, String key, User user) {
        requireAdmin(user);
        return describe(found(service.rawData(), sheet, key));
    }

    /** Deletes the test account and everything linked to it, in one go. */
    @Transactional
    public Map<String, Object> delete(String sheet, String key, User user) {
        requireAdmin(user);
        Map<String, List<Map<String, Object>>> rows = found(service.rawData(), sheet, key);
        String name = nameOf(sheet, rows.get(sheet).get(0));
        int n = 0;
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : rows.entrySet()) {
            int here = 0;
            for (Map<String, Object> row : e.getValue()) {
                Optional<OpsRecord> r = repo.findBySheetAndRecordKey(e.getKey(), String.valueOf(row.get("_key")));
                if (r.isPresent()) { repo.delete(r.get()); here++; }
            }
            n += here;
            if (here > 0) parts.add(title(e.getKey()) + " " + here);
        }
        Audit.note("Deleted a test account and its linked rows", title(sheet) + " " + key + " (" + name + ")",
                n + " row(s) deleted: " + String.join(", ", parts));
        log.info("Admin {} deleted test account {} {} ({}) and {} linked row(s)", user.getUsername(), sheet, key, name, n);
        return Map.of("name", name, "rowsDeleted", n);
    }

    private Map<String, List<Map<String, Object>>> found(Map<String, List<Map<String, Object>>> d, String sheet, String key) {
        Map<String, List<Map<String, Object>>> rows = TestAccounts.linkedTo(d, schema, sheet == null ? "" : sheet, key == null ? "" : key);
        if (rows.isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That is not a test account (only rows marked Test account can be deleted here)");
        return rows;
    }

    private String nameOf(String sheet, Map<String, Object> row) {
        return TestAccounts.displayName(schema, sheet, row);
    }

    private Map<String, Object> describe(Map<String, List<Map<String, Object>>> rows) {
        List<Map<String, Object>> tabs = new ArrayList<>();
        int total = 0;
        for (Map.Entry<String, List<Map<String, Object>>> e : rows.entrySet()) {
            List<String> keys = new ArrayList<>();
            for (Map<String, Object> r : e.getValue()) keys.add(String.valueOf(r.get("_key")));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sheet", e.getKey());
            m.put("tab", title(e.getKey()));
            m.put("keys", keys);
            tabs.add(m);
            total += keys.size();
        }
        return Map.of("tabs", tabs, "total", total);
    }
}
