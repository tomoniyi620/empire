package com.empire.investments.bankcharges;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BankStatementRepository extends JpaRepository<BankStatement, Long> {
    Optional<BankStatement> findByMonth(String month);
}
