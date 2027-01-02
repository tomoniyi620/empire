package com.empire.investments.ops;

import java.time.LocalDate;
import java.util.*;

import static com.empire.investments.ops.OpsCalculator.*;

/**
 * The buyer's Tax ID a Nigerian e-invoice needs (NRS e-invoicing, from 1 July 2027 for Empire): a TIN, a CAC RC
 * number (written RC- and the number) or, for a person, their NIN. Automobile customers, vendors and clients each
 * carry one; "Tax ID for e-invoices" on the record says whether it is there, and from the start date an invoice
 * cannot be issued to someone without one.
 */
public final class EInvoiceData {

    private EInvoiceData() {}

    /** The day invoices must go through e-invoicing (Settings eInvoiceStart, default 1 July 2027). */
    public static LocalDate start(com.fasterxml.jackson.databind.JsonNode settings) {
        String s = settings == null ? "" : settings.path("eInvoiceStart").asText("").trim();
        try { if (!s.isEmpty()) return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s); } catch (Exception ignored) { }
        return LocalDate.of(2027, 7, 1);
    }

    /** The name column of each party sheet. */
    static final Map<String, String> NAME = Map.of("Auto_Customers", "full_name", "Auto_Vendors", "vendor_name", "Auto_Clients", "client_name");

    /** What is wrong with a party's Tax ID for an e-invoice, or null when it is fine. */
    public static String problem(Map<String, Object> party) {
        String t = str(party, "tax_id").replaceAll("\\s+", "");
        if (t.isEmpty()) return "Tax ID missing (TIN, RC number or NIN)";
        return validTaxId(t) ? null : "Tax ID does not look right: a TIN or NIN (digits), or RC- and the CAC number";
    }

    /** A TIN or NIN (digits, a TIN often written with a dash), or an RC number (RC, RC- or RC and the digits). */
    static boolean validTaxId(String t) {
        String u = t.toUpperCase(Locale.ROOT);
        if (u.matches("RC-?\\d{3,}")) return true;
        return u.replace("-", "").matches("\\d{8,14}");
    }

    /** Fills "einvoice_missing" on Automobile customers, vendors and clients, and on invoices (their bill-to's). */
    static void mark(Map<String, List<Map<String, Object>>> d) {
        Map<String, String> byName = new HashMap<>();
        for (Map.Entry<String, String> e : NAME.entrySet())
            for (Map<String, Object> r : d.getOrDefault(e.getKey(), List.of())) {
                String p = problem(r);
                r.put("einvoice_missing", p == null ? "Ready" : p);
                if (has(r, e.getValue())) byName.putIfAbsent(str(r, e.getValue()).toLowerCase(Locale.ROOT), p == null ? "Ready" : p);
            }
        for (Map<String, Object> inv : d.getOrDefault("Auto_Invoices", List.of())) {
            if (!has(inv, "bill_to")) { inv.remove("einvoice_missing"); continue; }
            inv.put("einvoice_missing", byName.getOrDefault(str(inv, "bill_to").toLowerCase(Locale.ROOT),
                    "Bill-to is not a customer, vendor or client"));
        }
    }

    /** Why an invoice to this bill-to cannot be issued on this date, or null when it can. */
    public static String refuse(Map<String, List<Map<String, Object>>> d, String billTo, LocalDate invoiceDate, LocalDate start) {
        if (invoiceDate == null || invoiceDate.isBefore(start) || billTo == null || billTo.isBlank()) return null;
        for (Map.Entry<String, String> e : NAME.entrySet())
            for (Map<String, Object> r : d.getOrDefault(e.getKey(), List.of()))
                if (billTo.trim().equalsIgnoreCase(str(r, e.getValue()))) {
                    if ("yes".equalsIgnoreCase(str(r, "test_account"))) return null;
                    String p = problem(r);
                    return p == null ? null : "E-invoicing: " + billTo.trim() + ": " + p
                            + ". Add it on their record first (invoices from " + start + " go through e-invoicing).";
                }
        return "E-invoicing: " + billTo.trim() + " is not a customer, vendor or client yet. Add them with their Tax ID first.";
    }
}
