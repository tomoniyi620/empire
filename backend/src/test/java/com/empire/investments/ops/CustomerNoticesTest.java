package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class CustomerNoticesTest {

    @Test
    void onlyRecentRecordsAreTold() {
        LocalDate today = LocalDate.now(ZoneId.of("Africa/Lagos"));
        assertTrue(CustomerNotices.recent(today.toString()));
        assertTrue(CustomerNotices.recent(today.minusDays(7) + "T10:00:00"));
        assertFalse(CustomerNotices.recent(today.minusDays(8).toString()));
        assertFalse(CustomerNotices.recent(today.plusDays(5).toString()));
        assertFalse(CustomerNotices.recent(""));
        assertFalse(CustomerNotices.recent("not a date"));
    }
}
