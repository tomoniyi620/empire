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

    /**
     * Deleting a customer or client from its tab. A test account goes with everything linked to it (as on "Delete test
     * data"); a real one that still has sales, quotes, invoices or work orders is refused, so none is left behind with no
     * customer. Returns null when the plain delete should go ahead.
     */
    @Transactional
    public Map<String, Object> deleteFromTab(String sheet, String key, User user) {
        if (!TestAccounts.isOwner(sheet)) return null;
        Map<String, List<Map<String, Object>>> d = service.rawData();
        Map<String, Object> row = d.getOrDefault(sheet, List.of()).stream().filter(r -> key.equals(String.valueOf(r.get("_key")))).findFirst().orElse(null);
        if (row == null) return null;
        if (TestAccounts.isTest(row)) return delete(sheet, key, user);
        Map<String, Integer> jobs = TestAccounts.jobsOf(d, schema, sheet, row);
        if (jobs.isEmpty()) return null;
        if (user.getRole() == User.Role.SUPER_ADMIN) return deleteAll(sheet, key, row, d, user);
        List<String> parts = new ArrayList<>();
        jobs.forEach((s, n) -> parts.add(n + " in " + title(s)));
        throw new ResponseStatusException(HttpStatus.CONFLICT, nameOf(sheet, row) + " still has " + String.join(", ", parts)
                + ". Delete or move those first. If this is a test customer, set Test account to Yes and delete again: everything linked goes with it.");
    }

    /** A super admin deletes a real customer or client with everything linked to it; all of it goes in the audit log. */
    private Map<String, Object> deleteAll(String sheet, String key, Map<String, Object> row, Map<String, List<Map<String, Object>>> d, User user) {
        Map<String, List<Map<String, Object>>> rows = TestAccounts.allLinkedTo(d, schema, sheet, row);
        String name = nameOf(sheet, row);
        int n = 0;
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : rows.entrySet()) {
            List<String> keys = new ArrayList<>();
            for (Map<String, Object> r : e.getValue()) {
                Optional<OpsRecord> rec = repo.findBySheetAndRecordKey(e.getKey(), String.valueOf(r.get("_key")));
                if (rec.isPresent()) { repo.delete(rec.get()); keys.add(String.valueOf(r.get("_key"))); }
            }
            n += keys.size();
            if (!keys.isEmpty()) parts.add(title(e.getKey()) + " " + String.join(" ", keys));
        }
        Audit.note("Super admin deleted a customer and everything linked to it", title(sheet) + " " + key + " (" + name + ")",
                n + " row(s): " + String.join("; ", parts));
        log.info("Super admin {} deleted {} {} ({}) and {} linked row(s)", user.getUsername(), sheet, key, name, n);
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
