package com.empire.investments.bankcharges;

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

/** Bank charges: the app's monthly estimate, the bank statement Accounts submits, and the difference. */
@RestController
@RequestMapping("/api/bank-charges")
public class BankChargesController {

    private final BankChargeService service;
    private final OpsService ops;

    public BankChargesController(BankChargeService service, OpsService ops) {
        this.service = service;
        this.ops = ops;
    }

    @GetMapping
    public Map<String, Object> months(@AuthenticationPrincipal UserDetails p) {
        return service.months(ops.user(p.getUsername()));
    }

    /** Charge any new transfers now (the app also does this every hour). */
    @PostMapping("/refresh")
    public Map<String, Object> refresh(@AuthenticationPrincipal UserDetails p) {
        service.months(ops.user(p.getUsername())); // access check
        return service.sync();
    }

    @GetMapping("/{month}/transfers")
    public List<Map<String, Object>> transfers(@PathVariable String month, @AuthenticationPrincipal UserDetails p) {
        return service.transfersOf(ops.user(p.getUsername()), month);
    }

    @PostMapping(value = "/{month}/statement", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> submit(@PathVariable String month, @RequestParam(value = "file", required = false) MultipartFile file,
                                      @RequestParam(required = false) Double fees, @RequestParam(required = false) Double vat,
                                      @RequestParam(required = false) Double stamp, @RequestParam(required = false) Double levy,
                                      @RequestParam(required = false) String notes, @AuthenticationPrincipal UserDetails p) throws IOException {
        return service.submit(ops.user(p.getUsername()), month, file, fees, vat, stamp, levy, notes);
    }

    @GetMapping("/{month}/statement/file")
    public ResponseEntity<byte[]> file(@PathVariable String month, @AuthenticationPrincipal UserDetails p) throws IOException {
        BankStatement st = service.file(ops.user(p.getUsername()), month);
        MediaType type;
        try { type = MediaType.parseMediaType(st.getContentType()); } catch (Exception e) { type = MediaType.APPLICATION_OCTET_STREAM; }
        return ResponseEntity.ok().contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(st.getFileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(service.bytes(st));
    }
}
