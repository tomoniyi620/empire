package com.empire.investments.portal;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsService;
import com.empire.investments.repository.UserRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;

/**
 * A customer's finance, step by step (Agreement clauses 5.3, 5.4 and 5.7): the customer's own finance application and each
 * of the 2 guarantors' Schedule D forms are sent in the portal and verified by Finance; then a manager (or an admin) who
 * did not verify them gives the final approval on the customer's row (Customers → Manager's finance approval). Only then
 * may a super admin authorise the installation.
 */
@Component
public class FinanceApproval {

    /** The customer's documents Finance needs (clause 5.3), and each guarantor's (Schedule D, D6). */
    static final List<String> CUSTOMER_DOCS = List.of("ID", "PROOF_OF_ADDRESS", "BANK_STATEMENT", "HR_LETTER");
    static final List<String> GUARANTOR_DOCS = List.of("ID");

    private final PortalSubmissionRepository submissions;
    private final PortalDocumentRepository documents;
    private final UserRepository users;
    private final OpsService ops;
    private final FinanceApplicationCopy copy;
    private final com.empire.investments.repository.SiteContentRepository content;
    private final ObjectMapper mapper = new ObjectMapper();

    public FinanceApproval(PortalSubmissionRepository submissions, PortalDocumentRepository documents, UserRepository users,
                           @Lazy OpsService ops, @Lazy FinanceApplicationCopy copy, com.empire.investments.repository.SiteContentRepository content) {
        this.content = content;
        this.submissions = submissions;
        this.documents = documents;
        this.users = users;
        this.ops = ops;
        this.copy = copy;
    }

    /** Financed packages offered (Settings: features / financing = On). Off: customers cannot send a finance application. */
    public boolean financingOn() {
        return content.findBySectionAndContentKey("features", "financing")
                .map(c -> c.getValue() != null && "on".equalsIgnoreCase(c.getValue().trim())).orElse(false);
    }

    private static String s(Map<String, Object> r, String k) {
        Object v = r == null ? null : r.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    /** The active portal logins of a person in a role. */
    List<String> logins(User.Role role, String name) {
        if (name == null || name.isBlank()) return List.of();
        return users.findAll().stream()
                .filter(u -> u.getMergedInto() == null && u.portalRoles().contains(role) && u.hasNameFor(role, name.trim()))
                .map(User::getUsername).toList();
    }

    /** The latest form of a type sent by any of these logins. */
    Optional<PortalSubmission> latest(PortalSubmission.Type type, List<String> logins) {
        if (logins.isEmpty()) return Optional.empty();
        return submissions.findByTypeInOrderBySubmittedAtDesc(List.of(type)).stream()
                .filter(p -> logins.contains(p.getOwnerUsername()) && p.getStatus() != PortalSubmission.Status.DRAFT).findFirst();
    }

    /** The customer's latest finance application, if they have sent one. */
    public Optional<PortalSubmission> latest(String customer) {
        return latest(PortalSubmission.Type.FINANCE_APPLICATION, logins(User.Role.CUSTOMER, customer));
    }

    Set<String> docTypes(List<String> logins) {
        Set<String> out = new HashSet<>();
        for (String l : logins) for (PortalDocument d : documents.findByOwnerUsernameOrderByCreatedAtDesc(l)) out.add(d.getDocType());
        return out;
    }

    /** The customer's guarantors (the Guarantors tab), by number: 1 and 2. */
    public Map<Integer, Map<String, Object>> guarantors(String customer) {
        Map<Integer, Map<String, Object>> out = new TreeMap<>();
        for (Map<String, Object> g : ops.computedAll().getOrDefault("Guarantors", List.of())) {
            if (!customer.equalsIgnoreCase(s(g, "customer"))) continue;
            int n = "2".equals(s(g, "guarantor_no")) ? 2 : 1;
            out.putIfAbsent(n, g);
        }
        return out;
    }

    /** Where the customer's finance stands: what is still missing, and who verified what. */
    public record Readiness(List<String> missing, Set<String> verifiers, Map<String, Object> data, Set<String> docs, LocalDateTime sentAt) {
        public boolean ready() { return missing.isEmpty(); }
    }

    public Readiness check(String customer) {
        List<String> missing = new ArrayList<>();
        Set<String> verifiers = new LinkedHashSet<>();
        Map<String, Object> data = new LinkedHashMap<>();
        Set<String> docs = new HashSet<>();
        List<String> customerLogins = logins(User.Role.CUSTOMER, customer);
        Optional<PortalSubmission> app = latest(PortalSubmission.Type.FINANCE_APPLICATION, customerLogins);
        LocalDateTime sentAt = app.map(PortalSubmission::getSubmittedAt).orElse(null);
        if (app.isEmpty()) missing.add("the customer has not sent the finance application");
        else if (app.get().getStatus() != PortalSubmission.Status.APPROVED) missing.add("Finance has not verified the customer's application");
        else {
            verifiers.add(app.get().getReviewedBy());
            data.putAll(read(app.get().getDataJson()));
        }
        Set<String> have = docTypes(customerLogins);
        docs.addAll(have);
        for (String d : CUSTOMER_DOCS) if (!have.contains(d)) missing.add("the customer's " + d.replace('_', ' ').toLowerCase(Locale.ROOT) + " is not uploaded");
        Map<Integer, Map<String, Object>> gs = guarantors(customer);
        for (int n = 1; n <= 2; n++) {
            Map<String, Object> g = gs.get(n);
            if (g == null) { missing.add("guarantor " + n + " is not named"); continue; }
            List<String> gl = logins(User.Role.GUARANTOR, s(g, "full_name"));
            if (gl.isEmpty()) { missing.add("guarantor " + n + " (" + s(g, "full_name") + ") has no portal login yet"); continue; }
            Optional<PortalSubmission> f = latest(PortalSubmission.Type.GUARANTOR_FORM, gl);
            if (f.isEmpty()) missing.add("guarantor " + n + " has not sent their form");
            else if (f.get().getStatus() != PortalSubmission.Status.APPROVED) missing.add("Finance has not verified guarantor " + n + "'s form");
            else {
                verifiers.add(f.get().getReviewedBy());
                for (Map.Entry<String, Object> e : read(f.get().getDataJson()).entrySet()) data.put("g" + n + "_" + e.getKey(), e.getValue());
            }
            Set<String> gd = docTypes(gl);
            for (String d : GUARANTOR_DOCS) if (!gd.contains(d)) missing.add("guarantor " + n + "'s " + d.replace('_', ' ').toLowerCase(Locale.ROOT) + " is not uploaded");
            for (String[] m : List.of(new String[]{"ID", "ID"}, new String[]{"PROOF_OF_ADDRESS", "ADDRESS"}, new String[]{"BANK_STATEMENT", "STATEMENT"}, new String[]{"EMPLOYMENT_LETTER", "EMPLOYMENT"}))
                if (gd.contains(m[0])) docs.add("G" + n + "_" + m[1]);
        }
        missing.addAll(moneyChecks(customer, data));
        verifiers.remove(null);
        return new Readiness(missing, verifiers, data, docs, sentAt);
    }

    private static double num(Map<String, Object> r, String k) {
        try { return Double.parseDouble(s(r, k).replace(",", "")); } catch (NumberFormatException e) { return 0; }
    }

    private static String naira(double v) { return "₦" + String.format(Locale.ENGLISH, "%,.0f", v); }

    /**
     * The money side, verified by Finance before the manager approves: the customer's standing order with their bank, each
     * guarantor's post-dated cheques covering the full balance (all the instalments) with the account balance verified,
     * and the deposit (at least the minimum, 60%, plus VAT) confirmed in Empire's bank. Writes what was checked into data
     * ("_checks") for the Word copy.
     */
    List<String> moneyChecks(String customer, Map<String, Object> data) {
        List<String> missing = new ArrayList<>(), checks = new ArrayList<>();
        Map<String, List<Map<String, Object>>> all = ops.computedAll();
        Map<String, Object> c = all.getOrDefault("Customers", List.of()).stream().filter(r -> customer.equalsIgnoreCase(s(r, "full_name"))).findFirst().orElse(Map.of());
        if (s(c, "standing_order").isEmpty()) missing.add("the customer's standing order is not recorded (Customers tab)");
        else if (!"Yes".equalsIgnoreCase(s(c, "standing_order_verified"))) missing.add("the customer's standing order is not verified with the bank");
        else checks.add("Standing order verified with the bank: " + s(c, "standing_order"));

        Map<String, Object> sale = null;
        for (Map<String, Object> r : all.getOrDefault("Sales", List.of()))
            if (customer.equalsIgnoreCase(s(r, "customer")) && "Financed".equalsIgnoreCase(s(r, "sale_type")) && !"Cancelled".equalsIgnoreCase(s(r, "status"))) sale = r;
        if (sale == null) {
            missing.add("there is no financed sale for the customer yet (it is made when they accept the quotation)");
            data.put("_checks", checks);
            return missing;
        }
        String saleId = s(sale, "sale_id");
        double balance = Math.round(num(sale, "monthly_instalment") * num(sale, "term_used_months"));
        if (balance <= 0) balance = num(sale, "amount_financed");
        for (int n = 1; n <= 2; n++) {
            String who = "Guarantor " + n;
            double total = 0;
            boolean all_verified = true;
            int count = 0;
            for (Map<String, Object> p : all.getOrDefault("PDC_Register", List.of())) {
                if (!saleId.equalsIgnoreCase(s(p, "sale_id")) || !who.equalsIgnoreCase(s(p, "drawer"))) continue;
                if (List.of("Bounced", "Replaced", "Returned").contains(s(p, "status"))) continue;
                count++;
                total += num(p, "amount");
                if (!"Yes".equalsIgnoreCase(s(p, "balance_verified"))) all_verified = false;
            }
            if (count == 0) missing.add(who.toLowerCase(Locale.ROOT) + "'s post-dated cheques are not in the cheque register");
            else if (total + 1 < balance) missing.add(who.toLowerCase(Locale.ROOT) + "'s cheques total " + naira(total) + ", short of the balance " + naira(balance));
            else if (!all_verified) missing.add(who.toLowerCase(Locale.ROOT) + "'s account balance is not verified for every cheque");
            else checks.add(who + ": " + count + " post-dated cheque(s) totalling " + naira(total) + " (balance " + naira(balance) + "), account balance verified");
        }
        double paid = 0;
        for (Map<String, Object> p : all.getOrDefault("Payments", List.of())) {
            if (!saleId.equalsIgnoreCase(s(p, "sale_id")) || com.empire.investments.ops.OpsCalculator.voided(p)) continue;
            if (!"Confirmed".equalsIgnoreCase(s(p, "payment_status"))) continue;
            String t = s(p, "payment_type");
            if ("Maintenance fee".equalsIgnoreCase(t) || "Default charge".equalsIgnoreCase(t)) continue;
            paid += num(p, "amount");
        }
        double minPct = ops.settings().path("minDeposit").asDouble(0.6);
        double solarcare = num(sale, "solarcare_with_deposit_incl_vat");
        double deposit = Math.max(num(sale, "deposit_excl_vat"), Math.round(num(sale, "net_price_excl_vat") * minPct)) + num(sale, "vat") + solarcare;
        String what = "at least " + Math.round(minPct * 100) + "% plus VAT" + (solarcare > 0 ? ", plus the SolarCare plan (" + naira(solarcare) + ")" : "");
        if (paid + 1 < deposit) missing.add("the deposit is not confirmed: " + naira(paid) + " confirmed of " + naira(deposit) + " (" + what + ")");
        else checks.add("Deposit confirmed in Empire's bank: " + naira(paid) + " (needed " + naira(deposit) + ", " + what + ")");
        data.put("_checks", checks);
        return missing;
    }

    /** Customers already told the managers about (once each run of the app), so a later save does not repeat it. */
    private final Set<String> told = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** When everything is verified: managers (not those who verified) are asked for the final approval, once. */
    public void notifyIfReady(String customer, com.empire.investments.notify.Notifier notifier) {
        if (customer == null || customer.isBlank() || approved(customer)) return;
        Readiness r = check(customer);
        if (!r.ready()) { told.remove(customer.toLowerCase(Locale.ROOT)); return; }
        if (!told.add(customer.toLowerCase(Locale.ROOT))) return;
        Set<String> to = new LinkedHashSet<>(managers());
        to.removeAll(r.verifiers());
        notifier.send(to, null, "Finance approval needed: " + customer,
                customer + "'s finance is ready: the application and both guarantors' forms are verified, the standing order, the guarantors'"
                        + " cheques and balances, and the deposit are verified. Open the customer and set Manager's finance approval.", "/staff/sheet/?s=Customers");
    }

    public boolean approved(String customer) {
        return ops.computedAll().getOrDefault("Customers", List.of()).stream()
                .anyMatch(c -> customer.equalsIgnoreCase(s(c, "full_name")) && "Approved".equalsIgnoreCase(s(c, "finance_approval")));
    }

    /** Who may give the final approval: staff marked as managers, and admins. */
    public Set<String> managers() {
        Set<String> out = new LinkedHashSet<>();
        for (User u : users.findAll())
            if (u.isActive() && u.getMergedInto() == null && (u.manages() || u.getRole() == User.Role.ADMIN || u.getRole() == User.Role.SUPER_ADMIN))
                out.add(u.getUsername());
        return out;
    }

    /** After the manager's approval: the Word copy of the whole application (customer and both guarantors) on the customer's row. */
    public String fileCopy(String customerKey, String customer, String by) {
        Readiness r = check(customer);
        return copy.file(customerKey, customer, r.data(), r.docs(), by, r.sentAt());
    }

    private Map<String, Object> read(String json) {
        try { return json == null ? Map.of() : mapper.readValue(json, new TypeReference<Map<String, Object>>() {}); }
        catch (Exception e) { return Map.of(); }
    }
}
