package com.empire.investments.ops;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;

public interface FleetReminderRepository extends JpaRepository<FleetReminder, Long> {
    boolean existsByFleetCarIdAndDueDate(String fleetCarId, LocalDate dueDate);
}
