package com.empire.investments.repository;

import com.empire.investments.model.Invoice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InvoiceRepository extends JpaRepository<Invoice, Long> {
    List<Invoice> findAllByOrderByCreatedAtDesc();
    Optional<Invoice> findByPublicToken(String publicToken);
}
