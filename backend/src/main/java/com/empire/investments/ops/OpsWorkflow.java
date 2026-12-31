package com.empire.investments.ops;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * The steps that follow on their own once staff save a row, so nobody re-types the same customer or sale:
 * <ul>
 *   <li>A lead marked Converted gets its customer record (found by lead, phone or name, else added from the lead).</li>
 *   <li>A quote marked Accepted becomes a sale (customer, package, price, VAT, referrer, sales employee),
 *       the lead is marked Converted with that sale, and the sale invoice is made with the quote's lines.</li>
 *   <li>A payment that completes the deposit and VAT (the full price for cash) opens a work order, ready to assign.</li>
 * </ul>
 * Every row it adds is written in the audit log and the people whose turn it is are notified.
 */
@Component
public class OpsWorkflow {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final OpsService service;
    private final QuoteToInvoice quoteToInvoice;
    private final Notifier notifier;
    private final WorkOrderStock woStock;
    private final ReferralPayouts referralPayouts;
    private final PurchaseOrderStock poStock;
    private final WarrantyRegister warrantyRegister;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private QuoteControlSwitch controlSwitch;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private PoSender poSender;
    @org.springframework.beans.factory.annotation.Autowired(required = false) @org.springframework.context.annotation.Lazy
    private CustomerNotices customerNotices;

    public OpsWorkflow(@org.springframework.context.annotation.Lazy OpsService service,
                       @org.springframework.context.annotation.Lazy QuoteToInvoice quoteToInvoice, Notifier notifier,
                       @org.springframework.context.annotation.Lazy WorkOrderStock woStock,
                       @org.springframework.context.annotation.Lazy ReferralPayouts referralPayouts,
                       @org.springframework.context.annotation.Lazy PurchaseOrderStock poStock,
                       @org.springframework.context.annotation.Lazy WarrantyRegister warrantyRegister) {
        this.warrantyRegister = warrantyRegister;
        this.referralPayouts = referralPayouts;
        this.poStock = poStock;
        this.service = service;
        this.quoteToInvoice = quoteToInvoice;
        this.notifier = notifier;
        this.woStock = woStock;
    }

    /** What to do after a row was added (before is empty) or changed. */
    public void afterSave(String sheet, String key, Map<String, Object> before, Map<String, Object> now, String by) {
        String st = str(now, "status"), was = str(before, "status");
        // a cheque, a payment or the standing order may complete a customer's finance: managers are told once it is ready
        if (finance != null && List.of("PDC_Register", "Payments", "Customers").contains(sheet)) {
            String customer = "Customers".equals(sheet) ? str(now, "full_name") : str(now, "customer");
            if ("Payments".equals(sheet) && customer.isEmpty())
                customer = find(service.computedAll(), "Sales", "sale_id", str(now, "sale_id")).map(x -> str(x, "customer")).orElse("");
            try { finance.notifyIfReady(customer, notifier); } catch (RuntimeException e) { /* never stops a save */ }
        }
        switch (sheet) {
            case "Leads" -> {
                if ("Converted".equalsIgnoreCase(st) && !"Converted".equalsIgnoreCase(was)) leadConverted(key, by);
            }
            case "Quotations" -> {
                if ("Accepted".equalsIgnoreCase(st) && !"Accepted".equalsIgnoreCase(was)) quoteAccepted(key, by);
            }
            case "Site_Assessments" -> assessmentSaved(key, before, now, by);
            // a quote with inverters gets the SD-CTRL control switch, one per inverter (checked once the save is committed)
            case "Quotation_Lines" -> { if (controlSwitch != null) controlSwitch.syncAfterCommit(str(now, "quote_no"), by); }
            case "Customers" -> {
                if ("Finance".equalsIgnoreCase(str(now, "cash_or_finance")) && !"Finance".equalsIgnoreCase(str(before, "cash_or_finance")))
                    sendFinanceApplication(now, by);
                if ("Approved".equalsIgnoreCase(str(now, "finance_approval")) && !"Approved".equalsIgnoreCase(str(before, "finance_approval")))
                    financeApproved(key, now, by);
            }
            // the customer is told about a new invoice and a confirmed payment (receipt)
            case "Invoices", "Invoice_Lines" -> { if (customerNotices != null) customerNotices.invoiceSaved(str(now, "invoice_no")); }
            case "Payments" -> {
                if (!str(now, "sale_id").isEmpty()) paymentIn(str(now, "sale_id"), key, by);
                if (customerNotices != null) customerNotices.paymentSaved(key, before, now);
                // paid for maintenance or SolarCare: the Maintenance and Extended Warranty tabs get their rows
                if (!str(now, "sale_id").isEmpty() && "Confirmed".equalsIgnoreCase(str(now, "payment_status")) && !OpsCalculator.voided(now))
                    try { paidCover(str(now, "sale_id"), now, key, by); } catch (RuntimeException e) { /* never stops a save */ }
                referralPayouts.syncAfterCommit(by);  // the marketer's commission earned on this payment shows up as due
            }
            case "Work_Orders" -> {
                // completed: installed items and extended warranties go into the Warranty Register
                if (WarrantyRegister.done(now) && (!WarrantyRegister.done(before) || !str(now, "actual_completion").equals(str(before, "actual_completion"))))
                    warrantyRegister.syncAfterCommit(by);
                // the installation is finished: the sale moves from Pending installation to Installed
                if (WarrantyRegister.done(now) && !WarrantyRegister.done(before) && has(now, "sale_id"))
                    find(service.computedAll(), "Sales", "sale_id", str(now, "sale_id"))
                            .filter(s -> "Pending installation".equalsIgnoreCase(str(s, "status")))
                            .ifPresent(s -> {
                                service.systemUpdate("Sales", str(s, "_key"), Map.of("status", "Installed"), by);
                                Audit.note("Sale installed: work order finished", "Sales " + str(s, "sale_id"), str(now, "wo_no"));
                            });
            }
            case "Extended_Warranty" -> warrantyRegister.syncAfterCommit(by);  // bought after installation: added to the register
            case "Purchase_Orders" -> {
                // every purchase order carries a logistics and delivery line: an estimate until the actual cost is typed
                if (before.isEmpty()) logisticsLine(key, by);
                // set to Confirmed by hand: everything still to come is received into stock
                String os = str(now, "order_state");
                if ("Confirmed".equalsIgnoreCase(os) && !"Confirmed".equalsIgnoreCase(str(before, "order_state")) && !before.isEmpty())
                    poStock.receiveAllAsSystem(key, by);
                // set to Sent: the supplier gets it by email and in their portal (unless the print page's button just sent it)
                boolean sentNow = "Sent".equalsIgnoreCase(os) && !"Sent".equalsIgnoreCase(str(before, "order_state"));
                boolean justEmailed = !str(now, PoSender.COLUMN).equals(str(before, PoSender.COLUMN));
                if (sentNow && !justEmailed && poSender != null) poSender.sendAfterCommit(key, by);
                // sent: Finance hears of any deposit the supplier wants before supplying
                if ("Sent".equalsIgnoreCase(os) && !"Sent".equalsIgnoreCase(str(before, "order_state"))) supplierDepositNotice(key, by);
                // cancelled after it was sent: the supplier is told not to supply it
                if ("Cancelled".equalsIgnoreCase(os) && poSender != null
                        && PoSender.WITH_SUPPLIER.contains(str(before, "order_state").toLowerCase(Locale.ROOT)))
                    poSender.cancelled(str(now, "po_no").isEmpty() ? key : str(now, "po_no"), str(now, "supplier"), by);
                // changed after it was sent: the supplier gets the updated order (portal copy, notice and email)
                else if (!sentNow && !before.isEmpty() && poSender != null && PoSender.changes(PoSender.PO_FIELDS, before, now))
                    poSender.changed(str(now, "po_no").isEmpty() ? key : str(now, "po_no"), by);
            }
            // a line added to, changed on or taken off a sent order: the supplier gets the updated order
            case "PO_Lines" -> {
                if (poSender != null && PoSender.changes(PoSender.LINE_FIELDS, before, now)) {
                    poSender.changed(str(now, "po_no"), by);
                    if (!str(before, "po_no").equalsIgnoreCase(str(now, "po_no"))) poSender.changed(str(before, "po_no"), by);
                }
            }
            case "Sales" -> {
                if (!str(now, "referred_by_marketer").equals(str(before, "referred_by_marketer")) || !st.equals(was))
                    referralPayouts.syncAfterCommit(by);
                // a super admin authorised a financed installation: it goes to Operations if the deposit is in
                if ("Yes".equalsIgnoreCase(str(now, "install_authorised")) && !"Yes".equalsIgnoreCase(str(before, "install_authorised")))
                    paymentIn(key, "authorised by " + by, by);
            }
            // ---- automobile
            case "Auto_Marketer_Referrals" -> {
                if (before.isEmpty()) referralToLead(key, by);
                else if (!st.equals(was)) {
                    mirrorStatus("Auto_Marketer_Referrals", key, st, by);
                    autoReferralNotice(key, now, st);  // the marketer hears how their referral is going
                    if (st.startsWith("Closed"))
                        find(service.computedAll(), "Auto_Leads", "referral_no", key).ifPresent(l -> autoLeadClosed(str(l, "lead_id"), by));
                }
            }
            case "Auto_Leads" -> {
                if (!before.isEmpty() && !st.equals(was)) {
                    mirrorStatus("Auto_Leads", key, st, by);
                    if (st.startsWith("Closed")) autoLeadClosed(key, by);
                }
            }
            case "Auto_Quotations" -> {
                String out = str(now, "outcome");
                if ("Accepted".equalsIgnoreCase(out) && !"Accepted".equalsIgnoreCase(str(before, "outcome"))) autoQuoteAccepted(key, by);
            }
            case "Auto_Sales" -> {
                if (before.isEmpty()) {
                    carSold(str(now, "car_id"), by);
                    saleTypedIn(now, by);
                }
            }
            case "Auto_Buyer_Payments" -> {
                carPaymentIn(str(now, "car_id"), key, by);
                if (customerNotices != null) customerNotices.autoSaved(sheet, key, now);
            }
            // the buyer, fleet operator or car owner hears about their invoice, payments and statement
            case "Auto_Invoices", "Auto_Vendor_Payments", "Auto_Client_Payments", "Auto_Client_Statements" -> {
                if (customerNotices != null) customerNotices.autoSaved(sheet, key, now);
            }
            // a car at the port (Operations clears it) or in the showroom (Sales can sell it)
            case "Auto_Vehicles" -> {
                if (!before.isEmpty() && !st.equalsIgnoreCase(was)) carStage(now, st, by);
            }
            default -> { }
        }
    }

    /**
     * Before a quote is saved: a quote started from a lead with no customer chosen gets the lead's customer
     * (found, or added from the lead), and on Automobile the lead's phone too.
     */
    public void prefill(String sheet, Map<String, Object> row, String by) {
        if (sheet.equals("Sales")) {
            // whoever referred the customer (marketer or employee) follows them onto a sale typed in by hand
            // new sales only: an older sale is never given a referrer (and a commission) by being edited
            if (has(row, "sale_id") || (has(row, "referred_by_marketer") && has(row, "referred_by_employee"))) return;
            Map<String, List<Map<String, Object>>> all = service.computedAll();
            Map<String, Object> c = find(all, "Customers", "full_name", str(row, "customer")).orElse(null);
            if (c == null) return;
            Map<String, Object> lead = find(all, "Leads", "lead_id", str(c, "lead_id_if_from_a_lead")).orElse(Map.of());
            String m = has(c, "referred_by_marketer") ? str(c, "referred_by_marketer") : str(lead, "marketer");
            String e = has(c, "referred_by_employee") ? str(c, "referred_by_employee") : str(lead, "referring_employee");
            if (!has(row, "referred_by_marketer") && !m.isEmpty() && find(all, "Marketers", "name", m).isPresent()) row.put("referred_by_marketer", m);
            if (!has(row, "referred_by_employee") && !e.isEmpty()) row.put("referred_by_employee", e);
            return;
        }
        if (sheet.equals("Payments") && !has(row, "payment_id") && has(row, "sale_id")) {
            Map<String, List<Map<String, Object>>> all = service.computedAll();
            // a new payment with no type: full payment, deposit + VAT, VAT, deposit or instalment, from the sale
            if (!has(row, "payment_type") && num(row, "amount") > 0)
                find(all, "Sales", "sale_id", str(row, "sale_id")).ifPresent(s -> {
                    String kind = PaymentKind.guess(s, num(row, "amount"));
                    if (!kind.isEmpty()) row.put("payment_type", kind);
                });
            // paid towards the sale: it counts on the sale's invoice (and the SolarCare plan on it), when the sale has one
            String t = str(row, "payment_type");
            if (!has(row, "invoice_no") && !"Maintenance fee".equalsIgnoreCase(t) && !"Default charge".equalsIgnoreCase(t)) {
                List<Map<String, Object>> inv = all.getOrDefault("Invoices", List.of()).stream()
                        .filter(i -> str(row, "sale_id").equalsIgnoreCase(str(i, "sale_id")) && "Sale invoice".equalsIgnoreCase(str(i, "invoice_type"))).toList();
                if (inv.size() == 1) row.put("invoice_no", inv.get(0).get("invoice_no"));
            }
            return;
        }
        if (sheet.equals("Customers") && has(row, "lead_id_if_from_a_lead") && !has(row, "customer_id")) {
            // a customer from a lead keeps who referred them
            find(service.computedAll(), "Leads", "lead_id", str(row, "lead_id_if_from_a_lead")).ifPresent(l -> {
                if (!has(row, "referred_by_marketer") && has(l, "marketer")) row.put("referred_by_marketer", l.get("marketer"));
                if (!has(row, "referred_by_employee") && has(l, "referring_employee")) row.put("referred_by_employee", l.get("referring_employee"));
                String type = customerTypeFromLead(l);
                if (!has(row, "type") && !type.isEmpty()) row.put("type", type);
            });
            return;
        }
        if (sheet.equals("Site_Assessments")) {
            // booked from a lead: the customer's name, phone and address come from it; a new booking starts as Booked
            if (!has(row, "status")) row.put("status", "Booked");
            if ("Done".equalsIgnoreCase(str(row, "status")) && !has(row, "date_done")) row.put("date_done", today());
            if (has(row, "lead_id")) find(service.computedAll(), "Leads", "lead_id", str(row, "lead_id")).ifPresent(l -> {
                if (!has(row, "customer_name")) row.put("customer_name", l.get("lead_name"));
                if (!has(row, "phone") && has(l, "phone")) row.put("phone", l.get("phone"));
                if (!has(row, "site_address") && has(l, "location_address")) row.put("site_address", l.get("location_address"));
                // a marketer's solar needs simulation: its appliance list starts the assessment's power needs
                if (!has(row, "load_list") && has(l, "load_list")) row.put("load_list", l.get("load_list"));
            });
            return;
        }
        if (sheet.equals("Quotations")) quoteDates(row, LocalDate.now(LAGOS), service.settings().path("quoteValidDays").asInt(21));
        if (sheet.equals("Quotations") && has(row, "assessment_id") && !has(row, "lead_id")) {
            find(service.computedAll(), "Site_Assessments", "assessment_id", str(row, "assessment_id"))
                    .filter(a -> has(a, "lead_id")).ifPresent(a -> row.put("lead_id", a.get("lead_id")));
        }
        if (!has(row, "lead_id")) return;
        if (sheet.equals("Quotations") && !has(row, "customer")) {
            Map<String, List<Map<String, Object>>> all = service.computedAll();
            find(all, "Leads", "lead_id", str(row, "lead_id")).ifPresent(l -> row.put("customer", customerFor(all, l, by)));
        } else if (sheet.equals("Auto_Quotations") && !has(row, "customer_name")) {
            Map<String, List<Map<String, Object>>> all = service.computedAll();
            find(all, "Auto_Leads", "lead_id", str(row, "lead_id")).ifPresent(l -> {
                String name = autoParty(all, "Auto_Customers", "full_name", str(l, "lead_name"), str(l, "phone"), str(l, "email"),
                        str(l, "location"), "From lead " + str(l, "lead_id"), by);
                if (name != null) row.put("customer_name", name);
                if (!has(row, "phone") && has(l, "phone")) row.put("phone", l.get("phone"));
            });
        }
    }

    /** A new quote: dated today when no date is given, and valid for quoteValidDays (3 weeks) from its date unless a date is typed. */
    static void quoteDates(Map<String, Object> row, LocalDate today, int validDays) {
        if (!has(row, "quote_date")) row.put("quote_date", today.toString());
        if (has(row, "valid_until")) return;
        LocalDate from;
        try { from = LocalDate.parse(str(row, "quote_date").substring(0, 10)); } catch (RuntimeException e) { from = today; }
        row.put("valid_until", from.plusDays(validDays > 0 ? validDays : 21).toString());
    }

    private static String today() {
        return LocalDate.now(LAGOS).toString();
    }

    private static Optional<Map<String, Object>> find(Map<String, List<Map<String, Object>>> all, String sheet, String col, String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        return all.getOrDefault(sheet, List.of()).stream().filter(r -> value.trim().equalsIgnoreCase(str(r, col))).findFirst();
    }

    private static String digits(String phone) {
        String d = phone == null ? "" : phone.replaceAll("\\D", "");
        return d.length() > 10 ? d.substring(d.length() - 10) : d;
    }

    // ------------------------------------------------------------------ lead -> customer

    private void leadConverted(String leadId, String by) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        find(all, "Leads", "lead_id", leadId).ifPresent(lead -> customerFor(all, lead, by));
    }

    private static final java.util.regex.Pattern BED_PACKAGE = java.util.regex.Pattern.compile("\\(\\d+\\s*bed\\)", java.util.regex.Pattern.CASE_INSENSITIVE),
            BUSINESS_WORDS = java.util.regex.Pattern.compile("\\b(business|commercial|shop|office)", java.util.regex.Pattern.CASE_INSENSITIVE),
            HOME_WORD = java.util.regex.Pattern.compile("\\bhome\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** A customer's Type (Home or Business) from their lead: a bedroom package is a home; otherwise what the notes say. "" when unclear. */
    static String customerTypeFromLead(Map<String, Object> lead) {
        if (lead == null) return "";
        if (BED_PACKAGE.matcher(str(lead, "package_interest")).find()) return "Home";
        String notes = str(lead, "notes");
        if (BUSINESS_WORDS.matcher(notes).find()) return "Business";
        if (HOME_WORD.matcher(notes).find()) return "Home";
        return "";
    }

    /**
     * The lead's customer: the one already linked to the lead, else one with the same phone or name (now linked),
     * else a new customer made from the lead. Returns the customer's name (Customers are picked by name).
     */
    private String customerFor(Map<String, List<Map<String, Object>>> all, Map<String, Object> lead, String by) {
        String leadId = str(lead, "lead_id");
        Optional<Map<String, Object>> linked = find(all, "Customers", "lead_id_if_from_a_lead", leadId);
        if (linked.isPresent()) return str(linked.get(), "full_name");
        String name = str(lead, "lead_name"), phone = digits(str(lead, "phone"));
        List<Map<String, Object>> customers = all.getOrDefault("Customers", List.of());
        Map<String, Object> same = null;
        if (phone.length() >= 7)
            same = customers.stream().filter(c -> phone.equals(digits(str(c, "phone"))) || phone.equals(digits(str(c, "whatsapp"))))
                    .findFirst().orElse(null);
        if (same == null)
            same = customers.stream().filter(c -> name.equalsIgnoreCase(str(c, "full_name"))
                    && (phone.isEmpty() || digits(str(c, "phone")).isEmpty() || phone.equals(digits(str(c, "phone"))))).findFirst().orElse(null);
        if (same != null) {
            if (!has(same, "lead_id_if_from_a_lead")) {
                service.systemUpdate("Customers", str(same, "_key"), Map.of("lead_id_if_from_a_lead", leadId), by);
                Audit.note("Linked a customer to their lead", "Customers " + str(same, "customer_id"), leadId);
            }
            return str(same, "full_name");
        }
        // customers are chosen by name, so a different person with the same name gets the lead no. added
        String fullName = name;
        if (customers.stream().anyMatch(c -> name.equalsIgnoreCase(str(c, "full_name")))) fullName = name + " (" + leadId + ")";
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("full_name", fullName);
        c.put("phone", lead.get("phone"));
        c.put("whatsapp", lead.get("phone"));
        c.put("email", lead.get("email"));
        c.put("address_with_landmark", lead.get("location_address"));
        c.put("referred_by_marketer", lead.get("marketer"));
        c.put("referred_by_employee", lead.get("referring_employee"));
        String type = customerTypeFromLead(lead);
        if (!type.isEmpty()) c.put("type", type);
        c.put("date_added", today());
        c.put("lead_id_if_from_a_lead", leadId);
        c.put("notes", "Added from lead " + leadId);
        String key = service.systemCreate("Customers", c, by);
        Audit.note("Added a customer from a converted lead", "Customers " + key, leadId + ": " + fullName);
        all.get("Customers").add(new LinkedHashMap<>(Map.of("_key", key, "customer_id", key, "full_name", fullName,
                "lead_id_if_from_a_lead", leadId)));
        return fullName;
    }

    // ------------------------------------------------------------------ quote -> sale and invoice

    private void quoteAccepted(String quoteNo, String by) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> quote = find(all, "Quotations", "quote_no", quoteNo).orElse(null);
        if (quote == null) return;
        Map<String, Object> lead = find(all, "Leads", "lead_id", str(quote, "lead_id")).orElse(null);
        String customer = str(quote, "customer");
        if (lead == null) {
            Map<String, Object> c = find(all, "Customers", "full_name", customer).orElse(null);
            if (c != null) lead = find(all, "Leads", "lead_id", str(c, "lead_id_if_from_a_lead")).orElse(null);
        }
        if (customer.isEmpty() && lead != null) customer = customerFor(all, lead, by);
        if (customer.isEmpty()) return;
        if (lead != null && find(all, "Customers", "lead_id_if_from_a_lead", str(lead, "lead_id")).isEmpty()) {
            String leadId = str(lead, "lead_id");
            find(all, "Customers", "full_name", customer).ifPresent(c -> {
                if (!has(c, "lead_id_if_from_a_lead"))
                    service.systemUpdate("Customers", str(c, "_key"), Map.of("lead_id_if_from_a_lead", leadId), by);
            });
        }

        String saleId = str(quote, "sale_id_when_accepted");
        boolean newSale = saleId.isEmpty();
        if (newSale) {
            saleId = addSale(all, quote, lead, customer, by);
            service.systemUpdate("Quotations", quoteNo, Map.of("sale_id_when_accepted", saleId), by);
        }
        if (lead != null && str(lead, "converted_sale_id").isEmpty())
            service.systemUpdate("Leads", str(lead, "_key"), Map.of("converted_sale_id", saleId, "status", "Converted"), by);

        // the sale invoice with the quote's lines, unless the sale already has one
        final String sid = saleId;
        String invoiceNo = "";
        boolean hasInvoice = all.getOrDefault("Invoices", List.of()).stream().anyMatch(i -> sid.equalsIgnoreCase(str(i, "sale_id")));
        if (!hasInvoice) {
            Map<String, Object> inv = new LinkedHashMap<>();
            inv.put("invoice_date", today());
            inv.put("sale_id", saleId);
            inv.put("invoice_type", "Sale invoice");
            inv.put("notes", "From accepted quote " + quoteNo);
            invoiceNo = service.systemCreate("Invoices", inv, by);
            quoteToInvoice.copyAsSystem(invoiceNo, by);
            Audit.note("Made the invoice for an accepted quote", "Invoices " + invoiceNo, quoteNo + " / " + saleId);
        }

        notifier.send(notifier.staffOf(List.of(User.Department.FINANCE, User.Department.OPERATIONS), true), by,
                "Quote " + quoteNo + " accepted: " + customer,
                "Sale " + saleId + (invoiceNo.isEmpty() ? "" : " and invoice " + invoiceNo)
                        + " are ready. " + ("Financed".equalsIgnoreCase(str(quote, "sale_type"))
                                ? "Next: collect the deposit (with the VAT), then a super admin authorises the installation."
                                : "Next: collect the full payment. The work order opens when it is paid in full."),
                "/staff/sheet/?s=Sales&k=" + saleId);
    }

    private String addSale(Map<String, List<Map<String, Object>>> all, Map<String, Object> quote, Map<String, Object> lead,
                           String customer, String by) {
        String quoteNo = str(quote, "quote_no");
        String pkg = str(quote, "package");
        // the warranty is sold on its own (Extended_Warranty), so the sale price leaves it out
        double wNet = 0, wVat = 0;
        for (Map<String, Object> l : all.getOrDefault("Quotation_Lines", List.of()))
            if (quoteNo.equalsIgnoreCase(str(l, "quote_no")) && (has(l, "warranty_plan") || has(l, "extended_warranty_no_optional"))) {
                wNet += num(l, "line_total_excl_vat");
                wVat += num(l, "vat");
            }
        // so is the yearly maintenance (the sale adds it itself: in the loan, or paid with a cash sale)
        double mNet = num(quote, "maintenance_price_excl_vat"), mExtra = num(quote, "maintenance_extra_years_excl_vat");
        double vatRate = service.settings().path("vatRate").asDouble(0.075);
        double net = num(quote, "subtotal_excl_vat") - wNet - mNet - mExtra;
        double vat = num(quote, "vat") - wVat - round0(mNet * vatRate) - round0(mExtra * vatRate);

        Map<String, Object> s = new LinkedHashMap<>();
        s.put("sale_date", today());
        s.put("customer", customer);
        s.put("package", pkg.isEmpty() ? "Custom" : pkg);
        s.put("sale_type", str(quote, "sale_type").isEmpty() ? "Cash" : str(quote, "sale_type"));
        Double std = pkg.isEmpty() || "Custom".equalsIgnoreCase(pkg) ? null : service.packagePrices().get(pkg);
        if (std == null || Math.abs(std - net) > 1) s.put("price_override_excl_vat", round0(net));
        s.put("yearly_maintenance", mNet > 0 ? "Yes" : "No");
        if (mNet > 0 && has(quote, "maintenance_fee_override")) s.put("maintenance_fee_override", num(quote, "maintenance_fee_override"));
        if (mNet > 0 && OpsCalculator.maintYears(quote) > 1) s.put("maintenance_years", OpsCalculator.maintYears(quote));
        if (Math.abs(round0(net * vatRate) - vat) > 1) s.put("vat", round0(vat));
        String marketer = lead == null ? "" : str(lead, "marketer");
        if (marketer.isEmpty()) {
            String ref = find(all, "Customers", "full_name", customer).map(c -> str(c, "referred_by_marketer")).orElse("");
            if (find(all, "Marketers", "name", ref).isPresent()) marketer = ref;
        }
        if (!marketer.isEmpty()) s.put("referred_by_marketer", marketer);
        // the employee who referred them follows too, so their referral bonus counts
        String employee = lead == null ? "" : str(lead, "referring_employee");
        if (employee.isEmpty()) employee = find(all, "Customers", "full_name", customer).map(c -> str(c, "referred_by_employee")).orElse("");
        if (!employee.isEmpty()) s.put("referred_by_employee", employee);
        if (has(quote, "prepared_by")) s.put("sales_employee_override", quote.get("prepared_by"));
        s.put("status", "Pending installation");
        s.put("notes", "From accepted quote " + quoteNo);
        String saleId = service.systemCreate("Sales", s, by);
        Audit.note("Added a sale from an accepted quote", "Sales " + saleId, quoteNo + ": " + customer);
        return saleId;
    }

    // ------------------------------------------------------------------ site assessment

    /** A booking moves its lead to "Assessment booked", a finished assessment to "Assessed"; the assessor hears of a new booking. */
    private void assessmentSaved(String key, Map<String, Object> before, Map<String, Object> now, String by) {
        String st = str(now, "status"), was = str(before, "status");
        String leadStatus = "Done".equalsIgnoreCase(st) ? "Assessed" : "Booked".equalsIgnoreCase(st) ? "Assessment booked" : "";
        if (!leadStatus.isEmpty() && has(now, "lead_id") && !st.equalsIgnoreCase(was)) {
            Map<String, List<Map<String, Object>>> all = service.computedAll();
            find(all, "Leads", "lead_id", str(now, "lead_id")).ifPresent(l -> {
                String ls = str(l, "status");
                if (ls.isEmpty() || List.of("New", "Contacted", "Qualified", "Assessment booked").stream().anyMatch(ls::equalsIgnoreCase))
                    service.findKey("Leads", "lead_id", str(now, "lead_id")).ifPresent(k ->
                            service.systemUpdate("Leads", k, Map.of("status", leadStatus, "last_contact", today()), by));
            });
        }
        String tech = str(now, "assessor_technician"), staff = str(now, "assessor_staff");
        boolean newJob = !"Done".equalsIgnoreCase(st) && !"Cancelled".equalsIgnoreCase(st)
                && (!tech.equalsIgnoreCase(str(before, "assessor_technician")) || !staff.equalsIgnoreCase(str(before, "assessor_staff"))
                    || !str(now, "booked_for").equals(str(before, "booked_for")) || !str(now, "booked_time").equals(str(before, "booked_time")));
        customerNotice(key, before, now, newJob, by);
        // cancelled: the technician and the staff assessor are told not to go
        if ("Cancelled".equalsIgnoreCase(st) && !"Cancelled".equalsIgnoreCase(str(before, "status")) && !before.isEmpty()) {
            String what = str(now, "customer_name") + ", " + str(now, "site_address")
                    + (has(now, "booked_for") ? ", " + (str(now, "booked_for") + " " + str(now, "booked_time")).trim() : "") + " (" + key + ")";
            if (!tech.isEmpty() && (!service.testRow("Site_Assessments", "assessment_id", key) || service.testRow("Technicians", "name", tech)))
                notifier.send(notifier.portalOf(User.Role.TECHNICIAN, tech), null, "Site assessment cancelled",
                        what + " is cancelled. Do not go to the site.", "/portal/?as=TECHNICIAN");
            if (!staff.isEmpty())
                notifier.send(notifier.staffOf(List.of(User.Department.SALES, User.Department.OPERATIONS), false), by, "Site assessment cancelled: " + staff,
                        what + " is cancelled.", "/staff/assessment/?id=" + key);
            return;
        }
        if (!newJob) return;
        String when = (str(now, "booked_for") + " " + str(now, "booked_time")).trim();
        String body = str(now, "customer_name") + ", " + str(now, "site_address") + (when.isEmpty() ? "" : ", on " + when)
                + (has(now, "site_contact_name") || has(now, "site_contact_phone") ? ". Meet " + (str(now, "site_contact_name") + " " + str(now, "site_contact_phone")).trim() + " on site" : "")
                + " (" + key + ").";
        // a test account's assessment only reaches a test technician (owner, 2026-12-28)
        if (!tech.isEmpty() && (!service.testRow("Site_Assessments", "assessment_id", key) || service.testRow("Technicians", "name", tech)))
            notifier.send(notifier.portalOf(User.Role.TECHNICIAN, tech), null, "Site assessment booked", body + " Fill in the assessment in your portal on site.", "/portal/?as=TECHNICIAN");
        if (!staff.isEmpty())
            notifier.send(notifier.staffOf(List.of(User.Department.SALES, User.Department.OPERATIONS), false), by, "Site assessment booked: " + staff,
                    body + " Open Site assessments to fill it in on site.", "/staff/assessment/?id=" + key);
    }

    /**
     * The customer hears in their portal (if they have a login) when their assessment is booked, moved or cancelled.
     * People with no login yet (most leads) are sent the same by staff, by WhatsApp or SMS from the booking.
     */
    private void customerNotice(String key, Map<String, Object> before, Map<String, Object> now, boolean newJob, String by) {
        String customer = str(now, "customer_name"), st = str(now, "status");
        if (customer.isEmpty()) return;
        try {
            java.util.Set<String> to = notifier.portalOf(User.Role.CUSTOMER, customer);
            if (to.isEmpty()) return;
            if ("Cancelled".equalsIgnoreCase(st) && !st.equalsIgnoreCase(str(before, "status"))) {
                notifier.send(to, null, "Your site assessment is cancelled",
                        "Your site assessment (" + key + ") has been cancelled. Message us here or call 09066059936 to book a new time.", "/portal/");
                return;
            }
            if (!newJob || !has(now, "booked_for")) return;
            boolean moved = has(before, "booked_for") && (!str(now, "booked_for").equals(str(before, "booked_for"))
                    || !str(now, "booked_time").equals(str(before, "booked_time")));
            String when = (str(now, "booked_for") + (has(now, "booked_time") ? " at " + str(now, "booked_time") : "")).trim();
            String who = has(now, "assessor_technician") ? str(now, "assessor_technician") : "";
            notifier.send(to, null, moved ? "Your site assessment has a new date" : "Your site assessment is booked",
                    "Your free site assessment is " + (moved ? "now " : "") + "on " + when + " at " + str(now, "site_address") + "."
                            + (who.isEmpty() ? " Our assessor" : " " + who + ", our assessor,") + " will check your roof, wiring and appliances to size the right system."
                            + " Need another time? Message us here or call 09066059936 (" + key + ").", "/portal/");
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(OpsWorkflow.class).warn("Site assessment notice to the customer failed: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ customer on finance -> the finance application

    /**
     * A customer marked as buying on finance is sent the finance application form (their details, 2 guarantors and the
     * documents in Agreement clause 5.3) in their portal. With no portal login yet, Sales and Finance are told to make one.
     */
    private void sendFinanceApplication(Map<String, Object> customer, String by) {
        String name = str(customer, "full_name");
        if (finance != null && !finance.financingOn()) {
            // financing is switched off: the customer could not send the form, so they are not asked to
            notifier.send(notifier.staffOf(List.of(User.Department.SALES, User.Department.FINANCE), true), null,
                    "Financing is switched off: " + name,
                    name + " is marked as buying on finance, but financed packages are switched off (Settings), so the customer cannot send"
                            + " a finance application. Sell for cash, or ask an admin to switch financing on and set Cash or finance again.",
                    "/staff/sheet/?s=Customers");
            Audit.note("Finance application not sent: financing is off", "Customers " + name, null);
            return;
        }
        Set<String> logins = notifier.portalOf(User.Role.CUSTOMER, name);
        if (!logins.isEmpty()) {
            notifier.send(logins, null, "Your finance application",
                    "To buy on finance, please fill in the finance application: your details, your 2 guarantors and your documents"
                            + " (ID, proof of address, 6 months' bank statements and an HR letter). Finance is subject to approval.",
                    "/portal/form/?t=FINANCE_APPLICATION");
            Audit.note("Sent the finance application form", "Customers " + name, String.join(", ", logins));
        } else {
            notifier.send(notifier.staffOf(List.of(User.Department.SALES, User.Department.FINANCE), true), null,
                    "Finance application not sent: " + name,
                    name + " is marked as buying on finance but has no customer portal login yet. Create their login (Staff → Portal accounts)"
                            + " so they can fill in the finance application.", "/staff/sheet/?s=Customers");
        }
    }

    private com.empire.investments.portal.FinanceApproval finance;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setFinance(@org.springframework.context.annotation.Lazy com.empire.investments.portal.FinanceApproval f) { this.finance = f; }

    /** The manager approved the finance: KYC complete, the Word copy of the whole application kept, the customer and Finance told. */
    private void financeApproved(String key, Map<String, Object> customer, String by) {
        String name = str(customer, "full_name");
        if (!"Yes".equalsIgnoreCase(str(customer, "kyc_and_both_guarantors_documents_complete")))
            service.systemUpdate("Customers", key, Map.of("kyc_and_both_guarantors_documents_complete", "Yes"), by);
        String filed = finance == null ? null : finance.fileCopy(key, name, by);
        notifier.send(notifier.portalOf(User.Role.CUSTOMER, name), null, "Your finance is approved",
                "Empire approved your finance. We will call you to plan your installation.", "/portal/");
        notifier.send(notifier.staffOf(List.of(User.Department.FINANCE, User.Department.SALES), true), by, "Finance approved: " + name,
                name + "'s finance was approved by " + by + "." + (filed == null ? "" : " The Word copy (" + filed + ") is on the customer's row, to file in"
                        + " Finance Application Forms\\Application.") + " A super admin can now authorise the installation on the sale.", "/staff/sheet/?s=Customers&k=" + key);
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.transaction.PlatformTransactionManager txManager;

    /** A purchase order was sent: when the supplier wants a deposit, Finance is told to pay it (after the save, with its figures). */
    private void supplierDepositNotice(String key, String by) {
        // after the commit, in a transaction of its own (work done in afterCommit would otherwise not be saved)
        Runnable go = () -> {
            if (txManager == null) return;
            org.springframework.transaction.support.TransactionTemplate tx = new org.springframework.transaction.support.TransactionTemplate(txManager);
            tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            try {
                tx.executeWithoutResult(t -> find(service.computedAll(), "Purchase_Orders", "_key", key).ifPresent(po -> {
                    double due = num(po, "deposit_due") - num(po, "deposit_paid");
                    if (due < 1) return;
                    notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), by, "Supplier deposit to pay: " + str(po, "po_no"),
                            String.format(Locale.ROOT, "Purchase order %s to %s was sent. The supplier's deposit of ₦%,.0f is due before they supply. Pay it and record it on the order.",
                                    str(po, "po_no"), str(po, "supplier"), due), "/staff/sheet/?s=Purchase_Orders&k=" + key);
                }));
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger(OpsWorkflow.class).warn("Supplier deposit notice: {}", e.toString());
            }
        };
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                @Override public void afterCommit() { go.run(); }
            });
        else go.run();
    }

    // ------------------------------------------------------------------ payment -> work order

    static final String SOLARCARE_PAYMENT = "SolarCare (extended warranty)";

    /**
     * After a confirmed payment: a maintenance fee paid adds that year to the Maintenance tab; the money due before
     * installation paid on a sale with yearly maintenance adds year 1; a SolarCare payment on a sale with no plan in
     * force adds an Annual plan to the Extended Warranty tab. Rows already there are left alone.
     */
    void paidCover(String saleId, Map<String, Object> pay, String payKey, String by) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> sale = find(all, "Sales", "sale_id", saleId).orElse(null);
        if (sale == null || "Cancelled".equalsIgnoreCase(str(sale, "status"))) return;
        String type = str(pay, "payment_type"), payId = str(pay, "payment_id").isEmpty() ? payKey : str(pay, "payment_id");
        Set<Integer> years = new HashSet<>();
        for (Map<String, Object> m : all.getOrDefault("Maintenance", List.of()))
            if (saleId.equalsIgnoreCase(str(m, "sale_id"))) years.add(Math.max(1, (int) num(m, "maintenance_year_1_2_3")));

        if ("Maintenance fee".equalsIgnoreCase(type)) {
            int y = (int) num(pay, "instalment_no_maintenance_year");
            if (y <= 0) {
                y = years.isEmpty() ? 1 : Collections.max(years) + 1;
                // the payment says which year it pays, so the Maintenance row counts it as paid
                service.systemUpdate("Payments", payKey, Map.of("instalment_no_maintenance_year", y), by);
            }
            if (!years.contains(y)) maintenanceRow(sale, y, str(pay, "invoice_no"), "Paid with " + payId, by);
            return;
        }
        if (SOLARCARE_PAYMENT.equalsIgnoreCase(type)) {
            String today = LocalDate.now(ZoneId.of("Africa/Lagos")).toString();
            boolean inForce = all.getOrDefault("Extended_Warranty", List.of()).stream()
                    .filter(e -> saleId.equalsIgnoreCase(str(e, "sale_id")) && !"Cancelled".equalsIgnoreCase(str(e, "plan_status")))
                    .anyMatch(e -> str(e, "cover_ends").isEmpty() || str(e, "cover_ends").compareTo(today) >= 0);
            if (inForce) return;
            Map<String, Object> ew = new LinkedHashMap<>();
            ew.put("date_sold_quoted", today);
            ew.put("sale_id", saleId);
            ew.put("plan_type", "Annual");
            ew.put("notes", String.format(Locale.ROOT, "Paid with %s (₦%,.0f incl. VAT)", payId, num(pay, "amount")));
            String no = service.systemCreate("Extended_Warranty", ew, by);
            Audit.note("SolarCare plan added from a payment", "Extended_Warranty " + no, saleId + " " + payId);
            return;
        }
        // year 1 of yearly maintenance comes with the money due before installation
        boolean hasMaint = "Yes".equalsIgnoreCase(str(sale, "yearly_maintenance")) || num(sale, "maintenance_added_to_loan") > 0;
        int prepaid = OpsCalculator.maintYears(sale);
        boolean allThere = true;
        for (int y = 1; y <= prepaid; y++) if (!years.contains(y)) allThere = false;
        if (!hasMaint || allThere) return;
        double paid = 0;
        for (Map<String, Object> p : all.getOrDefault("Payments", List.of())) {
            if (!saleId.equalsIgnoreCase(str(p, "sale_id")) || OpsCalculator.voided(p)) continue;
            String ps = str(p, "payment_status"), t = str(p, "payment_type");
            if (!ps.isEmpty() && !"Confirmed".equalsIgnoreCase(ps)) continue;
            if ("Maintenance fee".equalsIgnoreCase(t) || "Default charge".equalsIgnoreCase(t)) continue;
            paid += num(p, "amount");
        }
        boolean financed = "Financed".equalsIgnoreCase(str(sale, "sale_type"));
        double due = financed ? num(sale, "upfront_due_incl_vat") : num(sale, "total_payable_by_customer_incl_vat");
        if (due > 0 && paid >= due - 1)
            for (int y = 1; y <= prepaid; y++) {
                if (years.contains(y)) continue;
                maintenanceRow(sale, y, "", y == 1 ? "Paid with the " + (financed ? "deposit (in the amount financed)" : "full payment")
                        : "Prepaid with the " + (financed ? "deposit" : "full payment") + " (" + prepaid + " years prepaid)", by);
            }
    }

    private void maintenanceRow(Map<String, Object> sale, int year, String invoice, String note, String by) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sale_id", str(sale, "sale_id"));
        m.put("maintenance_year_1_2_3", year);
        if (!invoice.isEmpty()) m.put("invoice_no", invoice);
        m.put("visit_report_notes", note);
        String no = service.systemCreate("Maintenance", m, by);
        Audit.note("Maintenance year added from a payment", "Maintenance " + no, str(sale, "sale_id") + " year " + year + ": " + note);
    }

    private void paymentIn(String saleId, String paymentId, String by) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> sale = find(all, "Sales", "sale_id", saleId).orElse(null);
        if (sale == null || "Cancelled".equalsIgnoreCase(str(sale, "status"))) return;
        if (all.getOrDefault("Work_Orders", List.of()).stream().anyMatch(w -> saleId.equalsIgnoreCase(str(w, "sale_id")))) return;
        // money actually received: confirmed payments (pending ones are not in yet), not maintenance fees or charges
        double paid = 0;
        for (Map<String, Object> p : all.getOrDefault("Payments", List.of())) {
            if (!saleId.equalsIgnoreCase(str(p, "sale_id")) || OpsCalculator.voided(p)) continue;
            String ps = str(p, "payment_status"), t = str(p, "payment_type");
            if (!ps.isEmpty() && !"Confirmed".equalsIgnoreCase(ps)) continue;
            if ("Maintenance fee".equalsIgnoreCase(t) || "Default charge".equalsIgnoreCase(t)) continue;
            paid += num(p, "amount");
        }
        boolean financed = "Financed".equalsIgnoreCase(str(sale, "sale_type"));
        // before installation: financed pays the deposit, all the VAT and any SolarCare plan; cash pays the full total (SolarCare included)
        double deposit = num(sale, "upfront_due_incl_vat") > 0 ? num(sale, "upfront_due_incl_vat") : num(sale, "deposit_excl_vat") + num(sale, "vat");
        double total = num(sale, "total_payable_by_customer_incl_vat");
        if (financed) {
            // instalments: the deposit in, then a super admin authorises the installation
            if (deposit <= 0 || paid < deposit - 1) return;
            if (!"Yes".equalsIgnoreCase(str(sale, "install_authorised"))) {
                if (!paymentId.startsWith("authorised"))
                    notifier.send(notifier.superAdmins(), by, "Authorise installation: " + str(sale, "customer"),
                            "The deposit on financed sale " + saleId + " (" + str(sale, "package") + ") is in. Open the sale and set Installation authorised to Yes"
                                    + " to send it to Operations for the purchase order and work order.", "/staff/sheet/?s=Sales&k=" + saleId);
                return;
            }
        } else if (total <= 0 || paid < total - 1) {
            return; // cash sale: the full payment first
        }
        Map<String, Object> wo = new LinkedHashMap<>();
        wo.put("date_issued", today());
        wo.put("sale_id", saleId);
        wo.put("status", "Planned");
        String notes = (financed ? "Opened when the deposit was in and the installation authorised (" : "Opened when the full payment was received (")
                + paymentId + "). Raise a purchase order for any parts not in stock, then assign a technician and dates.";
        // a custom quote made from a site assessment: the site details go to the technician with the job
        Map<String, Object> quote = find(all, "Quotations", "quote_no", str(sale, "quote_no")).orElse(null);
        Map<String, Object> sa = quote == null || !has(quote, "assessment_id") ? null
                : find(all, "Site_Assessments", "assessment_id", str(quote, "assessment_id")).orElse(null);
        if (sa != null) {
            if (has(sa, "site_address")) wo.put("site_address", sa.get("site_address"));
            notes += " " + assessmentSummary(sa);
        }
        wo.put("notes", notes);
        String woNo = service.systemCreate("Work_Orders", wo, by);
        Audit.note(financed ? "Opened a work order: deposit in, installation authorised" : "Opened a work order: paid in full", "Work_Orders " + woNo, saleId + " / " + paymentId);
        // the parts to install: the quotation's parts list or the package list, adjustable on the work order
        int parts = woStock.fillAsSystem(woNo, saleId, by);
        if (parts > 0) Audit.note("Added the parts list to a work order", "Work_Orders " + woNo, parts + " line(s)");
        notifier.send(notifier.staffOf(List.of(User.Department.OPERATIONS), true), by,
                "Ready to install: raise the PO and assign work order " + woNo,
                str(sale, "customer") + " (" + saleId + ", " + str(sale, "package") + ") " + (financed ? "has paid the deposit and the installation is authorised." : "has paid in full.")
                        + " Raise a purchase order for any parts not in stock, then assign a technician and dates on the work order.",
                "/staff/sheet/?s=Work_Orders&k=" + woNo);
    }

    /** The site details a technician needs, from a site assessment. */
    static String assessmentSummary(Map<String, Object> a) {
        List<String> p = new ArrayList<>();
        if (has(a, "roof_type")) p.add("roof " + str(a, "roof_type") + (has(a, "roof_direction") ? " facing " + str(a, "roof_direction") : ""));
        if (has(a, "shading") && !"None".equalsIgnoreCase(str(a, "shading"))) p.add(str(a, "shading").toLowerCase() + " shading");
        if (has(a, "cable_run_m")) p.add("cable run " + str(a, "cable_run_m") + " m");
        if (has(a, "earthing")) p.add("earthing: " + str(a, "earthing").toLowerCase());
        if (num(a, "existing_inverter_kva") > 0) p.add("customer's own inverter " + str(a, "existing_inverter_kva") + " kVA");
        if (num(a, "existing_battery_kwh") > 0) p.add("customer's own battery " + str(a, "existing_battery_kwh") + " kWh");
        if (num(a, "existing_panels") > 0) p.add("customer's own " + str(a, "existing_panels") + " panels");
        if (has(a, "existing_condition") && num(a, "existing_inverter_kva") + num(a, "existing_battery_kwh") + num(a, "existing_panels") > 0)
            p.add("their equipment: " + str(a, "existing_condition").toLowerCase());
        if (has(a, "notes")) p.add("notes: " + str(a, "notes"));
        return "Site assessment " + str(a, "assessment_id") + (p.isEmpty() ? "." : ": " + String.join("; ", p) + ".");
    }

    // ================================================================== automobile

    private static final String AUTO = "/auto/sheet/?s=";

    private void carStage(Map<String, Object> car, String st, String by) {
        String name = (str(car, "year") + " " + str(car, "make") + " " + str(car, "model")).trim() + " (" + str(car, "car_id") + ")";
        if ("At Port / Clearing".equalsIgnoreCase(st))
            notifier.send(notifier.staffOf(List.of(User.Department.AUTOMOBILE, User.Department.AUTO_OPERATIONS), true), by, "Car at the port: " + name,
                    name + (has(car, "port_of_arrival") ? " is at " + str(car, "port_of_arrival") : " is at the port")
                            + (has(car, "clearing_agent") ? ". Clearing agent: " + str(car, "clearing_agent") : "") + ". Start the clearing and record its costs on the car.",
                    "/auto/sheet/?s=Auto_Vehicles&k=" + str(car, "car_id"));
        else if ("In Showroom".equalsIgnoreCase(st)) {
            // open enquiries that name this make: Sales can call them first
            String make = str(car, "make").toLowerCase(Locale.ROOT);
            long leads = make.isEmpty() ? 0 : service.computedAll().getOrDefault("Auto_Leads", List.of()).stream()
                    .filter(l -> { String s = str(l, "status"); return !s.startsWith("Closed") && !"Lost".equalsIgnoreCase(s); })
                    .filter(l -> (str(l, "interest") + " " + str(l, "details")).toLowerCase(Locale.ROOT).contains(make)).count();
            notifier.send(notifier.staffOf(List.of(User.Department.AUTOMOBILE, User.Department.AUTO_SALES), true), by, "Ready to sell: " + name,
                    name + " is in the showroom." + (leads > 0 ? " " + leads + " open enquir" + (leads == 1 ? "y mentions " : "ies mention ") + str(car, "make") + ": call them first." : ""),
                    "/auto/sheet/?s=Auto_Vehicles&k=" + str(car, "car_id"));
        }
    }

    private void autoReferralNotice(String key, Map<String, Object> ref, String st) {
        String marketer = str(ref, "marketer"), person = str(ref, "person_name");
        if (marketer.isEmpty()) return;
        String body = switch (st) {
            case "Contacted" -> "We have contacted " + person + ", your referral (" + (has(ref, "referral_no") ? str(ref, "referral_no") : key) + ").";
            case "Closed - car sold" -> person + ", your referral, bought a car. Thank you! Your commission is paid as agreed; you will see it in your portal.";
            case "Closed - contract signed" -> person + ", your referral, signed a contract with us. Thank you! Your commission is paid as agreed; you will see it in your portal.";
            case "Lost" -> person + ", your referral, did not go ahead this time. Thank you for the referral.";
            default -> "";
        };
        if (body.isEmpty()) return;
        notifier.send(notifier.portalOf(User.Role.AUTO_MARKETER, marketer), null, "Your referral: " + st, body, "/portal/");
    }

    private Set<String> autoStaff() {
        return notifier.staffOf(List.of(User.Department.AUTOMOBILE, User.Department.AUTO_SALES, User.Department.AUTO_FINANCE, User.Department.AUTO_OPERATIONS), true);
    }

    /** A marketer's referral goes into Leads too (linked by referral no.), so it is followed up with every other enquiry. */
    private void referralToLead(String refNo, String by) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> ref = find(all, "Auto_Marketer_Referrals", "referral_no", refNo).orElse(null);
        if (ref == null || find(all, "Auto_Leads", "referral_no", refNo).isPresent()) return;
        String phone = digits(str(ref, "person_phone"));
        Map<String, Object> same = phone.length() < 7 ? null : all.getOrDefault("Auto_Leads", List.of()).stream()
                .filter(l -> phone.equals(digits(str(l, "phone"))) && !has(l, "referral_no") && !str(l, "status").startsWith("Closed")
                        && !"Lost".equalsIgnoreCase(str(l, "status"))).findFirst().orElse(null);
        String note = "Referred by marketer " + str(ref, "marketer") + " (" + refNo + ")";
        String leadId;
        if (same != null) {
            leadId = str(same, "lead_id");
            service.systemUpdate("Auto_Leads", str(same, "_key"), Map.of("referral_no", refNo, "source", "Referral"), by);
            Audit.note("Linked a marketer referral to an existing lead", "Auto_Leads " + leadId, refNo);
        } else {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("date_received", has(ref, "date") ? ref.get("date") : today());
            l.put("lead_name", ref.get("person_name"));
            l.put("phone", ref.get("person_phone"));
            l.put("interest", ref.get("interest"));
            l.put("details", has(ref, "details") ? str(ref, "details") + " | " + note : note);
            l.put("source", "Referral");
            l.put("status", has(ref, "status") ? ref.get("status") : "New");
            l.put("referral_no", refNo);
            leadId = service.systemCreate("Auto_Leads", l, by);
            Audit.note("Added a lead from a marketer referral", "Auto_Leads " + leadId, refNo + ": " + str(ref, "person_name"));
        }
        notifier.send(autoStaff(), by, "New referral: " + str(ref, "person_name"),
                join(str(ref, "interest"), note) + " (" + leadId + ")", AUTO + "Auto_Leads&k=" + leadId);
    }

    /** Lead and marketer referral share one status list: a change on either shows on the other. */
    private void mirrorStatus(String sheet, String key, String status, String by) {
        if (status.isEmpty()) return;
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        if (sheet.equals("Auto_Leads")) {
            find(all, "Auto_Leads", "lead_id", key).map(l -> str(l, "referral_no")).filter(r -> !r.isEmpty())
                    .flatMap(r -> find(all, "Auto_Marketer_Referrals", "referral_no", r))
                    .filter(r -> !status.equals(str(r, "status")))
                    .ifPresent(r -> service.systemUpdate("Auto_Marketer_Referrals", str(r, "_key"), Map.of("status", status), by));
        } else {
            find(all, "Auto_Leads", "referral_no", key).filter(l -> !status.equals(str(l, "status")))
                    .ifPresent(l -> service.systemUpdate("Auto_Leads", str(l, "_key"), Map.of("status", status), by));
        }
    }

    private static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isBlank()) b.append(b.length() == 0 ? "" : ", ").append(p.trim());
        return b.toString();
    }

    /**
     * A closed lead gets its record: a car buyer (Customers), a car owner under fleet management (Clients)
     * or a fleet operator (Vendors), by its interest. An existing record with the same phone or name is used instead.
     */
    private void autoLeadClosed(String leadId, String by) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> lead = find(all, "Auto_Leads", "lead_id", leadId).orElse(null);
        if (lead == null) return;
        String interest = str(lead, "interest"), st = str(lead, "status");
        String[] target = interest.startsWith("Fleet management") ? new String[]{"Auto_Clients", "client_name", "Car owner"}
                : interest.startsWith("Operate fleet") ? new String[]{"Auto_Vendors", "vendor_name", "Fleet operator"}
                : new String[]{"Auto_Customers", "full_name", "Car buyer"};
        String name = autoParty(all, target[0], target[1], str(lead, "lead_name"), str(lead, "phone"), str(lead, "email"),
                str(lead, "location"), "From lead " + leadId, by);
        if (name == null) return;
        // a sold car's ID goes onto the marketer's referral
        if (st.equals("Closed - car sold") && has(lead, "referral_no")) {
            String phone = digits(str(lead, "phone"));
            all.getOrDefault("Auto_Sales", List.of()).stream()
                    .filter(x -> name.equalsIgnoreCase(str(x, "buyer_name")) || (phone.length() >= 7 && phone.equals(digits(str(x, "buyer_phone")))))
                    .reduce((x, y) -> y)
                    .ifPresent(x -> find(all, "Auto_Marketer_Referrals", "referral_no", str(lead, "referral_no"))
                            .filter(r -> !has(r, "car_id"))
                            .ifPresent(r -> service.systemUpdate("Auto_Marketer_Referrals", str(r, "_key"), Map.of("car_id", str(x, "car_id")), by)));
        }
    }

    /** Finds (by phone, then name) or adds a Customers / Clients / Vendors row; returns its name. */
    private String autoParty(Map<String, List<Map<String, Object>>> all, String sheet, String nameCol, String name, String phone,
                             String email, String address, String note, String by) {
        if (name.isBlank()) return null;
        String ph = digits(phone);
        List<Map<String, Object>> rows = all.getOrDefault(sheet, List.of());
        Optional<Map<String, Object>> same = ph.length() >= 7
                ? rows.stream().filter(c -> ph.equals(digits(str(c, "phone")))).findFirst() : Optional.empty();
        if (same.isEmpty()) same = rows.stream().filter(c -> name.trim().equalsIgnoreCase(str(c, nameCol))).findFirst();
        if (same.isPresent()) return str(same.get(), nameCol);
        Map<String, Object> c = new LinkedHashMap<>();
        c.put(nameCol, name.trim());
        c.put("phone", phone);
        c.put("email", email);
        c.put("address", address);
        c.put("notes", note);
        String key = service.systemCreate(sheet, c, by);
        Audit.note("Added a record from a closed lead", sheet + " " + key, note + ": " + name);
        rows.add(new LinkedHashMap<>(Map.of("_key", key, nameCol, name.trim(), "phone", phone == null ? "" : phone)));
        return name.trim();
    }

    /** An accepted quote with a car: the sale, the car marked Sold, the car-sale invoice, and the lead and referral closed. */
    private void autoQuoteAccepted(String quoteNo, String by) {
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> q = find(all, "Auto_Quotations", "quote_no", quoteNo).orElse(null);
        if (q == null) return;
        String car = str(q, "car_id"), buyer = str(q, "customer_name");
        if (car.isEmpty() || buyer.isEmpty()) {
            notifier.send(autoStaff(), by, "Quote " + quoteNo + " accepted",
                    "No car is chosen on the quote, so the sale was not added. Choose the car, or add the sale on Car sales.",
                    AUTO + "Auto_Quotations&k=" + quoteNo);
            return;
        }
        Map<String, Object> cust = find(all, "Auto_Customers", "full_name", buyer).orElse(Map.of());
        String phone = has(q, "phone") ? str(q, "phone") : str(cust, "phone");
        Optional<Map<String, Object>> sale = find(all, "Auto_Sales", "car_id", car);
        if (sale.isPresent() && !buyer.equalsIgnoreCase(str(sale.get(), "buyer_name"))) {
            notifier.send(autoStaff(), by, "Quote " + quoteNo + " accepted, but " + car + " is already sold",
                    car + " was sold to " + str(sale.get(), "buyer_name") + ". Check the quote.", AUTO + "Auto_Quotations&k=" + quoteNo);
            return;
        }
        if (sale.isEmpty()) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("sale_date", today());
            s.put("car_id", car);
            s.put("buyer_name", buyer);
            s.put("buyer_phone", phone);
            s.put("sale_price", num(q, "total"));
            s.put("vat_charged_yes_no", "Yes".equalsIgnoreCase(str(q, "vat_yes_no")) ? "Yes" : "No");
            s.put("notes", "From accepted quote " + quoteNo);
            service.systemCreate("Auto_Sales", s, by);
            Audit.note("Added a car sale from an accepted quote", "Auto_Sales " + car, quoteNo + ": " + buyer);
            carSold(car, by);
        }
        String invoiceNo = "";
        boolean hasInvoice = all.getOrDefault("Auto_Invoices", List.of()).stream().anyMatch(i -> quoteNo.equalsIgnoreCase(str(i, "from_quote_no"))
                || ("Car Sale".equals(str(i, "type")) && car.equalsIgnoreCase(str(i, "car_id_fleet_car_id"))));
        if (!hasInvoice) {
            Map<String, Object> inv = new LinkedHashMap<>();
            inv.put("invoice_date", today());
            inv.put("type", "Car Sale");
            inv.put("bill_to", buyer);
            inv.put("phone", phone);
            inv.put("address_email", has(q, "address_email") ? q.get("address_email") : cust.get("address_email"));
            inv.put("car_id_fleet_car_id", car);
            if (has(q, "description_optional")) inv.put("description_optional", q.get("description_optional"));
            inv.put("vat_yes_no", "Yes".equalsIgnoreCase(str(q, "vat_yes_no")) ? "Yes" : "No");
            inv.put("from_quote_no", quoteNo);
            inv.put("notes", "From accepted quote " + quoteNo);
            invoiceNo = service.systemCreate("Auto_Invoices", inv, by);
            Audit.note("Made the car-sale invoice for an accepted quote", "Auto_Invoices " + invoiceNo, quoteNo + " / " + car);
        }
        // the buyer's lead (and the marketer's referral) are closed as sold
        String ph = digits(phone);
        Optional<Map<String, Object>> lead = find(all, "Auto_Leads", "lead_id", str(q, "lead_id"))
                .filter(l -> !str(l, "status").startsWith("Closed"));
        if (lead.isEmpty()) lead = all.getOrDefault("Auto_Leads", List.of()).stream()
                .filter(l -> !str(l, "status").startsWith("Closed") && !"Lost".equalsIgnoreCase(str(l, "status")))
                .filter(l -> (ph.length() >= 7 && ph.equals(digits(str(l, "phone")))) || buyer.equalsIgnoreCase(str(l, "lead_name")))
                .reduce((x, y) -> y);
        lead.ifPresent(l -> {
            service.systemUpdate("Auto_Leads", str(l, "_key"), Map.of("status", "Closed - car sold"), by);
            if (has(l, "referral_no"))
                find(all, "Auto_Marketer_Referrals", "referral_no", str(l, "referral_no")).ifPresent(r -> {
                    Map<String, Object> v = new LinkedHashMap<>();
                    v.put("status", "Closed - car sold");
                    if (!has(r, "car_id")) v.put("car_id", car);
                    service.systemUpdate("Auto_Marketer_Referrals", str(r, "_key"), v, by);
                });
        });
        notifier.send(autoStaff(), by, "Car sold: " + car + " to " + buyer,
                "Sale" + (invoiceNo.isEmpty() ? " is" : " and invoice " + invoiceNo + " are") + " ready, ₦" + String.format("%,.0f", num(q, "total"))
                        + ". Next: collect payment." + lead.map(l -> " Lead " + str(l, "lead_id") + " closed.").orElse(""),
                AUTO + "Auto_Sales&k=" + car);
    }

    /** A car on Car sales is marked Sold in the vehicle register. */
    private void carSold(String car, String by) {
        if (car.isEmpty()) return;
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        find(all, "Auto_Vehicles", "car_id", car).filter(v -> !"Sold".equals(str(v, "status"))).ifPresent(v -> {
            service.systemUpdate("Auto_Vehicles", str(v, "_key"), Map.of("status", "Sold"), by);
            Audit.note("Marked a car Sold", "Auto_Vehicles " + car, "Added on Car sales");
        });
    }

    /** A car sale typed in (not from an accepted quote, which makes its own invoice and notice): Automobile finance is told. */
    private void saleTypedIn(Map<String, Object> sale, String by) {
        String car = str(sale, "car_id"), buyer = str(sale, "buyer_name");
        if (car.isEmpty()) return;
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        boolean fromQuote = all.getOrDefault("Auto_Quotations", List.of()).stream()
                .anyMatch(q -> car.equalsIgnoreCase(str(q, "car_id")) && "Accepted".equalsIgnoreCase(str(q, "outcome")));
        if (fromQuote) return;
        boolean invoiced = all.getOrDefault("Auto_Invoices", List.of()).stream().anyMatch(i -> car.equalsIgnoreCase(str(i, "car_id_fleet_car_id")));
        notifier.send(notifier.staffOf(List.of(User.Department.AUTOMOBILE, User.Department.AUTO_FINANCE), true), by, "Car sold: " + car + " to " + buyer,
                String.format(Locale.ROOT, "Sale recorded at ₦%,.0f.", num(sale, "sale_price"))
                        + (invoiced ? " Collect the payment and record it in Buyer payments." : " Make the invoice (Car Sale) and collect the payment."),
                AUTO + "Auto_Sales&k=" + car);
    }

    /** The payment that clears a car's balance tells the team to release the car and its papers. */
    private void carPaymentIn(String car, String paymentNo, String by) {
        if (car.isEmpty()) return;
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        Map<String, Object> sale = find(all, "Auto_Sales", "car_id", car).orElse(null);
        Map<String, Object> pay = find(all, "Auto_Buyer_Payments", "receipt_no", paymentNo)
                .or(() -> all.getOrDefault("Auto_Buyer_Payments", List.of()).stream().filter(p -> paymentNo.equals(str(p, "_key"))).findFirst())
                .orElse(null);
        if (sale == null || pay == null || num(sale, "sale_price") <= 0) return;
        double after = num(pay, "balance_after_this");
        if (after > 0.5 || after + num(pay, "amount_received") <= 0.5) return;   // not this payment that cleared it
        notifier.send(autoStaff(), by, "Fully paid: " + car + " (" + str(sale, "buyer_name") + ")",
                str(sale, "vehicle") + " is paid in full. Release the car and its papers.", AUTO + "Auto_Sales&k=" + car);
    }

    /** Adds the logistics and delivery line to a new purchase order (once; the estimate is the Items cost of SVC-PODEL). */
    void logisticsLine(String poNo, String by) {
        try {
            for (Map<String, Object> l : service.computedAll().getOrDefault("PO_Lines", List.of()))
                if (poNo.equalsIgnoreCase(str(l, "po_no")) && OpsCalculator.LOGISTICS_CODE.equalsIgnoreCase(str(l, "item_code"))) return;
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("po_no", poNo);
            v.put("item_code", OpsCalculator.LOGISTICS_CODE);
            v.put("qty_ordered", 1);
            v.put("notes", "Estimated cost: update when the actual cost is known");
            service.systemCreate("PO_Lines", v, by);
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(OpsWorkflow.class).warn("Could not add the logistics line to {}: {}", poNo, e.getMessage());
        }
    }
}
