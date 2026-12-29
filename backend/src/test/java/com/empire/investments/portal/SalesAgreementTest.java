package com.empire.investments.portal;

import com.empire.investments.model.User;
import com.empire.investments.ops.OpsService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SalesAgreementTest {

    static Map<String, Object> quote(String type, String plan) {
        Map<String, Object> q = new HashMap<>();
        q.put("quote_no", "QT-9001");
        q.put("quote_date", "2026-12-27");
        q.put("customer", "(training) Test Customer");
        q.put("package", "Standard (2 bed)");
        q.put("sale_type", type);
        q.put("subtotal_excl_vat", 7_756_000);
        q.put("maintenance_price_excl_vat", "Financed".equals(type) ? 250_000 : 0);
        q.put("vat", 18_750);
        q.put("total_incl_vat", 7_774_750);
        if (plan != null) { q.put("warranty_plan", plan); q.put("warranty_years", 3); q.put("warranty_price_excl_vat", 450_000); }
        return q;
    }

    static SalesAgreement agreement() throws Exception {
        JsonNode schema = new ObjectMapper().readTree(Files.readString(Path.of("src/main/resources/ops/ops-schema.json")));
        OpsService ops = mock(OpsService.class);
        when(ops.settings()).thenReturn((ObjectNode) schema.get("settings").deepCopy());
        Map<String, List<Map<String, Object>>> all = new HashMap<>();
        all.put("Customers", List.of(Map.of("customer_id", "C-9001", "full_name", "(training) Test Customer",
                "phone", "0000 000 0000", "email", "test@example.com", "address_with_landmark", "1 Test Street, Abuja")));
        when(ops.computedAll()).thenReturn(all);
        return new SalesAgreement(ops, null, null);
    }

    static String documentXml(byte[] docx) throws Exception {
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(docx))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) if (e.getName().equals("word/document.xml")) return new String(z.readAllBytes(), StandardCharsets.UTF_8);
        }
        return "";
    }

    @Test
    void theRightAgreementsGoWithEachQuotation() {
        assertEquals(List.of(SalesAgreement.Kind.CASH), SalesAgreement.kinds(quote("Cash", null)));
        assertEquals(List.of(SalesAgreement.Kind.FINANCE, SalesAgreement.Kind.SOLARCARE), SalesAgreement.kinds(quote("Financed", "Prepaid")));
        assertEquals("FA-QT-9001", SalesAgreement.number(quote("Financed", null), SalesAgreement.Kind.FINANCE));
        assertEquals("SolarCare prepaid plan: 3 additional years", SalesAgreement.planText(quote("Cash", "Prepaid")));
    }

    @Test
    void financeTermsAreWorkedOutAsTheSaleWillBe() throws Exception {
        JsonNode settings = new ObjectMapper().readTree(Files.readString(Path.of("src/main/resources/ops/ops-schema.json"))).get("settings");
        SalesAgreement.Terms t = SalesAgreement.terms(quote("Financed", null), settings);
        assertEquals(Math.round(7_506_000 * 0.6), t.deposit(), 0.5, "the deposit is on the price without maintenance");
        assertEquals(7_506_000 - t.deposit() + 250_000, t.financed(), 0.5, "maintenance is financed in full");
        assertTrue(t.instalment() * 12 > t.financed(), "the instalments include the credit charge");
    }

    @Test
    void eachAgreementIsFilledInAndMadeAsPdfAndWord() throws Exception {
        SalesAgreement a = agreement();
        Path out = Path.of("target", "agreement-samples");
        Files.createDirectories(out);
        User u = new User();
        u.setUsername("testcustomer");
        for (Map<String, Object> q : List.of(quote("Cash", null), quote("Financed", "Prepaid"))) {
            String accepted = SalesAgreement.acceptance(q, u, LocalDateTime.of(2026, 12, 27, 10, 30));
            for (SalesAgreement.Kind k : SalesAgreement.kinds(q)) {
                byte[] pdf = a.pdf(q, k, accepted);
                assertTrue(pdf.length > 5000 && new String(pdf, 0, 5, StandardCharsets.ISO_8859_1).equals("%PDF-"), k + " PDF");
                byte[] word = a.docx(q, k, accepted);
                String xml = documentXml(word);
                assertFalse(xml.contains("{{") || xml.contains("{customer}") || xml.contains("{quote_no}"), k + ": nothing left unfilled");
                assertTrue(xml.contains("(training) Test Customer") && xml.contains(SalesAgreement.number(q, k)), k + ": customer and number");
                assertTrue(xml.contains("accepted with Quotation QT-9001"), k + ": the acceptance is on the kept copy");
                Files.write(out.resolve(SalesAgreement.fileName(q, k, "pdf")), pdf);
                Files.write(out.resolve(SalesAgreement.fileName(q, k, "docx")), word);
            }
        }
        String finance = documentXml(a.docx(quote("Financed", null), SalesAgreement.Kind.FINANCE, ""));
        assertTrue(finance.contains("Schedule D (Guarantor 2 of 2)"), "a Schedule D for each guarantor");
        assertTrue(finance.contains("Minimum deposit"), "Schedule A has this order's figures");
    }
}
