package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** A Discount line on a quotation always takes money off: an amount (whatever sign is typed) or a % of the quote. */
class DiscountLineTest {

    private static final ObjectMapper M = new ObjectMapper();

    private static JsonNode schema() throws Exception {
        try (InputStream in = DiscountLineTest.class.getClassLoader().getResourceAsStream("ops/ops-schema.json")) { return M.readTree(in); }
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Map<String, List<Map<String, Object>>> data(JsonNode schema) {
        Map<String, List<Map<String, Object>>> d = new LinkedHashMap<>();
        for (JsonNode s : schema.get("sheets")) d.put(s.get("name").asText(), new ArrayList<>());
        d.get("Items").add(row("item_code", "PV-T", "description", "Test panel", "category", "Panel", "standard_unit_cost", 100000));
        d.get("Items").add(row("item_code", "DISC", "description", "Discount", "category", "Service"));
        return d;
    }

    private static Map<String, Object> line(Map<String, List<Map<String, Object>>> d, String quote, String code) {
        return d.get("Quotation_Lines").stream().filter(r -> quote.equals(r.get("quote_no")) && code.equals(r.get("item_code_optional"))).findFirst().orElseThrow();
    }

    private static Map<String, Object> quote(Map<String, List<Map<String, Object>>> d, String no) {
        return d.get("Quotations").stream().filter(r -> no.equals(r.get("quote_no"))).findFirst().orElseThrow();
    }

    @Test
    void anAmountIsAlwaysTakenOff() throws Exception {
        JsonNode s = schema();
        var d = data(s);
        d.get("Quotations").add(row("quote_no", "QT-D1", "customer", "T", "package", "Custom", "quote_date", "2026-12-24"));
        d.get("Quotation_Lines").add(row("quote_no", "QT-D1", "item_code_optional", "PV-T", "qty", 10, "unit_price_excl_vat", 120000, "vat_applies", "No"));
        d.get("Quotation_Lines").add(row("quote_no", "QT-D1", "item_code_optional", "DISC", "qty", 1, "unit_price_excl_vat", 50000, "vat_applies", "No"));
        d.get("Quotations").add(row("quote_no", "QT-D2", "customer", "T", "package", "Custom", "quote_date", "2026-12-24"));
        d.get("Quotation_Lines").add(row("quote_no", "QT-D2", "item_code_optional", "PV-T", "qty", 10, "unit_price_excl_vat", 120000, "vat_applies", "No"));
        d.get("Quotation_Lines").add(row("quote_no", "QT-D2", "item_code_optional", "DISC", "qty", 1, "unit_price_excl_vat", -50000, "vat_applies", "No"));
        new OpsCalculator(d, s.get("settings"), s.get("packages"), LocalDate.of(2026, 12, 24)).run();
        assertEquals(-50000.0, ((Number) line(d, "QT-D1", "DISC").get("line_total_excl_vat")).doubleValue(), "typed as a positive number");
        assertEquals(-50000.0, ((Number) line(d, "QT-D2", "DISC").get("line_total_excl_vat")).doubleValue(), "typed as a negative number");
        assertEquals(1_150_000.0, ((Number) quote(d, "QT-D1").get("subtotal_excl_vat")).doubleValue());
        assertEquals(1_150_000.0, ((Number) quote(d, "QT-D2").get("subtotal_excl_vat")).doubleValue());
    }

    @Test
    void aPercentIsOfThePackageAndTheOtherLines() throws Exception {
        JsonNode s = schema();
        var d = data(s);
        d.get("Quotations").add(row("quote_no", "QT-D3", "customer", "T", "package", "Custom", "quote_date", "2026-12-24"));
        d.get("Quotation_Lines").add(row("quote_no", "QT-D3", "item_code_optional", "PV-T", "qty", 10, "unit_price_excl_vat", 120000, "vat_applies", "No"));
        d.get("Quotation_Lines").add(row("quote_no", "QT-D3", "item_code_optional", "DISC", "qty", 1, "discount_percent", 10, "vat_applies", "No"));
        d.get("Quotations").add(row("quote_no", "QT-D4", "customer", "T", "package", "Starter (1 bed)", "quote_date", "2026-12-24"));
        d.get("Quotation_Lines").add(row("quote_no", "QT-D4", "item_code_optional", "PV-T", "qty", 1, "unit_price_excl_vat", 100000, "vat_applies", "No"));
        d.get("Quotation_Lines").add(row("quote_no", "QT-D4", "item_code_optional", "DISC", "qty", 1, "discount_percent", 0.05, "vat_applies", "No"));
        new OpsCalculator(d, s.get("settings"), s.get("packages"), LocalDate.of(2026, 12, 24)).run();
        Map<String, Object> d3 = line(d, "QT-D3", "DISC");
        assertEquals(-120000.0, ((Number) d3.get("line_total_excl_vat")).doubleValue(), "10 means 10% of ₦1,200,000");
        assertEquals("Discount (10%)", d3.get("description_used"));
        double pkg = ((Number) quote(d, "QT-D4").get("package_price_excl_vat")).doubleValue();
        assertTrue(pkg > 0);
        assertEquals(-Math.round((pkg + 100000) * 0.05), ((Number) line(d, "QT-D4", "DISC").get("line_total_excl_vat")).doubleValue(), 0.5, "5% of the package and the panel line");
        assertEquals(0.1, OpsCalculator.discountPercent(row("discount_percent", 10)), 1e-9);
        assertEquals(0.1, OpsCalculator.discountPercent(row("discount_percent", 0.1)), 1e-9);
        assertEquals(1.0, OpsCalculator.discountPercent(row("discount_percent", 250)), 1e-9, "never more than 100%");
    }

    @Test
    void aDiscountLineIsKnownByItsItemOrDescription() {
        assertTrue(OpsCalculator.isDiscountLine(row("item_code_optional", "disc")));
        assertTrue(OpsCalculator.isDiscountLine(row("description_overrides_item_name", "Discount for early payment")));
        assertFalse(OpsCalculator.isDiscountLine(row("item_code_optional", "PV-T", "description_overrides_item_name", "Discounted panel")));
        assertFalse(OpsCalculator.isDiscountLine(row("description_overrides_item_name", "Panel")));
    }
}
