package com.empire.investments.ops;

import com.empire.investments.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * Admin page "Delete invoices": lists and deletes invoice lines that belong to no invoice (e.g. test lines).
 * Invoices themselves (solar or Automobile) are never shown or deleted here. Admins only.
 */
@Component
public class InvoiceCleanup {

    private static final Logger log = LoggerFactory.getLogger(InvoiceCleanup.class);

    private final OpsService service;
    private final OpsAccess access;
    private final OpsRecordRepository repo;

    public InvoiceCleanup(OpsService service, OpsAccess access, OpsRecordRepository repo) {
        this.service = service;
        this.access = access;
        this.repo = repo;
    }

    private void requireAdmin(User user) {
        if (!access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admins only");
    }

    private static String low(String s) { return s.trim().toLowerCase(Locale.ROOT); }

    public Map<String, Object> list(User user) {
        requireAdmin(user);
        Map<String, List<Map<String, Object>>> d = service.computedAll();
        Map<String, List<Map<String, Object>>> linesByInv = new HashMap<>();
        for (Map<String, Object> l : d.get("Invoice_Lines")) linesByInv.computeIfAbsent(low(str(l, "invoice_no")), k -> new ArrayList<>()).add(l);
        Set<String> known = new HashSet<>();
        for (Map<String, Object> inv : d.get("Invoices")) known.add(low(str(inv, "invoice_no")));
        List<Map<String, Object>> stray = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : linesByInv.entrySet()) {
            if (known.contains(e.getKey())) continue;
            double total = 0;
            List<String> desc = new ArrayList<>();
            for (Map<String, Object> l : e.getValue()) {
                total += num(l, "line_total_incl_vat");
                if (desc.size() < 3) desc.add(str(l, "description_used").isEmpty() ? str(l, "description") : str(l, "description_used"));
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("invoiceNo", str(e.getValue().get(0), "invoice_no"));
            m.put("lines", e.getValue().size());
            m.put("total", total);
            m.put("sample", String.join("; ", desc));
            m.put("lineItems", lineItems(e.getValue()));
            stray.add(m);
        }
        return Map.of("strayLines", stray);
    }

    private static List<Map<String, Object>> lineItems(List<Map<String, Object>> lines) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", l.get("_key"));
            m.put("description", str(l, "description_used").isEmpty() ? str(l, "description") : str(l, "description_used"));
            m.put("qty", num(l, "qty"));
            m.put("unitPrice", num(l, "unit_price_used"));
            m.put("totalExclVat", num(l, "line_total_excl_vat"));
            m.put("vat", num(l, "vat"));
            m.put("totalInclVat", num(l, "line_total_incl_vat"));
            m.put("warrantyNo", str(l, "extended_warranty_no_optional"));
            out.add(m);
        }
        return out;
    }

    /** Deletes invoice lines that belong to no invoice (invoiceNo may be blank). */
    @Transactional
    public Map<String, Object> deleteStrayLines(String invoiceNo, User user) {
        requireAdmin(user);
        String no = invoiceNo == null ? "" : invoiceNo;
        if (!no.isBlank() && repo.findBySheetAndRecordKey("Invoices", no).isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT, no + " is an invoice: its lines are kept");
        int lines = deleteLines(service.computedAll(), no);
        log.info("Admin {} deleted {} stray invoice line(s) marked '{}'", user.getUsername(), lines, no);
        return Map.of("linesDeleted", lines);
    }

    private int deleteLines(Map<String, List<Map<String, Object>>> d, String invoiceNo) {
        int n = 0;
        for (Map<String, Object> l : d.get("Invoice_Lines")) {
            if (!low(str(l, "invoice_no")).equals(low(invoiceNo))) continue;
            Optional<OpsRecord> r = repo.findBySheetAndRecordKey("Invoice_Lines", String.valueOf(l.get("_key")));
            if (r.isPresent()) { repo.delete(r.get()); n++; }
        }
        return n;
    }
}
