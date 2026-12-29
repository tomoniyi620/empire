package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Every quotation with inverters Empire supplies carries the SD-CTRL control switch: one per inverter, so at least one
 * (owner, 2026-12-29). The quote builder already adds it; a quote put together line by line in the Quotations tab gets
 * it here. Runs after the save is committed, so a quote saved with all its lines at once (the quote builder) is checked
 * whole. Only tops up: a switch already on the quote is never taken off, and accepted quotes are left as they are.
 */
@Component
public class QuoteControlSwitch {

    static final String CODE = "SD-CTRL";
    private static final Logger log = LoggerFactory.getLogger(QuoteControlSwitch.class);

    private final OpsService ops;
    private final TransactionTemplate fresh;

    public QuoteControlSwitch(@Lazy OpsService ops, PlatformTransactionManager tm) {
        this.ops = ops;
        this.fresh = new TransactionTemplate(tm);
        this.fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void syncAfterCommit(String quoteNo, String by) {
        if (quoteNo == null || quoteNo.isBlank()) return;
        Runnable go = () -> {
            try { fresh.executeWithoutResult(s -> sync(quoteNo, by)); } catch (Exception e) { log.warn("Control switch on {}: {}", quoteNo, e.toString()); }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { go.run(); }
            });
        else go.run();
    }

    void sync(String quoteNo, String by) {
        Map<String, List<Map<String, Object>>> all = ops.computedAll();
        Map<String, Object> quote = all.getOrDefault("Quotations", List.of()).stream()
                .filter(q -> quoteNo.equalsIgnoreCase(str(q, "quote_no"))).findFirst().orElse(null);
        if (quote == null || "Accepted".equalsIgnoreCase(str(quote, "status"))) return;
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> i : all.getOrDefault("Items", List.of())) items.put(str(i, "item_code").toUpperCase(Locale.ROOT), i);
        if (!items.containsKey(CODE)) return;
        List<Map<String, Object>> lines = all.getOrDefault("Quotation_Lines", List.of()).stream()
                .filter(l -> quoteNo.equalsIgnoreCase(str(l, "quote_no"))).toList();
        Plan p = plan(lines, items);
        if (p == null) return;
        if (p.existing() != null) {
            ops.systemUpdate("Quotation_Lines", str(p.existing(), "_key"), Map.of("qty", p.qty()), by);
        } else {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("quote_no", str(quote, "quote_no"));
            v.put("item_code_optional", CODE);
            v.put("qty", p.qty());
            v.put("vat_applies", p.vat());
            ops.systemCreate("Quotation_Lines", v, by);
        }
        Audit.note("Added the control switch (SD-CTRL) to a quotation", str(quote, "quote_no"),
                p.inverters() + " inverter(s): " + p.qty() + " " + CODE);
        log.info("Quotation {}: {} set to {} for {} inverter(s)", quoteNo, CODE, p.qty(), p.inverters());
    }

    /** What to do: the SD-CTRL line to raise (or null to add one), its new quantity and VAT; null when nothing is needed. */
    record Plan(Map<String, Object> existing, long qty, String vat, long inverters) {}

    static Plan plan(List<Map<String, Object>> lines, Map<String, Map<String, Object>> items) {
        long inverters = 0, switches = 0;
        Map<String, Object> sdLine = null;
        String vat = "Yes";
        boolean vatSeen = false;
        for (Map<String, Object> l : lines) {
            String code = str(l, "item_code_optional").toUpperCase(Locale.ROOT);
            if (code.isEmpty()) continue;
            long q = Math.round(has(l, "qty") ? num(l, "qty") : 1);
            if (code.equals(CODE)) {
                switches += q;
                if (sdLine == null) sdLine = l;
            } else if ("Inverter".equalsIgnoreCase(str(items.getOrDefault(code, Map.of()), "category"))) {
                inverters += q;
                if (!vatSeen && has(l, "vat_applies")) { vat = str(l, "vat_applies"); vatSeen = true; }
            }
        }
        if (inverters <= 0 || switches >= inverters) return null;
        long missing = inverters - switches;
        if (sdLine != null) return new Plan(sdLine, Math.round(has(sdLine, "qty") ? num(sdLine, "qty") : 1) + missing, vat, inverters);
        return new Plan(null, missing, vat, inverters);
    }
}
