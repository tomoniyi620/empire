package com.empire.investments.recorddocs;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RecordDocRepository extends JpaRepository<RecordDoc, Long> {
    List<RecordDoc> findBySheetAndRecordKeyOrderByUploadedAtAsc(String sheet, String recordKey);
}
