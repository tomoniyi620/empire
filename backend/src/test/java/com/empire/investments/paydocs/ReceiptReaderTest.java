package com.empire.investments.paydocs;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** Receipt texts laid out the way Nigerian bank and wallet transfer receipts usually are (made-up people and numbers). */
class ReceiptReaderTest {

    @Test
    void labelsOnTheSameLine_moneyIn() {
        ReceiptReader.Parsed p = ReceiptReader.parse("""
                Transaction Receipt
                Transaction Date: 04/08/2026 10:42:11
                Amount: NGN 2,500,000.00
                Amount in words: Two million five hundred thousand naira only
                Sender Name: ADEBAYO TUNDE OLA
                Sender Account: 0123456789 (GTBank)
                Beneficiary Name: EMPIRE INVESTMENTS INTERNATIONAL LIMITED
                Beneficiary Account: 1018827533 (UBA)
                Narration: Payment for Camry CAR-001
                Transaction Reference: 000013260804104211123456789012
                Status: Successful
                """);
        assertEquals(LocalDate.of(2026, 8, 4), p.date());
        assertEquals(2_500_000.00, p.amount());
        assertEquals("000013260804104211123456789012", p.reference());
        assertEquals("ADEBAYO TUNDE OLA", p.sender());
        assertEquals("IN", p.direction());
        assertEquals("ADEBAYO TUNDE OLA", p.party());
    }

    @Test
    void labelsOnTheirOwnLine_moneyOut() {
        ReceiptReader.Parsed p = ReceiptReader.parse("""
                Transfer Successful
                ₦150,000.00
                Recipient
                Ngozi Eze | 08020000001 | Access Bank
                Sender
                Empire Investments International Ltd
                Transaction Date
                Dec 2nd, 2026 14:05
                Transaction No.
                2412021405PC0001X
                """);
        assertEquals(LocalDate.of(2026, 12, 2), p.date());
        assertEquals(150_000.00, p.amount());
        assertEquals("2412021405PC0001X", p.reference());
        assertEquals("OUT", p.direction());
        assertEquals("Ngozi Eze", p.party());
    }

    @Test
    void sessionIdAndWrittenMonth() {
        ReceiptReader.Parsed p = ReceiptReader.parse("""
                Date: 11-Dec-2026
                Amount Paid N 250000
                From: KOLA ADEWALE CAR HIRE SERVICES
                To: EMPIRE INVESTMENTS INT'L LTD
                Session ID: 100004261211093000123456789012
                """);
        assertEquals(LocalDate.of(2026, 12, 11), p.date());
        assertEquals(250_000.0, p.amount());
        assertEquals("100004261211093000123456789012", p.reference());
        assertEquals("IN", p.direction());
        assertEquals("KOLA ADEWALE CAR HIRE SERVICES", p.party());
    }

    @Test
    void nothingToRead() {
        ReceiptReader.Parsed p = ReceiptReader.parse("");
        assertNull(p.amount());
        assertNull(p.date());
        assertNull(p.reference());
    }
}
