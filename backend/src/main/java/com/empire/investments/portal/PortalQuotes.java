package com.empire.investments.portal;

import com.empire.investments.audit.Audit;
import com.empire.investments.docview.DocLink;
import com.empire.investments.docview.DocLinkRepository;
import com.empire.investments.model.User;
import com.empire.investments.notify.Notifier;
import com.empire.investments.ops.OpsService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Solar quotations in the customer's portal: once a quote is sent they see it, open the PDF and accept or reject it.
 * Accepting does what accepting does in the Quotations tab (the sale and its invoice are made); Sales and Finance are
 * told either way. A Draft quote is never shown, and an expired one cannot be accepted (they ask for a new one).
 */
@RestController
public class PortalQuotes {

    private static final ZoneId LAGOS = ZoneId.of("Africa/Lagos");
    private final OpsService ops;
    private final Notifier notifier;
    private final DocLinkRepository links;
    private final SalesAgreement agreement;

    public PortalQuotes(OpsService ops, Notifier notifier, DocLinkRepository links, SalesAgreement agreement) {
        this.ops = ops;
        this.notifier = notifier;
        this.links = links;
        this.agreement = agreement;
    }

    static String s(Map<String, Object> r, String k) {
        Object v = r == null ? null : r.get(k);
        return v == null ? "" : String.valueOf(v).trim();
    }

    /** The signed-in solar customer (a portal login with the Customer role). */
    private User customer(String username) {
        User u = ops.user(username);
        if (u == null || !u.isActive() || !u.portalRoles().contains(User.Role.CUSTOMER))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only for customers");
        return u;
    }

    private List<Map<String, Object>> theirs(User u) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> q : ops.computedAll().getOrDefault("Quotations", List.of())) {
            String st = s(q, "status");
            if (st.isEmpty() || "Draft".equalsIgnoreCase(st)) continue;
            if (u.hasNameFor(User.Role.CUSTOMER, s(q, "customer"))) out.add(q);
        }
        out.sort(Comparator.comparing((Map<String, Object> q) -> s(q, "quote_date")).reversed());
        return out;
    }

    @GetMapping("/api/portal/quotes")
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserDetails p) {
        User u = customer(p.getUsername());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> q : theirs(u)) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (String k : List.of("quote_no", "quote_date", "package", "sale_type", "status", "valid_until", "validity", "subtotal_excl_vat", "vat", "total_incl_vat"))
                m.put(k, q.get(k));
            // the PDF they were sent (the latest view link), to read before deciding
            links.findBySheetAndRecordKey("Quotations", s(q, "_key")).stream().max(Comparator.comparing(DocLink::getCreatedAt))
                    .ifPresent(d -> m.put("view", "/view/?t=" + d.getToken()));
            m.put("agreements", SalesAgreement.list(q));
            m.put("agreement_accepted", SalesAgreement.acceptedLine(q));
            out.add(m);
        }
        return out;
    }

    private Map<String, Object> theirQuote(User u, String no) {
        return theirs(u).stream().filter(x -> no.trim().equalsIgnoreCase(s(x, "quote_no"))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quotation not found"));
    }

    /** The agreements that go with one of their quotations, to read before accepting (each as a PDF). */
    @GetMapping("/api/portal/quotes/{no}/agreements/{kind}.pdf")
    public ResponseEntity<byte[]> agreementPdf(@PathVariable String no, @PathVariable String kind, @AuthenticationPrincipal UserDetails p) {
        Map<String, Object> q = theirQuote(customer(p.getUsername()), no);
        SalesAgreement.Kind k = kindOf(q, kind);
        return pdfResponse(agreement.pdf(q, k, SalesAgreement.acceptedLine(q)), SalesAgreement.fileName(q, k, "pdf"));
    }

    /** One of the agreements that go with this quotation (and no other). */
    static SalesAgreement.Kind kindOf(Map<String, Object> q, String kind) {
        try {
            SalesAgreement.Kind k = SalesAgreement.Kind.of(kind);
            if (SalesAgreement.kinds(q).contains(k)) return k;
        } catch (IllegalArgumentException ignored) { }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That agreement does not go with this quotation");
    }

    static ResponseEntity<byte[]> pdfResponse(byte[] pdf, String fileName) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(fileName).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(pdf);
    }

    public record Decision(String decision, String note) {}

    @PostMapping("/api/portal/quotes/{no}/decision")
    public Map<String, Object> decide(@PathVariable String no, @RequestBody Decision body, @AuthenticationPrincipal UserDetails p) {
        User u = customer(p.getUsername());
        String want = body == null || body.decision() == null ? "" : body.decision().trim();
        if (!want.equals("Accepted") && !want.equals("Rejected")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose accept or reject");
        Map<String, Object> q = theirQuote(u, no);
        String st = s(q, "status");
        if (!"Sent".equalsIgnoreCase(st)) throw new ResponseStatusException(HttpStatus.CONFLICT, "This quotation is already " + st.toLowerCase(Locale.ROOT));
        if (want.equals("Accepted") && "Expired".equalsIgnoreCase(s(q, "validity")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This quotation has expired. Please ask us for a new one: prices may have changed.");
        String note = body.note() == null ? "" : body.note().trim();
        if (note.length() > 500) note = note.substring(0, 500);
        if (want.equals("Rejected") && note.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please tell us why, so we can help");
        String key = s(q, "_key"), who = u.getFullName() == null || u.getFullName().isBlank() ? u.getUsername() : u.getFullName();
        Map<String, Object> before = new LinkedHashMap<>(q);
        Map<String, Object> set = new LinkedHashMap<>();
        set.put("status", want);
        String line = LocalDate.now(LAGOS) + ": " + (want.equals("Accepted") ? "accepted" : "rejected") + " by the customer in the portal" + (note.isEmpty() ? "" : " (" + note + ")");
        // accepting the quotation accepts its agreement (cash: Sales Agreement clause 15; financed: the finance agreement): when, and which portal account
        String agreed = want.equals("Accepted") ? SalesAgreement.acceptance(q, u, LocalDateTime.now(LAGOS)) : "";
        if (!agreed.isEmpty()) line = line + "\n" + agreed;
        set.put("notes", s(q, "notes").isEmpty() ? line : s(q, "notes") + "\n" + line);
        ops.systemUpdate("Quotations", key, set, u.getUsername());
        Map<String, Object> now = new LinkedHashMap<>(q);
        now.putAll(set);
        ops.workflowAfter("Quotations", key, before, now, u.getUsername());  // accepted: the sale and its invoice are made
        if (!agreed.isEmpty()) agreement.file(now, agreed, u);   // the accepted copy, on the Contracts register (Green Energy)
        Audit.note(want.equals("Accepted") ? "Customer accepted a quotation" : "Customer rejected a quotation", "Quotations " + key, who + (note.isEmpty() ? "" : ": " + note));
        Set<String> staff = new LinkedHashSet<>(notifier.staffOf(List.of(User.Department.SALES, User.Department.FINANCE), true));
        notifier.send(staff, u.getUsername(), (want.equals("Accepted") ? "Quote " + key + " accepted by " : "Quote " + key + " rejected by ") + s(q, "customer"),
                want.equals("Accepted") ? "Accepted in the customer portal. The sale and invoice are made: take the deposit and plan the installation."
                        : "Rejected in the customer portal: " + note + ". Call them to see what would work.",
                "/staff/sheet/?s=Quotations&k=" + key);
        return Map.of("quote_no", key, "status", want);
    }
}
