package com.empire.investments.ops;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Automobile e-invoices: the bill-to's Tax ID (TIN, RC number or NIN); invoices from 1 July 2027 need it. */
class EInvoiceDataTest {

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]);
        return r;
    }

    @Test
    void taxIdForms() {
        assertTrue(EInvoiceData.validTaxId("12345678-0001"));   // TIN
        assertTrue(EInvoiceData.validTaxId("12345678901"));     // NIN
        assertTrue(EInvoiceData.validTaxId("RC-1224024"));
        assertTrue(EInvoiceData.validTaxId("rc1224024"));
        assertFalse(EInvoiceData.validTaxId("abc"));
        assertFalse(EInvoiceData.validTaxId("1234"));
        assertNotNull(EInvoiceData.problem(m("full_name", "Test Buyer")));
        assertNull(EInvoiceData.problem(m("full_name", "Test Buyer", "tax_id", "RC 1224024")));
    }

    @Test
    void recordsAndInvoicesShowIt() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Auto_Customers", new ArrayList<>(List.of(m("full_name", "Test Buyer"))));
        d.put("Auto_Vendors", new ArrayList<>(List.of(m("vendor_name", "Test Fleet Ltd", "tax_id", "12345678-0001"))));
        d.put("Auto_Clients", new ArrayList<>());
        d.put("Auto_Invoices", new ArrayList<>(List.of(m("bill_to", "Test Buyer"), m("bill_to", "Test Fleet Ltd"))));
        EInvoiceData.mark(d);
        assertTrue(String.valueOf(d.get("Auto_Customers").get(0).get("einvoice_missing")).startsWith("Tax ID missing"));
        assertEquals("Ready", d.get("Auto_Vendors").get(0).get("einvoice_missing"));
        assertTrue(String.valueOf(d.get("Auto_Invoices").get(0).get("einvoice_missing")).startsWith("Tax ID missing"));
        assertEquals("Ready", d.get("Auto_Invoices").get(1).get("einvoice_missing"));
    }

    @Test
    void invoicesFromTheStartDateNeedIt() {
        LocalDate start = LocalDate.of(2027, 7, 1);
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Auto_Customers", new ArrayList<>(List.of(m("full_name", "Test Buyer"), m("full_name", "Trainee", "test_account", "Yes"))));
        d.put("Auto_Clients", new ArrayList<>(List.of(m("client_name", "Test Owner", "tax_id", "12345678901"))));
        assertNull(EInvoiceData.refuse(d, "Test Buyer", LocalDate.of(2027, 6, 30), start));   // before the start: warn only
        assertNotNull(EInvoiceData.refuse(d, "Test Buyer", start, start));
        assertNull(EInvoiceData.refuse(d, "Test Owner", start, start));
        assertNull(EInvoiceData.refuse(d, "Trainee", start, start));                           // test accounts are let through
        assertNotNull(EInvoiceData.refuse(d, "Somebody New", start, start));
    }
}
