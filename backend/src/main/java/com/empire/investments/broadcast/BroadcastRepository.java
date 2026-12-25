package com.empire.investments.broadcast;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface BroadcastRepository extends JpaRepository<Broadcast, Long> {
    List<Broadcast> findAllByOrderByCreatedAtDesc();

    List<Broadcast> findByHolidayId(Long holidayId);

    List<Broadcast> findByStatusAndSendOnLessThanEqual(String status, LocalDate date);

    List<Broadcast> findByStatusAndShowUntilGreaterThanEqualOrderBySentAtDesc(String status, LocalDate date);
}
