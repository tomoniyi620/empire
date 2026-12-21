package com.empire.investments.bankcharges;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BankChargeEntryRepository extends JpaRepository<BankChargeEntry, Long> {
    List<BankChargeEntry> findByMonthOrderByTxDateAscIdAsc(String month);
    List<BankChargeEntry> findBySourceSheetAndSourceKeyAndPart(String sourceSheet, String sourceKey, String part);
    boolean existsBySourceSheetAndSourceKeyAndPart(String sourceSheet, String sourceKey, String part);
}
