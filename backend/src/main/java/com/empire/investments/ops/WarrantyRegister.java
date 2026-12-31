package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Warranty Register: filled when a work order is Completed (or later QC passed / Closed). One row for each serialised
 * unit installed (with its serial number), one for each other warranted item, and one for each extended warranty
 * (Solarcare) bought on the sale. Cover starts on the work order's completion date. Rows already there are kept, so
 * an extended warranty bought after installation is simply added. Runs when a work order or extended warranty is
 * saved, and every morning (see DueReminderJob).
 */
@Component
public class WarrantyRegister {

    private static final Logger log = LoggerFactory.getLogger(WarrantyRegister.class);
    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    static final Set<String> DONE = Set.of("completed", "qc passed", "closed");
    /** The quotation's standard terms when Items has no warranty length: panels 10 years, batteries 5, inverters 1. */
    static final Map<String, Integer> DEFAULT_MONTHS = Map.of("panel", 120, "battery", 60, "inverter", 12);

    private final OpsService ops;
    private final Notifier notifier;
    private final TransactionTemplate fresh;

    public WarrantyRegister(@Lazy OpsService ops, Notifier notifier, PlatformTransactionManager tm) {
        this.ops = ops;
        this.notifier = notifier;
        this.fresh = new TransactionTemplate(tm);
        this.fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    static boolean done(Map<String, Object> wo) { return DONE.contains(str(wo, "status").toLowerCase(Locale.ROOT)); }

    static int months(Map<String, Object> item) {
        if (has(item, "warranty_months")) return (int) num(item, "warranty_months");
        return DEFAULT_MONTHS.getOrDefault(str(item, "category").toLowerCase(Locale.ROOT), 0);
    }

    static String ends(LocalDate start, int months) {
        return start == null || months <= 0 ? null : start.plusMonths(months).minusDays(1).toString();
    }

    /** The rows a completed work order should have in the register and does not have yet. */
    static List<Map<String, Object>> missing(Map<String, List<Map<String, Object>>> d, Map<String, Object> wo, LocalDate installed) {
        String woNo = str(wo, "wo_no"), sale = str(wo, "sale_id");
        Map<String, Map<String, Object>> items = new HashMap<>();
        for (Map<String, Object> it : d.getOrDefault("Items", List.of())) items.putIfAbsent(str(it, "item_code").toUpperCase(Locale.ROOT), it);
        Set<String> have = new HashSet<>();
        for (Map<String, Object> r : d.getOrDefault("Warranty_Register", List.of())) {
            if (has(r, "ew_no")) have.add("ew|" + str(r, "ew_no").toUpperCase(Locale.ROOT));
            if (!woNo.equalsIgnoreCase(str(r, "wo_no"))) continue;
            if (has(r, "stock_id")) have.add("unit|" + str(r, "stock_id").toUpperCase(Locale.ROOT));
            else if (has(r, "item_code") && !has(r, "ew_no")) have.add("item|" + str(r, "item_code").toUpperCase(Locale.ROOT));
        }
        List<Map<String, Object>> out = new ArrayList<>();
        Set<String> unitItems = new HashSet<>();
        // serialised units on the work order
        for (Map<String, Object> u : d.getOrDefault("Inventory", List.of())) {
            if (!woNo.equalsIgnoreCase(str(u, "work_order_no"))) continue;
            String st = str(u, "status").toLowerCase(Locale.ROOT);
            if (st.startsWith("returned") || st.startsWith("faulty") || st.startsWith("written")) continue;
            String code = str(u, "item_code").toUpperCase(Locale.ROOT);
            unitItems.add(code);
            String id = has(u, "stock_id") ? str(u, "stock_id") : str(u, "_key");
            if (have.contains("unit|" + id.toUpperCase(Locale.ROOT))) continue;
            Map<String, Object> it = items.getOrDefault(code, Map.of());
            int m = months(it);
            Map<String, Object> r = base(wo, installed);
            r.put("cover", "Manufacturer warranty");
            r.put("item_code", str(u, "item_code"));
            r.put("description", has(it, "description") ? str(it, "description") : str(u, "description"));
            if (has(u, "serial_number")) r.put("serial_number", str(u, "serial_number"));
            r.put("qty", 1);
            r.put("stock_id", id);
            if (m > 0) { r.put("warranty_months", m); r.put("warranty_ends", ends(installed, m)); }
            out.add(r);
        }
        // other items on the work order that carry a warranty (and serialised items with no units recorded)
        for (Map<String, Object> l : d.getOrDefault("WO_Lines", List.of())) {
            if (!woNo.equalsIgnoreCase(str(l, "wo_no")) || !has(l, "item_code")) continue;
            String code = str(l, "item_code").toUpperCase(Locale.ROOT);
            if (unitItems.contains(code) || have.contains("item|" + code)) continue;
            Map<String, Object> it = items.getOrDefault(code, Map.of());
            int m = months(it);
            if (m <= 0) continue;
            double q = num(l, "qty_installed") > 0 ? num(l, "qty_installed") : num(l, "qty_required");
            if (q <= 0) continue;
            Map<String, Object> r = base(wo, installed);
            r.put("cover", "Manufacturer warranty");
            r.put("item_code", str(l, "item_code"));
            r.put("description", str(it, "description"));
            r.put("qty", q);
            r.put("warranty_months", m);
            r.put("warranty_ends", ends(installed, m));
            have.add("item|" + code);
            out.add(r);
        }
        // extended warranties bought on the sale
        if (!sale.isEmpty()) for (Map<String, Object> e : d.getOrDefault("Extended_Warranty", List.of())) {
            if (!sale.equalsIgnoreCase(str(e, "sale_id")) || !has(e, "ew_no")) continue;
            if (str(e, "plan_status").toLowerCase(Locale.ROOT).contains("cancel")) continue;
            if (have.contains("ew|" + str(e, "ew_no").toUpperCase(Locale.ROOT))) continue;
            int years = (int) num(e, "years_covered");
            Map<String, Object> r = base(wo, installed);
            r.put("cover", "Extended warranty (Solarcare)");
            r.put("ew_no", str(e, "ew_no"));
            r.put("description", has(e, "description_on_quote_invoice") ? str(e, "description_on_quote_invoice") : "Solarcare extended warranty");
            r.put("qty", 1);
            if (years > 0) { r.put("warranty_months", years * 12); r.put("warranty_ends", ends(installed, years * 12)); }
            out.add(r);
        }
        return out;
    }

    private static Map<String, Object> base(Map<String, Object> wo, LocalDate installed) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("wo_no", str(wo, "wo_no"));
        if (has(wo, "sale_id")) r.put("sale_id", str(wo, "sale_id"));
        if (has(wo, "customer")) r.put("customer", str(wo, "customer"));
        if (has(wo, "site_address")) r.put("site_address", str(wo, "site_address"));
        if (installed != null) r.put("installed_on", installed.toString());
        return r;
    }

    /** Brings the register up to date for every completed work order; returns the rows added. */
    public synchronized int syncAll(String by) {
        try {
            Map<String, List<Map<String, Object>>> d = ops.computedAll();
            int n = 0;
            for (Map<String, Object> wo : d.getOrDefault("Work_Orders", List.of())) if (done(wo)) n += syncOne(d, wo, by);
            return n;
        } catch (Exception e) {
            log.warn("Warranty register: {}", e.toString());
            return 0;
        }
    }

    private int syncOne(Map<String, List<Map<String, Object>>> d, Map<String, Object> wo, String by) {
        String woNo = str(wo, "wo_no");
        LocalDate installed = date(wo, "actual_completion");
        if (installed == null) {  // completed without a date: today, and the work order gets it too (it starts extended cover)
            installed = LocalDate.now(LAGOS);
            ops.systemUpdate("Work_Orders", woNo, Map.of("actual_completion", installed.toString()), by);
        }
        List<Map<String, Object>> rows = missing(d, wo, installed);
        boolean first = d.getOrDefault("Warranty_Register", List.of()).stream().noneMatch(r -> woNo.equalsIgnoreCase(str(r, "wo_no")));
        for (Map<String, Object> r : rows) ops.systemCreate("Warranty_Register", r, by);
        if (first && !rows.isEmpty() && has(wo, "customer")) {
            // the customer hears that the installation is complete and what is covered
            long units = rows.stream().filter(r -> "Manufacturer warranty".equals(r.get("cover"))).count();
            List<String> ew = rows.stream().filter(r -> r.get("ew_no") != null).map(r -> String.valueOf(r.get("description"))).toList();
            notifier.send(notifier.portalOf(User.Role.CUSTOMER, str(wo, "customer")), null, "Your installation is complete",
                    "Thank you for choosing Empire. Your system was installed on " + installed + " and " + units + " item" + (units == 1 ? " is" : "s are")
                            + " now on our warranty register" + (ew.isEmpty() ? "" : ", with your " + String.join(" and ", ew))
                            + ". We will check in with you over the coming weeks. Questions? Call or chat 09066059936.", "/portal/");
            // Finance and Sales: the job is done (a financed sale's instalments and shutdown box; the customer's thank-you call)
            notifier.send(notifier.staffOf(List.of(User.Department.FINANCE, User.Department.SALES), true), null, "Installation complete: " + str(wo, "customer"),
                    "Work order " + woNo + (has(wo, "sale_id") ? " (sale " + str(wo, "sale_id") + ")" : "") + " was installed on " + installed + "."
                            + " Finance: for a financed sale, check the instalment dates and the shutdown box. Sales: call to thank the customer and ask for referrals.",
                    "/staff/sheet/?s=Work_Orders&k=" + woNo);
        }
        // the units are installed now
        for (Map<String, Object> u : d.getOrDefault("Inventory", List.of())) {
            if (!woNo.equalsIgnoreCase(str(u, "work_order_no"))) continue;
            String st = str(u, "status").toLowerCase(Locale.ROOT);
            if (st.equals("issued to technician") || st.equals("reserved") || st.isEmpty()) {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("status", "Installed");
                if (!has(u, "installed_date")) v.put("installed_date", installed.toString());
                ops.systemUpdate("Inventory", str(u, "_key"), v, by);
            }
        }
        if (!rows.isEmpty()) Audit.note("Warranty register updated", "Work_Orders " + woNo, rows.size() + " row(s) added, cover from " + installed);
        return rows.size();
    }

    /** After the current save is committed, in its own transaction (a problem here never undoes the save). */
    public void syncAfterCommit(String by) {
        Runnable go = () -> {
            try { fresh.executeWithoutResult(s -> syncAll(by)); } catch (Exception e) { log.warn("Warranty register: {}", e.toString()); }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive())
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { go.run(); }
            });
        else go.run();
    }
}
