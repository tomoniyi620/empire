package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class WarrantyStageTest {
    @Test
    void remindsAtAlertDays30And7DaysAndOnTheDay() {
        LocalDate t = LocalDate.of(2027, 1, 10);
        assertEquals("60", DueReminderJob.warrantyStage(t.plusDays(60), t, 60));
        assertEquals("60", DueReminderJob.warrantyStage(t.plusDays(58), t, 60)); // server was off for two days
        assertNull(DueReminderJob.warrantyStage(t.plusDays(45), t, 60));
        assertEquals("30", DueReminderJob.warrantyStage(t.plusDays(30), t, 60));
        assertEquals("7", DueReminderJob.warrantyStage(t.plusDays(7), t, 60));
        assertEquals("ends", DueReminderJob.warrantyStage(t, t, 60));
        assertNull(DueReminderJob.warrantyStage(t.minusDays(5), t, 60));
    }
}
