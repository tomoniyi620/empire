package com.empire.investments.controller;

import com.empire.investments.dto.InvoiceDto;
import com.empire.investments.model.Invoice;
import com.empire.investments.service.InvoicePdfService;
import com.empire.investments.service.InvoiceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class InvoiceController {

    private final InvoiceService invoiceService;
    private final InvoicePdfService pdfService;

    // Admin
    @GetMapping("/api/admin/invoices")
    public ResponseEntity<List<Invoice>> getAll() {
        return ResponseEntity.ok(invoiceService.getAll());
    }

    @GetMapping("/api/admin/invoices/{id}")
    public ResponseEntity<Invoice> getOne(@PathVariable Long id) {
        return ResponseEntity.ok(invoiceService.getById(id));
    }

    @PostMapping("/api/admin/invoices")
    public ResponseEntity<Invoice> create(@Valid @RequestBody InvoiceDto dto,
                                          @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(invoiceService.create(dto, user.getUsername()));
    }

    @PutMapping("/api/admin/invoices/{id}")
    public ResponseEntity<Invoice> update(@PathVariable Long id, @Valid @RequestBody InvoiceDto dto) {
        return ResponseEntity.ok(invoiceService.update(id, dto));
    }

    @PostMapping("/api/admin/invoices/{id}/regenerate-link")
    public ResponseEntity<Invoice> regenerateLink(@PathVariable Long id) {
        return ResponseEntity.ok(invoiceService.regenerateToken(id));
    }

    @DeleteMapping("/api/admin/invoices/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        invoiceService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/admin/invoices/{id}/pdf")
    public ResponseEntity<byte[]> adminPdf(@PathVariable Long id) {
        return pdf(invoiceService.getById(id), true);
    }

    // Public viewer (token-based)
    @GetMapping("/api/invoices/public/{token}")
    public ResponseEntity<Invoice> getPublic(@PathVariable String token) {
        return ResponseEntity.ok(invoiceService.getByPublicToken(token));
    }

    @GetMapping("/api/invoices/public/{token}/pdf")
    public ResponseEntity<byte[]> publicPdf(@PathVariable String token,
                                            @RequestParam(defaultValue = "false") boolean download) {
        return pdf(invoiceService.getByPublicToken(token), download);
    }

    private ResponseEntity<byte[]> pdf(Invoice invoice, boolean attachment) {
        ContentDisposition cd = (attachment ? ContentDisposition.attachment() : ContentDisposition.inline())
                .filename(invoice.getInvoiceNumber() + ".pdf").build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(pdfService.generate(invoice));
    }
}
