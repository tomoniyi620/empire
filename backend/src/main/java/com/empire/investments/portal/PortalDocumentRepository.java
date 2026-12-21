package com.empire.investments.portal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PortalDocumentRepository extends JpaRepository<PortalDocument, Long> {
    List<PortalDocument> findByOwnerUsernameOrderByCreatedAtDesc(String owner);

    List<PortalDocument> findBySubmissionIdOrderByCreatedAtAsc(Long submissionId);
}
