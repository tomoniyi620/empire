package com.empire.investments.paydocs;

import com.empire.investments.audit.Audit;
import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsService;
import com.empire.investments.portal.PortalService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Payment documents that come from outside the finance team:
 * <ul>
 *   <li>proof of payment sent by customers, car buyers, car owners and fleet operators from their portals, and</li>
 *   <li>expense claims: receipts an employee paid out of pocket, for the company to pay back.</li>
 * </ul>
 * Both land in Payment documents, where Finance matches them to the payment record as usual.
 */
@Service
public class SubmittedDocService {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    public static final String PORTAL = "PORTAL", CLAIM = "CLAIM";

    /** Portal roles that pay Empire, and the business they pay. */
    static final Map<User.Role, String> PAYERS = Map.of(
            User.Role.CUSTOMER, "SOLAR",
            User.Role.AUTO_CUSTOMER, "AUTOMOBILE",
            User.Role.AUTO_CLIENT, "AUTOMOBILE",
            User.Role.AUTO_VENDOR, "AUTOMOBILE");

    private final PaymentDocRepository repo;
    private final PaymentDocService docs;
    private final PortalService portal;
    private final OpsService ops;
    private final OpsAccess access;

    private final com.empire.investments.notify.Notifier notifier;

    public SubmittedDocService(PaymentDocRepository repo, PaymentDocService docs, PortalService portal, OpsService ops, OpsAccess access,
                               com.empire.investments.notify.Notifier notifier) {
        this.notifier = notifier;
        this.repo = repo;
        this.docs = docs;
        this.portal = portal;
        this.ops = ops;
        this.access = access;
    }

    // ================================================================ proof of payment from the portals

    private User payer(String username) {
        User u = portal.portalUser(username);
        if (!PAYERS.containsKey(u.getRole()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This portal does not send payments");
        return u;
    }

    public Map<String, Object> myProofs(String username) {
        User u = payer(username);
        List<Map<String, Object>> list = new ArrayList<>();
        for (PaymentDoc d : repo.findByUploadedByAndOriginOrderByIdDesc(u.getUsername(), PORTAL))
            if (u.getRole().name().equals(d.getSubmitterRole())) list.add(proofView(d));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("proofs", list);
        out.put("business", PAYERS.get(u.getRole()));
        return out;
    }

    private Map<String, Object> proofView(PaymentDoc d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("uploadedAt", d.getUploadedAt().toString());
        m.put("date", d.getDocDate() == null ? null : d.getDocDate().toString());
        m.put("amount", d.getAmount());
        m.put("reference", d.getTransactionRef());
        m.put("notes", d.getNotes());
        m.put("fileName", d.getFileName());
        Map<String, Object> pay = paymentOf(d);
        m.put("status", proofStatus(d, pay));
        String ps = pay == null ? "" : text(pay.get("payment_status"));
        if (ps.equalsIgnoreCase("Rejected")) {
            m.put("reason", text(pay.get("status_reason")));
            m.put("canSendMore", true); // more proof (a bank statement, the bank's receipt) reopens the payment for Finance
        }
        if (pay != null) m.put("payment", text(pay.get("payment_id")).isEmpty() ? d.getLinkedKey() : text(pay.get("payment_id")));
        return m;
    }

    @Transactional
    public Map<String, Object> sendProof(String username, MultipartFile file, String amount, String date, String reference, String note) throws IOException {
        return sendProof(username, file, amount, date, reference, note, null);
    }

    @Transactional
    public Map<String, Object> sendProof(String username, MultipartFile file, String amount, String date, String reference, String note, Long forProof) throws IOException {
        User u = payer(username);
        // more proof for a payment Finance rejected: it joins that payment, which goes back to Pending for another look
        PaymentDoc earlier = null;
        Map<String, Object> rejected = null;
        if (forProof != null) {
            earlier = repo.findById(forProof).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            if (!PORTAL.equals(earlier.getOrigin()) || !u.getUsername().equals(earlier.getUploadedBy())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            rejected = paymentOf(earlier);
            if (rejected == null || !"Rejected".equalsIgnoreCase(text(rejected.get("payment_status"))))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "That payment is not rejected: there is nothing to add to it");
            if (amount == null || amount.isBlank()) amount = String.valueOf(earlier.getAmount());
            if (date == null || date.isBlank()) date = earlier.getDocDate() == null ? null : earlier.getDocDate().toString();
        }
        String business = PAYERS.get(u.getRole());
        PaymentDocService.Stored st = docs.store(u.getUsername(), business, file, PORTAL);
        PaymentDoc d = st.doc();
        d.setSubmitterRole(u.getRole().name());
        d.setDirection("IN");
        d.setParty(cut(u.getPartyName(), 150));
        typedIn(d, amount, date, reference);
        d.setNotes(cut(join("Sent from the " + portalName(u.getRole()) + " portal", blank(note)), 500));
        if (d.getAmount() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type the amount you paid");
        repo.save(d);
        Audit.note("Sent proof of payment from the portal", "Payment document #" + d.getId() + " (" + business + ")",
                u.getPartyName() + "; amount " + d.getAmount() + "; date " + d.getDocDate() + "; ref " + d.getTransactionRef());
        String payment = rejected != null ? reopen(u, d, earlier, rejected, note)
                : u.getRole() == User.Role.CUSTOMER ? pendingPayment(u, d) : null;
        boolean auto = "AUTOMOBILE".equals(business);
        notifier.send(notifier.staffOf(auto ? List.of(User.Department.AUTOMOBILE, User.Department.AUTO_FINANCE) : List.of(User.Department.FINANCE), true), u.getUsername(),
                "Proof of payment from " + u.getPartyName(),
                com.empire.investments.ops.OpsReports.naira(d.getAmount()) + (d.getDocDate() == null ? "" : " paid " + d.getDocDate())
                        + (payment != null ? ". It is in Payments as " + payment + " (Pending): check the money arrived, then confirm it." : ". Please check and confirm it."),
                payment != null ? "/staff/sheet/?s=Payments" : (auto ? "/auto" : "/staff") + "/payment-documents/");
        return proofView(d);
    }

    /**
     * A customer's proof of payment goes into Payments by itself, Pending until Finance confirms the money arrived:
     * against their one open sale, typed as full payment, deposit + VAT, VAT, deposit or instalment from the amount.
     * With no open sale, or several, it waits in Payment documents for a person. Returns the payment's number, or null.
     */
    String pendingPayment(User u, PaymentDoc d) {
        try {
            Map<String, List<Map<String, Object>>> all = ops.computedAll();
            List<Map<String, Object>> open = new ArrayList<>();
            for (Map<String, Object> s : all.getOrDefault("Sales", List.of())) {
                String st = text(s.get("status"));
                if (st.equalsIgnoreCase("Cancelled") || st.equalsIgnoreCase("Closed") || !u.hasNameFor(User.Role.CUSTOMER, text(s.get("customer")))) continue;
                if (com.empire.investments.ops.OpsCalculator.num(s, "balance_outstanding") <= 0) continue;
                open.add(s);
            }
            if (open.size() != 1) return null;
            Map<String, Object> sale = open.get(0);
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("date", (d.getDocDate() != null ? d.getDocDate() : LocalDate.now(LAGOS)).toString());
            v.put("sale_id", text(sale.get("sale_id")));
            v.put("payment_type", com.empire.investments.ops.PaymentKind.guess(sale, d.getAmount()));
            v.put("method", "Bank transfer");
            v.put("amount", d.getAmount());
            v.put("payment_status", "Pending");
            v.put("reported_at", LocalDateTime.now(LAGOS).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
            if (d.getTransactionRef() != null) v.put("reference_receipt_no", d.getTransactionRef());
            v.put("notes", "Sent by the customer from the portal with proof of payment (document #" + d.getId() + ")");
            String key = ops.systemCreate("Payments", v, u.getUsername());
            d.setLinkedSheet("Payments");
            d.setLinkedKey(key);
            d.setLinkedBy("app (customer portal)");
            d.setLinkedAt(LocalDateTime.now(LAGOS));
            repo.save(d);
            ops.afterSystemCreate("Payments", key, u.getUsername());
            Audit.note("Added a pending payment from a portal proof", "Payments " + key, "Document #" + d.getId() + "; " + v.get("payment_type") + " " + d.getAmount());
            return key;
        } catch (RuntimeException e) {
            // the proof is kept either way; Finance records it by hand from Payment documents
            return null;
        }
    }

    /** Links more proof to a rejected payment and puts it back to Pending with what the customer said; returns its key. */
    private String reopen(User u, PaymentDoc d, PaymentDoc earlier, Map<String, Object> pay, String note) {
        String key = earlier.getLinkedKey();
        d.setLinkedSheet("Payments");
        d.setLinkedKey(key);
        d.setLinkedBy("app (customer portal: more proof)");
        d.setLinkedAt(LocalDateTime.now(LAGOS));
        repo.save(d);
        String was = text(pay.get("status_reason"));
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("payment_status", "Pending");
        v.put("status_reason", cut("Customer sent more proof (document #" + d.getId() + ")" + (blank(note) == null ? "" : ": " + note.trim())
                + (was.isEmpty() ? "" : ". Rejected before: " + was), 500));
        v.put("confirmed_by", "");
        v.put("confirmed_at", "");
        Map<String, Object> before = new LinkedHashMap<>(pay);
        ops.systemUpdate("Payments", key, v, u.getUsername());
        Map<String, Object> now = new LinkedHashMap<>(pay);
        now.putAll(v);
        ops.workflowAfter("Payments", key, before, now, u.getUsername());
        Audit.note("Sent more proof for a rejected payment", "Payments " + key, "Document #" + d.getId() + "; back to Pending for Finance");
        return key;
    }

    /** What the customer sees: confirmed only once Finance has confirmed the payment it is linked to. */
    private Map<String, Object> paymentOf(PaymentDoc d) {
        if (!"Payments".equals(d.getLinkedSheet())) return null;
        return ops.computedAll().getOrDefault("Payments", List.of()).stream().filter(r -> d.getLinkedKey().equals(r.get("_key"))).findFirst().orElse(null);
    }

    private static String proofStatus(PaymentDoc d, Map<String, Object> pay) {
        if (d.getLinkedSheet() == null) return "Received, being checked";
        if (!"Payments".equals(d.getLinkedSheet())) return "Confirmed";
        String st = pay == null ? "" : text(pay.get("payment_status"));
        return st.equalsIgnoreCase("Confirmed") ? "Confirmed" : st.equalsIgnoreCase("Rejected") || st.equalsIgnoreCase("Reversed")
                ? "Not accepted" : "Received, being checked";
    }

    @Transactional
    public void withdrawProof(String username, Long id) {
        User u = payer(username);
        PaymentDoc d = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!PORTAL.equals(d.getOrigin()) || !u.getUsername().equals(d.getUploadedBy())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Map<String, Object> pay = paymentOf(d);
        boolean pendingByApp = pay != null && "Pending".equalsIgnoreCase(text(pay.get("payment_status")))
                && d.getLinkedBy() != null && d.getLinkedBy().startsWith("app");
        if (d.getLinkedSheet() != null && !pendingByApp)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This payment has been checked already; call us to change it");
        if (pendingByApp) {
            // the pending payment the app added from this proof is closed too (payments are never deleted)
            ops.systemUpdate("Payments", d.getLinkedKey(), Map.of("payment_status", "Rejected", "status_reason", "Withdrawn by the customer (document #" + d.getId() + ")"),
                    u.getUsername());
        }
        Audit.note("Withdrew proof of payment", "Payment document #" + d.getId(), d.getFileName() + "; " + d.getAmount());
        repo.delete(d);
    }

    public PaymentDoc proofFile(String username, Long id) {
        User u = payer(username);
        PaymentDoc d = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!PORTAL.equals(d.getOrigin()) || !u.getUsername().equals(d.getUploadedBy())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return d;
    }

    /** The sheet of payments Empire makes to this kind of portal user (marketers' commission), or null. */
    static String paidToSheet(User.Role r) {
        return r == User.Role.MARKETER ? "Referral_Payments" : r == User.Role.AUTO_MARKETER ? "Auto_Marketer_Payments" : null;
    }

    /** Proof of a payment Empire made to this marketer (the transfer receipt Finance attached to it). Their own payments only. */
    public PaymentDoc paidToMeProof(String username, String paymentNo) {
        User u = portal.portalUser(username);
        String sheet = paidToSheet(u.getRole());
        if (sheet == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This portal has no payments from Empire");
        String no = paymentNo == null ? "" : paymentNo.trim();
        boolean mine = ops.computedAll().getOrDefault(sheet, List.of()).stream().anyMatch(r ->
                no.equalsIgnoreCase(text(r.get("payment_no")))
                        && u.getPartyName() != null && u.getPartyName().trim().equalsIgnoreCase(text(r.get("marketer"))));
        if (!mine) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such payment to you");
        return repo.findByLinkedSheetAndLinkedKey(sheet, no).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No proof of payment attached yet"));
    }

    private static String text(Object v) {
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static String portalName(User.Role r) {
        return switch (r) {
            case CUSTOMER -> "customer";
            case AUTO_CUSTOMER -> "car buyer";
            case AUTO_CLIENT -> "car owner";
            case AUTO_VENDOR -> "fleet operator";
            default -> r.name().toLowerCase(Locale.ROOT);
        };
    }

    // ================================================================ expense claims (reimbursement)

    /** The businesses an employee can claim for: the ones they work in. */
    public Set<String> claimBusinesses(User u) {
        Set<String> out = new LinkedHashSet<>();
        if (access.isAdmin(u)) return new LinkedHashSet<>(List.of("SOLAR", "AUTOMOBILE", "COMPANY"));
        if (u.getRole() != User.Role.STAFF) return out;
        for (User.Department d : u.departments()) out.add(d.isAuto() ? "AUTOMOBILE" : "SOLAR");
        return out;
    }

    /** Admins and Finance approve and pay back claims; Automobile staff also do so for the Automobile business. Never your own. */
    boolean canReview(User u, PaymentDoc d) {
        if (u.getUsername().equals(d.getUploadedBy())) return false;
        if (access.isAdmin(u) || u.hasDepartment(User.Department.FINANCE)) return true;
        return "AUTOMOBILE".equals(d.getBusiness()) && u.hasAnyDepartment(User.Department.AUTOMOBILE, User.Department.AUTO_FINANCE);
    }

    private boolean reviewer(User u) {
        return access.isAdmin(u) || u.hasAnyDepartment(User.Department.FINANCE, User.Department.AUTOMOBILE, User.Department.AUTO_FINANCE);
    }

    private User staff(String username) {
        User u = ops.user(username);
        if (u.getRole() != User.Role.STAFF && !access.isAdmin(u)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return u;
    }

    public Map<String, Object> claims(String username) {
        User u = staff(username);
        List<Map<String, Object>> mine = new ArrayList<>(), review = new ArrayList<>();
        for (PaymentDoc d : repo.findByUploadedByAndOriginOrderByIdDesc(u.getUsername(), CLAIM)) mine.add(claimView(d, u));
        if (reviewer(u))
            for (PaymentDoc d : repo.findByOriginOrderByIdDesc(CLAIM)) if (canReview(u, d)) review.add(claimView(d, u));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mine", mine);
        out.put("review", review);
        out.put("waiting", review.stream().filter(m -> "SUBMITTED".equals(m.get("status")) || "APPROVED".equals(m.get("status"))).count());
        out.put("businesses", claimBusinesses(u));
        out.put("reviewer", reviewer(u));
        return out;
    }

    private Map<String, Object> claimView(PaymentDoc d, User viewer) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("employee", d.getUploadedBy());
        m.put("business", d.getBusiness());
        m.put("uploadedAt", d.getUploadedAt().toString());
        m.put("date", d.getDocDate() == null ? null : d.getDocDate().toString());
        m.put("amount", d.getAmount());
        m.put("vendor", d.getParty());
        m.put("reference", d.getTransactionRef());
        m.put("description", d.getNotes());
        m.put("fileName", d.getFileName());
        m.put("status", d.getClaimStatus());
        m.put("decidedBy", d.getDecidedBy());
        m.put("decidedAt", d.getDecidedAt() == null ? null : d.getDecidedAt().toString());
        m.put("decisionNote", d.getDecisionNote());
        m.put("paidRef", d.getPaidRef());
        m.put("paidOn", d.getPaidOn() == null ? null : d.getPaidOn().toString());
        m.put("linkedSheet", d.getLinkedSheet());
        m.put("linkedKey", d.getLinkedKey());
        m.put("canReview", canReview(viewer, d));
        return m;
    }

    @Transactional
    public Map<String, Object> claim(String username, MultipartFile file, String business, String amount, String date,
                                     String vendor, String description, String reference) throws IOException {
        User u = staff(username);
        Set<String> allowed = claimBusinesses(u);
        if (allowed.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account has no department yet");
        String b = blank(business) == null ? allowed.iterator().next() : business.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(b)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not work in " + b);
        if (blank(description) == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say what you bought and why");
        PaymentDocService.Stored st = docs.store(u.getUsername(), b, file, CLAIM);
        PaymentDoc d = st.doc();
        d.setDirection("OUT");
        d.setClaimStatus("SUBMITTED");
        typedIn(d, amount, date, reference);
        if (blank(vendor) != null) d.setParty(cut(vendor.trim(), 150));
        d.setNotes(cut(description.trim(), 500));
        if (d.getAmount() == null || d.getAmount() <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type the amount you paid");
        repo.save(d);
        Audit.note("Submitted an expense claim", "Expense claim #" + d.getId() + " (" + b + ")",
                u.getUsername() + "; " + d.getAmount() + "; " + d.getParty() + "; " + d.getNotes());
        boolean autoClaim = "AUTOMOBILE".equals(b);
        notifier.send(notifier.staffOf(autoClaim ? List.of(User.Department.FINANCE, User.Department.AUTOMOBILE, User.Department.AUTO_FINANCE) : List.of(User.Department.FINANCE), true),
                u.getUsername(), "Expense claim from " + u.getUsername(),
                com.empire.investments.ops.OpsReports.naira(d.getAmount()) + ": " + d.getNotes(), (autoClaim ? "/auto" : "/staff") + "/claims/");
        return claimView(d, u);
    }

    /** Body: {action: approve | reject | paid, note, paidRef, paidOn}. */
    @Transactional
    public Map<String, Object> decide(String username, Long id, Map<String, Object> body) {
        User u = staff(username);
        PaymentDoc d = claimDoc(id);
        if (!canReview(u, d))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, u.getUsername().equals(d.getUploadedBy())
                    ? "Someone else must approve your own claim" : "Finance or an admin approves claims");
        String action = String.valueOf(body.get("action")).toLowerCase(Locale.ROOT);
        String note = cut(blank(body.get("note")), 300);
        String was = d.getClaimStatus();
        switch (action) {
            case "approve" -> {
                if (!"SUBMITTED".equals(was) && !"REJECTED".equals(was))
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "This claim is already " + was.toLowerCase(Locale.ROOT));
                d.setClaimStatus("APPROVED");
            }
            case "reject" -> {
                if ("PAID".equals(was)) throw new ResponseStatusException(HttpStatus.CONFLICT, "This claim is already paid");
                if (note == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say why, so the employee knows");
                d.setClaimStatus("REJECTED");
            }
            case "paid" -> {
                if (!"APPROVED".equals(was)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Approve the claim first");
                String on = blank(body.get("paidOn"));
                try { d.setPaidOn(on == null ? LocalDate.now(LAGOS) : LocalDate.parse(on.substring(0, Math.min(10, on.length())))); }
                catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the date as YYYY-MM-DD"); }
                d.setPaidRef(cut(blank(body.get("paidRef")), 80));
                d.setClaimStatus("PAID");
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Approve, reject or mark paid");
        }
        if (note != null) d.setDecisionNote(note);
        d.setDecidedBy(u.getUsername());
        d.setDecidedAt(LocalDateTime.now(LAGOS));
        repo.save(d);
        Audit.note(switch (action) { case "approve" -> "Approved an expense claim"; case "reject" -> "Rejected an expense claim"; default -> "Paid back an expense claim"; },
                "Expense claim #" + d.getId() + " (" + d.getUploadedBy() + ")",
                was + " -> " + d.getClaimStatus() + "; " + d.getAmount() + (note == null ? "" : "; " + note)
                        + ("PAID".equals(d.getClaimStatus()) ? "; paid " + d.getPaidOn() + (d.getPaidRef() == null ? "" : " ref " + d.getPaidRef()) : ""));
        String amount = com.empire.investments.ops.OpsReports.naira(d.getAmount());
        notifier.send(List.of(d.getUploadedBy()), u.getUsername(),
                switch (d.getClaimStatus()) { case "APPROVED" -> "Expense claim approved"; case "REJECTED" -> "Expense claim not approved"; default -> "Expense claim paid back"; },
                amount + (note == null ? "" : ". " + note), ("AUTOMOBILE".equals(d.getBusiness()) ? "/auto" : "/staff") + "/claims/");
        return claimView(d, u);
    }

    @Transactional
    public void withdrawClaim(String username, Long id) {
        User u = staff(username);
        PaymentDoc d = claimDoc(id);
        if (u.getRole() == User.Role.SUPER_ADMIN) { // a super admin may delete any claim, whatever its status
            Audit.note("Deleted an expense claim", "Expense claim #" + d.getId(),
                    d.getClaimStatus() + "; by " + d.getUploadedBy() + "; " + d.getAmount() + "; " + d.getNotes());
            repo.delete(d);
            return;
        }
        if (!u.getUsername().equals(d.getUploadedBy())) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (!"SUBMITTED".equals(d.getClaimStatus()) && !"REJECTED".equals(d.getClaimStatus()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An approved claim cannot be withdrawn; ask Finance");
        Audit.note("Withdrew an expense claim", "Expense claim #" + d.getId(), d.getAmount() + "; " + d.getNotes());
        repo.delete(d);
    }

    public PaymentDoc claimFile(String username, Long id) {
        User u = staff(username);
        PaymentDoc d = claimDoc(id);
        if (!u.getUsername().equals(d.getUploadedBy()) && !canReview(u, d)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return d;
    }

    private PaymentDoc claimDoc(Long id) {
        PaymentDoc d = repo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!CLAIM.equals(d.getOrigin())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return d;
    }

    // ================================================================ helpers

    /** What the sender typed wins over what was read from a PDF. */
    private static void typedIn(PaymentDoc d, String amount, String date, String reference) {
        String a = blank(amount);
        if (a != null) {
            try { d.setAmount(Double.parseDouble(a.replace(",", "").replace("₦", "").trim())); }
            catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The amount must be a number"); }
        }
        String t = blank(date);
        if (t != null) {
            try { d.setDocDate(LocalDate.parse(t.substring(0, Math.min(10, t.length())))); }
            catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the date as YYYY-MM-DD"); }
        }
        if (d.getDocDate() == null) d.setDocDate(LocalDate.now(LAGOS));
        String r = blank(reference);
        if (r != null) d.setTransactionRef(cut(r, 80));
    }

    private static String join(String a, String b) { return b == null ? a : a + ": " + b; }

    private static String blank(Object o) {
        if (o == null) return null;
        String v = String.valueOf(o).trim();
        return v.isEmpty() || v.equals("null") ? null : v;
    }

    private static String cut(String v, int n) { return v == null ? null : v.length() > n ? v.substring(0, n) : v; }
}
