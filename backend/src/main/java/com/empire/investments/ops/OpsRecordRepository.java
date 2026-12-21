package com.empire.investments.ops;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OpsRecordRepository extends JpaRepository<OpsRecord, Long> {

    List<OpsRecord> findBySheetOrderByRowNoAsc(String sheet);

    Optional<OpsRecord> findBySheetAndRecordKey(String sheet, String recordKey);

    long countBySheet(String sheet);

    @Query("select coalesce(max(r.rowNo), 0) from OpsRecord r where r.sheet = :sheet")
    int maxRowNo(@Param("sheet") String sheet);
}
