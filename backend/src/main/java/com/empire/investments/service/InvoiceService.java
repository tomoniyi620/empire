package com.empire.investments.service;

import com.empire.investments.dto.InvoiceDto;
import com.empire.investments.model.Invoice;
import com.empire.investments.model.InvoiceLineItem;
import com.empire.investments.model.User;
import com.empire.investments.repository.InvoiceRepository;
import com.empire.investments.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

@Service
@RequiredArgsConstructor
public class InvoiceService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final InvoiceRepository invoiceRepository;
    private final UserRepository userRepository;

    public List<Invoice> getAll() {
        return invoiceRepository.findAllByOrderByCreatedAtDesc();
    }

    public Invoice getById(Long id) {
        return invoiceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice not found"));
    }

    public Invoice getByPublicToken(String token) {
        return invoiceRepository.findByPublicToken(token)
                .filter(inv -> inv.getStatus() != Invoice.Status.DRAFT)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice not found"));
    }

    @Transactional
    public Invoice create(InvoiceDto dto, String username) {
        User user = userRepository.findByUsername(username).orElseThrow();
        Invoice invoice = mapFromDto(dto, new Invoice());
        invoice.setCreatedBy(user.getId());
        invoice.setPublicToken(newToken());
        Invoice saved = invoiceRepository.save(invoice);
        saved.setInvoiceNumber(String.format("INV-%d-%04d", saved.getIssueDate().getYear(), saved.getId()));
        return invoiceRepository.save(saved);
    }

    @Transactional
    public Invoice update(Long id, InvoiceDto dto) {
        return invoiceRepository.save(mapFromDto(dto, getById(id)));
    }

    @Transactional
    public Invoice regenerateToken(Long id) {
        Invoice invoice = getById(id);
        invoice.setPublicToken(newToken());
        return invoiceRepository.save(invoice);
    }

    @Transactional
    public void delete(Long id) {
        invoiceRepository.delete(getById(id));
    }

    private static String newToken() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private Invoice mapFromDto(InvoiceDto dto, Invoice invoice) {
        invoice.setClientName(dto.getClientName());
        invoice.setClientEmail(dto.getClientEmail());
        invoice.setClientAddress(dto.getClientAddress());
        invoice.setIssueDate(dto.getIssueDate());
        invoice.setDueDate(dto.getDueDate());
        if (dto.getStatus() != null) invoice.setStatus(dto.getStatus());
        if (dto.getCurrency() != null) invoice.setCurrency(dto.getCurrency());
        invoice.setTaxRate(dto.getTaxRate() != null ? dto.getTaxRate() : BigDecimal.ZERO);
        invoice.setNotes(dto.getNotes());
        invoice.getItems().clear();
        for (InvoiceDto.LineItem li : dto.getItems()) {
            InvoiceLineItem item = new InvoiceLineItem();
            item.setDescription(li.getDescription());
            item.setQuantity(li.getQuantity());
            item.setUnitPrice(li.getUnitPrice());
            invoice.getItems().add(item);
        }
        return invoice;
    }
}
