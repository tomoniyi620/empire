package com.empire.investments.portal;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsCalculator;
import com.empire.investments.ops.OpsService;
import com.empire.investments.portal.PortalSubmission.Status;
import com.empire.investments.portal.PortalSubmission.Type;
import com.empire.investments.repository.SiteContentRepository;
import com.empire.investments.repository.UserRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Outside portals for customers, technicians, suppliers and marketers.
 * Each portal user is linked by name to one row in Customers, Technicians, Suppliers or Marketers,
 * and only ever sees data for that row.
 */
@Service
public class PortalService {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");

    static final Map<User.Role, Set<Type>> TYPES_FOR_ROLE = Map.of(
            User.Role.CUSTOMER, EnumSet.of(Type.FINANCE_APPLICATION, Type.SCHEDULE_C_CUSTOMER, Type.ISSUE_REPORT, Type.FEEDBACK),
            User.Role.TECHNICIAN, EnumSet.of(Type.MOU_ACCEPTANCE, Type.QAQC, Type.SCHEDULE_C_INSTALLER, Type.FEEDBACK, Type.SITE_ASSESSMENT),
            User.Role.SUPPLIER, EnumSet.of(Type.PO_CONFIRMATION, Type.FEEDBACK),
            User.Role.MARKETER, EnumSet.of(Type.MARKETER_PROFILE, Type.LEAD, Type.FEEDBACK, Type.MARKETER_REFERRAL),
            User.Role.AUTO_CUSTOMER, EnumSet.of(Type.FEEDBACK),
            User.Role.AUTO_CLIENT, EnumSet.of(Type.FEEDBACK),
            User.Role.AUTO_VENDOR, EnumSet.of(Type.FEEDBACK),
            User.Role.AUTO_MARKETER, EnumSet.of(Type.MARKETER_PROFILE, Type.LEAD, Type.FEEDBACK),
            User.Role.GUARANTOR, EnumSet.of(Type.GUARANTOR_FORM));

    /** Automobile portal logins: car buyers, fleet car owners (clients) and fleet operators (vendors). */
    static final Set<User.Role> AUTO_ROLES = EnumSet.of(User.Role.AUTO_CUSTOMER, User.Role.AUTO_CLIENT, User.Role.AUTO_VENDOR, User.Role.AUTO_MARKETER);

    /** Every kind of portal login, solar and Automobile. */
    static final Set<User.Role> PORTAL_ROLES = EnumSet.of(User.Role.CUSTOMER, User.Role.TECHNICIAN, User.Role.SUPPLIER, User.Role.MARKETER,
            User.Role.AUTO_CUSTOMER, User.Role.AUTO_CLIENT, User.Role.AUTO_VENDOR, User.Role.AUTO_MARKETER, User.Role.GUARANTOR);

    /** Which department reviews each form. Admins review everything. */
    static final Map<Type, User.Department> REVIEWER = Map.ofEntries(
            Map.entry(Type.FINANCE_APPLICATION, User.Department.FINANCE),
            Map.entry(Type.GUARANTOR_FORM, User.Department.FINANCE),
            Map.entry(Type.SCHEDULE_C_CUSTOMER, User.Department.OPERATIONS),
            Map.entry(Type.MOU_ACCEPTANCE, User.Department.OPERATIONS),
            Map.entry(Type.QAQC, User.Department.OPERATIONS),
            Map.entry(Type.SCHEDULE_C_INSTALLER, User.Department.OPERATIONS),
            Map.entry(Type.PO_CONFIRMATION, User.Department.OPERATIONS),
            Map.entry(Type.MARKETER_PROFILE, User.Department.SALES),
            Map.entry(Type.LEAD, User.Department.SALES),
            Map.entry(Type.ISSUE_REPORT, User.Department.OPERATIONS),
            Map.entry(Type.FEEDBACK, User.Department.OPERATIONS),
            Map.entry(Type.SITE_ASSESSMENT, User.Department.SALES),
            Map.entry(Type.MARKETER_REFERRAL, User.Department.SALES));

    /** Which departments read and answer messages from each kind of portal user. Admins see all. */
    static final Map<User.Role, Set<User.Department>> MESSAGE_READERS = Map.of(
            User.Role.CUSTOMER, EnumSet.of(User.Department.SALES, User.Department.FINANCE, User.Department.OPERATIONS, User.Department.LEGAL_HR),
            User.Role.TECHNICIAN, EnumSet.of(User.Department.OPERATIONS, User.Department.LEGAL_HR),
            User.Role.SUPPLIER, EnumSet.of(User.Department.OPERATIONS, User.Department.FINANCE),
            User.Role.MARKETER, EnumSet.of(User.Department.SALES, User.Department.FINANCE),
            User.Role.AUTO_CUSTOMER, EnumSet.of(User.Department.AUTOMOBILE, User.Department.AUTO_SALES, User.Department.AUTO_FINANCE),
            User.Role.AUTO_CLIENT, EnumSet.of(User.Department.AUTOMOBILE, User.Department.AUTO_OPERATIONS, User.Department.AUTO_FINANCE),
            User.Role.AUTO_VENDOR, EnumSet.of(User.Department.AUTOMOBILE, User.Department.AUTO_OPERATIONS, User.Department.AUTO_FINANCE));

    /** Reasons a customer can pick when reporting a problem. */
    static final List<String> PROBLEMS = List.of("No power", "Low backup / batteries drain fast", "Inverter beeping or showing an error",
            "Panels not charging", "Burning smell, sparks or overheating", "Damaged or missing equipment", "Something else");

    static final int MAX_MESSAGE = 2000;

    /** Which departments may open documents uploaded by each kind of portal user. */
    static final Map<User.Role, Set<User.Department>> DOC_READERS = Map.of(
            User.Role.CUSTOMER, EnumSet.of(User.Department.FINANCE),
            User.Role.TECHNICIAN, EnumSet.of(User.Department.OPERATIONS),
            User.Role.SUPPLIER, EnumSet.of(User.Department.OPERATIONS, User.Department.FINANCE),
            User.Role.MARKETER, EnumSet.of(User.Department.SALES, User.Department.FINANCE),
            User.Role.AUTO_CUSTOMER, EnumSet.of(User.Department.AUTOMOBILE, User.Department.AUTO_SALES, User.Department.AUTO_FINANCE),
            User.Role.AUTO_CLIENT, EnumSet.of(User.Department.AUTOMOBILE, User.Department.AUTO_OPERATIONS, User.Department.AUTO_FINANCE),
            User.Role.AUTO_VENDOR, EnumSet.of(User.Department.AUTOMOBILE, User.Department.AUTO_OPERATIONS, User.Department.AUTO_FINANCE));

    /** Which portal logins each department may create and manage. */
    static final Map<User.Department, Set<User.Role>> ACCOUNT_MANAGERS = Map.of(
            User.Department.SALES, EnumSet.of(User.Role.CUSTOMER, User.Role.MARKETER),
            User.Department.FINANCE, EnumSet.of(User.Role.CUSTOMER, User.Role.GUARANTOR),
            User.Department.OPERATIONS, EnumSet.of(User.Role.TECHNICIAN, User.Role.SUPPLIER),
            User.Department.AUTOMOBILE, EnumSet.copyOf(AUTO_ROLES),
            User.Department.AUTO_SALES, EnumSet.of(User.Role.AUTO_CUSTOMER, User.Role.AUTO_MARKETER),
            User.Department.AUTO_OPERATIONS, EnumSet.of(User.Role.AUTO_CLIENT, User.Role.AUTO_VENDOR));

    /** The tab and name column each kind of portal user is linked to. */
    static final Map<User.Role, String[]> PARTY = Map.of(
            User.Role.CUSTOMER, new String[]{"Customers", "full_name"},
            User.Role.TECHNICIAN, new String[]{"Technicians", "name"},
            User.Role.SUPPLIER, new String[]{"Suppliers", "supplier_name"},
            User.Role.MARKETER, new String[]{"Marketers", "name"},
            User.Role.AUTO_CUSTOMER, new String[]{"Auto_Customers", "full_name"},
            User.Role.AUTO_CLIENT, new String[]{"Auto_Clients", "client_name"},
            User.Role.AUTO_VENDOR, new String[]{"Auto_Vendors", "vendor_name"},
            User.Role.AUTO_MARKETER, new String[]{"Auto_Marketers", "name"},
            User.Role.GUARANTOR, new String[]{"Guarantors", "full_name"});

    static final Set<String> CONTENT_TYPES = Set.of("application/pdf", "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif");
    static final long MAX_BYTES = 10L * 1024 * 1024;

    private final PortalSubmissionRepository submissions;
    private final PortalDocumentRepository documents;
    private final PortalMessageRepository messages;
    private final PrivateStorage storage;
    private final OpsService ops;
    private final OpsAccess access;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final ObjectMapper mapper;
    private final SecureRandom random = new SecureRandom();

    private final SiteContentRepository content;

    private FinanceApproval finance;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setFinance(@org.springframework.context.annotation.Lazy FinanceApproval f) { this.finance = f; }

    /** Site Settings → Customer financing. Off (the default) until a finance company is on board. */
    public boolean financingOn() {
        return "on".equalsIgnoreCase(setting("financing"));
    }

    private static String orDefault(String v, String dflt) {
        return v == null || v.isBlank() ? dflt : v;
    }

    private String setting(String key) {
        return content.findBySectionAndContentKey("features", key).map(c -> c.getValue() == null ? "" : c.getValue().trim()).orElse("");
    }

    private final com.empire.investments.paydocs.PaymentDocRepository paymentDocs;
    private final com.empire.investments.notify.Notifier notifier;
    private final com.empire.investments.shutdown.ShutdownService shutdown;

    /** The staff app a portal user's business is handled in. */
    static String staffBase(User.Role r) {
        return r != null && AUTO_ROLES.contains(r) ? "/auto" : "/staff";
    }

    static String formLabel(Type t) {
        return switch (t) {
            case FINANCE_APPLICATION -> "a finance application";
            case SCHEDULE_C_CUSTOMER -> "Schedule C (customer)";
            case MOU_ACCEPTANCE -> "the MOU acceptance";
            case QAQC -> "a QA/QC checklist";
            case SCHEDULE_C_INSTALLER -> "Schedule C (installer)";
            case PO_CONFIRMATION -> "a purchase order confirmation";
            case MARKETER_PROFILE -> "their marketer details";
            case LEAD -> "a new lead";
            case ISSUE_REPORT -> "a problem report";
            case FEEDBACK -> "feedback";
            case SITE_ASSESSMENT -> "a site assessment";
            case MARKETER_REFERRAL -> "a new marketer";
            case GUARANTOR_FORM -> "a guarantor form (Schedule D)";
        };
    }

    private static String roleOf(PortalSubmission p) {
        return p.getOwnerRole() == null ? "" : p.getOwnerRole();
    }

    private static User.Role roleOrNull(String r) {
        try { return r == null || r.isBlank() ? null : User.Role.valueOf(r); } catch (Exception e) { return null; }
    }

    /** A form sent from a portal: the department that reviews it gets a notice. */
    private void noticeSubmitted(User u, PortalSubmission p, Map<String, Object> d) {
        Set<User.Department> dep = reviewersOf(p);
        if (dep.isEmpty()) return;
        String who = u.getPartyName() == null ? u.getUsername() : u.getPartyName();
        String title, body;
        switch (p.getType()) {
            case LEAD -> {
                String lead = s(d, "lead_name").isEmpty() ? s(d, "name") : s(d, "lead_name");
                title = "New lead from " + who;
                body = (lead.isEmpty() ? "A marketer sent a lead." : lead + (s(d, "location_address").isEmpty() ? "" : ", " + s(d, "location_address")) + ".")
                        + " Check it and approve it in Portal forms.";
            }
            case ISSUE_REPORT -> {
                title = "Problem reported by " + who;
                body = (s(d, "problem").isEmpty() ? "" : s(d, "problem") + ". ") + "It is in Warranty Claims.";
            }
            default -> {
                title = who + " sent " + formLabel(p.getType());
                body = "Check it in Portal forms.";
            }
        }
        notifier.send(notifier.staffOf(dep, true), u.getUsername(), title, body,
                staffBase(roleOrNull(roleOf(p))) + "/portal/review/?id=" + p.getId());
        // the technician recorded the installed equipment: the customer is asked to check it and sign their Schedule C
        if (p.getType() == Type.SCHEDULE_C_INSTALLER && p.getRefKey() != null && !p.getRefKey().isBlank()) {
            Map<String, Object> wo = first(ops.computedAll().get("Work_Orders"), "wo_no", p.getRefKey());
            String customer = wo == null ? "" : s(wo, "customer");
            if (!customer.isEmpty())
                notifier.send(notifier.portalOf(User.Role.CUSTOMER, customer), null, "Please sign your Schedule C",
                        "Your installation (" + p.getRefKey() + ") is recorded. Check the equipment installed and sign your Schedule C in your portal.",
                        "/portal/form/?t=SCHEDULE_C_CUSTOMER&ref=" + java.net.URLEncoder.encode(p.getRefKey(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    /** The person who sent a form hears that it was approved or sent back. */
    private void noticeDecided(PortalSubmission p, boolean approved) {
        String label = formLabel(p.getType());
        label = Character.toUpperCase(label.charAt(0)) + label.substring(1);
        notifier.send(List.of(p.getOwnerUsername()), null,
                approved ? label + " approved" : label + " needs a change",
                approved ? "Empire approved what you sent." : (p.getReviewNote() == null ? "Empire sent it back to you." : "Empire: " + p.getReviewNote()),
                "/portal/?as=" + roleOf(p));
    }

    public PortalService(PortalSubmissionRepository submissions, PortalDocumentRepository documents, PortalMessageRepository messages, PrivateStorage storage,
                         OpsService ops, OpsAccess access, UserRepository users, PasswordEncoder encoder, ObjectMapper mapper,
                         SiteContentRepository content, com.empire.investments.paydocs.PaymentDocRepository paymentDocs,
                         com.empire.investments.notify.Notifier notifier, com.empire.investments.shutdown.ShutdownService shutdown) {
        this.notifier = notifier;
        this.shutdown = shutdown;
        this.content = content;
        this.paymentDocs = paymentDocs;
        this.submissions = submissions;
        this.documents = documents;
        this.messages = messages;
        this.storage = storage;
        this.ops = ops;
        this.access = access;
        this.users = users;
        this.mapper = mapper;
        this.encoder = encoder;
    }

    // ================================================================== helpers

    public User user(String username) {
        return users.findByUsername(username).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    /** Operations staff and admins fill in the QA/QC checklist in the field themselves. */
    boolean fieldStaff(User u) {
        return !u.isPortalUser() && (access.isAdmin(u) || (u.getRole() == User.Role.STAFF && u.hasDepartment(User.Department.OPERATIONS)));
    }

    /** Sales and Operations staff (and admins) fill in site assessments on site themselves. */
    boolean fieldAssessor(User u) {
        return !u.isPortalUser() && (access.isAdmin(u) || (u.getRole() == User.Role.STAFF
                && (u.hasDepartment(User.Department.OPERATIONS) || u.hasDepartment(User.Department.SALES))));
    }

    /** Someone who may fill in portal forms: a portal account, or field staff (QA/QC and site assessments only). */
    User formUser(String username) {
        User u = user(username);
        if ((fieldStaff(u) || fieldAssessor(u)) && requestedRole(u) == null) return u;
        return portalUser(username);
    }

    /**
     * The portal account, acting in one of its portal roles. A login can hold several (customer and marketer, technician
     * and marketer, or a staff member who is also a customer); the portal sends the one being viewed in X-Portal-Role.
     */
    public User portalUser(String username) {
        User u = user(username);
        List<User.Role> roles = u.portalRoles();
        if (roles.isEmpty() || u.getPartyName() == null)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This is not a portal account");
        User.Role want = requestedRole(u);
        User.Role acting = want != null ? want : roles.get(0);
        // one of several names in that role (their school or company as well as themselves): X-Portal-Party
        String party = requestedParty();
        if (party != null && u.hasNameFor(acting, party) && !party.equalsIgnoreCase(String.valueOf(u.partyNameFor(acting))))
            return u.actingAs(acting, party);
        return acting == u.getRole() ? u : u.actingAs(acting);
    }

    private static String requestedParty() {
        try {
            var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                    org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            String h = attrs == null ? null : attrs.getRequest().getHeader("X-Portal-Party");
            if (h == null || h.isBlank()) return null;
            return java.net.URLDecoder.decode(h.trim(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** The portal role asked for in the X-Portal-Role header, if this user has it. */
    private static User.Role requestedRole(User u) {
        try {
            var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                    org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            String h = attrs == null ? null : attrs.getRequest().getHeader("X-Portal-Role");
            if (h == null || h.isBlank()) return null;
            User.Role r = User.Role.valueOf(h.trim().toUpperCase(Locale.ROOT));
            return u.portalRoles().contains(r) ? r : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** /api/portal/me: the overview for the role being viewed, plus every role this login has. */
    public Map<String, Object> me(String username) {
        User real = user(username);
        User acting = portalUser(username);
        Map<String, Object> out = overview(acting);
        out.put("roles", real.portalRoles().stream().map(Enum::name).toList());
        out.put("names", real.namesFor(acting.getRole()));
        out.put("staffApp", real.getRole() == User.Role.STAFF || access.isAdmin(real));
        return out;
    }

    /** A fleet car's latest odometer reading (Auto_Odometer), or null. */
    private static Map<String, Object> latestReading(List<Map<String, Object>> rows, String carId) {
        Map<String, Object> best = null;
        for (Map<String, Object> o : where(rows, "fleet_car_id", carId))
            if (s(o, "odometer_km").isEmpty()) continue; // tracker mileage rows carry km driven, not a reading
            else if (best == null || s(o, "date").compareTo(s(best, "date")) > 0
                    || (s(o, "date").equals(s(best, "date")) && OpsCalculator.num(o, "odometer_km") > OpsCalculator.num(best, "odometer_km"))) best = o;
        return best;
    }

    /**
     * A fleet operator records the odometer of one of their cars, dated today (Odometer readings tab). Readings go
     * up, so one below the car's last reading is refused as a typing mistake.
     */
    public Map<String, Object> recordOdometer(User u, String carId, Object kmIn) {
        if (u.getRole() != User.Role.AUTO_VENDOR)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only fleet operators record odometer readings here");
        String name = u.getPartyName();
        double km;
        try { km = Double.parseDouble(String.valueOf(kmIn).replace(",", "").trim()); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type the odometer reading in km, e.g. 154230"); }
        if (km <= 0 || km > 2_000_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type the odometer reading in km, e.g. 154230");
        Map<String, List<Map<String, Object>>> d = ops.computedAll();
        Map<String, Object> car = first(where(d.get("Auto_Fleet_Cars"), "vendor_fleet_operator", name), "fleet_car_id", carId == null ? "" : carId);
        if (car == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That car is not one you operate");
        Map<String, Object> last = latestReading(d.get("Auto_Odometer"), s(car, "fleet_car_id"));
        if (last != null && km < OpsCalculator.num(last, "odometer_km"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.format(Locale.ENGLISH,
                    "That is lower than the last reading (%,.0f km on %s). Check the number on the dashboard.", OpsCalculator.num(last, "odometer_km"), s(last, "date")));
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("date", java.time.LocalDate.now(java.time.ZoneId.of("Africa/Lagos")).toString());
        v.put("fleet_car_id", s(car, "fleet_car_id"));
        v.put("odometer_km", km);
        v.put("recorded_by", "Fleet operator (portal): " + name);
        String no = ops.systemCreate("Auto_Odometer", v, u.getUsername());
        return Map.of("reading_no", no == null ? "" : no, "odometer_km", km);
    }

    private static String s(Map<String, Object> m, String k) {
        Object v = m == null ? null : m.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    /** The login goes by this name in any of its roles. */
    private static boolean knownAs(User u, String name) {
        if (same(u.getPartyName(), name)) return true;
        for (String n : u.rolePartyNameMap().values()) if (same(n, name)) return true;
        for (User.Role r : u.portalRoles()) if (u.hasNameFor(r, name)) return true;
        return false;
    }

    private static boolean same(Object a, String b) {
        return a != null && b != null && String.valueOf(a).trim().equalsIgnoreCase(b.trim());
    }

    private static Map<String, Object> pick(Map<String, Object> row, String... keys) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String k : keys) m.put(k, row.get(k));
        return m;
    }

    private static List<Map<String, Object>> where(List<Map<String, Object>> rows, String key, String value) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) if (same(r.get(key), value)) out.add(r);
        return out;
    }

    private static Map<String, Object> first(List<Map<String, Object>> rows, String key, String value) {
        for (Map<String, Object> r : rows) if (same(r.get(key), value)) return r;
        return null;
    }

    Map<String, Object> read(String json) {
        try {
            return mapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String write(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String today() {
        return LocalDate.now(LAGOS).toString();
    }

    // ================================================================== portal: what the user sees

    /** The referral payment rates (Settings): the rate steps up as the referrer's sales add up. */
    private List<Map<String, Object>> referralTiers() {
        var rs = ops.settings();
        return List.of(
                Map.of("from", 0, "pct", rs.path("referralPct").asDouble(0.01)),
                Map.of("from", rs.path("referralTier2From").asDouble(20_000_000), "pct", rs.path("referralPct2").asDouble(0.02)),
                Map.of("from", rs.path("referralTier3From").asDouble(50_000_000), "pct", rs.path("referralPct3").asDouble(0.03)));
    }

    /**
     * Technicians and suppliers see the books data: no test account's jobs, orders or figures. A training technician
     * or supplier (a test account themselves) sees the test jobs and orders made for them.
     */
    private Map<String, List<Map<String, Object>>> dataFor(User u) {
        if (u.getRole() == User.Role.TECHNICIAN && ops.testRow("Technicians", "name", u.getPartyName())) return ops.computedAll();
        if (u.getRole() == User.Role.SUPPLIER && ops.testRow("Suppliers", "supplier_name", u.getPartyName())) return ops.computedAll();
        return u.getRole() == User.Role.TECHNICIAN || u.getRole() == User.Role.SUPPLIER ? ops.booksData() : ops.computedAll();
    }

    public Map<String, Object> overview(User u) {
        Map<String, List<Map<String, Object>>> d = dataFor(u);
        String name = u.getPartyName();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("role", u.getRole().name());
        out.put("partyName", name);
        out.put("username", u.getUsername());
        out.put("mustChangePassword", Boolean.TRUE.equals(u.getMustChangePassword()));
        Map<String, Object> st = new LinkedHashMap<>(mapper.convertValue(ops.settings(), new TypeReference<Map<String, Object>>() {}));
        boolean auto = AUTO_ROLES.contains(u.getRole());
        out.put("business", auto ? "AUTOMOBILE" : "SOLAR");
        if (auto) {
            // the Automobile business's own name, contacts and bank account (Automobile settings)
            Map<String, Object> a = new LinkedHashMap<>();
            for (String k : List.of("CompanyName", "RcNumber", "Address", "Phone", "Email", "BankName", "AccountName", "AccountNumber"))
                a.put(Character.toLowerCase(k.charAt(0)) + k.substring(1), st.get("auto" + k));
            out.put("settings", a);
        } else {
            out.put("settings", pick(st, "companyName", "rcNumber", "address", "phone", "email", "bankName", "accountName", "accountNumber", "vatRate",
                    "apr", "minDeposit", "termMonths", "supplierDepositPct", "supplierCreditDays"));
        }

        switch (u.getRole()) {
            case GUARANTOR -> guarantorView(name, d, out);
            case CUSTOMER -> {
                out.put("referralTiers", referralTiers()); // for the "Refer a friend" note
                Map<String, Object> c = first(d.get("Customers"), "full_name", name);
                out.put("profile", c == null ? null : pick(c, "customer_id", "full_name", "phone", "whatsapp", "email", "address_with_landmark", "type", "cash_or_finance"));
                List<Map<String, Object>> sales = new ArrayList<>();
                Set<String> saleIds = new HashSet<>();
                for (Map<String, Object> r : where(d.get("Sales"), "customer", name)) {
                    if (same(r.get("status"), "Cancelled")) continue;
                    saleIds.add(s(r, "sale_id"));
                    sales.add(pick(r, "sale_id", "sale_date", "package", "sale_type", "status", "net_price_excl_vat", "vat",
                            "total_incl_vat", "deposit_excl_vat", "amount_financed", "term_used_months", "monthly_instalment",
                            "total_payable_by_customer_incl_vat", "paid_to_date", "balance_outstanding", "yearly_maintenance_fee",
                            "solarcare_with_deposit_incl_vat", "upfront_due_incl_vat"));
                }
                out.put("sales", sales);
                List<Map<String, Object>> pays = new ArrayList<>();
                for (Map<String, Object> r : d.get("Payments"))
                    if (saleIds.contains(s(r, "sale_id")))
                        pays.add(pick(r, "payment_id", "date", "sale_id", "payment_type", "amount", "method", "reference_receipt_no", "payment_status"));
                out.put("payments", pays);
                List<Map<String, Object>> invs = new ArrayList<>();
                for (Map<String, Object> r : d.get("Invoices"))
                    if (saleIds.contains(s(r, "sale_id")))
                        invs.add(pick(r, "invoice_no", "invoice_date", "invoice_type", "sale_id", "total", "paid", "balance", "status", "due_date"));
                out.put("invoices", invs);
                List<Map<String, Object>> wos = new ArrayList<>();
                for (Map<String, Object> r : d.get("Work_Orders"))
                    if (saleIds.contains(s(r, "sale_id"))) {
                        Map<String, Object> w = pick(r, "wo_no", "sale_id", "package", "status", "scheduled_start", "target_completion",
                                "actual_completion", "technician", "schedule_c_signed");
                        // equipment the technician recorded, for the customer's Schedule C sign-off
                        PortalSubmission inst = latest(Type.SCHEDULE_C_INSTALLER, s(r, "wo_no"));
                        if (inst != null && (inst.getStatus() == Status.SUBMITTED || inst.getStatus() == Status.APPROVED)) {
                            Map<String, Object> data = read(inst.getDataJson());
                            w.put("installedEquipment", data.get("equipment"));
                            w.put("installationDate", data.get("installation_date"));
                        }
                        wos.add(w);
                    }
                out.put("workOrders", wos);
                List<Map<String, Object>> equipment = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Inventory"), "customer", name))
                    if (!s(r, "serial_number").isEmpty())
                        equipment.add(pick(r, "serial_number", "description", "make_actual", "model_actual", "installed_date",
                                "warranty_end", "warranty_status"));
                out.put("equipment", equipment);
                Set<String> myClaims = new HashSet<>();
                for (PortalSubmission p : submissions.findByOwnerUsernameOrderByCreatedAtDesc(u.getUsername()))
                    if (p.getType() == Type.ISSUE_REPORT) {
                        String claimId = s(read(p.getDataJson()), "_claim_id");
                        if (!claimId.isEmpty()) myClaims.add(claimId);
                    }
                List<Map<String, Object>> claims = new ArrayList<>();
                for (Map<String, Object> r : d.get("Warranty_Claims"))
                    if (same(r.get("customer"), name) || myClaims.contains(s(r, "claim_id")))
                        claims.add(pick(r, "claim_id", "date_reported", "serial_number", "item", "fault_description", "technician",
                                "action", "status", "date_resolved"));
                claims.sort((a, b) -> s(b, "claim_id").compareTo(s(a, "claim_id")));
                out.put("claims", claims);
                out.put("problems", PROBLEMS);
            }
            case TECHNICIAN -> {
                Map<String, Object> t = first(d.get("Technicians"), "name", name);
                out.put("profile", t == null ? null : pick(t, "technician_id", "name", "company", "role", "phone", "email",
                        "jobs_assigned", "jobs_completed", "fees_earned", "fees_still_owed", "average_rating", "ratings_received",
                        "bonuses_awarded", "bonuses_still_owed"));
                List<Map<String, Object>> bonuses = new ArrayList<>();
                for (Map<String, Object> r : where(d.getOrDefault("Technician_Bonuses", List.of()), "technician", name))
                    bonuses.add(pick(r, "bonus_no", "date_awarded", "wo_no_optional", "reason", "details", "amount_awarded", "date_due",
                            "amount_paid", "date_paid", "still_owed", "status"));
                bonuses.sort((a, b) -> s(b, "bonus_no").compareTo(s(a, "bonus_no")));
                out.put("bonuses", bonuses);
                List<Map<String, Object>> wos = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Work_Orders"), "technician", name)) {
                    if (same(r.get("status"), "Cancelled")) continue;
                    wos.add(fieldWorkOrder(d, r));
                }
                out.put("workOrders", wos);
                List<Map<String, Object>> sas = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Site_Assessments"), "assessor_technician", name))
                    if (!same(r.get("status"), "Cancelled") && !same(r.get("status"), "No-show")) sas.add(assessmentView(r));
                out.put("assessments", sas);
                // service requests (warranty claims) given to them; a real technician never sees a test account's
                List<Map<String, Object>> claims = new ArrayList<>();
                boolean testTech = ops.testRow("Technicians", "name", name);
                Map<String, List<Map<String, Object>>> all = testTech ? d : ops.computedAll();
                for (Map<String, Object> r : where(d.getOrDefault("Warranty_Claims", List.of()), "technician", name)) {
                    if (!testTech && ops.testClaim(r, all)) continue;
                    Map<String, Object> c = pick(r, "claim_id", "date_reported", "serial_number", "item", "fault_description", "action",
                            "status", "date_resolved", "supplier_rma_no");
                    String cn = com.empire.investments.ops.OpsService.claimCustomer(r);
                    Map<String, Object> cust = cn.isEmpty() ? null : first(d.get("Customers"), "full_name", cn);
                    c.put("customer", cn);
                    c.put("customer_phone", cust == null ? "" : s(cust, "phone"));
                    c.put("site_address", cust == null ? "" : s(cust, "address_with_landmark"));
                    claims.add(c);
                }
                claims.sort((a, b) -> {   // open ones first, newest first
                    boolean ca = same(a.get("status"), "Resolved") || same(a.get("status"), "Rejected"), cb = same(b.get("status"), "Resolved") || same(b.get("status"), "Rejected");
                    return ca != cb ? (ca ? 1 : -1) : s(b, "claim_id").compareTo(s(a, "claim_id"));
                });
                out.put("claims", claims);
                // shutdown boxes they may set up and test: on their open jobs, or allowed by an admin
                out.put("boxes", shutdown.fieldBoxes(d, name));
                out.put("documents", List.of(Map.of("title", "Memorandum of Understanding (MOU)", "url", "/portal-docs/Empire_Technician_MOU.pdf")));
            }
            case SUPPLIER -> {
                Map<String, Object> sp = first(d.get("Suppliers"), "supplier_name", name);
                out.put("profile", sp == null ? null : pick(sp, "supplier_id", "supplier_name", "contact_person", "phone", "email",
                        "address", "payment_terms", "total_purchases_incl_vat", "owed_to_supplier"));
                List<Map<String, Object>> pos = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Purchase_Orders"), "supplier", name)) {
                    if (same(r.get("order_state"), "Draft")) continue; // suppliers see POs once sent
                    Map<String, Object> p = pick(r, "po_no", "po_date", "expected_delivery", "order_state", "receipt_status",
                            "subtotal_excl_vat", "vat", "total_incl_vat", "deposit_due", "deposit_paid", "balance_paid",
                            "balance_due_date", "amount_outstanding");
                    List<Map<String, Object>> lines = new ArrayList<>();
                    for (Map<String, Object> l : where(d.get("PO_Lines"), "po_no", s(r, "po_no")))
                        lines.add(pick(l, "item_code", "description", "qty_ordered", "unit_cost_used", "line_total_excl_vat", "vat",
                                "line_total_incl_vat", "qty_received", "qty_outstanding"));
                    p.put("lines", lines);
                    pos.add(p);
                }
                out.put("purchaseOrders", pos);
            }
            case MARKETER -> {
                Map<String, Object> m = first(d.get("Marketers"), "name", name);
                out.put("profile", m == null ? null : pick(m, "marketer_id", "name", "phone", "email", "bank_name", "account_name",
                        "account_no", "status", "sales_referred", "commission_earned", "commission_when_all_paid", "bonuses_awarded", "paid_per_register", "balance_owed"));
                List<Map<String, Object>> leads = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Leads"), "marketer", name))
                    leads.add(pick(r, "lead_id", "date_received", "lead_name", "package_interest", "status"));
                out.put("leads", leads);
                List<Map<String, Object>> sales = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Sales"), "referred_by_marketer", name)) {
                    if (same(r.get("status"), "Cancelled")) continue;
                    Map<String, Object> x = pick(r, "sale_id", "sale_date", "package", "net_price_excl_vat", "referral_commission", "referral_earned_so_far", "referral_paid");
                    String cust = s(r, "customer");
                    x.put("customer", cust.contains(" ") ? cust.substring(0, cust.indexOf(' ')) : cust); // first name only
                    sales.add(x);
                }
                out.put("referredSales", sales);
                List<Map<String, Object>> paid = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Referral_Payments"), "marketer", name)) {
                    Map<String, Object> x = pick(r, "payment_no", "date_paid", "amount_paid", "sale_id_optional", "payment_for", "payment_method", "reference",
                            "date_due", "amount_due", "payout_status");
                    // a bonus says what it is for (the reason is kept in the notes)
                    if ("Bonus".equalsIgnoreCase(s(r, "payment_for"))) x.put("reason", s(r, "notes"));
                    x.put("proof", !paymentDocs.findByLinkedSheetAndLinkedKey("Referral_Payments", s(r, "payment_no")).isEmpty());
                    paid.add(x);
                }
                out.put("referralPayments", paid);
                var rs = ops.settings();
                out.put("referralPct", rs.path("referralPct").asDouble(0.01));
                out.put("referralTiers", referralTiers());
                out.put("overridePct", rs.path("marketerOverridePct").asDouble(0.0025));
                Map<String, Object> me = first(d.get("Marketers"), "name", name);
                if (me != null) {
                    ((Map<String, Object>) out.get("profile")).put("override_earned", me.get("override_earned"));
                    ((Map<String, Object>) out.get("profile")).put("override_when_all_paid", me.get("override_when_all_paid"));
                }
                // marketers they brought in: first name, how many sales, and the override earned on them
                List<Map<String, Object>> recruits = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Marketers"), "recruited_by", name)) {
                    if (same(r.get("name"), name)) continue;
                    String n = s(r, "name");
                    double earned = 0, full = 0;
                    int count = 0;
                    for (Map<String, Object> x : where(d.get("Sales"), "referred_by_marketer", n)) {
                        if (same(x.get("status"), "Cancelled") || !same(x.get("override_marketer"), name)) continue;
                        count++;
                        earned += com.empire.investments.ops.OpsCalculator.num(x, "override_earned_so_far");
                        full += com.empire.investments.ops.OpsCalculator.num(x, "override_commission");
                    }
                    Map<String, Object> rec = new LinkedHashMap<>();
                    rec.put("name", n.contains(" ") ? n.substring(0, n.indexOf(' ')) : n);
                    rec.put("status", s(r, "status"));
                    rec.put("sales", count);
                    rec.put("override_earned", earned);
                    rec.put("override_when_all_paid", full);
                    recruits.add(rec);
                }
                out.put("recruits", recruits);
                double total = 0;
                for (Map<String, Object> r : where(d.get("Sales"), "referred_by_marketer", name))
                    if (!same(r.get("status"), "Cancelled")) total += com.empire.investments.ops.OpsCalculator.num(r, "net_price_excl_vat");
                out.put("referredTotal", total);
            }
            case AUTO_CUSTOMER -> {
                Map<String, Object> c = first(d.get("Auto_Customers"), "full_name", name);
                out.put("profile", c == null ? null : pick(c, "customer_id", "full_name", "phone", "email", "address", "cars_bought", "total_bought", "balance_owed"));
                List<Map<String, Object>> cars = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Sales"), "buyer_name", name))
                    cars.add(pick(r, "sale_date", "car_id", "vehicle", "sale_price", "amount_received", "balance_due"));
                out.put("purchases", cars);
                List<Map<String, Object>> pays = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Buyer_Payments"), "buyer_name", name))
                    pays.add(pick(r, "receipt_no", "payment_date", "car_id", "amount_received", "payment_type", "payment_method", "reference_receipt", "balance_after_this"));
                out.put("payments", pays);
                List<Map<String, Object>> invs = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Invoices"), "bill_to", name))
                    invs.add(pick(r, "invoice_no", "invoice_date", "type", "car_id_fleet_car_id", "description", "amount", "amount_paid", "balance_due", "due_date", "status"));
                out.put("invoices", invs);
                List<Map<String, Object>> quotes = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Quotations"), "customer_name", name))
                    quotes.add(pick(r, "quote_no", "quote_date", "car_id", "description", "total", "valid_until", "status"));
                out.put("quotes", quotes);
            }
            case AUTO_CLIENT -> {
                Map<String, Object> c = first(d.get("Auto_Clients"), "client_name", name);
                out.put("profile", c == null ? null : pick(c, "client_id", "client_name", "phone", "email", "address", "bank_name", "account_name",
                        "account_number", "fleet_cars", "paid_to_client", "still_owed"));
                List<Map<String, Object>> cars = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Fleet_Cars"), "client_car_owner", name)) {
                    Map<String, Object> car = pick(r, "fleet_car_id", "vehicle_year_make_model", "plate_number", "start_date", "end_date", "status",
                            "monthly_rate_from_vendor", "mgmt_fee", "client_share_due", "paid_to_client", "still_owed_to_client");
                    // the client sees the fleet operator's ID, not their name
                    Map<String, Object> op = first(d.get("Auto_Vendors"), "vendor_name", s(r, "vendor_fleet_operator"));
                    car.put("operator_id", op == null ? "" : s(op, "vendor_id"));
                    cars.add(car);
                }
                out.put("fleetCars", cars);
                List<Map<String, Object>> pays = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Client_Payments"), "client_owner", name))
                    pays.add(pick(r, "voucher_no", "date_paid", "fleet_car_id", "for_month", "client_share_collected_for_month", "deductions",
                            "deduction_details", "loan_no", "loan_repayment", "amount_paid_to_client", "payment_method", "reference"));
                out.put("payments", pays);
                List<Map<String, Object>> loans = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Client_Loans"), "client", name))
                    loans.add(pick(r, "loan_no", "date_given", "purpose", "description", "fleet_car_id", "amount", "charge_pct", "total_due",
                            "monthly_instalment", "repaid", "balance", "arrears", "status"));
                out.put("loans", loans);
                // statements appear here once staff have checked and sent them
                List<Map<String, Object>> sts = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Client_Statements"), "client", name))
                    if (same(r.get("sent"), "Yes")) sts.add(pick(r, "statement_no", "month", "sent_on", "owed_to_client", "loan_balance"));
                sts.sort((a, b) -> s(b, "month").compareTo(s(a, "month")));
                out.put("statements", sts);
            }
            case AUTO_VENDOR -> {
                Map<String, Object> v = first(d.get("Auto_Vendors"), "vendor_name", name);
                out.put("profile", v == null ? null : pick(v, "vendor_id", "vendor_name", "contact_person", "phone", "email", "address", "fleet_cars", "collected", "arrears"));
                List<Map<String, Object>> cars = new ArrayList<>();
                java.time.YearMonth thisMonth = java.time.YearMonth.now(java.time.ZoneId.of("Africa/Lagos"));
                for (Map<String, Object> r : where(d.get("Auto_Fleet_Cars"), "vendor_fleet_operator", name)) {
                    Map<String, Object> car = pick(r, "fleet_car_id", "vehicle_year_make_model", "plate_number", "start_date", "end_date", "status",
                            "monthly_rate_from_vendor", "months_due", "expected_from_vendor", "collected_from_vendor", "vendor_arrears",
                            "payment_due_day", "next_due_date", "overdue_amount", "overdue_since");
                    // the latest odometer reading, and whether this month's is still to send
                    Map<String, Object> last = latestReading(d.get("Auto_Odometer"), s(r, "fleet_car_id"));
                    car.put("last_odometer_km", last == null ? null : last.get("odometer_km"));
                    car.put("last_odometer_date", last == null ? null : last.get("date"));
                    car.put("odometer_due", !"Ended".equalsIgnoreCase(s(r, "status"))
                            && (last == null || !s(last, "date").startsWith(thisMonth.toString())));
                    cars.add(car);
                }
                out.put("fleetCars", cars);
                List<Map<String, Object>> pays = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Vendor_Payments"), "vendor_operator", name))
                    pays.add(pick(r, "receipt_no", "date_received", "fleet_car_id", "for_month", "amount_received", "payment_method", "reference"));
                out.put("payments", pays);
            }
            case AUTO_MARKETER -> {
                Map<String, Object> m = first(d.get("Auto_Marketers"), "name", name);
                out.put("profile", m == null ? null : pick(m, "marketer_id", "name", "phone", "email", "address", "bank_name", "account_name",
                        "account_number", "status", "referrals", "closed", "commission_agreed", "paid", "balance_owed"));
                List<Map<String, Object>> refs = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Marketer_Referrals"), "marketer", name))
                    refs.add(pick(r, "referral_no", "date", "person_name", "interest", "status", "commission_agreed", "paid", "balance"));
                refs.sort((a, b) -> s(b, "referral_no").compareTo(s(a, "referral_no")));
                out.put("referrals", refs);
                List<Map<String, Object>> pays = new ArrayList<>();
                for (Map<String, Object> r : where(d.get("Auto_Marketer_Payments"), "marketer", name)) {
                    Map<String, Object> x = pick(r, "payment_no", "date_paid", "referral_no", "amount", "payment_method", "reference");
                    x.put("proof", !paymentDocs.findByLinkedSheetAndLinkedKey("Auto_Marketer_Payments", s(r, "payment_no")).isEmpty());
                    pays.add(x);
                }
                out.put("payments", pays);
            }
            default -> {
            }
        }
        if (u.getRole() == User.Role.CUSTOMER || u.getRole() == User.Role.MARKETER) {
            // the flier and booklet show finance plans: with financing off, the cash-only versions are offered
            // (built in, or the ones uploaded in Site Settings → Customer financing)
            boolean fin = financingOn();
            // financing on: the campaign flier uploaded in Site Settings if there is one (as on the website), else the built-in
            String campaign = content.findBySectionAndContentKey("campaign", "flier_url").map(c -> c.getValue() == null ? "" : c.getValue().trim()).orElse("");
            boolean ownFlier = !campaign.isEmpty() && !campaign.startsWith("/portal-docs/Own_Your_Power_Flier") && !campaign.startsWith("/api/public/sales-docs/");
            // the built-in copies: made by the app from today's prices (Site Settings → Fliers made by the app), or the fixed files
            boolean appDocs = !"off".equalsIgnoreCase(setting("auto_docs"));
            String plan = fin ? "finance" : "cash";
            String builtFlier = appDocs ? "/api/public/sales-docs/flier/pdf?plan=" + plan : fin ? "/portal-docs/Own_Your_Power_Flier.pdf" : "/portal-docs/Own_Your_Power_Flier_Cash.pdf";
            String builtBooklet = appDocs ? "/api/public/sales-docs/booklet/pdf?plan=" + plan : fin ? "/portal-docs/Own_Your_Power_Booklet.pdf" : "/portal-docs/Own_Your_Power_Booklet_Cash.pdf";
            String flier = fin ? (ownFlier ? campaign : builtFlier) : orDefault(setting("flier_url_no_finance"), builtFlier);
            String booklet = fin ? builtBooklet : orDefault(setting("booklet_url_no_finance"), builtBooklet);
            List<Map<String, Object>> docsOut = new ArrayList<>();
            if (!flier.isEmpty()) docsOut.add(Map.of("title", "Own Your Power flier", "url", flier));
            if (!booklet.isEmpty()) docsOut.add(Map.of("title", "Own Your Power booklet (packages and prices)", "url", booklet));
            out.put("documents", docsOut);
            out.put("financing", fin);
            if (u.getRole() == User.Role.MARKETER) {
                out.put("packages", ops.packagePrices());
                out.put("vatSuspended", com.empire.investments.ops.OpsCalculator.vatSuspendedOn(ops.settings(), LocalDate.now(LAGOS)));
            }
        }
        out.put("submissions", mine(u));
        out.put("unreadMessages", messages.countByThreadUsernameAndFromStaffTrueAndReadAtIsNull(u.getUsername()));
        return out;
    }

    /** A fleet client's statement for one month, once staff have sent it. month is YYYY-MM. */
    /**
     * A work order as the technician (or Operations, for QA/QC) sees it, with the customer's and technician's details and
     * the serialised equipment issued to it from Inventory (make, model, serial number), so the forms can be filled in.
     */
    private Map<String, Object> fieldWorkOrder(Map<String, List<Map<String, Object>>> d, Map<String, Object> r) {
        Map<String, Object> w = pick(r, "wo_no", "date_issued", "sale_id", "customer", "package", "site_address", "status",
                "scheduled_start", "target_completion", "equipment_issued_on", "actual_completion", "qc_result_qc_01", "schedule_c_signed",
                "technician", "technician_id", "technician_fee", "retention_held", "paid_to_technician", "balance_owed_to_technician",
                "empire_trainees_on_site", "notes");
        Map<String, Object> cust = first(d.get("Customers"), "full_name", s(r, "customer"));
        w.put("customer_phone", cust == null ? "" : cust.get("phone"));
        w.put("customer_email", cust == null ? "" : cust.get("email"));
        Map<String, Object> tech = first(d.get("Technicians"), "name", s(r, "technician"));
        w.put("technician_phone", tech == null ? "" : tech.get("phone"));
        w.put("technician_company", tech == null ? "" : tech.get("company"));
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : where(d.get("WO_Lines"), "wo_no", s(r, "wo_no")))
            lines.add(pick(l, "_key", "item_code", "description", "category", "unit", "qty_required", "qty_issued", "notes"));
        w.put("lines", lines);
        List<Map<String, Object>> issued = new ArrayList<>();
        for (Map<String, Object> i : where(d.get("Inventory"), "work_order_no", s(r, "wo_no")))
            if (!s(i, "serial_number").isEmpty())
                issued.add(pick(i, "stock_id", "item_code", "description", "category", "make_actual", "model_actual", "serial_number", "status"));
        w.put("issuedEquipment", issued);
        return w;
    }

    /** For Operations staff filling in the QA/QC checklist: the work order and their own saved forms. */
    public Map<String, Object> fieldQaqc(User u, String woNo) {
        if (!fieldStaff(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "For Operations staff");
        Map<String, List<Map<String, Object>>> d = ops.computedAll();
        Map<String, Object> wo = first(d.get("Work_Orders"), "wo_no", woNo);
        if (wo == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, woNo + " not found");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("role", u.getRole().name());
        out.put("partyName", u.getUsername());
        out.put("workOrders", List.of(fieldWorkOrder(d, wo)));
        out.put("submissions", mine(u));
        return out;
    }

    /** Before and after installation photos (absent in tests). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    com.empire.investments.sitephotos.SitePhotoService sitePhotos;

    static final List<String> SA_REQUIRED = List.of("property_type", "roof_type", "shading");
    static final List<String> SA_FIELDS = List.of("date_done", "property_type", "roof_type", "roof_direction", "shading", "usable_roof_m2",
            "cable_run_m", "earthing", "grid_hours_day", "generator_kva", "existing_inverter_kva", "existing_battery_kwh", "existing_panels",
            "existing_condition", "visit_type", "audit_verdict");

    /**
     * The technician's own work order: they change the quantities on the parts list and add notes before the job.
     * What is then short in stock goes onto the PO lines waiting for a purchase order, and Operations hears of it.
     */
    @Transactional
    public Map<String, Object> saveWoParts(User u, String woNo, List<Map<String, Object>> changes) {
        if (u.getRole() != User.Role.TECHNICIAN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "For technicians");
        Map<String, List<Map<String, Object>>> d = dataFor(u);
        Map<String, Object> wo = first(d.get("Work_Orders"), "wo_no", woNo);
        if (wo == null || !same(wo.get("technician"), u.getPartyName())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "That work order is not yours");
        String st = s(wo, "status");
        if (List.of("Completed", "QC passed", "Closed", "Cancelled").stream().anyMatch(st::equalsIgnoreCase))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The job is " + st.toLowerCase(Locale.ROOT) + ": the parts list can no longer change");
        Map<String, Map<String, Object>> mine = new HashMap<>();
        for (Map<String, Object> l : where(d.get("WO_Lines"), "wo_no", s(wo, "wo_no"))) mine.put(s(l, "_key"), l);
        List<String> said = new ArrayList<>();
        for (Map<String, Object> c : changes == null ? List.<Map<String, Object>>of() : changes) {
            Map<String, Object> l = mine.get(s(c, "key"));
            if (l == null) continue;
            Map<String, Object> v = new LinkedHashMap<>();
            if (c.get("qty") != null && !s(c, "qty").isEmpty()) {
                double q;
                try { q = Double.parseDouble(s(c, "qty")); } catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Quantities must be numbers"); }
                if (q < 0 || q > 10000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check the quantity for " + s(l, "item_code"));
                if (q < com.empire.investments.ops.OpsCalculator.num(l, "qty_issued"))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, s(l, "item_code") + ": " + s(l, "qty_issued") + " already issued; ask Operations to take some back first");
                if (q != com.empire.investments.ops.OpsCalculator.num(l, "qty_required")) {
                    v.put("qty_required", q);
                    said.add(s(l, "item_code") + " " + fmtQty(com.empire.investments.ops.OpsCalculator.num(l, "qty_required")) + " → " + fmtQty(q));
                }
            }
            String note = s(c, "note");
            if (c.containsKey("note") && !note.equals(s(l, "notes"))) {
                if (note.length() > 300) note = note.substring(0, 300);
                v.put("notes", note);
                if (!note.isEmpty()) said.add(s(l, "item_code") + ": " + note);
            }
            if (!v.isEmpty()) ops.systemUpdate("WO_Lines", s(l, "_key"), v, u.getUsername());
        }
        Map<String, Double> toOrder = com.empire.investments.ops.WorkOrderStock.queueToOrder(ops, s(wo, "wo_no"), u.getUsername());
        if (!said.isEmpty() || !toOrder.isEmpty()) {
            List<String> ord = new ArrayList<>();
            toOrder.forEach((k, q) -> ord.add(k + " × " + fmtQty(q)));
            notifier.send(notifier.staffOf(List.of(User.Department.OPERATIONS), true), u.getUsername(),
                    s(wo, "wo_no") + ": " + u.getPartyName() + " updated the parts list",
                    (said.isEmpty() ? "" : String.join("; ", said) + ". ") + (ord.isEmpty() ? "Everything is in stock." : "Not in stock, waiting for a purchase order: " + String.join(", ", ord) + "."),
                    "/staff/sheet/?s=Work_Orders&k=" + s(wo, "_key"));
            com.empire.investments.audit.Audit.note("Technician changed a work order's parts list", s(wo, "wo_no"), String.join("; ", said));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("changed", said.size());
        out.put("toOrder", toOrder);
        return out;
    }

    private static String fmtQty(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    /** For Sales and Operations staff filling in a site assessment: the booking and their own saved forms. */
    public Map<String, Object> fieldAssessment(User u, String id) {
        if (!fieldAssessor(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "For Sales and Operations staff");
        Map<String, Object> a = first(ops.computedAll().get("Site_Assessments"), "assessment_id", id);
        if (a == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, id + " not found");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("role", u.getRole().name());
        out.put("partyName", u.getUsername());
        out.put("assessments", List.of(assessmentView(a)));
        List<Map<String, Object>> subs = new ArrayList<>(mine(u));
        // the super admin edits a reopened assessment whoever filled it in
        if (u.getRole() == User.Role.SUPER_ADMIN) {
            PortalSubmission last = latest(Type.SITE_ASSESSMENT, id);
            if (last != null && !last.getOwnerUsername().equals(u.getUsername())) {
                subs.removeIf(x -> "SITE_ASSESSMENT".equals(String.valueOf(x.get("type"))) && id.equalsIgnoreCase(String.valueOf(x.get("refKey"))));
                subs.add(0, view(last, true));
            }
        }
        out.put("submissions", subs);
        return out;
    }

    /**
     * Super admin: a finished site assessment goes back to a draft so it can be corrected: the form keeps what was
     * filled in, the assessment is Booked again, and whoever filled it in is told. Sending it again updates the
     * assessment (and its suggested system) as before.
     */
    @Transactional
    public Map<String, Object> reopenAssessment(User staff, String id, String reason) {
        if (staff.getRole() != User.Role.SUPER_ADMIN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the super admin reopens a finished assessment");
        Map<String, Object> a = first(ops.computedAll().get("Site_Assessments"), "assessment_id", id);
        if (a == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, id + " not found");
        if (!same(a.get("status"), "Done")) throw new ResponseStatusException(HttpStatus.CONFLICT, id + " is not finished: it can be filled in already");
        String why = reason == null ? "" : reason.trim();
        if (why.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say what needs correcting");
        String day = LocalDate.now(LAGOS).toString();
        PortalSubmission p = latest(Type.SITE_ASSESSMENT, s(a, "assessment_id"));
        if (p != null && (p.getStatus() == Status.APPROVED || p.getStatus() == Status.SUBMITTED)) {
            p.setStatus(Status.DRAFT);
            p.setReviewNote("Reopened by " + staff.getUsername() + " on " + day + ": " + why);
            p.setReviewedBy(staff.getUsername());
            p.setReviewedAt(LocalDateTime.now(LAGOS));
            submissions.save(p);
        }
        String notes = s(a, "notes");
        ops.systemUpdate("Site_Assessments", s(a, "_key"), Map.of("status", "Booked",
                "notes", (notes.isEmpty() ? "" : notes + " | ") + "Reopened " + day + " by " + staff.getUsername() + ": " + why), staff.getUsername());
        if (p != null) {
            String title = "Site assessment reopened: " + s(a, "assessment_id");
            String body = s(a, "customer_name") + ". To correct: " + why + ". Update the form and send it again.";
            if (User.Role.TECHNICIAN.name().equals(p.getOwnerRole()))
                notifier.send(notifier.portalOf(User.Role.TECHNICIAN, p.getPartyName()), null, title, body, "/portal/?as=TECHNICIAN");
            else
                notifier.send(List.of(p.getOwnerUsername()), staff.getUsername(), title, body, "/staff/assessment/?sa=" + s(a, "assessment_id"));
        }
        com.empire.investments.audit.Audit.note("Reopened a site assessment", s(a, "assessment_id"), why);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("assessment_id", s(a, "assessment_id"));
        out.put("filledInBy", p == null ? null : p.getOwnerUsername());
        out.put("form", p != null);
        return out;
    }

    /** A site assessment as the assessor sees it. */
    static Map<String, Object> assessmentView(Map<String, Object> a) {
        Map<String, Object> m = new LinkedHashMap<>(a);
        m.keySet().removeIf(k -> k.startsWith("_") && !"_key".equals(k));
        return m;
    }

    public Map<String, Object> autoStatement(User u, String month, com.empire.investments.ops.OpsReports reports) {
        if (u.getRole() != User.Role.AUTO_CLIENT) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Statements are for fleet clients");
        String m = month == null ? "" : month.trim();
        boolean sent = false;
        for (Map<String, Object> r : where(ops.computedAll().get("Auto_Client_Statements"), "client", u.getPartyName()))
            if (same(r.get("sent"), "Yes") && s(r, "month").startsWith(m) && m.matches("\\d{4}-\\d{2}")) sent = true;
        if (!sent) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No statement has been sent to you for that month yet");
        return reports.clientStatementFor(u.getPartyName(), m);
    }

    private PortalSubmission latest(Type type, String refKey) {
        List<PortalSubmission> l = submissions.findByTypeAndRefKey(type, refKey);
        return l.stream().max(Comparator.comparing(PortalSubmission::getId)).orElse(null);
    }

    // ================================================================== portal: forms

    public List<Map<String, Object>> mine(User u) {
        List<Map<String, Object>> out = new ArrayList<>();
        // each role of a login keeps its own forms, and so does each name in a role (their own, their school's)
        boolean several = !u.isPortalUser() ? false : user(u.getUsername()).namesFor(u.getRole()).size() > 1;
        for (PortalSubmission p : submissions.findByOwnerUsernameOrderByCreatedAtDesc(u.getUsername()))
            if (u.getRole().name().equals(p.getOwnerRole())
                    && (!several || p.getPartyName() == null || same(p.getPartyName(), u.getPartyName())))
                out.add(view(p, true));
        return out;
    }

    Map<String, Object> view(PortalSubmission p, boolean withData) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("type", p.getType().name());
        m.put("refKey", p.getRefKey());
        m.put("status", p.getStatus().name());
        m.put("ownerUsername", p.getOwnerUsername());
        m.put("ownerRole", p.getOwnerRole());
        m.put("partyName", p.getPartyName());
        m.put("submittedAt", p.getSubmittedAt() == null ? null : p.getSubmittedAt().toString());
        m.put("updatedAt", p.getUpdatedAt() == null ? null : p.getUpdatedAt().toString());
        m.put("reviewedBy", p.getReviewedBy());
        m.put("reviewedAt", p.getReviewedAt() == null ? null : p.getReviewedAt().toString());
        m.put("reviewNote", p.getReviewNote());
        m.put("resultNote", p.getResultNote());
        if (withData) m.put("data", read(p.getDataJson()));
        return m;
    }

    /** The reference (sale, WO, PO) must belong to this portal user. */
    private void checkRef(User u, Type type, String ref) {
        Map<String, List<Map<String, Object>>> d = dataFor(u);
        String name = u.getPartyName();
        boolean ok = switch (type) {
            case FINANCE_APPLICATION -> ref == null || ref.isBlank() || same(s(first(d.get("Sales"), "sale_id", ref), "customer"), name);
            case SCHEDULE_C_CUSTOMER -> {
                Map<String, Object> wo = first(d.get("Work_Orders"), "wo_no", ref);
                yield wo != null && same(wo.get("customer"), name);
            }
            case QAQC, SCHEDULE_C_INSTALLER -> {
                Map<String, Object> wo = first(d.get("Work_Orders"), "wo_no", ref);
                yield wo != null && same(wo.get("technician"), name);
            }
            case PO_CONFIRMATION -> {
                Map<String, Object> po = first(d.get("Purchase_Orders"), "po_no", ref);
                yield po != null && same(po.get("supplier"), name);
            }
            case ISSUE_REPORT -> ref == null || ref.isBlank()
                    || same(s(first(d.get("Inventory"), "serial_number", ref), "customer"), name);
            case FEEDBACK -> ref == null || ref.isBlank() || (u.getRole() == User.Role.CUSTOMER
                    && same(s(first(d.get("Work_Orders"), "wo_no", ref), "customer"), name));
            case SITE_ASSESSMENT -> {
                Map<String, Object> a = first(d.get("Site_Assessments"), "assessment_id", ref);
                yield a != null && same(a.get("assessor_technician"), name);
            }
            case MOU_ACCEPTANCE, MARKETER_PROFILE, LEAD, MARKETER_REFERRAL, GUARANTOR_FORM -> true;
        };
        if (!ok) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "That record is not linked to your account");
    }

    @Transactional
    public Map<String, Object> save(User u, Long id, String typeName, String refKey, Map<String, Object> data, boolean submit) {
        Type type;
        try {
            type = Type.valueOf(typeName);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown form");
        }
        if (type == Type.FINANCE_APPLICATION && !financingOn())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Financed packages are not available at the moment. Please contact us about paying outright.");
        boolean field = fieldStaff(u) || fieldAssessor(u);
        Set<Type> allowed = !field ? TYPES_FOR_ROLE.getOrDefault(u.getRole(), Set.of())
                : fieldStaff(u) ? EnumSet.of(Type.QAQC, Type.SITE_ASSESSMENT) : EnumSet.of(Type.SITE_ASSESSMENT);
        if (!allowed.contains(type))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This form is not for your account");
        String ref = refKey == null ? null : refKey.trim();
        if (type == Type.MOU_ACCEPTANCE || type == Type.MARKETER_PROFILE || type == Type.LEAD || type == Type.MARKETER_REFERRAL) ref = null;
        if (ref != null && ref.isBlank()) ref = null;
        if (field && type == Type.SITE_ASSESSMENT) {
            if (ref == null || first(ops.computedAll().get("Site_Assessments"), "assessment_id", ref) == null)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the site assessment");
        } else if (field) {
            if (ref == null || first(ops.computedAll().get("Work_Orders"), "wo_no", ref) == null)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the work order");
        } else {
            checkRef(u, type, ref);
        }

        PortalSubmission p;
        boolean superEdit = false; // the super admin changing a site assessment, finished or not
        if (id != null) {
            p = submissions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            superEdit = u.getRole() == User.Role.SUPER_ADMIN && p.getType() == Type.SITE_ASSESSMENT && type == Type.SITE_ASSESSMENT
                    && Objects.equals(p.getRefKey(), ref);
            if (!p.getOwnerUsername().equals(u.getUsername()) && !superEdit) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        } else if (type == Type.LEAD || type == Type.MARKETER_REFERRAL || type == Type.ISSUE_REPORT || (type == Type.FEEDBACK && (ref == null || ref.isBlank()))) {
            p = null; // a new one every time
        } else {
            p = submissions.findFirstByOwnerUsernameAndTypeAndRefKeyOrderByCreatedAtDesc(u.getUsername(), type, ref).orElse(null);
            if (p != null && p.getStatus() == Status.APPROVED && (type == Type.MARKETER_PROFILE || type == Type.FINANCE_APPLICATION)) p = null; // allow an update
        }
        // a finished one the super admin changes: the changes are recorded straight away (never back to a draft)
        boolean finishedEdit = superEdit && p.getStatus() == Status.APPROVED;
        if (finishedEdit) submit = true;
        if (p != null && !finishedEdit && (p.getStatus() == Status.SUBMITTED || p.getStatus() == Status.APPROVED))
            throw new ResponseStatusException(HttpStatus.CONFLICT, type == Type.FEEDBACK
                    ? "You have already sent feedback on this installation"
                    : p.getStatus() == Status.SUBMITTED ? "Already sent to Empire and waiting for review" : "Already approved");
        if (p == null) {
            p = new PortalSubmission();
            p.setOwnerUsername(u.getUsername());
            p.setOwnerRole(u.getRole().name());
            p.setPartyName(u.getPartyName() == null ? u.getUsername() : u.getPartyName());
            p.setType(type);
            p.setRefKey(ref);
        }
        Map<String, Object> clean = data == null ? new LinkedHashMap<>() : data;
        String json = write(clean);
        if (json.length() > 400_000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Form is too large");
        p.setDataJson(json);
        if (submit) {
            String problem = validate(type, ref, clean, u);
            if (problem != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, problem);
            p.setStatus(Status.SUBMITTED);
            p.setSubmittedAt(LocalDateTime.now(LAGOS));
        } else {
            p.setStatus(Status.DRAFT);
        }
        p.setReviewNote(submit ? null : p.getReviewNote());
        submissions.save(p);
        if (submit && field) {
            // staff sign off their own QA/QC or site assessment: it is recorded straight away
            String result = applyApproval(p, u.getUsername());
            p.setStatus(Status.APPROVED);
            p.setReviewedBy(u.getUsername());
            p.setReviewedAt(LocalDateTime.now(LAGOS));
            p.setResultNote(result);
            submissions.save(p);
            com.empire.investments.audit.Audit.note(finishedEdit ? "Edited a finished site assessment" : type == Type.SITE_ASSESSMENT ? "Finished a site assessment" : "Signed off a QA/QC checklist", ref, result);
        }
        if (submit && type == Type.FINANCE_APPLICATION) guarantorsNamed(u, clean);
        if (submit && type == Type.GUARANTOR_FORM) guarantorStatus(u.getPartyName(), "Form sent back");
        if (submit && type == Type.ISSUE_REPORT) logIssue(u, p, clean);
        if (submit && type == Type.FEEDBACK) recordFeedback(u, p, clean);
        if (submit && !field) noticeSubmitted(u, p, clean);
        return view(p, true);
    }

    /** A problem report goes straight into Warranty_Claims so Operations can act on it; staff then acknowledge it. */
    private void logIssue(User u, PortalSubmission p, Map<String, Object> d) {
        // attach the photos the customer added before sending
        for (PortalDocument doc : documents.findByOwnerUsernameOrderByCreatedAtDesc(u.getUsername()))
            if ("ISSUE_PHOTO".equals(doc.getDocType()) && doc.getSubmissionId() == null) {
                doc.setSubmissionId(p.getId());
                documents.save(doc);
            }
        Map<String, List<Map<String, Object>>> all = ops.computedAll();
        Map<String, Object> cust = first(all.get("Customers"), "full_name", u.getPartyName());
        String serial = p.getRefKey() == null ? "" : p.getRefKey();
        StringBuilder fault = new StringBuilder(s(d, "problem"));
        if (!s(d, "details").isEmpty()) fault.append(": ").append(s(d, "details"));
        if (!s(d, "started").isEmpty()) fault.append(" (since ").append(s(d, "started")).append(")");
        if (serial.isEmpty())
            fault.append(" | Customer ").append(u.getPartyName()).append(cust == null ? "" : ", " + s(cust, "phone")).append(", no serial chosen");
        if (!s(d, "best_time").isEmpty()) fault.append(" | Best time to visit: ").append(s(d, "best_time"));
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("date_reported", today());
        if (!serial.isEmpty()) v.put("serial_number", serial);
        v.put("fault_description", fault.length() > 900 ? fault.substring(0, 900) : fault.toString());
        v.put("reported_by", "Customer app: " + u.getPartyName());
        v.put("status", "Open");
        String claim = ops.systemCreate("Warranty_Claims", v, u.getUsername());
        d.put("_claim_id", claim);
        p.setDataJson(write(d));
        p.setResultNote("Logged as warranty claim " + claim);
        submissions.save(p);
    }

    /** Portal users whose reviews may go on the home page (with their consent): solar customers, car buyers and fleet clients. */
    /** Who may agree to be quoted on the website: every portal login (customers, technicians, suppliers, marketers, Automobile), never employees. */
    static final Set<User.Role> WEBSITE_REVIEWERS = PORTAL_ROLES;

    // ================================================================== finance: the customer, 2 guarantors, a manager

    /** The guarantor's row in the Guarantors tab. */
    private Map<String, Object> guarantorRow(String name) {
        return first(ops.computedAll().get("Guarantors"), "full_name", name);
    }

    private void guarantorStatus(String name, String status) {
        ops.findKey("Guarantors", "full_name", name).ifPresent(k -> ops.systemUpdate("Guarantors", k, Map.of("status", status), "portal"));
    }

    /**
     * The customer sent their application naming 2 guarantors: each goes on the Guarantors tab (if not there already),
     * and Finance is asked to make each one a portal login and send them the sign-in code, so they can fill in their
     * own Schedule D and upload their documents.
     */
    private void guarantorsNamed(User u, Map<String, Object> d) {
        String customer = u.getPartyName();
        List<String> added = new ArrayList<>();
        for (int n = 1; n <= 2; n++) {
            String g = "g" + n + "_", name = s(d, g + "full_name").replaceAll("\\s+", " ").trim();
            if (name.isEmpty()) continue;
            Map<String, Object> row = guarantorRow(name);
            if (row != null && !same(row.get("customer"), customer)) {
                added.add(name + " (already a guarantor for " + s(row, "customer") + ": check before making a login)");
                continue;
            }
            if (row != null) continue;
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("full_name", name);
            v.put("phone", s(d, g + "phone"));
            if (!s(d, g + "email").isEmpty()) v.put("email", s(d, g + "email"));
            v.put("customer", customer);
            v.put("guarantor_no", String.valueOf(n));
            v.put("relationship", s(d, g + "relationship"));
            v.put("status", "Waiting for their form");
            ops.systemCreate("Guarantors", v, u.getUsername());
            added.add(name + " (guarantor " + n + ", " + s(d, g + "phone") + ")");
        }
        if (added.isEmpty()) return;
        notifier.send(notifier.staffOf(List.of(User.Department.FINANCE), true), null, "Guarantor logins to make: " + customer,
                customer + " named their guarantors: " + String.join("; ", added) + ". Make each a Guarantor login (Staff → Portal accounts)"
                        + " and send them the sign-in code by WhatsApp, so they can fill in their Schedule D and upload their documents.",
                "/staff/portal/accounts/");
    }

    /** Once everything is verified: managers are asked for the final approval. */
    private void readyForManager(String customer) {
        if (finance != null) finance.notifyIfReady(customer, notifier);
    }

    /** A guarantor's portal: the finance they are guaranteeing (not the customer's private details), and their form. */
    private void guarantorView(String name, Map<String, List<Map<String, Object>>> d, Map<String, Object> out) {
        Map<String, Object> g = first(d.get("Guarantors"), "full_name", name);
        if (g == null) return;
        String customer = s(g, "customer");
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("customer", customer);
        view.put("guarantor_no", s(g, "guarantor_no"));
        view.put("relationship", s(g, "relationship"));
        view.put("status", s(g, "status"));
        Map<String, Object> sale = null;
        for (Map<String, Object> r : where(d.get("Sales"), "customer", customer))
            if (same(r.get("sale_type"), "Financed") && !same(r.get("status"), "Cancelled")) sale = r;
        if (sale != null) {
            view.put("package", s(sale, "package"));
            view.put("deposit", sale.get("deposit_excl_vat"));
            view.put("financed", sale.get("amount_financed"));
            view.put("instalment", sale.get("monthly_instalment"));
            view.put("term", sale.get("term_used_months"));
        } else {
            Map<String, Object> q = null;
            for (Map<String, Object> r : where(d.get("Quotations"), "customer", customer))
                if (same(r.get("sale_type"), "Financed") && !same(r.get("status"), "Rejected")) q = r;
            if (q != null) {
                SalesAgreement.Terms t = SalesAgreement.terms(q, ops.settings());
                view.put("package", s(q, "package"));
                view.put("deposit", t.deposit());
                view.put("financed", t.financed());
                view.put("instalment", t.instalment());
                view.put("term", t.term());
            }
        }
        out.put("guarantee", view);
    }

    /** Feedback needs no review: it is recorded in the Feedback tab at once. */
    private void recordFeedback(User u, PortalSubmission p, Map<String, Object> d) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("date", today());
        v.put("from_type", ROLE_WORD.getOrDefault(u.getRole(), u.getRole().name()));
        v.put("from_name", u.getPartyName());
        String tech = "";
        if (p.getRefKey() != null) {
            v.put("about_work_order", p.getRefKey());
            tech = s(first(ops.computedAll().get("Work_Orders"), "wo_no", p.getRefKey()), "technician");
            if (!tech.isEmpty()) v.put("technician", tech);
        }
        v.put("overall_rating", Integer.parseInt(s(d, "overall_rating")));
        if (!tech.isEmpty() && !s(d, "technician_rating").isEmpty()) v.put("technician_rating", Integer.parseInt(s(d, "technician_rating")));
        if (!s(d, "would_recommend").isEmpty()) v.put("would_recommend", s(d, "would_recommend"));
        // NDPA 2023: a review goes on the website only if the customer agreed to it
        if (WEBSITE_REVIEWERS.contains(u.getRole())) v.put("website_consent", Boolean.parseBoolean(s(d, "website_consent")) ? "Yes" : "No");
        String comments = s(d, "comments");
        if (!comments.isEmpty()) v.put("comments", comments.length() > 1500 ? comments.substring(0, 1500) : comments);
        v.put("follow_up", "New");
        String key = ops.systemCreate("Feedback", v, u.getUsername());
        p.setStatus(Status.APPROVED);
        p.setReviewedBy("automatic");
        p.setReviewedAt(LocalDateTime.now(LAGOS));
        p.setResultNote("Recorded as " + key);
        submissions.save(p);
    }

    static final Map<User.Role, String> ROLE_WORD = Map.of(
            User.Role.CUSTOMER, "Customer", User.Role.TECHNICIAN, "Technician", User.Role.SUPPLIER, "Supplier", User.Role.MARKETER, "Marketer",
            User.Role.AUTO_CUSTOMER, "Car buyer", User.Role.AUTO_CLIENT, "Fleet client", User.Role.AUTO_VENDOR, "Fleet operator",
            User.Role.AUTO_MARKETER, "Automobile marketer", User.Role.GUARANTOR, "Guarantor");

    /** The minimum each form needs before it can be sent. Returns a message, or null when fine. */
    String validate(Type type, String ref, Map<String, Object> d, User u) {
        switch (type) {
            case FINANCE_APPLICATION -> {
                for (String k : List.of("full_name", "phone", "address", "id_type", "id_number", "bvn", "employer", "monthly_income"))
                    if (s(d, k).isEmpty()) return "Fill in all the applicant details marked *";
                // the guarantors are named here; each fills in their own Schedule D and documents in their portal
                for (String g : List.of("g1_", "g2_"))
                    for (String k : List.of("full_name", "phone", "relationship"))
                        if (s(d, g + k).isEmpty()) return "Name both guarantors, with their phone number and how they know you";
                if (s(d, "g1_full_name").equalsIgnoreCase(s(d, "g2_full_name"))) return "The 2 guarantors must be different people";
                if (!"true".equals(s(d, "consent")) || s(d, "signature_name").isEmpty()) return "Tick the consent box and type your full name to sign";
                Set<String> have = docTypes(u.getUsername());
                for (String req : FinanceApproval.CUSTOMER_DOCS)
                    if (!have.contains(req)) return "Upload all required documents before sending (missing: " + req.replace('_', ' ').toLowerCase() + ")";
            }
            case GUARANTOR_FORM -> {
                for (String k : List.of("full_name", "nin", "bvn", "id_type", "id_number", "phone", "address", "occupation", "relationship"))
                    if (s(d, k).isEmpty()) return "Fill in the details marked *";
                if (!"true".equals(s(d, "consent")) || s(d, "signature_name").isEmpty()) return "Tick the consent box and type your full name to sign";
                Set<String> have = docTypes(u.getUsername());
                for (String req : FinanceApproval.GUARANTOR_DOCS)
                    if (!have.contains(req)) return "Upload your government ID and NIN slip before sending";
            }
            case SCHEDULE_C_CUSTOMER -> {
                PortalSubmission inst = latest(Type.SCHEDULE_C_INSTALLER, ref);
                if (inst == null || inst.getStatus() == Status.DRAFT || inst.getStatus() == Status.REJECTED)
                    return "The technician has not sent the installed equipment record yet";
                if (!"true".equals(s(d, "agree_installed")) || !"true".equals(s(d, "agree_access")) || s(d, "signature_name").isEmpty())
                    return "Tick both confirmations and type your full name to sign";
            }
            case MOU_ACCEPTANCE -> {
                if (!"true".equals(s(d, "agree")) || s(d, "signature_name").isEmpty() || s(d, "phone").isEmpty())
                    return "Fill in your details, tick the agreement and type your full name to sign";
            }
            case SITE_ASSESSMENT -> {
                for (String k : SA_REQUIRED) if (s(d, k).isEmpty()) return "Fill in the site details marked *";
                boolean auditOnly = s(d, "visit_type").startsWith("Audit");
                if (auditOnly) {
                    if (!(d.get("audit") instanceof Map<?, ?> au) || au.size() <= (au.containsKey("open") ? 1 : 0))
                        return "Fill in the audit of their existing system";
                    if (s(d, "audit_verdict").isEmpty()) return "Choose what to do with their system";
                    break;
                }
                Object loads = d.get("loads");
                if (!(loads instanceof List<?> l) || l.stream().noneMatch(o -> o instanceof Map<?, ?> m && m.get("watts") != null && !String.valueOf(m.get("watts")).isBlank()))
                    return "Add the appliances the customer wants to run (power needs)";
            }
            case QAQC -> {
                if (s(d, "result").isEmpty()) return "Choose the final result";
                Object checks = d.get("checks");
                if (!(checks instanceof Map<?, ?> m) || m.isEmpty()) return "Complete the checklist";
                for (Object v : m.values())
                    if (!(v instanceof Map<?, ?> c) || c.get("r") == null || String.valueOf(c.get("r")).isBlank())
                        return "Mark every check as Pass, Fail or N/A";
                if (s(d, "signature_name").isEmpty() || s(d, "installation_date").isEmpty()) return "Add the installation date and type your full name to sign";
                // passing QA/QC finishes the job: the before and after photos must be in
                if (!"Rejected".equals(s(d, "result")) && sitePhotos != null && ref != null) {
                    Map<String, Object> wo = first(ops.computedAll().get("Work_Orders"), "wo_no", ref);
                    String why = wo == null ? null : sitePhotos.blockFinish(wo, s(wo, "_key"));
                    if (why != null) return why;
                }
            }
            case SCHEDULE_C_INSTALLER -> {
                Object eq = d.get("equipment");
                if (!(eq instanceof List<?> l) || l.isEmpty()) return "List the installed equipment";
                for (Object o : (List<?>) eq) {
                    if (!(o instanceof Map<?, ?> r) || String.valueOf(r.get("serial")).isBlank() || r.get("serial") == null)
                        return "Every unit needs its serial number";
                }
                if (s(d, "installation_date").isEmpty() || s(d, "signature_name").isEmpty()) return "Add the installation date and type your full name to sign";
            }
            case PO_CONFIRMATION -> {
                if (s(d, "accepted").isEmpty() || s(d, "signature_name").isEmpty()) return "Say whether you accept the order and type your name";
                if ("Yes".equals(s(d, "accepted")) && s(d, "expected_delivery").isEmpty()) return "Give the delivery date";
            }
            case MARKETER_PROFILE -> {
                for (String k : List.of("phone", "bank_name", "account_name", "account_no"))
                    if (s(d, k).isEmpty()) return "Fill in your phone and bank details";
                if (!s(d, "account_no").matches("\\d{10}")) return "Account number must be 10 digits";
            }
            case ISSUE_REPORT -> {
                if (!PROBLEMS.contains(s(d, "problem"))) return "Choose what the problem is";
                if (s(d, "details").length() < 5) return "Describe the problem in a few words";
            }
            case FEEDBACK -> {
                if (!s(d, "overall_rating").matches("[1-5]")) return "Choose a rating from 1 to 5 stars";
                if (!s(d, "technician_rating").isEmpty() && !s(d, "technician_rating").matches("[1-5]")) return "Choose a technician rating from 1 to 5 stars";
            }
            case MARKETER_REFERRAL -> {
                if (s(d, "name").length() < 3 || s(d, "phone").isEmpty()) return "Give the marketer's full name and phone";
                if (!"true".equals(s(d, "consent"))) return "Confirm the person agreed to join as a marketer and be contacted";
            }
            case LEAD -> {
                if (s(d, "lead_name").isEmpty() || s(d, "phone").isEmpty()) return "Give the person's name and phone";
                if (!"true".equals(s(d, "consent"))) return "Confirm the person agreed to be contacted";
            }
        }
        return null;
    }

    private Set<String> docTypes(String owner) {
        Set<String> s = new HashSet<>();
        for (PortalDocument d : documents.findByOwnerUsernameOrderByCreatedAtDesc(owner)) s.add(d.getDocType());
        return s;
    }

    // ================================================================== documents

    @Transactional
    public Map<String, Object> upload(User u, String docType, Long submissionId, MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a file");
        if (file.getSize() > MAX_BYTES) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Files must be 10 MB or smaller");
        String ct = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!CONTENT_TYPES.contains(ct)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Upload a PDF or a photo (JPG, PNG, WEBP, HEIC)");
        String type = docType == null ? "" : docType.replaceAll("[^A-Z0-9_]", "");
        if (type.isEmpty() || type.length() > 40) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown document type");
        if (submissionId != null) {
            PortalSubmission p = submissions.findById(submissionId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            if (!p.getOwnerUsername().equals(u.getUsername())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        String original = Optional.ofNullable(file.getOriginalFilename()).orElse("file").replaceAll("[^A-Za-z0-9._-]", "_");
        if (original.length() > 120) original = original.substring(original.length() - 120);
        String key = "portal/" + u.getRole().name().toLowerCase(Locale.ROOT) + "/" + u.getUsername() + "/" + UUID.randomUUID() + "-" + original;
        storage.put(key, file.getBytes(), ct);
        PortalDocument d = new PortalDocument();
        d.setOwnerUsername(u.getUsername());
        d.setOwnerRole(u.getRole().name());
        d.setPartyName(u.getPartyName());
        d.setSubmissionId(submissionId);
        d.setDocType(type);
        d.setStorageKey(key);
        d.setFileName(original);
        d.setContentType(ct);
        d.setSizeBytes(file.getSize());
        documents.save(d);
        return docView(d);
    }

    Map<String, Object> docView(PortalDocument d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("docType", d.getDocType());
        m.put("fileName", d.getFileName());
        m.put("contentType", d.getContentType());
        m.put("size", d.getSizeBytes());
        m.put("submissionId", d.getSubmissionId());
        m.put("uploadedAt", d.getCreatedAt() == null ? null : d.getCreatedAt().toString());
        m.put("ownerUsername", d.getOwnerUsername());
        return m;
    }

    public List<Map<String, Object>> myDocs(User u) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (PortalDocument d : documents.findByOwnerUsernameOrderByCreatedAtDesc(u.getUsername())) out.add(docView(d));
        return out;
    }

    @Transactional
    public void deleteMyDoc(User u, Long id) {
        PortalDocument d = documents.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (u.getRole() == User.Role.SUPER_ADMIN) { // a super admin may delete any document
            com.empire.investments.audit.Audit.note("Deleted a portal document", "Portal document #" + d.getId(),
                    d.getFileName() + "; owner " + d.getOwnerUsername());
            documents.delete(d);
            return;
        }
        if (!d.getOwnerUsername().equals(u.getUsername())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (d.getSubmissionId() != null) {
            submissions.findById(d.getSubmissionId()).ifPresent(p -> {
                if (p.getStatus() == Status.SUBMITTED || p.getStatus() == Status.APPROVED)
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "This document is part of a form Empire is reviewing");
            });
        }
        documents.delete(d); // the stored file is kept for the audit trail
    }

    /** Super admins only: deletes a submitted form of any status, and its documents (stored files are kept). */
    @org.springframework.transaction.annotation.Transactional
    public void deleteSubmission(User u, Long id) {
        if (u.getRole() != User.Role.SUPER_ADMIN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a super admin can delete a form");
        PortalSubmission p = submissions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<PortalDocument> docs = documents.findBySubmissionIdOrderByCreatedAtAsc(id);
        com.empire.investments.audit.Audit.note("Deleted a portal form", "Portal form #" + id,
                p.getType() + "; " + p.getStatus() + "; from " + p.getOwnerUsername() + (p.getRefKey() == null ? "" : "; " + p.getRefKey())
                        + "; " + docs.size() + " document(s); data: " + p.getDataJson());
        documents.deleteAll(docs);
        submissions.delete(p);
    }

    /** The owner, admins, and the departments in DOC_READERS may open a document. */
    public PortalDocument docFor(User viewer, Long id) {
        PortalDocument d = documents.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (d.getOwnerUsername().equals(viewer.getUsername())) return d;
        if (access.isAdmin(viewer)) return d;
        if (canRead(viewer, d)) return d;
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot open this document");
    }

    /** Staff access to a portal user's file: by owner type, plus message photos for whoever answers messages and problem photos for Operations. */
    boolean canRead(User staff, PortalDocument d) {
        if (access.isAdmin(staff)) return true;
        if (staff.getRole() != User.Role.STAFF || staff.departments().isEmpty()) return false;
        User.Role ownerRole = User.Role.valueOf(d.getOwnerRole());
        if (anyIn(staff, DOC_READERS.getOrDefault(ownerRole, Set.of()))) return true;
        if ("MESSAGE_PHOTO".equals(d.getDocType())) return anyIn(staff, MESSAGE_READERS.getOrDefault(ownerRole, Set.of()));
        return "ISSUE_PHOTO".equals(d.getDocType()) && staff.hasDepartment(User.Department.OPERATIONS);
    }

    /** Is any of the staff member's departments in this set? */
    private static boolean anyIn(User staff, Collection<User.Department> depts) {
        for (User.Department d : staff.departments()) if (depts.contains(d)) return true;
        return false;
    }

    public byte[] bytes(PortalDocument d) throws IOException {
        return storage.get(d.getStorageKey());
    }

    // ================================================================== staff: review

    Set<Type> reviewable(User staff) {
        if (access.isAdmin(staff)) return EnumSet.allOf(Type.class);
        Set<Type> out = EnumSet.noneOf(Type.class);
        if (staff.getRole() == User.Role.STAFF && !staff.departments().isEmpty()) {
            REVIEWER.forEach((t, dep) -> { if (staff.hasDepartment(dep)) out.add(t); });
            for (User.Role r : AUTO_ROLES)
                if (autoReviewers(r).stream().anyMatch(staff::hasDepartment)) out.addAll(TYPES_FOR_ROLE.get(r));
        }
        return out;
    }

    /** Automobile portal users' forms: car buyers and marketers go to Automobile Sales, fleet owners and operators to Automobile Operations. */
    static Set<User.Department> autoReviewers(User.Role r) {
        return r == User.Role.AUTO_CLIENT || r == User.Role.AUTO_VENDOR
                ? EnumSet.of(User.Department.AUTOMOBILE, User.Department.AUTO_OPERATIONS)
                : EnumSet.of(User.Department.AUTOMOBILE, User.Department.AUTO_SALES);
    }

    /** The departments that review a form: by portal user for Automobile, otherwise by form type. */
    static Set<User.Department> reviewersOf(PortalSubmission p) {
        try {
            User.Role r = User.Role.valueOf(p.getOwnerRole());
            if (AUTO_ROLES.contains(r)) return autoReviewers(r);
        } catch (Exception ignored) {
        }
        User.Department d = REVIEWER.get(p.getType());
        return d == null ? Set.of() : EnumSet.of(d);
    }

    boolean canReview(User staff, PortalSubmission p) {
        if (access.isAdmin(staff)) return true;
        return staff.getRole() == User.Role.STAFF && reviewersOf(p).stream().anyMatch(staff::hasDepartment);
    }

    public List<Map<String, Object>> inbox(User staff, String status) {
        Set<Type> types = reviewable(staff);
        if (types.isEmpty()) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (PortalSubmission p : submissions.findByTypeInOrderBySubmittedAtDesc(types)) {
            if (p.getStatus() == Status.DRAFT || !canReview(staff, p)) continue;
            if (status != null && !status.isBlank() && !p.getStatus().name().equalsIgnoreCase(status)) continue;
            out.add(view(p, false));
        }
        return out;
    }

    public Map<String, Object> reviewView(User staff, Long id) {
        PortalSubmission p = reviewable(staff, id);
        Map<String, Object> m = view(p, true);
        List<Map<String, Object>> docs = new ArrayList<>();
        boolean canSeeDocs = access.isAdmin(staff) || anyIn(staff, DOC_READERS.getOrDefault(User.Role.valueOf(p.getOwnerRole()), Set.of()))
                || p.getType() == Type.ISSUE_REPORT;
        if (canSeeDocs) {
            // documents linked to this form, plus (finance applications) everything the customer uploaded
            List<PortalDocument> list = p.getType() == Type.FINANCE_APPLICATION
                    ? documents.findByOwnerUsernameOrderByCreatedAtDesc(p.getOwnerUsername())
                    : documents.findBySubmissionIdOrderByCreatedAtAsc(p.getId());
            for (PortalDocument d : list) if (canRead(staff, d)) docs.add(docView(d));
        }
        m.put("documents", docs);
        m.put("documentsHidden", !canSeeDocs);
        if (p.getType() == Type.SCHEDULE_C_CUSTOMER) {
            PortalSubmission inst = latest(Type.SCHEDULE_C_INSTALLER, p.getRefKey());
            if (inst != null) m.put("installerRecord", read(inst.getDataJson()));
        }
        return m;
    }

    private PortalSubmission reviewable(User staff, Long id) {
        PortalSubmission p = submissions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!canReview(staff, p) || p.getStatus() == Status.DRAFT)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Another department reviews this form");
        return p;
    }

    @Transactional
    public Map<String, Object> reject(User staff, Long id, String note) {
        PortalSubmission p = reviewable(staff, id);
        if (p.getStatus() != Status.SUBMITTED) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only forms waiting for review can be sent back");
        if (note == null || note.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say what needs fixing");
        p.setStatus(Status.REJECTED);
        p.setReviewedBy(staff.getUsername());
        p.setReviewedAt(LocalDateTime.now(LAGOS));
        p.setReviewNote(note.length() > 1000 ? note.substring(0, 1000) : note);
        submissions.save(p);
        com.empire.investments.audit.Audit.note("Sent back a portal form", p.getType() + " #" + p.getId() + " from " + p.getPartyName(), "Note: " + p.getReviewNote());
        noticeDecided(p, false);
        return view(p, true);
    }

    @Transactional
    public Map<String, Object> approve(User staff, Long id, String note) {
        PortalSubmission p = reviewable(staff, id);
        if (p.getStatus() != Status.SUBMITTED) throw new ResponseStatusException(HttpStatus.CONFLICT, "Only forms waiting for review can be approved");
        NEW_LOGIN.remove();
        String result;
        Map<String, Object> login;
        try {
            result = applyApproval(p, staff.getUsername());
        } finally {
            login = NEW_LOGIN.get();
            NEW_LOGIN.remove();
        }
        p.setStatus(Status.APPROVED);
        p.setReviewedBy(staff.getUsername());
        p.setReviewedAt(LocalDateTime.now(LAGOS));
        p.setReviewNote(note == null || note.isBlank() ? null : (note.length() > 1000 ? note.substring(0, 1000) : note));
        p.setResultNote(result);
        submissions.save(p);
        com.empire.investments.audit.Audit.note("Approved a portal form", p.getType() + " #" + p.getId() + " from " + p.getPartyName(), result);
        noticeDecided(p, true);
        if (p.getType() == Type.FINANCE_APPLICATION) readyForManager(p.getPartyName());
        if (p.getType() == Type.GUARANTOR_FORM) readyForManager(s(guarantorRow(p.getPartyName()), "customer"));
        Map<String, Object> out = view(p, true);
        if (login != null) { // only the reviewer sees the new marketer's temporary password, never the recruiter
            out = new LinkedHashMap<>(out);
            out.put("newLogin", login);
        }
        return out;
    }

    /** A portal login made while approving a form (a marketer brought in by another), for the reviewer to hand over. */
    private static final ThreadLocal<Map<String, Object>> NEW_LOGIN = new ThreadLocal<>();

    /** Copies the approved details into the operations tabs. Returns a short summary of what changed. */
    String applyApproval(PortalSubmission p, String by) {
        Map<String, Object> d = read(p.getDataJson());
        String party = p.getPartyName(), ref = p.getRefKey(), today = today();
        List<String> done = new ArrayList<>();
        if (User.Role.AUTO_MARKETER.name().equals(p.getOwnerRole()) && (p.getType() == Type.LEAD || p.getType() == Type.MARKETER_PROFILE))
            return applyAutoMarketer(p, d, by);
        switch (p.getType()) {
            case LEAD -> {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("date_received", today);
                v.put("lead_name", s(d, "lead_name"));
                v.put("phone", s(d, "phone"));
                v.put("email", s(d, "email"));
                v.put("location_address", s(d, "location_address"));
                v.put("source", "Marketer referral");
                v.put("marketer", party);
                v.put("package_interest", s(d, "package_interest"));
                v.put("status", "New");
                v.put("notes", ("From marketer portal. " + s(d, "notes")).trim());
                // the marketer's solar needs simulation: the appliance list (for the site assessment), a summary and the
                // simulated custom system (for the Custom quote builder)
                if (d.get("simulation") instanceof Map<?, ?> sim) {
                    try {
                        if (sim.get("loads") instanceof List<?> loads && !loads.isEmpty())
                            v.put("load_list", mapper.writeValueAsString(loads.size() > 80 ? loads.subList(0, 80) : loads));
                        if (sim.get("custom_input") instanceof Map<?, ?> cq) v.put("sim_quote", mapper.writeValueAsString(cq));
                    } catch (Exception ignored) { /* a broken simulation is left out */ }
                    String summary = sim.get("summary") == null ? "" : String.valueOf(sim.get("summary")).trim();
                    if (!summary.isEmpty()) v.put("simulation", summary.length() > 1500 ? summary.substring(0, 1500) : summary);
                    if (s(d, "package_interest").isEmpty()) v.put("package_interest", "Custom");
                }
                done.add("Created lead " + ops.systemCreate("Leads", v, by));
            }
            case MARKETER_REFERRAL -> {
                String recruit = s(d, "name").replaceAll("\\s+", " ").trim();
                if (recruit.equalsIgnoreCase(party)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A marketer cannot bring in themselves");
                if (ops.findKey("Marketers", "name", recruit).isPresent())
                    throw new ResponseStatusException(HttpStatus.CONFLICT, recruit + " is already in Marketers. Reject this form, or set \"Brought in by\" on their row if " + party + " really brought them in.");
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("name", recruit);
                for (String k : List.of("phone", "email")) if (!s(d, k).isEmpty()) v.put(k, s(d, k));
                v.put("status", "Active");
                v.put("recruited_by", party);
                String notes = ("Brought in by " + party + " through the marketer portal. " + s(d, "area") + " " + s(d, "notes")).trim();
                v.put("notes", notes.length() > 500 ? notes.substring(0, 500) : notes);
                String key = ops.systemCreate("Marketers", v, by);
                done.add("Added marketer " + key + " (" + recruit + "), brought in by " + party);
                boolean hasLogin = false;
                for (User x : users.findAll())
                    if (x.getMergedInto() == null && (x.isPortalUser() || x.getRole() == User.Role.STAFF) && knownAs(x, recruit)) hasLogin = true;
                if (!hasLogin) {
                    Map<String, Object> login = newPortalLogin(User.Role.MARKETER, recruit);
                    NEW_LOGIN.set(login);
                    done.add("Portal login " + login.get("username") + " created (Sales gives them the temporary password)");
                }
            }
            case MARKETER_PROFILE -> {
                Map<String, Object> v = new LinkedHashMap<>();
                for (String k : List.of("phone", "email", "bank_name", "account_name", "account_no")) v.put(k, s(d, k));
                Optional<String> key = ops.findKey("Marketers", "name", party);
                if (key.isPresent()) {
                    ops.systemUpdate("Marketers", key.get(), v, by);
                    done.add("Updated " + key.get() + " phone and bank details");
                } else {
                    v.put("name", party);
                    v.put("status", "Active");
                    done.add("Added marketer " + ops.systemCreate("Marketers", v, by));
                }
            }
            case FINANCE_APPLICATION -> {
                Map<String, Object> v = new LinkedHashMap<>();
                v.put("phone", s(d, "phone"));
                v.put("whatsapp", s(d, "whatsapp"));
                v.put("email", s(d, "email"));
                v.put("address_with_landmark", s(d, "address"));
                v.put("guarantor_1_name", s(d, "g1_full_name"));
                v.put("guarantor_1_phone", s(d, "g1_phone"));
                v.put("guarantor_2_name", s(d, "g2_full_name"));
                v.put("guarantor_2_phone", s(d, "g2_phone"));
                v.values().removeIf(x -> x == null || String.valueOf(x).isBlank());
                Optional<String> key = ops.findKey("Customers", "full_name", party);
                if (key.isPresent()) {
                    ops.systemUpdate("Customers", key.get(), v, by);
                    done.add("Updated customer " + key.get() + " contact and guarantors' names. Verified: the manager's approval follows once both guarantors' forms are verified");
                } else {
                    done.add("Customer row not found for " + party + ": nothing copied");
                }
            }
            case GUARANTOR_FORM -> {
                guarantorStatus(party, "Verified");
                done.add("Guarantor " + party + " verified. The manager's approval follows once the customer and both guarantors are verified");
            }
            case SCHEDULE_C_CUSTOMER -> {
                Optional<String> wo = ops.findKey("Work_Orders", "wo_no", ref);
                if (wo.isPresent()) {
                    ops.systemUpdate("Work_Orders", wo.get(), Map.of("schedule_c_signed", "Yes"), by);
                    done.add(ref + ": Schedule C signed = Yes");
                }
            }
            case MOU_ACCEPTANCE -> {
                Optional<String> key = ops.findKey("Technicians", "name", party);
                if (key.isPresent()) {
                    Map<String, Object> row = ops.computedAll().get("Technicians").stream()
                            .filter(r -> key.get().equals(r.get("_key"))).findFirst().orElse(Map.of());
                    Map<String, Object> v = new LinkedHashMap<>();
                    if (!s(d, "company").isEmpty()) v.put("company", s(d, "company"));
                    v.put("phone", s(d, "phone"));
                    if (!s(d, "email").isEmpty()) v.put("email", s(d, "email"));
                    v.put("notes", (s(row, "notes") + " | MOU accepted " + s(d, "signed_date") + " (" + s(d, "signature_name") + ")").replaceAll("^ \\| ", ""));
                    ops.systemUpdate("Technicians", key.get(), v, by);
                    done.add("Recorded MOU acceptance on " + key.get());
                }
            }
            case SITE_ASSESSMENT -> {
                Optional<String> key = ops.findKey("Site_Assessments", "assessment_id", ref);
                if (key.isPresent()) {
                    Map<String, Object> before = first(ops.computedAll().get("Site_Assessments"), "assessment_id", ref);
                    Map<String, Object> v = new LinkedHashMap<>();
                    for (String k : SA_FIELDS) if (d.containsKey(k)) v.put(k, d.get(k));
                    // notes from site are added once (an edit of a finished assessment does not add them again)
                    if (!s(d, "notes").isEmpty() && (before == null || !s(before, "notes").contains("On site: " + s(d, "notes"))))
                        v.put("notes", (before == null || s(before, "notes").isEmpty() ? "" : s(before, "notes") + " | ") + "On site: " + s(d, "notes"));
                    try { v.put("load_list", mapper.writeValueAsString(d.getOrDefault("loads", List.of()))); } catch (Exception ignored) { }
                    // the existing-system audit: kept whole, and its sizes fill "Customer already has" when those are blank
                    if (d.get("audit") instanceof Map<?, ?> audit && !audit.isEmpty()) {
                        try {
                            String json = mapper.writeValueAsString(audit);
                            v.put("audit_json", json);
                            com.empire.investments.ops.SolarAudit.Sizes z = com.empire.investments.ops.SolarAudit.sizes(com.empire.investments.ops.SolarAudit.parse(json));
                            if (s(d, "existing_inverter_kva").isEmpty() && z.inverterKva() > 0) v.put("existing_inverter_kva", z.inverterKva());
                            if (s(d, "existing_battery_kwh").isEmpty() && z.batteryKwh() > 0) v.put("existing_battery_kwh", z.batteryKwh());
                            if (s(d, "existing_panels").isEmpty() && z.panels() > 0) v.put("existing_panels", z.panels());
                        } catch (Exception ignored) { }
                    }
                    v.put("status", "Done");
                    v.put("date_done", !s(d, "date_done").isEmpty() ? s(d, "date_done")
                            : before != null && !s(before, "date_done").isEmpty() ? s(before, "date_done") : LocalDate.now(LAGOS).toString());
                    // no assessor chosen at booking: whoever filled it in
                    if (before != null && s(before, "assessor_staff").isEmpty() && s(before, "assessor_technician").isEmpty()) {
                        if (User.Role.TECHNICIAN.name().equals(p.getOwnerRole())) v.put("assessor_technician", p.getPartyName());
                        else v.put("assessor_staff", p.getOwnerUsername());
                    }
                    ops.systemUpdate("Site_Assessments", key.get(), v, by);
                    Map<String, Object> now = new LinkedHashMap<>(before == null ? Map.of() : before);
                    now.putAll(v);
                    ops.workflowAfter("Site_Assessments", key.get(), before == null ? Map.of() : before, now, by);
                    done.add(ref + ": site assessment recorded, status Done. Make the quote from it in Site assessments.");
                }
            }
            case QAQC -> {
                Optional<String> wo = ops.findKey("Work_Orders", "wo_no", ref);
                if (wo.isPresent()) {
                    Map<String, Object> v = new LinkedHashMap<>();
                    String result = s(d, "result");
                    v.put("qc_result_qc_01", result);
                    if (!"Rejected".equals(result)) v.put("status", "QC passed");
                    if (!s(d, "trainees").isEmpty()) v.put("empire_trainees_on_site", s(d, "trainees"));
                    Map<String, Object> row = ops.computedAll().get("Work_Orders").stream()
                            .filter(r -> wo.get().equals(r.get("_key"))).findFirst().orElse(Map.of());
                    if (s(row, "actual_completion").isEmpty() && !"Rejected".equals(result)) v.put("actual_completion", s(d, "installation_date"));
                    ops.systemUpdate("Work_Orders", wo.get(), v, by);
                    done.add(ref + ": QC result " + result + ("Rejected".equals(result) ? "" : ", status QC passed"));
                }
            }
            case SCHEDULE_C_INSTALLER -> {
                Map<String, List<Map<String, Object>>> all = ops.computedAll();
                Map<String, Object> woRow = first(all.get("Work_Orders"), "wo_no", ref);
                String saleId = woRow == null ? "" : s(woRow, "sale_id");
                String date = s(d, "installation_date");
                int updated = 0, created = 0, skipped = 0;
                Object eq = d.get("equipment");
                if (eq instanceof List<?> list) {
                    for (Object o : list) {
                        if (!(o instanceof Map<?, ?> raw)) continue;
                        @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) raw;
                        String serial = s(r, "serial");
                        if (serial.isEmpty()) continue;
                        Map<String, Object> v = new LinkedHashMap<>();
                        v.put("status", "Installed");
                        v.put("sale_id", saleId);
                        v.put("work_order_no", ref);
                        v.put("installed_date", date);
                        if (!s(r, "make").isEmpty()) v.put("make_actual", s(r, "make"));
                        if (!s(r, "model").isEmpty()) v.put("model_actual", s(r, "model"));
                        Optional<String> inv = ops.findKey("Inventory", "serial_number", serial);
                        if (inv.isPresent()) {
                            ops.systemUpdate("Inventory", inv.get(), v, by);
                            updated++;
                        } else if (!s(r, "item_code").isEmpty()) {
                            v.put("item_code", s(r, "item_code"));
                            v.put("serial_number", serial);
                            v.put("date_received", date);
                            v.put("notes", "Added from technician's installed equipment record");
                            ops.systemCreate("Inventory", v, by);
                            created++;
                        } else {
                            skipped++;
                        }
                    }
                }
                Optional<String> wo = ops.findKey("Work_Orders", "wo_no", ref);
                if (wo.isPresent() && woRow != null) {
                    Map<String, Object> v = new LinkedHashMap<>();
                    if (s(woRow, "actual_completion").isEmpty()) v.put("actual_completion", date);
                    if (Set.of("Planned", "Equipment issued", "In progress").contains(s(woRow, "status"))) v.put("status", "Completed");
                    if (!v.isEmpty()) ops.systemUpdate("Work_Orders", wo.get(), v, by);
                }
                done.add("Inventory: " + updated + " units updated, " + created + " added" + (skipped > 0 ? ", " + skipped + " skipped (no item code)" : ""));
            }
            case ISSUE_REPORT -> {
                String claim = s(d, "_claim_id");
                done.add("Acknowledged" + (claim.isEmpty() ? "" : "; follow it up on warranty claim " + claim));
            }
            case FEEDBACK -> done.add(p.getResultNote() == null ? "Feedback noted" : p.getResultNote());
            case PO_CONFIRMATION -> {
                Optional<String> po = ops.findKey("Purchase_Orders", "po_no", ref);
                if (po.isPresent()) {
                    Map<String, Object> row = ops.computedAll().get("Purchase_Orders").stream()
                            .filter(r -> po.get().equals(r.get("_key"))).findFirst().orElse(Map.of());
                    Map<String, Object> v = new LinkedHashMap<>();
                    if ("Yes".equals(s(d, "accepted")) && !s(d, "expected_delivery").isEmpty()) v.put("expected_delivery", s(d, "expected_delivery"));
                    String n = "Supplier " + ("Yes".equals(s(d, "accepted")) ? "accepted" : "declined") + " on " + today
                            + (s(d, "note").isEmpty() ? "" : ": " + s(d, "note"));
                    v.put("notes", s(row, "notes").isEmpty() ? n : s(row, "notes") + " | " + n);
                    ops.systemUpdate("Purchase_Orders", po.get(), v, by);
                    done.add(ref + ": " + n);
                }
            }
        }
        return String.join("; ", done);
    }

    /** Automobile marketers: a referral goes into Marketer referrals; profile details update their Marketers row. */
    private String applyAutoMarketer(PortalSubmission p, Map<String, Object> d, String by) {
        String party = p.getPartyName();
        if (p.getType() == Type.LEAD) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("date", today());
            v.put("marketer", party);
            v.put("person_name", s(d, "lead_name"));
            v.put("person_phone", s(d, "phone"));
            if (!s(d, "interest").isEmpty()) v.put("interest", s(d, "interest"));
            String details = (s(d, "notes") + (s(d, "email").isEmpty() ? "" : " | " + s(d, "email"))).replaceAll("^ \\| ", "");
            if (!details.isEmpty()) v.put("details", details);
            v.put("status", "New");
            v.put("notes", "From marketer portal");
            String refNo = ops.systemCreate("Auto_Marketer_Referrals", v, by);
            ops.afterSystemCreate("Auto_Marketer_Referrals", refNo, by);   // it goes into Leads too
            return "Created referral " + refNo;
        }
        Map<String, Object> v = new LinkedHashMap<>();
        for (String k : List.of("phone", "email", "address", "bank_name", "account_name")) if (!s(d, k).isEmpty()) v.put(k, s(d, k));
        if (!s(d, "account_no").isEmpty()) v.put("account_number", s(d, "account_no"));
        Optional<String> key = ops.findKey("Auto_Marketers", "name", party);
        if (key.isPresent()) {
            ops.systemUpdate("Auto_Marketers", key.get(), v, by);
            return "Updated " + key.get() + " contact and bank details";
        }
        v.put("name", party);
        v.put("status", "Active");
        return "Added marketer " + ops.systemCreate("Auto_Marketers", v, by);
    }

    // ================================================================== staff: portal logins

    Set<User.Role> manageable(User staff) {
        if (access.isAdmin(staff)) return EnumSet.copyOf(PORTAL_ROLES);
        if (staff.getRole() == User.Role.STAFF && !staff.departments().isEmpty()) {
            Set<User.Role> out = EnumSet.noneOf(User.Role.class);
            for (User.Department d : staff.departments()) out.addAll(ACCOUNT_MANAGERS.getOrDefault(d, Set.of()));
            return out;
        }
        return Set.of();
    }

    public Map<String, Object> accounts(User staff) {
        Set<User.Role> roles = manageable(staff);
        List<Map<String, Object>> list = new ArrayList<>();
        // logins whose main or extra roles this department manages
        if (!roles.isEmpty())
            for (User u : users.findAll(org.springframework.data.domain.Sort.by("username")))
                if (u.getMergedInto() == null && u.portalRoles().stream().anyMatch(roles::contains)) list.add(accountView(u));
        // names available to link, from the operations tabs
        Map<String, List<Map<String, Object>>> d = ops.computedAll();
        Map<String, List<String>> names = new LinkedHashMap<>();
        for (User.Role r : roles) {
            String[] sheet = PARTY.get(r);
            List<String> n = new ArrayList<>();
            for (Map<String, Object> row : d.get(sheet[0])) if (!s(row, sheet[1]).isEmpty()) n.add(s(row, sheet[1]));
            names.put(r.name(), n);
        }
        return Map.of("accounts", list, "roles", roles, "names", names);
    }

    Map<String, Object> accountView(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("role", u.getRole().name());
        m.put("roles", u.portalRoles().stream().map(Enum::name).toList());
        m.put("partyName", u.getPartyName());
        Map<String, String> names = new LinkedHashMap<>();
        for (User.Role r : u.portalRoles()) if (!same(u.partyNameFor(r), u.getPartyName() == null ? "" : u.getPartyName())) names.put(r.name(), u.partyNameFor(r));
        m.put("names", names);
        Map<String, List<String>> extra = new LinkedHashMap<>();
        for (User.Role r : u.portalRoles()) if (!u.extraNamesFor(r).isEmpty()) extra.put(r.name(), u.extraNamesFor(r));
        m.put("extraNames", extra);
        m.put("active", u.isActive());
        m.put("mustChangePassword", Boolean.TRUE.equals(u.getMustChangePassword()));
        m.put("lastLogin", u.getLastLoginAt() == null ? null : u.getLastLoginAt().toString());
        return m;
    }

    @Transactional
    public Map<String, Object> createAccount(User staff, String roleName, String partyName) {
        User.Role role;
        try {
            role = User.Role.valueOf(roleName);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the kind of login");
        }
        if (!PORTAL_ROLES.contains(role) || !manageable(staff).contains(role)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your department cannot create this kind of login");
        String[] sheet = PARTY.get(role);
        String party = partyName == null ? "" : partyName.trim();
        if (ops.findKey(sheet[0], sheet[1], party).isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add " + party + " to " + sheet[0] + " first, then create the login");
        for (User u : users.findAll())
            if (u.getMergedInto() == null && u.portalRoles().contains(role) && u.hasNameFor(role, party))
                throw new ResponseStatusException(HttpStatus.CONFLICT, party + " already has a login (" + u.getUsername() + ")");
        // the same person already logs in under another role: one login with both roles is simpler for them
        for (User u : users.findAll())
            if (u.getMergedInto() == null && knownAs(u, party) && (u.isPortalUser() || u.getRole() == User.Role.STAFF))
                throw new ResponseStatusException(HttpStatus.CONFLICT, party + " already logs in as " + u.getUsername()
                        + ". Use \"Add role\" on that login so they keep one username and password.");

        return newPortalLogin(role, party);
    }

    /** Makes a portal login for a party already in its tab: a free username, a temporary password and a sign-in code. */
    private Map<String, Object> newPortalLogin(User.Role role, String party) {
        String username = newUsername(party, role);
        String password = tempPassword();
        User u = new User();
        u.setUsername(username);
        u.setEmail(username + "@portal.empire.invalid");
        u.setPasswordHash(encoder.encode(password));
        u.setRole(role);
        u.setPartyName(party);
        u.setMustChangePassword(true);
        u.setActive(true);
        String code = issueSignInCode(u);
        users.save(u);
        Map<String, Object> out = new LinkedHashMap<>(accountView(u));
        out.put("tempPassword", password);
        out.put("signInCode", code);
        com.empire.investments.audit.Audit.note("Created a portal login", username + " (" + role.name() + ": " + party + ")", null);
        return out;
    }

    /** A free username from the first two words of the name, with no dot or space, e.g. "Chika Obi C/O ..." -> chikaobi */
    private String newUsername(String party, User.Role role) {
        String[] words = party.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]+", " ").trim().split("\\s+");
        String base = String.join("", Arrays.copyOf(words, Math.min(2, words.length)));
        if (base.length() > 30) base = base.substring(0, 30);
        if (base.isEmpty()) base = role.name().toLowerCase(Locale.ROOT);
        String username = base;
        for (int i = 2; users.existsByUsername(username); i++) username = base + i;
        return username;
    }

    /**
     * Super admin: takes one portal role off a login and gives it its own login again (the undo of combining, or of
     * "Add role"). A login that was combined into this one comes back; otherwise a new one is made for that role's name.
     * The forms and their documents sent in that role move with it; the new login gets a temporary password.
     */
    @Transactional
    public Map<String, Object> separate(User staff, Long id, String roleName) {
        return separate(staff, id, roleName, null);
    }

    @Transactional
    public Map<String, Object> separate(User staff, Long id, String roleName, String nameToSeparate) {
        if (staff.getRole() != User.Role.SUPER_ADMIN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the super admin separates logins");
        User u = users.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        User.Role role;
        try { role = User.Role.valueOf(roleName); } catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the role to separate"); }
        if (!u.portalRoles().contains(role)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, u.getUsername() + " does not have that role");
        // a second name in the role (coupled by the super admin) leaves on its own; otherwise the whole role
        boolean oneName = nameToSeparate != null && !nameToSeparate.isBlank()
                && u.extraNamesFor(role).stream().anyMatch(n -> n.equalsIgnoreCase(nameToSeparate.trim()));
        if (!oneName && role == u.getRole()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is this login's main role. Separate its other roles or names instead.");
        String party = oneName ? u.extraNamesFor(role).stream().filter(n -> n.equalsIgnoreCase(nameToSeparate.trim())).findFirst().orElse(nameToSeparate.trim())
                : u.partyNameFor(role);

        // a login that was combined into this one, for this role, comes back; otherwise a new login
        User back = null;
        for (User x : users.findAll())
            if (u.getUsername().equals(x.getMergedInto()) && x.getRole() == role && same(x.getPartyName(), party)) back = x;
        User n = back != null ? back : new User();
        if (back == null) {
            String username = newUsername(party, role);
            n.setUsername(username);
            n.setEmail(username + "@portal.empire.invalid");
            n.setRole(role);
            n.setPartyName(party);
        }
        n.setMergedInto(null);
        n.setExtraRoles(null);
        n.setActive(true);
        String password = tempPassword();
        n.setPasswordHash(encoder.encode(password));
        n.setMustChangePassword(true);
        String code = issueSignInCode(n);
        users.save(n);

        // the name, or the whole role, comes off the old login
        if (oneName) {
            u.removeExtraName(role, party);
        } else {
            List<User.Role> have = new ArrayList<>(u.portalRoles());
            have.remove(role);
            have.remove(u.getRole());
            for (String extra : u.extraNamesFor(role)) u.removeExtraName(role, extra);
            u.setPartyNameFor(role, null);
            u.setExtraRoles(have.isEmpty() ? null : String.join(",", have.stream().map(Enum::name).toList()));
        }
        users.save(u);

        // the forms sent in that role, and their documents, go with it
        int moved = 0;
        Set<Long> ids = new HashSet<>();
        for (PortalSubmission p : submissions.findByOwnerUsernameOrderByCreatedAtDesc(u.getUsername()))
            if (role.name().equals(p.getOwnerRole()) && (!oneName || same(p.getPartyName(), party))) {
                p.setOwnerUsername(n.getUsername()); submissions.save(p); ids.add(p.getId()); moved++;
            }
        for (PortalDocument d : documents.findByOwnerUsernameOrderByCreatedAtDesc(u.getUsername()))
            if (d.getSubmissionId() != null && ids.contains(d.getSubmissionId())) { d.setOwnerUsername(n.getUsername()); documents.save(d); moved++; }
        com.empire.investments.audit.Audit.note("Separated a portal role into its own login", u.getUsername() + " -> " + n.getUsername(),
                role.name() + ": " + party + (back != null ? " (the earlier login came back)" : " (new login)") + ", " + moved + " forms and documents moved");
        Map<String, Object> out = new LinkedHashMap<>(accountView(n));
        out.put("tempPassword", password);
        out.put("signInCode", code);
        out.put("separatedFrom", u.getUsername());
        out.put("restored", back != null);
        return out;
    }

    @Transactional
    public Map<String, Object> resetPassword(User staff, Long id) {
        User u = managed(staff, id);
        String password = tempPassword();
        u.setPasswordHash(encoder.encode(password));
        u.setMustChangePassword(true);
        String code = issueSignInCode(u);
        users.save(u);
        com.empire.investments.audit.Audit.note("Gave a portal login a new temporary password", u.getUsername() + " (" + u.getPartyName() + ")", null);
        Map<String, Object> out = new LinkedHashMap<>(accountView(u));
        out.put("tempPassword", password);
        out.put("signInCode", code);
        return out;
    }

    /** A new one-time sign-in link to send with the app. Their password stays the same. */
    @Transactional
    public Map<String, Object> appLink(User staff, Long id) {
        User u = managed(staff, id);
        if (!u.isActive() || u.getMergedInto() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Switch this login on first");
        String code = issueSignInCode(u);
        users.save(u);
        com.empire.investments.audit.Audit.note("Made an app sign-in link", u.getUsername() + " (" + u.getPartyName() + ")", null);
        Map<String, Object> out = new LinkedHashMap<>(accountView(u));
        out.put("signInCode", code);
        return out;
    }

    @Transactional
    public Map<String, Object> setActive(User staff, Long id, boolean active) {
        User u = managed(staff, id);
        u.setActive(active);
        users.save(u);
        com.empire.investments.audit.Audit.note(active ? "Switched a portal login on" : "Switched a portal login off", u.getUsername() + " (" + u.getPartyName() + ")", null);
        return accountView(u);
    }

    private User managed(User staff, Long id) {
        User u = users.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Set<User.Role> can = manageable(staff);
        if (u.portalRoles().stream().noneMatch(can::contains)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return u;
    }

    /**
     * Gives an existing login another portal role, or takes one away: a marketer who becomes a customer, an outside
     * technician who also refers clients. The person must be in that role's tab under the same name.
     */
    @Transactional
    public Map<String, Object> setRole(User staff, Long id, String roleName, boolean add) {
        return setRole(staff, id, roleName, add, null);
    }

    /** As above; partyName is their name in that role's tab when it is spelled differently there. */
    @Transactional
    public Map<String, Object> setRole(User staff, Long id, String roleName, boolean add, String partyName) {
        User.Role role;
        try { role = User.Role.valueOf(roleName); } catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose the role"); }
        if (!PORTAL_ROLES.contains(role) || !manageable(staff).contains(role))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your department cannot give this kind of login");
        User u = users.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (u.getRole() == User.Role.SUPER_ADMIN || u.getRole() == User.Role.ADMIN)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Admins see everything already");
        if (u.getRole() == User.Role.STAFF && !access.isAdmin(staff))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An admin gives portal roles to staff logins");
        List<User.Role> have = new ArrayList<>(u.portalRoles());
        if (add) {
            if (have.contains(role)) return accountView(u);
            String[] sheet = PARTY.get(role);
            String name = partyName == null || partyName.isBlank() ? u.getPartyName() : partyName.trim();
            if (name == null || ops.findKey(sheet[0], sheet[1], name).isEmpty())
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, (name == null ? "They are" : name + " is") + " not in " + sheet[0]
                        + ". Choose their name from that tab, or add them there first");
            for (User o : users.findAll())
                if (!o.getId().equals(u.getId()) && o.getMergedInto() == null && o.portalRoles().contains(role) && o.hasNameFor(role, name))
                    throw new ResponseStatusException(HttpStatus.CONFLICT, name + " already has their own login for that portal ("
                            + o.getUsername() + "). Use \"Link to another login\" to combine the two logins instead");
            have.add(role);
            u.setPartyNameFor(role, name);
        } else {
            if (role == u.getRole()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That is the login's main role; switch it off instead");
            have.remove(role);
            u.setPartyNameFor(role, null);
        }
        have.remove(u.getRole());
        u.setExtraRoles(have.isEmpty() ? null : String.join(",", have.stream().map(Enum::name).toList()));
        users.save(u);
        com.empire.investments.audit.Audit.note(add ? "Gave a login another portal role" : "Took a portal role off a login",
                u.getUsername() + " (" + u.getPartyName() + ")", role.name());
        return accountView(u);
    }

    /**
     * One sign-in for a person who was given a separate login for each portal: the other login's roles, forms,
     * documents, messages and payment proofs move to the login kept, and the other login stops working.
     */
    @Transactional
    public Map<String, Object> combine(User staff, Long keepId, Long otherId) {
        return combine(staff, keepId, otherId, false);
    }

    @Transactional
    public Map<String, Object> combine(User staff, Long keepId, Long otherId, boolean samePerson) {
        if (keepId == null || otherId == null || keepId.equals(otherId))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose two different logins");
        User keep = managed(staff, keepId);
        User other = managed(staff, otherId);
        if (keep.getMergedInto() != null || other.getMergedInto() != null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That login was already combined");
        if (!other.isPortalUser())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Keep the staff login and combine the portal login into it");
        if (keep.getRole() == User.Role.STAFF && !access.isAdmin(staff))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An admin combines a portal login into a staff login");
        if (keep.getRole() == User.Role.SUPER_ADMIN || keep.getRole() == User.Role.ADMIN)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Admins see everything already");
        if (!samePerson && !same(keep.getPartyName(), other.getPartyName()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "These logins are for different names (" + keep.getPartyName() + " and "
                    + other.getPartyName() + "). Confirm they are the same person to combine them.");
        boolean superAdmin = staff.getRole() == User.Role.SUPER_ADMIN;
        for (User.Role r : keep.portalRoles())
            if (other.portalRoles().contains(r) && !keep.hasNameFor(r, other.partyNameFor(r)) && !superAdmin)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Both logins are " + r.name().toLowerCase(Locale.ROOT).replace('_', ' ')
                        + " logins for different names (" + keep.partyNameFor(r) + ", " + other.partyNameFor(r) + "). Only the super admin can couple them"
                        + " (one sign-in for both names; the portal switches between them).");
        Set<User.Role> can = manageable(staff);
        if (!access.isAdmin(staff) && !can.containsAll(other.portalRoles()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Another department manages part of that login; ask an admin to combine them");

        // roles: everything the person had on either login
        List<User.Role> have = new ArrayList<>(keep.portalRoles());
        for (User.Role r : other.portalRoles()) {
            if (!have.contains(r)) { have.add(r); keep.setPartyNameFor(r, other.partyNameFor(r)); }
            else if (!keep.hasNameFor(r, other.partyNameFor(r))) keep.addExtraName(r, other.partyNameFor(r));  // super admin: a second name
            for (String n : other.extraNamesFor(r)) if (!keep.hasNameFor(r, n)) keep.addExtraName(r, n);
        }
        have.remove(keep.getRole());
        keep.setExtraRoles(have.isEmpty() ? null : String.join(",", have.stream().map(Enum::name).toList()));

        // their history moves with them
        String from = other.getUsername(), to = keep.getUsername();
        int moved = 0;
        for (PortalSubmission p : submissions.findByOwnerUsernameOrderByCreatedAtDesc(from)) { p.setOwnerUsername(to); submissions.save(p); moved++; }
        for (PortalDocument d : documents.findByOwnerUsernameOrderByCreatedAtDesc(from)) { d.setOwnerUsername(to); documents.save(d); moved++; }
        for (PortalMessage m : messages.findByThreadUsernameOrderByCreatedAtAscIdAsc(from)) {
            m.setThreadUsername(to);
            if (from.equals(m.getAuthor())) m.setAuthor(to);
            messages.save(m);
            moved++;
        }
        for (com.empire.investments.paydocs.PaymentDoc d : paymentDocs.findByUploadedBy(from)) { d.setUploadedBy(to); paymentDocs.save(d); moved++; }

        other.setActive(false);
        other.setExtraRoles(null);
        other.setMergedInto(to);
        users.save(other);
        users.save(keep);
        com.empire.investments.audit.Audit.note("Combined two portal logins", from + " into " + to + " (" + keep.getPartyName() + ")",
                moved + " forms, documents, messages and payment proofs moved");
        Map<String, Object> out = new LinkedHashMap<>(accountView(keep));
        out.put("combinedFrom", from);
        return out;
    }

    /** A one-time code for the sign-in link in the welcome message: works once, for 7 days. Only its hash is kept. */
    private String issueSignInCode(User u) {
        String chars = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 24; i++) sb.append(chars.charAt(random.nextInt(chars.length())));
        String code = sb.toString();
        u.setSignInCodeHash(com.empire.investments.service.AuthService.sha256(code));
        u.setSignInCodeExpires(java.time.LocalDateTime.now().plusDays(7));
        return code;
    }

    private String tempPassword() {
        String chars = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(random.nextInt(chars.length())));
        return sb.toString();
    }

    // ================================================================== passwords (any signed-in user)

    @Transactional
    public void changePassword(User u, String current, String next) {
        // first password after a temporary one: not asked again (they signed in with it or with the one-time link)
        boolean first = Boolean.TRUE.equals(u.getMustChangePassword()) && (current == null || current.isEmpty());
        if (!first && (current == null || !encoder.matches(current, u.getPasswordHash())))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is wrong");
        if (next == null || next.length() < 8 || !next.matches(".*[A-Za-z].*") || !next.matches(".*\\d.*"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use at least 8 characters with letters and numbers");
        if (next.equals(current) || (first && encoder.matches(next, u.getPasswordHash()))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a new password");
        u.setPasswordHash(encoder.encode(next));
        u.setMustChangePassword(false);
        u.setSignInCodeHash(null);
        u.setSignInCodeExpires(null);
        users.save(u);
    }

    // ================================================================== messages

    Map<String, Object> messageView(PortalMessage m) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", m.getId());
        v.put("fromStaff", m.isFromStaff());
        v.put("author", m.isFromStaff() ? "Empire" : m.getPartyName());
        v.put("staffUsername", m.isFromStaff() ? m.getAuthor() : null);
        v.put("body", m.getBody());
        v.put("documentId", m.getDocumentId());
        v.put("createdAt", m.getCreatedAt() == null ? null : m.getCreatedAt().toString());
        v.put("read", m.getReadAt() != null);
        return v;
    }

    private String cleanBody(String body) {
        String b = body == null ? "" : body.trim();
        if (b.length() > MAX_MESSAGE) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Keep messages under " + MAX_MESSAGE + " characters");
        return b;
    }

    /** The portal user's conversation with Empire. Opening it marks Empire's replies as read. */
    @Transactional
    public List<Map<String, Object>> myMessages(User u) {
        List<Map<String, Object>> out = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now(LAGOS);
        for (PortalMessage m : messages.findByThreadUsernameOrderByCreatedAtAscIdAsc(u.getUsername())) {
            if (m.isFromStaff() && m.getReadAt() == null) {
                m.setReadAt(now);
                messages.save(m);
            }
            out.add(messageView(m));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> sendMine(User u, String body, Long documentId) {
        String b = cleanBody(body);
        if (documentId != null) {
            PortalDocument d = documents.findById(documentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            if (!d.getOwnerUsername().equals(u.getUsername())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (b.isEmpty() && documentId == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type a message");
        PortalMessage m = new PortalMessage();
        m.setThreadUsername(u.getUsername());
        m.setPartyRole(u.getRole().name());
        m.setPartyName(u.getPartyName());
        m.setFromStaff(false);
        m.setAuthor(u.getUsername());
        m.setBody(b);
        m.setDocumentId(documentId);
        messages.save(m);
        notifier.send(notifier.staffOf(MESSAGE_READERS.getOrDefault(u.getRole(), Set.of()), true), u.getUsername(),
                "Message from " + (u.getPartyName() == null ? u.getUsername() : u.getPartyName()),
                b.isEmpty() ? "Sent a photo." : b, staffBase(u.getRole()) + "/messages/?u=" + u.getUsername());
        return messageView(m);
    }

    Set<String> messageRoles(User staff) {
        Set<String> out = new HashSet<>();
        for (User.Role r : PORTAL_ROLES)
            if (access.isAdmin(staff) || (staff.getRole() == User.Role.STAFF
                    && anyIn(staff, MESSAGE_READERS.getOrDefault(r, Set.of())))) out.add(r.name());
        return out;
    }

    /** Conversations this staff member's department answers, newest first, with unread counts. */
    public List<Map<String, Object>> threads(User staff) {
        Set<String> roles = messageRoles(staff);
        if (roles.isEmpty()) return List.of();
        Map<String, Map<String, Object>> byThread = new LinkedHashMap<>();
        for (PortalMessage m : messages.findByPartyRoleInOrderByCreatedAtDescIdDesc(roles)) {
            Map<String, Object> t = byThread.computeIfAbsent(m.getThreadUsername(), k -> {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("username", k);
                x.put("role", m.getPartyRole());
                x.put("partyName", m.getPartyName());
                String last = m.getBody().isEmpty() && m.getDocumentId() != null ? "Photo" : m.getBody();
                x.put("lastMessage", (m.isFromStaff() ? "Empire: " : "") + (last.length() > 120 ? last.substring(0, 120) + "…" : last));
                x.put("lastAt", m.getCreatedAt() == null ? null : m.getCreatedAt().toString());
                x.put("unread", 0);
                return x;
            });
            if (!m.isFromStaff() && m.getReadAt() == null) t.put("unread", (Integer) t.get("unread") + 1);
        }
        return new ArrayList<>(byThread.values());
    }

    public Map<String, Object> unreadForStaff(User staff) {
        int n = 0;
        for (Map<String, Object> t : threads(staff)) n += (Integer) t.get("unread");
        return Map.of("unread", n);
    }

    private User threadUser(User staff, String username) {
        User p = users.findByUsername(username).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Set<String> can = messageRoles(staff);
        if (p.portalRoles().stream().noneMatch(x -> can.contains(x.name())))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Another department answers these messages");
        return p;
    }

    /** One conversation for staff. Opening it marks the portal user's messages as read. */
    @Transactional
    public Map<String, Object> thread(User staff, String username) {
        User p = threadUser(staff, username);
        List<Map<String, Object>> list = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now(LAGOS);
        for (PortalMessage m : messages.findByThreadUsernameOrderByCreatedAtAscIdAsc(username)) {
            if (!m.isFromStaff() && m.getReadAt() == null) {
                m.setReadAt(now);
                messages.save(m);
            }
            list.add(messageView(m));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("username", p.getUsername());
        out.put("role", p.getRole().name());
        out.put("partyName", p.getPartyName());
        out.put("messages", list);
        return out;
    }

    @Transactional
    public Map<String, Object> reply(User staff, String username, String body) {
        User p = threadUser(staff, username);
        String b = cleanBody(body);
        if (b.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type a reply");
        PortalMessage m = new PortalMessage();
        m.setThreadUsername(p.getUsername());
        m.setPartyRole(p.getRole().name());
        m.setPartyName(p.getPartyName());
        m.setFromStaff(true);
        m.setAuthor(staff.getUsername());
        m.setBody(b);
        messages.save(m);
        notifier.send(List.of(p.getUsername()), null, "Empire replied to your message", b, "/portal/messages/");
        return messageView(m);
    }

    /** A message from Empire into a portal login's thread (automatic reminders). Returns false if no such login. */
    @Transactional
    public int systemMessage(User.Role role, String partyName, String body) {
        int sent = 0;
        for (User p : users.findAll()) {
            if (!p.isActive() || !p.portalRoles().contains(role) || !p.hasNameFor(role, partyName)) continue;
            PortalMessage m = new PortalMessage();
            m.setThreadUsername(p.getUsername());
            m.setPartyRole(role.name());
            m.setPartyName(partyName);
            m.setFromStaff(true);
            m.setAuthor("Empire (automatic)");
            m.setBody(body);
            messages.save(m);
            notifier.send(List.of(p.getUsername()), null, "Message from Empire", body, "/portal/messages/?as=" + role.name());
            sent++;
        }
        return sent;
    }

}
