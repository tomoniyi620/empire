package com.empire.investments.ops;

import java.time.LocalDate;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Price changes the owner approved: each one raises or lowers every selling price (the packages, and the markup on
 * custom quotes) by a percentage from its date on (to its end date, for a promotion). Changes add up (+5% then +3% is 1.05 x 1.03). A quotation, sale or
 * lead keeps the prices of its own date, so nothing already quoted or sold changes.
 */
final class PriceChanges {
    private PriceChanges() {}

    static final String SHEET = "Price_Changes";

    /** The price factor in force on a day (1 = the preset prices). */
    static double factor(List<Map<String, Object>> rows, LocalDate day) {
        double f = 1;
        if (rows == null) return f;
        for (Map<String, Object> r : rows) {
            if (!"Approved".equalsIgnoreCase(str(r, "status"))) continue;
            LocalDate from = date(r, "effective_from");
            if (from == null || (day != null && from.isAfter(day))) continue;
            LocalDate ends = date(r, "ends_on");   // a promotion: over after its last day
            if (ends != null && day != null && day.isAfter(ends)) continue;
            f *= 1 + num(r, "change_pct");
        }
        return f;
    }

    /** The approved changes in date order: date and percentage (for the history and the advice). */
    static List<Map<String, Object>> approved(List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) if ("Approved".equalsIgnoreCase(str(r, "status")) && date(r, "effective_from") != null) out.add(r);
        out.sort(Comparator.comparing(r -> date(r, "effective_from")));
        return out;
    }
}
