package com.empire.investments.ops;

import com.empire.investments.model.User;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * The workbook's Quote_to_Invoice tab: copies the accepted quote's lines onto an invoice that has none yet.
 * The invoice's sale must be the quote's "Sale ID when accepted". The package (if any) becomes the first line.
 * An extended warranty chosen on the quote (plan and term on the line) is added to Extended_Warranty for the
 * sale, keeping the quoted price, and the invoice line points at that EW no. so the register tracks it.
 */
@Component
public class QuoteToInvoice {

    private final OpsService service;
    private final OpsAccess access;

    public QuoteToInvoice(OpsService service, OpsAccess access) {
        this.service = service;
        this.access = access;
    }

    @Transactional
    public Map<String, Object> copy(String invoiceNo, User user) {
        if (!access.canEdit(user, "Invoice_Lines"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can view but not add to Invoice_Lines");
        return copy(invoiceNo, user.getUsername(), (sheet, row) -> {
            if ("Extended_Warranty".equals(sheet) && !access.canEdit(user, "Extended_Warranty"))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The quote has an extended warranty, and you cannot add to Extended_Warranty");
            return String.valueOf(service.create(sheet, row, user).get("key"));
        });
    }

    /** The same copy made by the app itself when a quote is accepted (no one's access is checked). */
    @Transactional
    public Map<String, Object> copyAsSystem(String invoiceNo, String by) {
        return copy(invoiceNo, by, (sheet, row) -> service.systemCreate(sheet, row, by));
    }

    private Map<String, Object> copy(String invoiceNo, String by, java.util.function.BiFunction<String, Map<String, Object>, String> create) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> inv = find(all, "Invoices", "invoice_no", invoiceNo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, invoiceNo + " not found"));
        String no = str(inv, "invoice_no");
        String quoteNo = str(inv, "quote_no");
        if (quoteNo.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No quote is linked to this invoice. On Quotations, set the quote to Accepted and pick this sale in \"Sale ID when accepted\".");
        if (all.get("Invoice_Lines").stream().anyMatch(l -> no.equalsIgnoreCase(str(l, "invoice_no"))))
            throw new ResponseStatusException(HttpStatus.CONFLICT, no + " already has lines: copying would duplicate them.");
        Map<String, Object> quote = find(all, "Quotations", "quote_no", quoteNo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, quoteNo + " not found"));
        Map<String, Object> sale = find(all, "Sales", "sale_id", str(inv, "sale_id")).orElse(Map.of());
        List<Map<String, Object>> lines = all.get("Quotation_Lines").stream()
                .filter(l -> quoteNo.equalsIgnoreCase(str(l, "quote_no"))).toList();

        String pkg = str(quote, "package");
        double pkgPrice = num(quote, "package_price_excl_vat");
        if (lines.isEmpty() && pkgPrice <= 0 && num(quote, "maintenance_price_excl_vat") <= 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, quoteNo + " has no lines to copy");

        int n = 0;
        List<String> ews = new ArrayList<>();
        if (!pkg.isEmpty() && !"Custom".equalsIgnoreCase(pkg) && pkgPrice > 0) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("invoice_no", no);
            row.put("description", pkg + " solar package");
            row.put("qty", 1);
            row.put("unit_price_excl_vat", pkgPrice);
            row.put("vat_applies", "No".equalsIgnoreCase(str(quote, "vat_on_package_blank_yes")) ? "No" : "Yes");
            create.apply("Invoice_Lines", row);
            n++;
        }
        double maint = num(quote, "maintenance_price_excl_vat");
        if (maint > 0) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("invoice_no", no);
            row.put("description", "Yearly maintenance and tech support (year 1)");
            row.put("qty", 1);
            row.put("unit_price_excl_vat", maint);
            row.put("vat_applies", "Yes");
            create.apply("Invoice_Lines", row);
            n++;
            int years = OpsCalculator.maintYears(quote);
            if (years > 1 && num(quote, "maintenance_extra_years_excl_vat") > 0) {
                Map<String, Object> more = new LinkedHashMap<>();
                more.put("invoice_no", no);
                more.put("description", "Yearly maintenance and tech support, years 2 to " + years + " (prepaid)");
                more.put("qty", years - 1);
                more.put("unit_price_excl_vat", maint);
                more.put("vat_applies", "Yes");
                create.apply("Invoice_Lines", more);
                n++;
            }
        }
        for (Map<String, Object> l : lines) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("invoice_no", no);
            row.put("qty", has(l, "qty") ? l.get("qty") : 1);
            row.put("vat_applies", l.get("vat_applies"));
            String ew = str(l, "extended_warranty_no_optional");
            if (ew.isEmpty() && has(l, "warranty_plan")) {
                ew = addWarranty(l, sale, quote, create);
                ews.add(ew);
                // the quote line now points at the plan too, so Extended_Warranty shows the quote as well as the invoice
                service.systemUpdate("Quotation_Lines", str(l, "_key"), Map.of("extended_warranty_no_optional", ew), by);
            }
            if (!ew.isEmpty()) {
                row.put("extended_warranty_no_optional", ew);  // description and price follow the EW row
            } else {
                row.put("description", l.get("description_used"));
                row.put("unit_price_excl_vat", l.get("unit_price_used"));
            }
            create.apply("Invoice_Lines", row);
            n++;
        }
        return Map.of("invoice_no", no, "quote_no", quoteNo, "lines", n, "warranties", ews);
    }

    /** Adds the quoted warranty to Extended_Warranty for the sale. The quoted price is kept if the rates now give another. */
    private String addWarranty(Map<String, Object> line, Map<String, Object> sale, Map<String, Object> quote,
                               java.util.function.BiFunction<String, Map<String, Object>, String> create) {
        String plan = str(line, "warranty_plan");
        int years = "Annual".equalsIgnoreCase(plan) ? 1 : (int) num(line, "warranty_years");
        Map<String, Object> ew = new LinkedHashMap<>();
        ew.put("date_sold_quoted", LocalDate.now(ZoneId.of("Africa/Lagos")).toString());
        ew.put("sale_id", str(sale, "sale_id"));
        ew.put("plan_type", plan);
        if (!"Annual".equalsIgnoreCase(plan)) ew.put("prepaid_term_years_1_10", years);
        Double rate = warrantyPrice(service.settings(), str(sale, "package"), num(sale, "net_price_excl_vat"), false, plan, years);
        double quoted = num(line, "unit_price_used");
        if (rate == null || Math.abs(rate - quoted) > 1) ew.put("price_override_excl_vat", quoted);
        if (has(quote, "prepared_by")) ew.put("sold_by", quote.get("prepared_by"));
        ew.put("notes", "From quote " + str(quote, "quote_no"));
        return create.apply("Extended_Warranty", ew);
    }

    private static Optional<Map<String, Object>> find(Map<String, List<Map<String, Object>>> all, String sheet, String key, String value) {
        return all.getOrDefault(sheet, List.of()).stream().filter(r -> value.equalsIgnoreCase(str(r, key))).findFirst();
    }
}
