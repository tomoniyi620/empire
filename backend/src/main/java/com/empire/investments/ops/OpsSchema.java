package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * The structure of the operations workbook: sheets, columns (typed-in or calculated),
 * drop-down lists, department access and default settings. Generated from
 * Empire_Operations_Workbook_2026_Actual.xlsx and the three department workbooks.
 */
@Component
public class OpsSchema {

    private final JsonNode root;
    private final Map<String, JsonNode> sheets = new LinkedHashMap<>();

    public OpsSchema(ObjectMapper mapper) throws IOException {
        try (InputStream in = new ClassPathResource("ops/ops-schema.json").getInputStream()) {
            root = mapper.readTree(in);
        }
        for (JsonNode s : root.get("sheets")) sheets.put(s.get("name").asText(), s);
        // The Automobile tabs (from the Empire Auto workbook) and the company-level tabs (from the
        // Accounts 2026 workbook), kept out of the solar staff app's tab list. The Automobile tabs come with
        // the Automobile department and the Legal, HR and Compliance tabs with theirs; company tabs are admin-only.
        for (String extra : List.of("ops/auto-schema.json", "ops/legal-schema.json", "ops/safety-schema.json")) {
            ClassPathResource res = new ClassPathResource(extra);
            if (!res.exists()) continue;
            try (InputStream in = res.getInputStream()) {
                JsonNode a = mapper.readTree(in);
                for (JsonNode s : a.get("sheets")) sheets.put(s.get("name").asText(), s);
                ((com.fasterxml.jackson.databind.node.ArrayNode) root.get("sheets")).addAll(
                        (com.fasterxml.jackson.databind.node.ArrayNode) a.get("sheets"));
                a.path("settings").fields().forEachRemaining(e ->
                        ((com.fasterxml.jackson.databind.node.ObjectNode) root.get("settings")).set(e.getKey(), e.getValue()));
                a.path("departments").fields().forEachRemaining(e ->
                        ((com.fasterxml.jackson.databind.node.ObjectNode) root.get("departments")).set(e.getKey(), e.getValue()));
            }
        }
    }

    /** "auto" or "company" for the admin-only tabs, null for the solar staff tabs. */
    public String book(String sheet) {
        JsonNode b = sheet(sheet).get("book");
        return b == null || b.isNull() ? null : b.asText();
    }

    public JsonNode root() { return root; }

    public Collection<String> sheetNames() { return sheets.keySet(); }

    public JsonNode sheet(String name) { return sheets.get(name); }

    public boolean exists(String name) { return sheets.containsKey(name); }

    public JsonNode defaultSettings() { return root.get("settings"); }

    public JsonNode packages() { return root.get("packages"); }

    public JsonNode departments() { return root.get("departments"); }

    /** Column key of the record ID (e.g. sale_id), or null for line sheets. */
    public String idKey(String sheet) {
        for (JsonNode c : sheet(sheet).get("columns")) if (c.path("id").asBoolean(false)) return c.get("key").asText();
        JsonNode keyCol = sheet(sheet).get("keyCol");
        return keyCol == null || keyCol.isNull() ? null : keyCol.asText();
    }

    public String prefix(String sheet) {
        JsonNode p = sheet(sheet).get("prefix");
        return p == null || p.isNull() ? null : p.asText();
    }

    public int digits(String sheet) { return sheet(sheet).path("digits").asInt(4); }

    public String trigger(String sheet) {
        JsonNode t = sheet(sheet).get("trigger");
        return t == null || t.isNull() ? null : t.asText();
    }

    /** Keys of the columns people type into (blue cells). */
    public Set<String> inputKeys(String sheet) {
        Set<String> keys = new LinkedHashSet<>();
        for (JsonNode c : sheet(sheet).get("columns")) if (c.path("input").asBoolean()) keys.add(c.get("key").asText());
        return keys;
    }

    /** A column's label (its key when it has none). */
    public String label(String sheet, String key) {
        for (JsonNode c : sheet(sheet).get("columns")) if (key.equals(c.path("key").asText())) return c.path("label").asText(key);
        return key;
    }

    /** Columns only a super admin sets or changes (e.g. Test account): others' edits to them are ignored. */
    public Set<String> superAdminOnlyKeys(String sheet) {
        Set<String> keys = new HashSet<>();
        for (JsonNode c : sheet(sheet).get("columns")) if (c.path("superAdminOnly").asBoolean()) keys.add(c.get("key").asText());
        return keys;
    }

    public Set<String> adminOnlyKeys(String sheet) {
        Set<String> keys = new HashSet<>();
        for (JsonNode c : sheet(sheet).get("columns")) if (c.path("adminOnly").asBoolean()) keys.add(c.get("key").asText());
        return keys;
    }

    /**
     * Columns a non-admin of this department must not see: admin-only ones, and ones whose
     * "hideFrom" lists the department (e.g. item costs are kept from Sales, as in the Sales workbook).
     */
    public Set<String> hiddenKeys(String sheet, String department) {
        Set<String> keys = new HashSet<>();
        for (JsonNode c : sheet(sheet).get("columns")) if (hiddenFrom(c, department)) keys.add(c.get("key").asText());
        return keys;
    }

    /** department: one department, or several joined with commas; a column is hidden only if hidden from all of them. */
    public static boolean hiddenFrom(JsonNode col, String department) {
        if (department != null) for (String dep : department.split(",")) if (dep.trim().equals("ACCOUNTS")) return false; // Accounts and Audit sees every figure
        if (col.path("adminOnly").asBoolean()) return true;
        if (department == null || department.isBlank()) return false;
        Set<String> hide = new HashSet<>();
        for (JsonNode d : col.path("hideFrom")) hide.add(d.asText());
        for (String dep : department.split(",")) if (!hide.contains(dep.trim())) return false;
        return true;
    }

    public Map<String, String> columnTypes(String sheet) {
        Map<String, String> m = new HashMap<>();
        for (JsonNode c : sheet(sheet).get("columns")) m.put(c.get("key").asText(), c.path("type").asText("text"));
        return m;
    }
}
