package com.empire.investments.docview;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DocLinkRepository extends JpaRepository<DocLink, Long> {
    Optional<DocLink> findByToken(String token);
    List<DocLink> findBySheetAndRecordKey(String sheet, String recordKey);
}
