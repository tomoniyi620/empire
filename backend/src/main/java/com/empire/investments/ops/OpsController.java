package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * Staff app API. Every call checks the signed-in user's department against the
 * department workbook rules (see OpsAccess).
 */
@RestController
@RequestMapping("/api/ops")
public class OpsController {

    private final OpsService service;
    private final OpsSchema schema;
    private final OpsAccess access;
    private final ObjectMapper mapper;
    private final OpsReports reports;
    private final CustomQuote customQuote;
    private final QuoteToInvoice quoteToInvoice;
    private final InvoiceCleanup invoiceCleanup;
    private final SystemSizer sizer;
    private final TestAccountCleanup testCleanup;
    /** Who has watched the training videos, for the admin alerts. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empire.investments.training.TrainingTracker training;

    public OpsController(OpsService service, OpsSchema schema, OpsAccess access, ObjectMapper mapper, OpsReports reports,
                         CustomQuote customQuote, QuoteToInvoice quoteToInvoice, InvoiceCleanup invoiceCleanup, SystemSizer sizer,
                         TestAccountCleanup testCleanup) {
        this.testCleanup = testCleanup;
        this.sizer = sizer;
        this.invoiceCleanup = invoiceCleanup;
        this.customQuote = customQuote;
        this.quoteToInvoice = quoteToInvoice;
        this.service = service;
        this.schema = schema;
        this.access = access;
        this.mapper = mapper;
        this.reports = reports;
    }

    /** The workbook report tabs this user may open (Receivables, VAT, Profitability, ...). */
    /** Custom quote builder: price a system from its inverter, battery and panels (nothing is saved). */
    @PostMapping("/custom-quote")
    public Map<String, Object> customQuote(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails principal) {
        return customQuote.build(body, service.user(principal.getUsername()));
    }

    /**
     * Solar needs simulator: size a system from an appliance list and offer a package or a custom system (prices only).
     * For staff and admins (Simulation tab) and Green Energy marketers (their portal).
     */
    @PostMapping("/size-system")
    public Map<String, Object> sizeSystem(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        boolean staff = u.getRole() != null && !u.getRole().isPortal();
        if (!staff && !u.portalRoles().contains(User.Role.MARKETER))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "For staff and marketers only");
        return sizer.size(body);
    }

    /** Custom quote builder: save the system as a quotation with its lines. */
    @PostMapping("/custom-quote/save")
    public Map<String, Object> saveCustomQuote(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails principal) {
        return customQuote.save(body, service.user(principal.getUsername()));
    }

    /**
     * The running-cost comparison for a quote (generator and grid against the solar price). ?quote=QT-0001 for a saved
     * quote; or ?price=&assessment=&maintenance= for one still in the builder.
     */
    @GetMapping("/running-costs")
    public Map<String, Object> runningCosts(@RequestParam(required = false) String quote, @RequestParam(required = false) Double price,
                                            @RequestParam(required = false) String assessment, @RequestParam(required = false) Double maintenance,
                                            @AuthenticationPrincipal UserDetails principal) {
        if (!access.canView(service.user(principal.getUsername()), "Quotations"))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "No access to quotations");
        Map<String, List<Map<String, Object>>> d = service.computedAll();
        if (quote != null && !quote.isBlank()) {
            Map<String, Object> q = null;
            for (Map<String, Object> r : d.getOrDefault("Quotations", List.of())) if (OpsCalculator.str(r, "quote_no").equalsIgnoreCase(quote.trim())) q = r;
            if (q == null) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, quote + " not found");
            // the system's price: the total less year-1 maintenance and any extended warranty (with their VAT)
            double vatRate = service.settings().path("vatRate").asDouble(0.075);
            double system = OpsCalculator.num(q, "total_incl_vat")
                    - (OpsCalculator.num(q, "maintenance_price_excl_vat") + OpsCalculator.num(q, "maintenance_extra_years_excl_vat")
                       + OpsCalculator.num(q, "warranty_price_excl_vat")) * (1 + vatRate);
            return RunningCosts.build(d, service.settings(), Math.round(system), OpsCalculator.str(q, "assessment_id"),
                    OpsCalculator.str(q, "running_costs"), OpsCalculator.num(q, "maintenance_price_excl_vat"));
        }
        return RunningCosts.build(d, service.settings(), price == null ? 0 : price, assessment, null, maintenance == null ? 0 : maintenance);
    }

    /** Quote to invoice: copy the accepted quote's lines (and any extended warranty) onto an invoice with no lines. */
    @PostMapping("/invoices/{invoiceNo}/copy-quote")
    public Map<String, Object> copyQuote(@PathVariable String invoiceNo, @AuthenticationPrincipal UserDetails principal) {
        return quoteToInvoice.copy(invoiceNo, service.user(principal.getUsername()));
    }

    /** Company alerts for admins (company income tax thresholds, tax overdue). Staff get an empty list. */
    @GetMapping("/admin/alerts")
    @SuppressWarnings("unchecked")
    public List<String> adminAlerts(@AuthenticationPrincipal UserDetails principal) {
        com.empire.investments.model.User user = service.user(principal.getUsername());
        if (!access.isAdmin(user)) return List.of();
        Object a = reports.build("company_performance", Map.of(), user).get("alerts");
        List<String> out = new ArrayList<>(a instanceof List ? (List<String>) a : List.of());
        Map<String, List<Map<String, Object>>> all = service.computedAll();
        long overdue = all.getOrDefault("Compliance_Register", List.of()).stream()
                .filter(r -> "Overdue".equals(OpsCalculator.str(r, "status"))).count();
        if (overdue > 0) out.add(overdue + " compliance deadline" + (overdue == 1 ? " is" : "s are")
                + " overdue (Legal, HR and Compliance: Compliance register).");
        long stop = all.getOrDefault("Safety_Inspections", List.of()).stream()
                .filter(r -> OpsCalculator.str(r, "status").startsWith("Stop work")).count();
        if (stop > 0) out.add(stop + " safety inspection" + (stop == 1 ? " has" : "s have")
                + " failed: work stopped until fixed (Health, Safety and Environment: Inspections).");
        long kit = all.getOrDefault("Safety_Equipment", List.of()).stream()
                .filter(r -> { String st = OpsCalculator.str(r, "status"); return st.startsWith("Check overdue") || st.startsWith("Out of service"); }).count();
        if (kit > 0) out.add(kit + " fire or safety equipment item" + (kit == 1 ? " is" : "s are")
                + " overdue for a check or out of service (Health, Safety and Environment: Fire and safety equipment).");
        long unsent = all.getOrDefault("Auto_Client_Statements", List.of()).stream()
                .filter(r -> "Ready to send".equals(OpsCalculator.str(r, "status"))).count();
        if (unsent > 0) out.add(unsent + " client statement" + (unsent == 1 ? " is" : "s are")
                + " ready to send to fleet clients (Automobile: Client statements).");
        if (training != null) out.addAll(training.alerts());
        return out;
    }

    /** Admin "Delete invoices" page: invoice lines that belong to no invoice. */
    @GetMapping("/admin/invoices")
    public Map<String, Object> invoicesForCleanup(@AuthenticationPrincipal UserDetails principal) {
        return invoiceCleanup.list(service.user(principal.getUsername()));
    }

    @DeleteMapping("/admin/invoice-lines")
    public Map<String, Object> deleteStrayLines(@RequestParam(defaultValue = "") String invoiceNo,
                                                @AuthenticationPrincipal UserDetails principal) {
        return invoiceCleanup.deleteStrayLines(invoiceNo, service.user(principal.getUsername()));
    }

    /** Admin "Delete test data" page: the test accounts, what goes with one, and deleting it with all it links to. */
    @GetMapping("/admin/test-accounts")
    public Map<String, Object> testAccounts(@AuthenticationPrincipal UserDetails principal) {
        return testCleanup.list(service.user(principal.getUsername()));
    }

    @GetMapping("/admin/test-accounts/{sheet}/{key}")
    public Map<String, Object> testAccountPreview(@PathVariable String sheet, @PathVariable String key,
                                                  @AuthenticationPrincipal UserDetails principal) {
        return testCleanup.preview(sheet, key, service.user(principal.getUsername()));
    }

    @DeleteMapping("/admin/test-accounts/{sheet}/{key}")
    public Map<String, Object> deleteTestAccount(@PathVariable String sheet, @PathVariable String key,
                                                 @AuthenticationPrincipal UserDetails principal) {
        return testCleanup.delete(sheet, key, service.user(principal.getUsername()));
    }

    @GetMapping("/reports")
    public List<Map<String, Object>> reports(@AuthenticationPrincipal UserDetails principal) {
        return reports.list(service.user(principal.getUsername()));
    }

    /** One report, worked out now. Repayment schedule takes ?sale=SL-0001. */
    @GetMapping("/reports/{id}")
    public Map<String, Object> report(@PathVariable String id, @RequestParam Map<String, String> params,
                                      @AuthenticationPrincipal UserDetails principal) {
        return reports.build(id, params, service.user(principal.getUsername()));
    }

    @GetMapping("/meta")
    public ObjectNode meta(@AuthenticationPrincipal UserDetails principal) {
        User user = service.user(principal.getUsername());
        ObjectNode out = mapper.createObjectNode();
        ObjectNode u = out.putObject("user");
        u.put("username", user.getUsername());
        u.put("role", user.getRole().name());
        u.put("department", user.getDepartment() == null ? null : user.getDepartment().name());
        ArrayNode depArr = u.putArray("departments");
        for (User.Department dep : user.departments()) depArr.add(dep.name());
        u.put("admin", access.isAdmin(user));
        u.put("manager", user.manages());
        out.set("departments", schema.departments());
        Set<String> view = access.viewable(user), edit = access.editable(user);
        ArrayNode sheets = out.putArray("sheets");
        for (String name : schema.sheetNames()) {
            if (!view.contains(name)) continue;
            ObjectNode s = schema.sheet(name).deepCopy();
            s.put("canEdit", edit.contains(name));
            s.put("canDelete", access.canDelete(user, name));
            if (user.getRole() != User.Role.SUPER_ADMIN) // only a super admin types a VAT override; others see it read-only
                for (JsonNode c : s.get("columns")) if (OpsService.VAT_OVERRIDE.equals(c.path("key").asText())) ((ObjectNode) c).put("input", false);
            if (!access.isAdmin(user)) {
                ArrayNode cols = mapper.createArrayNode();
                for (JsonNode c : s.get("columns")) if (!OpsSchema.hiddenFrom(c, OpsService.dept(user))) cols.add(c);
                s.set("columns", cols);
            }
            sheets.add(s);
        }
        out.set("settings", service.settings());
        ArrayNode pk = out.putArray("packages");
        Map<String, Double> prices = service.packagePrices();
        for (JsonNode p : schema.packages()) {
            ObjectNode n = p.deepCopy();
            n.put("cashPrice", prices.getOrDefault(p.get("name").asText(), 0d));
            n.remove("priceCheck");
            if (!access.isAdmin(user) && !access.isAccounts(user)) n.remove("installCost"); // what installation costs Empire: admins (and Accounts) only
            pk.add(n);
        }
        return out;
    }

    @GetMapping("/sheets/{sheet}")
    public List<Map<String, Object>> list(@PathVariable String sheet, @AuthenticationPrincipal UserDetails principal) {
        return service.list(sheet, service.user(principal.getUsername()));
    }

    @PostMapping("/sheets/{sheet}")
    public Map<String, Object> create(@PathVariable String sheet, @RequestBody Map<String, Object> body,
                                      @AuthenticationPrincipal UserDetails principal) {
        return service.create(sheet, body, service.user(principal.getUsername()));
    }

    @PutMapping("/sheets/{sheet}/{key}")
    public Map<String, Object> update(@PathVariable String sheet, @PathVariable String key,
                                      @RequestBody Map<String, Object> body,
                                      @AuthenticationPrincipal UserDetails principal) {
        return service.update(sheet, key, body, service.user(principal.getUsername()));
    }

    @DeleteMapping("/sheets/{sheet}/{key}")
    public ResponseEntity<?> delete(@PathVariable String sheet, @PathVariable String key,
                                    @AuthenticationPrincipal UserDetails principal) {
        User u = service.user(principal.getUsername());
        if (!access.canDelete(u, sheet)) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Only an admin can delete rows");
        // a customer or client: a test one goes with everything linked to it, a real one is kept while it has jobs
        Map<String, Object> cascade = testCleanup.deleteFromTab(sheet, key, u);
        if (cascade != null) return ResponseEntity.ok(cascade);
        service.delete(sheet, key, u);
        return ResponseEntity.noContent().build();
    }

    /** CSV export of one sheet (opens in Excel). */
    @GetMapping("/sheets/{sheet}/export")
    public ResponseEntity<byte[]> export(@PathVariable String sheet, @AuthenticationPrincipal UserDetails principal) {
        User user = service.user(principal.getUsername());
        List<Map<String, Object>> rows = service.list(sheet, user);
        StringBuilder sb = new StringBuilder("﻿");
        List<JsonNode> cols = new ArrayList<>();
        for (JsonNode c : schema.sheet(sheet).get("columns")) {
            if (c.path("hidden").asBoolean()) continue;
            if (!access.isAdmin(user) && OpsSchema.hiddenFrom(c, OpsService.dept(user))) continue;
            cols.add(c);
        }
        for (int i = 0; i < cols.size(); i++) sb.append(i == 0 ? "" : ",").append(csv(cols.get(i).get("label").asText()));
        sb.append("\r\n");
        for (Map<String, Object> r : rows) {
            for (int i = 0; i < cols.size(); i++) {
                Object v = r.get(cols.get(i).get("key").asText());
                sb.append(i == 0 ? "" : ",").append(csv(v == null ? "" : String.valueOf(v)));
            }
            sb.append("\r\n");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"Empire_" + sheet + "_" + LocalDate.now() + ".csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String csv(String s) {
        // Stop spreadsheet formula injection from typed-in text
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0 && !s.matches("-?[0-9.]+")) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    @PutMapping("/settings")
    public ObjectNode saveSettings(@RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails principal) {
        return service.saveSettings(body, service.user(principal.getUsername()));
    }

    /** Headline numbers for each department the user can see. */
    @GetMapping("/dashboard")
    public Map<String, Object> dashboard(@AuthenticationPrincipal UserDetails principal) {
        User user = service.user(principal.getUsername());
        Set<String> view = access.viewable(user);
        Map<String, List<Map<String, Object>>> d = service.booksData();
        LocalDate today = LocalDate.now(ZoneId.of("Africa/Lagos"));
        int year = (int) OpsCalculator.num(Map.of("y", service.settings().path("reportingYear").asInt(today.getYear())), "y");
        Map<String, Object> out = new LinkedHashMap<>();
        boolean admin = access.isAdmin(user);
        Set<String> depts = new HashSet<>();
        for (User.Department dep : user.departments()) depts.add(dep.name());

        if (admin || depts.contains("SALES")) {
            Map<String, Object> s = new LinkedHashMap<>();
            double salesYear = 0, salesMonth = 0;
            int count = 0;
            for (Map<String, Object> r : d.get("Sales")) {
                if ("Cancelled".equalsIgnoreCase(OpsCalculator.str(r, "status"))) continue;
                LocalDate dt = OpsCalculator.date(r, "sale_date");
                if (dt != null && dt.getYear() == year) {
                    salesYear += OpsCalculator.num(r, "net_price_excl_vat");
                    count++;
                    if (dt.getMonthValue() == today.getMonthValue() && dt.getYear() == today.getYear())
                        salesMonth += OpsCalculator.num(r, "net_price_excl_vat");
                }
            }
            int openQuotes = 0, followUps = 0;
            double openQuoteValue = 0;
            for (Map<String, Object> r : d.get("Quotations"))
                if ("Open".equals(OpsCalculator.str(r, "validity"))) {
                    openQuotes++;
                    openQuoteValue += OpsCalculator.num(r, "total_incl_vat");
                }
            Map<String, Integer> byStatus = new LinkedHashMap<>();
            for (Map<String, Object> r : d.get("Leads")) {
                String st = OpsCalculator.str(r, "status");
                byStatus.merge(st.isEmpty() ? "No status" : st, 1, Integer::sum);
                LocalDate nf = OpsCalculator.date(r, "next_follow_up");
                if (nf != null && !nf.isAfter(today) && !Set.of("Converted", "Lost").contains(st)) followUps++;
            }
            s.put("salesThisYear", salesYear);
            s.put("salesCount", count);
            s.put("salesThisMonth", salesMonth);
            s.put("openQuotes", openQuotes);
            s.put("openQuoteValue", openQuoteValue);
            s.put("followUpsDue", followUps);
            s.put("leadsByStatus", byStatus);
            out.put("SALES", s);
        }
        if (admin || depts.contains("FINANCE")) {
            Map<String, Object> f = new LinkedHashMap<>();
            double unpaid = 0, collectedMonth = 0, expensesMonth = 0, commissionOwed = 0;
            int overdue = 0, pdcAlerts = 0;
            for (Map<String, Object> r : d.get("Invoices")) {
                unpaid += Math.max(0, OpsCalculator.num(r, "balance"));
                if (OpsCalculator.str(r, "status").contains("verdue")) overdue++;
            }
            for (Map<String, Object> r : d.get("Payments")) {
                if (OpsCalculator.voided(r)) continue;
                LocalDate dt = OpsCalculator.date(r, "date");
                if (dt != null && dt.getYear() == today.getYear() && dt.getMonthValue() == today.getMonthValue())
                    collectedMonth += OpsCalculator.num(r, "amount");
            }
            for (Map<String, Object> r : d.get("Expenses")) {
                LocalDate dt = OpsCalculator.date(r, "date");
                if (dt != null && dt.getYear() == today.getYear() && dt.getMonthValue() == today.getMonthValue())
                    expensesMonth += OpsCalculator.num(r, "total_incl_vat");
            }
            for (Map<String, Object> r : d.get("PDC_Register")) if (OpsCalculator.has(r, "alert")) pdcAlerts++;
            for (Map<String, Object> r : d.get("Marketers")) commissionOwed += OpsCalculator.num(r, "balance_owed");
            f.put("invoicesUnpaid", unpaid);
            f.put("invoicesOverdue", overdue);
            f.put("collectedThisMonth", collectedMonth);
            f.put("expensesThisMonth", expensesMonth);
            f.put("chequeAlerts", pdcAlerts);
            f.put("commissionOwed", commissionOwed);
            out.put("FINANCE", f);
        }
        if (admin || depts.contains("OPERATIONS")) {
            Map<String, Object> o = new LinkedHashMap<>();
            int activeWo = 0, openPo = 0, maintAlerts = 0, openClaims = 0, inStock = 0, dupSerials = 0;
            double owedSuppliers = 0;
            for (Map<String, Object> r : d.get("Work_Orders"))
                if (Set.of("Planned", "Equipment issued", "In progress").contains(OpsCalculator.str(r, "status"))) activeWo++;
            for (Map<String, Object> r : d.get("Purchase_Orders")) {
                String rs = OpsCalculator.str(r, "receipt_status");
                if (rs.equals("Awaiting delivery") || rs.equals("Partly received")) openPo++;
                owedSuppliers += OpsCalculator.num(r, "amount_outstanding");
            }
            for (Map<String, Object> r : d.get("Maintenance")) if (OpsCalculator.has(r, "alert")) maintAlerts++;
            for (Map<String, Object> r : d.get("Warranty_Claims"))
                if (!Set.of("Resolved", "Closed", "Rejected").contains(OpsCalculator.str(r, "status"))) openClaims++;
            for (Map<String, Object> r : d.get("Inventory")) {
                if ("In stock".equalsIgnoreCase(OpsCalculator.str(r, "status"))) inStock++;
                if ("DUPLICATE".equals(OpsCalculator.str(r, "duplicate_serial"))) dupSerials++;
            }
            o.put("activeWorkOrders", activeWo);
            o.put("openPurchaseOrders", openPo);
            if (admin || access.isAccounts(user)) o.put("owedToSuppliers", owedSuppliers); // equipment costs: admins (and Accounts) only
            o.put("unitsInStock", inStock);
            o.put("maintenanceAlerts", maintAlerts);
            o.put("openWarrantyClaims", openClaims);
            o.put("duplicateSerials", dupSerials);
            out.put("OPERATIONS", o);
        }
        if (admin || depts.contains("LEGAL_HR")) {
            Map<String, Object> l = new LinkedHashMap<>();
            long overdue = 0, dueSoon = 0, contractsDue = 0, matters = 0, onLeave = 0, certs = 0, incidents = 0, dataOpen = 0;
            for (Map<String, Object> r : d.get("Compliance_Register")) {
                String st = OpsCalculator.str(r, "status");
                if (st.equals("Overdue")) overdue++;
                if (st.equals("Due soon")) dueSoon++;
            }
            for (Map<String, Object> r : d.get("Legal_Contracts")) {
                String st = OpsCalculator.str(r, "status");
                if (st.startsWith("Renewal due") || st.startsWith("Expired") || st.startsWith("Not signed")) contractsDue++;
            }
            for (Map<String, Object> r : d.get("Legal_Matters"))
                if (!Set.of("Settled", "Won", "Lost", "Closed").contains(OpsCalculator.str(r, "matter_status"))
                        && OpsCalculator.has(r, "title")) matters++;
            for (Map<String, Object> r : d.get("HR_Leave")) {
                LocalDate a = OpsCalculator.date(r, "start_date"), b = OpsCalculator.date(r, "end_date");
                String st = OpsCalculator.str(r, "leave_status");
                if (a != null && b != null && !today.isBefore(a) && !today.isAfter(b) && (st.equals("Approved") || st.equals("Taken"))) onLeave++;
            }
            for (Map<String, Object> r : d.get("HR_Training")) {
                String st = OpsCalculator.str(r, "status");
                if (st.equals("Expired") || st.startsWith("Expires")) certs++;
            }
            for (Map<String, Object> r : d.get("HSE_Incidents"))
                if (!"Closed".equals(OpsCalculator.str(r, "incident_status")) && OpsCalculator.has(r, "description")) incidents++;
            for (Map<String, Object> r : d.get("Data_Protection_Log"))
                if (!OpsCalculator.str(r, "status").equals("Closed") && OpsCalculator.has(r, "date_received")) dataOpen++;
            l.put("complianceOverdue", overdue);
            l.put("complianceDueSoon", dueSoon);
            l.put("contractsNeedingAction", contractsDue);
            l.put("openMatters", matters);
            l.put("staffOnLeaveToday", onLeave);
            l.put("certificatesExpiring", certs);
            l.put("openIncidents", incidents);
            l.put("openDataRequests", dataOpen);
            out.put("LEGAL_HR", l);
        }
        if (admin || depts.contains("SAFETY")) {
            Map<String, Object> s = new LinkedHashMap<>();
            long incidents = 0, actions = 0, stopWork = 0, permits = 0, permitsLate = 0, ppe = 0, equipment = 0, talks = 0, preTasks = 0, notSafe = 0;
            for (Map<String, Object> r : d.get("HSE_Incidents"))
                if (!"Closed".equals(OpsCalculator.str(r, "incident_status")) && OpsCalculator.has(r, "description")) incidents++;
            for (Map<String, Object> r : d.get("Safety_Inspections")) {
                String st = OpsCalculator.str(r, "status");
                if (st.startsWith("Actions")) actions++;
                if (st.startsWith("Stop work")) stopWork++;
            }
            for (Map<String, Object> r : d.get("Permits_To_Work")) {
                String st = OpsCalculator.str(r, "status");
                if (st.equals("Open")) permits++;
                if (st.startsWith("Expired")) permitsLate++;
            }
            for (Map<String, Object> r : d.get("PPE_Register"))
                if (OpsCalculator.str(r, "status").startsWith("Replace")) ppe++;
            for (Map<String, Object> r : d.get("Safety_Equipment")) {
                String st = OpsCalculator.str(r, "status");
                if (st.startsWith("Check overdue") || st.startsWith("Out of service") || st.startsWith("Needs service")) equipment++;
            }
            for (Map<String, Object> r : d.get("Toolbox_Talks")) {
                LocalDate dt = OpsCalculator.date(r, "date");
                if (dt != null && dt.getYear() == today.getYear() && dt.getMonth() == today.getMonth()) talks++;
            }
            s.put("openIncidents", incidents);
            s.put("stopWork", stopWork);
            s.put("inspectionActions", actions);
            s.put("openPermits", permits);
            s.put("permitsExpired", permitsLate);
            s.put("ppeToReplace", ppe);
            s.put("equipmentDue", equipment);
            for (Map<String, Object> r : d.getOrDefault("Pre_Task_Assessments", List.of())) {
                LocalDate dt = OpsCalculator.date(r, "date");
                if (dt != null && dt.getYear() == today.getYear() && dt.getMonth() == today.getMonth()) preTasks++;
                if (OpsCalculator.str(r, "status").startsWith("STOP") && dt != null && !dt.isBefore(today.minusDays(7))) notSafe++;
            }
            s.put("toolboxTalksThisMonth", talks);
            s.put("preTasksThisMonth", preTasks);
            s.put("preTasksNotSafe", notSafe);
            out.put("SAFETY", s);
        }
        if (admin || depts.contains("ACCOUNTS")) {
            Map<String, Object> c = new LinkedHashMap<>();
            double owed = 0, arrears = 0;
            String next = "";
            for (Map<String, Object> r : d.get("Loans")) {
                owed += Math.max(0, OpsCalculator.num(r, "balance_owed"));
                arrears += OpsCalculator.num(r, "arrears");
                String nd = OpsCalculator.str(r, "next_due_date");
                if (!nd.isEmpty() && (next.isEmpty() || nd.compareTo(next) < 0)) next = nd;
            }
            c.put("loansOwed", owed);
            c.put("loanArrears", arrears);
            c.put("nextLoanRepayment", next);
            out.put("COMPANY", c);
        }
        out.put("visibleSheets", view);
        return out;
    }
}
