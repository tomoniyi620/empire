package com.empire.investments.paydocs;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsService;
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
import java.util.List;
import java.util.Map;

/** Payment documents (receipts and transfer slips): upload, sort, match to payment records, download. */
@RestController
@RequestMapping("/api/payment-docs")
public class PaymentDocController {

    private final PaymentDocService service;
    private final OpsService ops;

    public PaymentDocController(PaymentDocService service, OpsService ops) {
        this.service = service;
        this.ops = ops;
    }

    private User user(UserDetails p) {
        return ops.user(p.getUsername());
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String business, @RequestParam(required = false) String month,
                                    @RequestParam(required = false) String direction, @RequestParam(required = false) String status,
                                    @RequestParam(required = false) String q, @AuthenticationPrincipal UserDetails p) {
        return service.list(user(p), business, month, direction, status, q);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(@RequestParam("file") MultipartFile file, @RequestParam String business,
                                      @AuthenticationPrincipal UserDetails p) throws IOException {
        return service.upload(user(p), business, file);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable Long id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        return service.update(user(p), id, body);
    }

    @GetMapping("/{id}/suggestions")
    public List<Map<String, Object>> suggestions(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        return service.suggestions(user(p), id);
    }

    /** Body: {sheet, key, fill} — fill: copy the receipt's reference and date into the record where those are blank. */
    @PostMapping("/{id}/link")
    public Map<String, Object> link(@PathVariable Long id, @RequestBody Map<String, Object> body, @AuthenticationPrincipal UserDetails p) {
        Object fill = body.get("fill");
        return service.link(user(p), id, String.valueOf(body.get("sheet")), String.valueOf(body.get("key")),
                fill == null || Boolean.parseBoolean(String.valueOf(fill)));
    }

    /** The proof of payment linked to one record, or {} when there is none. */
    /** The customer payment to record from this document, filled in. */
    @GetMapping("/{id}/new-payment")
    public Map<String, Object> newPayment(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        return service.newPayment(user(p), id);
    }

    /** Links every unmatched document that has one sure payment record. */
    @PostMapping("/auto-match")
    public Map<String, Object> autoMatch(@RequestParam(required = false) String business, @AuthenticationPrincipal UserDetails p) {
        return service.autoMatch(user(p), business);
    }

    @GetMapping("/for")
    public Map<String, Object> forRecord(@RequestParam String sheet, @RequestParam String key, @AuthenticationPrincipal UserDetails p) {
        return service.forRecord(user(p), sheet, key);
    }

    @PostMapping("/{id}/unlink")
    public Map<String, Object> unlink(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        return service.unlink(user(p), id);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal UserDetails p) {
        service.delete(user(p), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean download,
                                       @AuthenticationPrincipal UserDetails p) throws IOException {
        PaymentDoc d = service.file(user(p), id);
        MediaType type;
        try { type = MediaType.parseMediaType(d.getContentType() == null ? "application/octet-stream" : d.getContentType()); }
        catch (Exception e) { type = MediaType.APPLICATION_OCTET_STREAM; }
        String name = d.getFileName() == null ? "document" : d.getFileName();
        return ResponseEntity.ok().contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                        .filename(name, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(service.bytes(d));
    }

    @GetMapping("/missing")
    public List<Map<String, Object>> missing(@RequestParam String month, @RequestParam(required = false) String business,
                                             @AuthenticationPrincipal UserDetails p) {
        return service.missing(user(p), month, business);
    }

    @GetMapping("/zip")
    public ResponseEntity<byte[]> zip(@RequestParam String month, @RequestParam(required = false) String business,
                                      @AuthenticationPrincipal UserDetails p) throws IOException {
        byte[] z = service.zip(user(p), month, business);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("payment-documents-" + month + ".zip").build().toString())
                .body(z);
    }
}
