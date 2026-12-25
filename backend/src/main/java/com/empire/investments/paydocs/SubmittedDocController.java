package com.empire.investments.paydocs;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Proof of payment from the portals, and employees' expense claims. */
@RestController
public class SubmittedDocController {

    private final SubmittedDocService service;
    private final PaymentDocService docs;

    public SubmittedDocController(SubmittedDocService service, PaymentDocService docs) {
        this.service = service;
        this.docs = docs;
    }

    // ---------------------------------------------------------------- portal: proof of payment

    @GetMapping("/api/portal/payment-proofs")
    public Map<String, Object> proofs(@AuthenticationPrincipal UserDetails p) {
        return service.myProofs(p.getUsername());
    }

    @PostMapping(value = "/api/portal/payment-proofs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> sendProof(@RequestParam("file") MultipartFile file, @RequestParam(required = false) String amount,
                                         @RequestParam(required = false) String date, @RequestParam(required = false) String reference,
                                         @RequestParam(required = false) String note, @RequestParam(required = false) Long forProof,
                                         @AuthenticationPrincipal UserDetails p) throws IOException {
        return service.sendProof(p.getUsername(), file, amount, date, reference, note, forProof);
    }

    @DeleteMapping("/api/portal/payment-proofs/{id}")
    public ResponseEntity<Void> withdrawProof(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        service.withdrawProof(p.getUsername(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/portal/payment-proofs/{id}/file")
    public ResponseEntity<byte[]> proofFile(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) throws IOException {
        return send(service.proofFile(p.getUsername(), id));
    }

    @GetMapping("/api/portal/paid-to-me/{paymentNo}/proof")
    public ResponseEntity<byte[]> paidToMeProof(@PathVariable String paymentNo, @AuthenticationPrincipal UserDetails p) throws IOException {
        return send(service.paidToMeProof(p.getUsername(), paymentNo));
    }

    // ---------------------------------------------------------------- staff: expense claims

    @GetMapping("/api/claims")
    public Map<String, Object> claims(@AuthenticationPrincipal UserDetails p) {
        return service.claims(p.getUsername());
    }

    @PostMapping(value = "/api/claims", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> claim(@RequestParam("file") MultipartFile file, @RequestParam(required = false) String business,
                                     @RequestParam(required = false) String amount, @RequestParam(required = false) String date,
                                     @RequestParam(required = false) String vendor, @RequestParam(required = false) String description,
                                     @RequestParam(required = false) String reference, @AuthenticationPrincipal UserDetails p) throws IOException {
        return service.claim(p.getUsername(), file, business, amount, date, vendor, description, reference);
    }

    @PostMapping("/api/claims/{id}/decision")
    public Map<String, Object> decide(@PathVariable Long id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.decide(p.getUsername(), id, body);
    }

    @DeleteMapping("/api/claims/{id}")
    public ResponseEntity<Void> withdrawClaim(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        service.withdrawClaim(p.getUsername(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/claims/{id}/file")
    public ResponseEntity<byte[]> claimFile(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) throws IOException {
        return send(service.claimFile(p.getUsername(), id));
    }

    private ResponseEntity<byte[]> send(PaymentDoc d) throws IOException {
        MediaType type;
        try { type = MediaType.parseMediaType(d.getContentType() == null ? "application/octet-stream" : d.getContentType()); }
        catch (Exception e) { type = MediaType.APPLICATION_OCTET_STREAM; }
        String name = d.getFileName() == null ? "document" : d.getFileName();
        return ResponseEntity.ok().contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(name, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(docs.bytes(d));
    }
}
