package com.empire.investments.ops;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** A VAT payment is for a past month; a repeating compliance item marked done moves its next due date on. */
class VatMonthAndComplianceDueTest {

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> r = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]);
        return r;
    }

    @Test
    void vatMonthMustBeAPastMonth() {
        LocalDate thisMonth = LocalDate.now(ZoneId.of("Africa/Lagos")).withDayOfMonth(1);
        Map<String, Object> filedToday = m("vat_month", thisMonth.plusDays(5).toString());
        assertThrows(ResponseStatusException.class, () -> OpsService.checkVatMonth("Company_VAT_Payments", Map.of(), filedToday));

        Map<String, Object> lastMonth = m("vat_month", thisMonth.minusMonths(1).plusDays(9).toString());
        OpsService.checkVatMonth("Company_VAT_Payments", Map.of(), lastMonth);
        assertEquals(thisMonth.minusMonths(1).toString(), lastMonth.get("vat_month"), "stored as the first of the month");

        // an old row edited without touching the month is left alone; other sheets are never checked
        Map<String, Object> old = m("vat_month", thisMonth.toString());
        OpsService.checkVatMonth("Company_VAT_Payments", Map.of("vat_month", thisMonth.toString()), old);
        OpsService.checkVatMonth("Expenses", Map.of(), m("vat_month", thisMonth.toString()));
    }

    @Test
    void monthlyItemDoneRollsNextDueOn() {
        Map<String, Object> r = m("frequency", "Monthly", "next_due", "2026-12-21", "last_done", "2026-12-21");
        OpsService.rollComplianceDue("Compliance_Register", m("frequency", "Monthly", "next_due", "2026-12-21"), r);
        assertEquals("2027-01-21", r.get("next_due"));

        // done late, two periods behind: moves past the done date
        Map<String, Object> late = m("frequency", "Quarterly", "next_due", "2026-03-31", "last_done", "2026-08-02");
        OpsService.rollComplianceDue("Compliance_Register", Map.of(), late);
        assertEquals("2026-09-30", late.get("next_due"));
    }

    @Test
    void notDoneOrOneOffStays() {
        Map<String, Object> early = m("frequency", "Yearly", "next_due", "2027-03-01", "last_done", "2026-02-10");
        OpsService.rollComplianceDue("Compliance_Register", Map.of(), early);
        assertEquals("2027-03-01", early.get("next_due"));

        Map<String, Object> once = m("frequency", "Once", "next_due", "2026-05-01", "last_done", "2026-05-03");
        OpsService.rollComplianceDue("Compliance_Register", Map.of(), once);
        assertEquals("2026-05-01", once.get("next_due"));
    }
}
