package com.empire.investments.notify;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface VapidKeyRepository extends JpaRepository<VapidKey, Long> {
    Optional<VapidKey> findFirstByOrderByIdAsc();
}
