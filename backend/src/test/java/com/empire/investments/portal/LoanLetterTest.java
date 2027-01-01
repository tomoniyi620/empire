package com.empire.investments.portal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class LoanLetterTest {

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Map<String, List<Map<String, Object>>> data() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Loans", List.of(
                row("loan_id", "LN-0001", "date_received", "2026-03-10", "lender", "Test Director", "lender_type", "Director", "purpose", "Tools",
                        "amount_borrowed", 100000, "interest_rate_per_year", 0.15, "interest_method", "Flat", "term_months", 12, "first_repayment_date", "2026-05-01"),
                row("loan_id", "LN-0002", "date_received", "2025-12-31", "lender", "Test Director", "amount_borrowed", 50000),
                row("loan_id", "LN-0003", "date_received", "2026-06-01", "lender", "Test Bank", "amount_borrowed", 70000)));
        d.put("Loan_Payments", List.of(
                row("date_paid", "2026-06-01", "loan_id", "LN-0001", "principal", 20000, "interest", 1250),
                row("date_paid", "2027-01-05", "loan_id", "LN-0001", "principal", 10000, "interest", 1250)));
        d.put("Auto_Loans", List.of(
                row("loan_id", "LN-001", "date_received", "2026-02-03", "lender", "test director", "principal", 30000, "annual_interest_rate", 0.15,
                        "term_months", 12, "first_payment_date", "2026-03-02", "purpose_car_id", "Direct loan")));
        d.put("Auto_Repayments", List.of(row("payment_date", "2026-12-02", "loan_id", "LN-001", "principal_portion", 30000, "interest_portion", 0)));
        return d;
    }

    @Test
    void oneLenderAcrossBothBusinessesInThePeriod() {
        List<LoanLetter.Loan> l = LoanLetter.loans(data(), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "Test Director");
        assertEquals(List.of("LN-001", "LN-0001"), l.stream().map(LoanLetter.Loan::id).toList());   // oldest first; 2025 and the bank's left out
        assertEquals("Automobile", l.get(0).business());
        assertEquals(0, l.get(0).owed(), 0.001);
        assertEquals(20000, l.get(1).principalRepaid(), 0.001);   // the 2027 repayment is after the period
        assertEquals(80000, l.get(1).owed(), 0.001);
        assertEquals("15% a year, flat", l.get(1).rate());
    }

    @Test
    void theLetterTotalsAndNamesTheLender() {
        ObjectNode st = new ObjectMapper().createObjectNode().put("companyName", "Test Company Ltd");
        LoanLetter.Parts p = LoanLetter.parts(data(), st, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "test director", LocalDate.of(2026, 12, 31));
        String all = p.blocks().toString();
        assertTrue(all.contains("To: test director") || all.contains("To: Test Director"));
        assertTrue(all.contains("130,000.00"), all);   // 100,000 + 30,000 received
        assertTrue(all.contains("80,000.00"), all);    // still owed on 31 December
        assertTrue(p.file().startsWith("Loan-letter-2026-01-01-to-2026-12-31-"));
        assertTrue(p.meta().contains("1 January 2026 to 31 December 2026"));
    }

    @Test
    void noLoansSaysSo() {
        ObjectNode st = new ObjectMapper().createObjectNode();
        LoanLetter.Parts p = LoanLetter.parts(data(), st, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31), "", LocalDate.of(2026, 12, 31));
        assertTrue(p.blocks().toString().contains("show no loans"));
    }
}
