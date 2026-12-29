package com.empire.investments.portal;

import com.empire.investments.ops.OpsAccess;
import com.empire.investments.ops.OpsService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RequestForQuotationTest {

    static Map<String, Object> rfq(String status) {
        Map<String, Object> r = new HashMap<>();
        r.put("rfq_no", "RFQ-9001");
        r.put("date_issued", "2026-12-28");
        r.put("supplier", "(training) Test Supplier");
        r.put("supplier_contact", "Test Person, 0000 000 0000");
        r.put("supplier_email", "supplier@example.com");
        r.put("supplier_address", "1 Test Street, Abuja");
        r.put("closing_date", "2027-01-08");
        r.put("closing_time", "12:00 noon");
        r.put("status", status);
        if (!"Issued".equals(status)) {
            r.put("date_returned", "2027-01-06");
            r.put("prices_include_vat", "Excluded");
            r.put("lines_total", 2_400_000);
            r.put("delivery_cost", 50_000);
        }
        return r;
    }

    static RequestForQuotation service(boolean withLines) throws Exception {
        JsonNode schema = new ObjectMapper().readTree(Files.readString(Path.of("src/main/resources/ops/ops-schema.json")));
        OpsService ops = mock(OpsService.class);
        when(ops.settings()).thenReturn((ObjectNode) schema.get("settings").deepCopy());
        when(ops.packages()).thenReturn(schema.get("packages"));
        Map<String, List<Map<String, Object>>> all = new HashMap<>();
        all.put("Package_BOM", List.of(
                Map.of("category", "Panel", "capacity", 620, "standard_2_bed", 10),
                Map.of("category", "Inverter", "capacity", 10, "standard_2_bed", 1),
                Map.of("category", "Battery", "capacity", 15, "standard_2_bed", 1)));
        if (withLines) all.put("RFQ_Lines", List.of(
                Map.of("rfq_no", "RFQ-9001", "description", "Solar panel, Grade A, 620W bifacial", "unit", "pc", "qty", 20,
                        "brand_model_offered", "Test brand 620W, 10 years", "unit_price", 120_000, "line_total", 2_400_000, "lead_time_days", 7)));
        when(ops.computedAll()).thenReturn(all);
        return new RequestForQuotation(ops, mock(OpsAccess.class));
    }

    @Test
    void aNewRfqListsTheTemplateItemsAndTheSupplier() throws Exception {
        RequestForQuotation s = service(false);
        List<List<String>> items = s.items(rfq("Issued"));
        assertEquals(1 + 21 + 1, items.size(), "header, the template's 21 items and an 'Other items' line");
        assertTrue(items.get(1).get(1).startsWith("Solar panel"));
        String text = s.blocks(rfq("Issued")).toString();
        assertTrue(text.contains("(training) Test Supplier") && text.contains("8 January 2027 at 12:00 noon"), text);
        assertFalse(java.util.regex.Pattern.compile("\\{[a-z_]+\\}").matcher(text).find(), "every fill-in is filled");
        List<String> standard = s.packages().stream().filter(r -> r.get(0).startsWith("Standard")).findFirst().orElseThrow();
        assertEquals(List.of("10 × 620W", "1 × 10 kVA", "1 × 15 kWh"), standard.subList(1, 4));
    }

    @Test
    void aReturnedRfqShowsTheSuppliersPricesAsPdfAndWord() throws Exception {
        RequestForQuotation s = service(true);
        Map<String, Object> r = rfq("Returned");
        List<List<String>> items = s.items(r);
        assertEquals(List.of("1", "Solar panel, Grade A, 620W bifacial", "pc", "20", "Test brand 620W, 10 years", "120,000", "2,400,000", "7"), items.get(1));
        assertEquals("RFQ-9001-training-Test-Supplier-Request-for-Quotation.docx", RequestForQuotation.fileName(r, "docx"));
        Path out = Path.of("target", "agreement-samples");
        Files.createDirectories(out);
        byte[] pdf = s.pdf(r), docx = s.docx(r);
        assertTrue(pdf.length > 1000 && new String(pdf, 0, 5).startsWith("%PDF"));
        String xml = SalesAgreementTest.documentXml(docx);
        assertTrue(xml.contains("Test brand 620W") && xml.contains("Request for Quotation"), "the Word copy has the supplier's prices");
        Files.write(out.resolve("RFQ-9001.pdf"), pdf);
        Files.write(out.resolve("RFQ-9001.docx"), docx);
    }
}
