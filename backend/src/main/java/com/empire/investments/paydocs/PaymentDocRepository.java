package com.empire.investments.paydocs;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentDocRepository extends JpaRepository<PaymentDoc, Long> {
    List<PaymentDoc> findByBusinessInOrderByDocDateDescIdDesc(Collection<String> businesses);
    Optional<PaymentDoc> findFirstBySha256(String sha256);
    List<PaymentDoc> findByTransactionRefIgnoreCase(String ref);
    List<PaymentDoc> findByLinkedSheetNotNull();
    List<PaymentDoc> findByLinkedSheetAndLinkedKey(String linkedSheet, String linkedKey);
    List<PaymentDoc> findByUploadedByAndOriginOrderByIdDesc(String uploadedBy, String origin);
    List<PaymentDoc> findByOriginOrderByIdDesc(String origin);
    List<PaymentDoc> findByUploadedBy(String uploadedBy);
}
