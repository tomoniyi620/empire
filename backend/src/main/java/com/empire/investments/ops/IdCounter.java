package com.empire.investments.ops;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The highest number ever given to a row of each tab (SA-0003, INV-0012 ...), so a deleted row's number is never
 * given to a new row: forms, photos and documents filed under the old number would otherwise show on the new one.
 */
@Component
public class IdCounter {

    private final JdbcTemplate jdbc;
    private volatile boolean ready;

    public IdCounter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private void table() {
        if (ready) return;
        jdbc.execute("CREATE TABLE IF NOT EXISTS ops_id_counters (sheet VARCHAR(80) PRIMARY KEY, last_no INT NOT NULL)");
        ready = true;
    }

    /** The highest number given in this tab so far (0 if none recorded). */
    public int last(String sheet) {
        table();
        List<Integer> l = jdbc.queryForList("SELECT last_no FROM ops_id_counters WHERE sheet = ?", Integer.class, sheet);
        return l.isEmpty() || l.get(0) == null ? 0 : l.get(0);
    }

    /** Records that this number has been given (never lowers the count). */
    public void used(String sheet, int no) {
        table();
        jdbc.update("INSERT INTO ops_id_counters (sheet, last_no) VALUES (?, ?) ON DUPLICATE KEY UPDATE last_no = GREATEST(last_no, VALUES(last_no))", sheet, no);
    }
}
