package com.empire.investments.portal;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsService;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Staff who can see quotations: the agreements that go with a quotation, as the customer reads them (PDF) or as kept (Word). */
@RestController
@RequestMapping("/api/agreements/quotes")
public class AgreementController {

    private final OpsService ops;
    private final OpsAccess access;
    private final SalesAgreement agreement;

    public AgreementController(OpsService ops, OpsAccess access, SalesAgreement agreement) {
        this.ops = ops;
        this.access = access;
        this.agreement = agreement;
    }

    private Map<String, Object> quote(UserDetails p, String no) {
        User u = ops.user(p.getUsername());
        if (u == null || !access.canView(u, "Quotations")) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot see quotations");
        return ops.computedAll().getOrDefault("Quotations", List.of()).stream()
                .filter(q -> no.trim().equalsIgnoreCase(SalesAgreement.s(q, "quote_no"))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Quotation not found"));
    }

    @GetMapping("/{no}")
    public List<Map<String, Object>> list(@PathVariable String no, @AuthenticationPrincipal UserDetails p) {
        return SalesAgreement.list(quote(p, no));
    }

    @GetMapping("/{no}/{kind}.pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String no, @PathVariable String kind, @AuthenticationPrincipal UserDetails p) {
        Map<String, Object> q = quote(p, no);
        SalesAgreement.Kind k = PortalQuotes.kindOf(q, kind);
        return PortalQuotes.pdfResponse(agreement.pdf(q, k, SalesAgreement.acceptedLine(q)), SalesAgreement.fileName(q, k, "pdf"));
    }

    @GetMapping("/{no}/{kind}.docx")
    public ResponseEntity<byte[]> word(@PathVariable String no, @PathVariable String kind, @AuthenticationPrincipal UserDetails p) throws IOException {
        Map<String, Object> q = quote(p, no);
        SalesAgreement.Kind k = PortalQuotes.kindOf(q, kind);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(SalesAgreement.DOCX))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(SalesAgreement.fileName(q, k, "docx")).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(agreement.docx(q, k, SalesAgreement.acceptedLine(q)));
    }
}
