package com.empire.investments.ops;

import com.empire.investments.audit.AuditEntry;
import com.empire.investments.audit.AuditRepository;
import com.empire.investments.model.User;
import com.empire.investments.paydocs.PaymentDocService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * The Accounts and Audit department: its dashboard (both businesses' money, VAT and tax status, audit flags),
 * closing a month, and the trail of data changes. Admins see all of it too.
 */
@RestController
@RequestMapping("/api/ops")
public class AccountsController {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    private final OpsService service;
    private final OpsAccess access;
    private final PaymentDocService paydocs;
    private final AuditRepository audit;

    public AccountsController(OpsService service, OpsAccess access, PaymentDocService paydocs, AuditRepository audit) {
        this.service = service;
        this.access = access;
        this.paydocs = paydocs;
        this.audit = audit;
    }

    private User accountsUser(UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.isAdmin(u) && !access.isAccounts(u))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "For the Accounts and Audit department and admins");
        return u;
    }

    // ------------------------------------------------------------------ closing a month

    /** Which month the books are closed through, and the next month that can be closed. Any staff member may ask. */
    @GetMapping("/books")
    public Map<String, Object> books(@AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.isAdmin(u) && u.getRole() != User.Role.STAFF) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Map<String, Object> out = service.booksStatus();
        out.put("canClose", access.isAdmin(u) || access.isAccounts(u));
        out.put("canReopen", access.isAdmin(u));
        return out;
    }

    @PostMapping("/books/close")
    public Map<String, Object> close(@RequestBody Map<String, String> body, @AuthenticationPrincipal UserDetails principal) {
        return service.closeMonth(body.get("month"), service.user(principal.getUsername()));
    }

    @PostMapping("/books/reopen")
    public Map<String, Object> reopen(@RequestBody Map<String, String> body, @AuthenticationPrincipal UserDetails principal) {
        return service.reopenMonth(body.get("month"), service.user(principal.getUsername()));
    }

    // ------------------------------------------------------------------ audit trail (data changes only)

    @GetMapping("/accounts/audit-trail")
    public Map<String, Object> trail(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
                                     @RequestParam(required = false) String user, @RequestParam(required = false) String q,
                                     @RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                     @AuthenticationPrincipal UserDetails principal) {
        User u = accountsUser(principal);
        Set<String> sheets = access.viewable(u);
        String who = user == null || user.isBlank() ? null : user.trim();
        String text = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
        Page<AuditEntry> p = audit.dataChanges(who, text, day(from, 0), day(to, 1), sheets.isEmpty() ? Set.of("-") : sheets,
                PageRequest.of(Math.max(0, page), Math.min(200, Math.max(1, size))));
        List<Map<String, Object>> entries = new ArrayList<>();
        for (AuditEntry e : p.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getId());
            m.put("at", e.getAt());
            m.put("username", e.getUsername());
            m.put("role", e.getRole());
            m.put("department", e.getDepartment());
            m.put("action", e.getAction());
            m.put("target", e.getTarget());
            m.put("details", e.getDetails());
            entries.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("entries", entries);
        out.put("page", p.getNumber());
        out.put("pages", p.getTotalPages());
        out.put("total", p.getTotalElements());
        out.put("users", audit.usernames());
        return out;
    }

    private static java.time.LocalDateTime day(String s, int plusDays) {
        try {
            return s == null || s.isBlank() ? null : LocalDate.parse(s.trim()).plusDays(plusDays).atStartOfDay();
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ dashboard

    @GetMapping("/accounts/dashboard")
    public Map<String, Object> dashboard(@AuthenticationPrincipal UserDetails principal) {
        User u = accountsUser(principal);
        Map<String, List<Map<String, Object>>> d = service.booksData();
        var settings = service.settings();
        LocalDate today = LocalDate.now(LAGOS);
        YearMonth thisMonth = YearMonth.from(today), lastMonth = thisMonth.minusMonths(1);
        Map<String, Object> out = new LinkedHashMap<>();

        // --- money, both businesses
        double revMonth = 0, revYear = 0, inMonth = 0, outMonth = 0, unpaid = 0;
        int overdue = 0;
        for (Map<String, Object> r : rows(d, "Sales")) {
            if ("Cancelled".equalsIgnoreCase(str(r, "status"))) continue;
            LocalDate dt = date(r, "sale_date");
            double v = num(r, "net_price_excl_vat");
            if (dt != null && dt.getYear() == today.getYear()) revYear += v;
            if (in(dt, thisMonth)) revMonth += v;
        }
        for (Map<String, Object> r : rows(d, "Auto_Sales")) {
            LocalDate dt = date(r, "sale_date");
            double v = has(r, "net_sale_excl_vat") ? num(r, "net_sale_excl_vat") : num(r, "sale_price") - num(r, "output_vat");
            if (dt != null && dt.getYear() == today.getYear()) revYear += v;
            if (in(dt, thisMonth)) revMonth += v;
        }
        for (Map<String, Object> r : rows(d, "Auto_Vendor_Payments")) {
            LocalDate dt = date(r, "date_received");
            double fee = num(r, "mgmt_fee");
            if (dt != null && dt.getYear() == today.getYear()) revYear += fee;
            if (in(dt, thisMonth)) revMonth += fee;
        }
        inMonth += sumIn(d, "Payments", "date", "amount", thisMonth);
        inMonth += sumIn(d, "Auto_Buyer_Payments", "payment_date", "amount_received", thisMonth);
        inMonth += sumIn(d, "Auto_Vendor_Payments", "date_received", "amount_received", thisMonth);
        // fleet clients paying back directly (repayments taken from their monthly share are not cash coming in)
        inMonth += sumIn(d, "Auto_Client_Loan_Repayments", "date_paid", "amount", thisMonth);
        // company-level income (interest received, other income)
        for (Map<String, Object> r : rows(d, "Company_Entries"))
            if (str(r, "type").toLowerCase(Locale.ROOT).contains("income") && in(date(r, "date"), thisMonth)) inMonth += num(r, "total_incl_vat");
        // every payment out (marketers, technician fees and bonuses, staff pay, suppliers, expenses, job costs, fleet
        // clients, lenders, tax), added up exactly as the Who we paid report does, so the two always agree
        boolean seePayroll = access.isAdmin(u) || (access.isAccounts(u) && access.accountsPayroll());
        boolean seeTechFees = access.isAdmin(u) || access.isAccounts(u);
        OpsReports.Ctx paidCtx = new OpsReports.Ctx(d, settings, today);
        outMonth = PaymentsOutReport.total(paidCtx, thisMonth.toString(), seePayroll, seeTechFees);
        List<Map<String, Object>> spentByType = PaymentsOutReport.byType(paidCtx, thisMonth.toString(), seePayroll, seeTechFees);
        for (Map<String, Object> r : rows(d, "Invoices")) {
            unpaid += Math.max(0, num(r, "balance"));
            if (str(r, "status").contains("verdue")) overdue++;
        }
        for (Map<String, Object> r : rows(d, "Auto_Invoices")) {
            unpaid += Math.max(0, num(r, "balance_due"));
            if (str(r, "status").contains("verdue")) overdue++;
        }
        Map<String, Object> money = new LinkedHashMap<>();
        money.put("revenueThisMonth", revMonth);
        money.put("revenueThisYear", revYear);
        money.put("receivedThisMonth", inMonth);
        money.put("spentThisMonth", outMonth);
        money.put("spentByType", spentByType);
        money.put("spentIncludesPayroll", seePayroll);
        money.put("invoicesUnpaid", unpaid);
        money.put("invoicesOverdue", overdue);
        out.put("money", money);

        // --- VAT for last month: worked out, and whether its payment is recorded on Company VAT payments
        OpsReports.Ctx c = new OpsReports.Ctx(d, settings, today);
        double solarOut = 0, solarIn = 0;
        for (Map<String, Object> x : OpsReports.vatRows(c)) {
            if (!lastMonth.toString().equals(x.get("period"))) continue;
            if ("Output".equals(x.get("type"))) solarOut += num(x, "vat"); else solarIn += num(x, "vat");
        }
        double[][] av = AutoReports.vat(c, lastMonth.getYear());
        double autoNet = av[lastMonth.getMonthValue()][AutoReports.VAT_NET];
        int fileDay = settings.path("vatFilingDay").asInt(21);
        LocalDate vatDue = thisMonth.atDay(Math.min(Math.max(1, fileDay), thisMonth.lengthOfMonth()));
        double vatPaid = 0;
        boolean vatRecorded = false;
        for (Map<String, Object> r : rows(d, "Company_VAT_Payments"))
            if (in(date(r, "vat_month"), lastMonth)) { vatRecorded = true; vatPaid += num(r, "amount_paid"); }
        Map<String, Object> vat = new LinkedHashMap<>();
        vat.put("month", lastMonth.toString());
        vat.put("monthName", OpsService.monthName(lastMonth.toString()));
        vat.put("solarNet", solarOut - solarIn);
        vat.put("autoNet", autoNet);
        vat.put("net", solarOut - solarIn + autoNet);
        vat.put("dueBy", vatDue.toString());
        vat.put("recorded", vatRecorded);
        vat.put("paid", vatPaid);
        vat.put("status", vatRecorded ? "Recorded" : today.isAfter(vatDue) ? "Overdue" : "Due");
        out.put("vat", vat);

        // --- company income tax for last year (due six months after the year end)
        String taxYear = String.valueOf(today.getYear() - 1);
        LocalDate taxDue = LocalDate.of(today.getYear(), 6, 30);
        double taxPaid = 0;
        boolean taxRecorded = false;
        for (Map<String, Object> r : rows(d, "Company_Tax_Payments"))
            if (str(r, "tax_year").contains(taxYear)) { taxRecorded = true; taxPaid += num(r, "amount_paid"); }
        Map<String, Object> tax = new LinkedHashMap<>();
        tax.put("year", taxYear);
        tax.put("dueBy", taxDue.toString());
        tax.put("recorded", taxRecorded);
        tax.put("paid", taxPaid);
        tax.put("status", taxRecorded ? "Recorded" : today.isAfter(taxDue) ? "Overdue" : "Due");
        out.put("tax", tax);

        out.put("books", service.booksStatus());

        // --- payroll, when admins have handed it to the department
        boolean payrollOn = access.accountsPayroll();
        Map<String, Object> payroll = new LinkedHashMap<>();
        payroll.put("on", payrollOn);
        if (payrollOn || access.isAdmin(u)) {
            int slips = 0, unpaidSlips = 0;
            double net = 0;
            for (String s : List.of("Payroll", "Auto_Payroll"))
                for (Map<String, Object> r : rows(d, s)) {
                    if (!in(date(r, "pay_month_any_date_in_month"), thisMonth)) continue;
                    slips++;
                    net += num(r, "net_pay");
                    if (!has(r, "date_paid")) unpaidSlips++;
                }
            payroll.put("slipsThisMonth", slips);
            payroll.put("unpaidThisMonth", unpaidSlips);
            payroll.put("netThisMonth", net);
        }
        out.put("payroll", payroll);

        // --- audit flags (items a super admin has reviewed and closed drop out, until the row changes)
        List<Map<String, Object>> flags = new ArrayList<>();
        setReviews(service.auditReviews());
        out.put("canCloseChecks", u.getRole() == User.Role.SUPER_ADMIN);
        Set<String> view = access.viewable(u);

        List<Map<String, Object>> noDoc;
        try { noDoc = paydocs.missing(u, lastMonth.toString(), null); } catch (Exception e) { noDoc = List.of(); }
        List<Map<String, Object>> noDocItems = new ArrayList<>();
        for (Map<String, Object> m : noDoc)
            noDocItems.add(item(String.valueOf(m.get("sheet")), String.valueOf(m.get("key")),
                    m.get("kind") + " · " + m.get("date") + " · " + m.get("party") + " · " + money(m.get("amount"))));
        flags.add(flag("no_receipt", "Payments in " + OpsService.monthName(lastMonth.toString()) + " with no receipt uploaded",
                "Upload the receipt or bank slip under Payment documents and link it.", noDocItems, "/staff/payment-documents/"));

        List<Map<String, Object>> noRef = new ArrayList<>();
        for (String[] s : new String[][]{{"Payments", "date", "amount", "reference_receipt_no", "customer"},
                {"Expenses", "date", "total_incl_vat", "reference_receipt_no", "payee_vendor"},
                {"Auto_Buyer_Payments", "payment_date", "amount_received", "reference_receipt", "buyer_name"},
                {"Auto_Expenses", "date", "amount", "receipt_ref", "description"},
                {"Auto_Supplier_Payments", "payment_date", "amount", "reference_receipt", "supplier_name"}}) {
            if (!view.contains(s[0])) continue;
            for (Map<String, Object> r : rows(d, s[0])) {
                LocalDate dt = date(r, s[1]);
                if (dt == null || dt.getYear() != today.getYear() || num(r, s[2]) <= 0 || has(r, s[3])) continue;
                noRef.add(item(s[0], str(r, "_key"), dt + " · " + str(r, s[4]) + " · " + money(num(r, s[2]))));
            }
        }
        flags.add(flag("no_reference", "Payments and expenses this year with no receipt or reference number",
                "Every payment should carry its bank reference or receipt number.", noRef, null));

        List<Map<String, Object>> dups = new ArrayList<>();
        for (String[] s : new String[][]{{"Payments", "reference_receipt_no"}, {"Expenses", "reference_receipt_no"},
                {"Misc_Costs", "reference_receipt_no"}, {"Auto_Buyer_Payments", "reference_receipt"},
                {"Auto_Expenses", "receipt_ref"}, {"Auto_Supplier_Payments", "reference_receipt"}}) {
            if (!view.contains(s[0])) continue;
            Map<String, List<String>> byRef = new LinkedHashMap<>();
            for (Map<String, Object> r : rows(d, s[0])) {
                String ref = str(r, s[1]).trim().toLowerCase(Locale.ROOT);
                if (ref.length() < 3 || Set.of("cash", "n/a", "na", "nil", "none", "transfer").contains(ref)) continue;
                byRef.computeIfAbsent(ref, k -> new ArrayList<>()).add(str(r, "_key"));
            }
            for (Map.Entry<String, List<String>> e : byRef.entrySet())
                if (e.getValue().size() > 1)
                    dups.add(item(s[0], e.getValue().get(0), "Reference \"" + e.getKey() + "\" used " + e.getValue().size()
                            + " times: " + String.join(", ", e.getValue())));
        }
        flags.add(flag("duplicate_reference", "The same reference number used more than once",
                "May be a payment recorded twice. Check each row against the bank statement.", dups, null));

        Set<String> invoicedSales = new HashSet<>();
        for (Map<String, Object> r : rows(d, "Invoices")) if (has(r, "sale_id")) invoicedSales.add(str(r, "sale_id").toLowerCase(Locale.ROOT));
        List<Map<String, Object>> noInvoice = new ArrayList<>();
        for (Map<String, Object> r : rows(d, "Sales")) {
            LocalDate dt = date(r, "sale_date");
            if (dt == null || dt.getYear() != today.getYear() || "Cancelled".equalsIgnoreCase(str(r, "status"))) continue;
            if (!invoicedSales.contains(str(r, "sale_id").toLowerCase(Locale.ROOT)))
                noInvoice.add(item("Sales", str(r, "_key"), str(r, "sale_id") + " · " + str(r, "customer") + " · " + money(num(r, "total_incl_vat"))));
        }
        flags.add(flag("sale_no_invoice", "Sales this year with no invoice", "Finance should raise the invoice.", noInvoice, null));

        List<Map<String, Object>> vsQuote = new ArrayList<>();
        for (Map<String, Object> r : rows(d, "Invoices"))
            if (Math.abs(num(r, "difference_vs_quote")) > 1)
                vsQuote.add(item("Invoices", str(r, "_key"), str(r, "invoice_no") + " · " + str(r, "customer")
                        + " · differs from quote " + str(r, "quote_no") + " by " + money(num(r, "difference_vs_quote"))));
        flags.add(flag("invoice_vs_quote", "Invoices that differ from the accepted quote",
                "Check the change was approved.", vsQuote, null));

        double limit = settings.path("accountsReviewLimit").asDouble(500000);
        List<Map<String, Object>> large = new ArrayList<>();
        for (String[] s : new String[][]{{"Expenses", "date", "total_incl_vat", "description"},
                {"Misc_Costs", "date", "total_incl_vat", "description"}, {"Auto_Expenses", "date", "amount", "description"},
                {"Company_Entries", "date", "total_incl_vat", "description"}}) {
            if (!view.contains(s[0])) continue;
            for (Map<String, Object> r : rows(d, s[0])) {
                LocalDate dt = date(r, s[1]);
                if (dt == null || !(in(dt, thisMonth) || in(dt, lastMonth)) || num(r, s[2]) < limit) continue;
                if ("Company_Entries".equals(s[0]) && !str(r, "type").toLowerCase(Locale.ROOT).contains("expense")) continue;
                large.add(item(s[0], str(r, "_key"), dt + " · " + str(r, s[3]) + " · " + money(num(r, s[2]))));
            }
        }
        flags.add(flag("large_expense", "Expenses of " + money(limit) + " or more (this month and last)",
                "Check each has an approval and a receipt. Admins set the amount in Settings.", large, null));
        out.put("flags", flags);
        out.put("reviewLimit", limit);
        REVIEWS.remove();
        return out;
    }

    /**
     * Legal, HR and compliance checks: the rows behind the Legal and HR dashboard figures, one list per kind, for the
     * Legal and HR department and admins. A super admin closes each after review, as with the audit checks.
     */
    @GetMapping("/legal/checks")
    public Map<String, Object> legalChecks(@AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.isAdmin(u) && u.departments().stream().noneMatch(x -> x.name().equals("LEGAL_HR")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "For the Legal and HR department and admins");
        Map<String, List<Map<String, Object>>> d = service.booksData();
        List<Map<String, Object>> flags = new ArrayList<>();
        setReviews(service.auditReviews());

        List<Map<String, Object>> overdue = new ArrayList<>(), soon = new ArrayList<>();
        for (Map<String, Object> r : rows(d, "Compliance_Register")) {
            String st = str(r, "status");
            String t = str(r, "obligation") + (has(r, "regulator") ? " (" + str(r, "regulator") + ")" : "") + " · due " + str(r, "next_due")
                    + (has(r, "responsible") ? " · " + str(r, "responsible") : "");
            if (st.equals("Overdue")) overdue.add(item("Compliance_Register", str(r, "_key"), t));
            if (st.equals("Due soon")) soon.add(item("Compliance_Register", str(r, "_key"), t));
        }
        flags.add(flag("legal_compliance_overdue", "Compliance deadlines overdue",
                "File or renew it, then enter the date done and the evidence on the row.", overdue, null));
        flags.add(flag("legal_compliance_soon", "Compliance deadlines due in the next 30 days", "Plan who does it and by when.", soon, null));

        List<Map<String, Object>> contracts = new ArrayList<>();
        for (Map<String, Object> r : rows(d, "Legal_Contracts")) {
            String st = str(r, "status");
            if (st.startsWith("Renewal due") || st.startsWith("Expired") || st.startsWith("Not signed"))
                contracts.add(item("Legal_Contracts", str(r, "_key"), str(r, "contract_no") + " · " + str(r, "title") + " · " + str(r, "party") + " · " + st));
        }
        flags.add(flag("legal_contracts", "Contracts needing action", "Renew, sign or end each contract, and update the row.", contracts, null));

        List<Map<String, Object>> matters = new ArrayList<>();
        for (Map<String, Object> r : rows(d, "Legal_Matters"))
            if (has(r, "title") && !Set.of("Settled", "Won", "Lost", "Closed").contains(str(r, "matter_status")))
                matters.add(item("Legal_Matters", str(r, "_key"), str(r, "matter_no") + " · " + str(r, "title")
                        + (has(r, "next_date") ? " · next " + str(r, "next_date") : "") + " · " + str(r, "matter_status")));
        flags.add(flag("legal_matters", "Open legal matters", "Check the next date and step are up to date.", matters, null));

        List<Map<String, Object>> certs = new ArrayList<>();
        for (Map<String, Object> r : rows(d, "HR_Training")) {
            String st = str(r, "status");
            if (st.equals("Expired") || st.startsWith("Expires"))
                certs.add(item("HR_Training", str(r, "_key"), str(r, "employee") + " · " + str(r, "course") + " · " + st));
        }
        flags.add(flag("hr_certificates", "Certificates expired or expiring", "Book the refresher, then add the new certificate.", certs, null));

        List<Map<String, Object>> incidents = new ArrayList<>();
        for (Map<String, Object> r : rows(d, "HSE_Incidents"))
            if (has(r, "description") && !"Closed".equals(str(r, "incident_status")))
                incidents.add(item("HSE_Incidents", str(r, "_key"), str(r, "incident_no") + " · " + str(r, "date") + " · " + str(r, "incident_type")
                        + " · " + str(r, "description")));
        flags.add(flag("hse_incidents", "Open safety incidents", "Record the corrective action and NSITF report, then close it.", incidents, null));

        List<Map<String, Object>> data = new ArrayList<>();
        for (Map<String, Object> r : rows(d, "Data_Protection_Log"))
            if (has(r, "date_received") && !str(r, "status").equals("Closed"))
                data.add(item("Data_Protection_Log", str(r, "_key"), str(r, "log_no") + " · " + str(r, "log_type") + " · " + str(r, "person_or_system")
                        + (has(r, "response_due") ? " · reply by " + str(r, "response_due") : "")));
        flags.add(flag("data_protection", "Open data protection items", "Answer the request or report to NDPC on time, then close it.", data, null));

        REVIEWS.remove();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("flags", flags);
        out.put("canCloseChecks", u.getRole() == User.Role.SUPER_ADMIN);
        return out;
    }

    /** A super admin closes an audit check item after reviewing it, or reopens it. */
    @PostMapping("/accounts/checks/review")
    public Map<String, Object> reviewCheck(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        boolean close = !"reopen".equals(String.valueOf(body.getOrDefault("action", "close")));
        service.reviewAuditCheck(Objects.toString(body.get("sig"), null), Objects.toString(body.get("label"), ""),
                Objects.toString(body.get("note"), ""), close, u);
        return Map.of("ok", true);
    }

    private static List<Map<String, Object>> rows(Map<String, List<Map<String, Object>>> d, String sheet) {
        return d.getOrDefault(sheet, List.of());
    }

    private static boolean in(LocalDate dt, YearMonth m) {
        return dt != null && YearMonth.from(dt).equals(m);
    }

    private static double sumIn(Map<String, List<Map<String, Object>>> d, String sheet, String dateKey, String amountKey, YearMonth m) {
        double t = 0;
        for (Map<String, Object> r : rows(d, sheet)) if (in(date(r, dateKey), m) && !("Payments".equals(sheet) && OpsCalculator.voided(r))) t += num(r, amountKey);
        return t;
    }

    private static Map<String, Object> item(String sheet, String key, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sheet", sheet);
        m.put("key", key);
        m.put("text", text);
        return m;
    }

    /** Reviewed items for the dashboard being built (one request at a time per thread). */
    private static final ThreadLocal<com.fasterxml.jackson.databind.JsonNode> REVIEWS = new ThreadLocal<>();
    private static void setReviews(com.fasterxml.jackson.databind.JsonNode r) { REVIEWS.set(r); }

    private static Map<String, Object> flag(String id, String label, String hint, List<Map<String, Object>> all, String link) {
        com.fasterxml.jackson.databind.JsonNode rv = REVIEWS.get();
        List<Map<String, Object>> items = new ArrayList<>(), closed = new ArrayList<>();
        for (Map<String, Object> it : all) {
            // the signature includes the text, so a later change to the row (amount, date, reference) opens the check again
            String sig = id + "|" + it.get("sheet") + "|" + it.get("key") + "|" + it.get("text");
            it.put("sig", sig);
            com.fasterxml.jackson.databind.JsonNode r = rv == null ? null : rv.get(sig);
            if (r == null) items.add(it);
            else {
                it.put("closedBy", r.path("by").asText(""));
                it.put("closedOn", r.path("on").asText(""));
                it.put("note", r.path("note").asText(""));
                closed.add(it);
            }
        }
        closed.sort((a, b) -> String.valueOf(b.get("closedOn")).compareTo(String.valueOf(a.get("closedOn"))));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("label", label);
        m.put("hint", hint);
        m.put("count", items.size());
        m.put("items", items.size() > 15 ? items.subList(0, 15) : items);
        m.put("closedCount", closed.size());
        m.put("closed", closed.size() > 15 ? closed.subList(0, 15) : closed);
        m.put("link", link);
        return m;
    }

    private static String money(Object v) {
        double n;
        try { n = v instanceof Number x ? x.doubleValue() : Double.parseDouble(String.valueOf(v)); } catch (Exception e) { return String.valueOf(v); }
        return "₦" + String.format(Locale.ENGLISH, "%,.0f", n);
    }
}
