package com.empire.investments.ops;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DueReminderRepository extends JpaRepository<DueReminder, Long> {
    boolean existsByReminderKey(String reminderKey);
}
