package com.empire.investments.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Shutdown boxes: power follows confirmed instalments, with the grace days, and checks on the SIM and sale. */
class ShutdownBoxTest {

    private static final ObjectMapper M = new ObjectMapper();

    private static JsonNode res(String path) throws Exception {
        try (InputStream in = ShutdownBoxTest.class.getClassLoader().getResourceAsStream(path)) { return M.readTree(in); }
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private Map<String, List<Map<String, Object>>> data(JsonNode schema, List<Map<String, Object>> payments, List<Map<String, Object>> boxes) {
        Map<String, List<Map<String, Object>>> d = new LinkedHashMap<>();
        for (JsonNode s : schema.get("sheets")) d.put(s.get("name").asText(), new ArrayList<>());
        d.get("Customers").add(row("customer_id", "CUS-0001", "full_name", "Ada Obi"));
        d.get("Sales").add(row("sale_id", "SL-0001", "sale_date", "2026-09-20", "customer", "Ada Obi", "package", "Starter (1 bed)",
                "sale_type", "Financed", "first_instalment_date", "2026-10-01", "term_override_months", 12));
        d.get("Sales").add(row("sale_id", "SL-0002", "sale_date", "2026-09-20", "customer", "Ada Obi", "package", "Starter (1 bed)", "sale_type", "Cash"));
        d.get("Payments").addAll(payments);
        d.get("Shutdown_Boxes").addAll(boxes);
        return d;
    }

    private double run(JsonNode schema, Map<String, List<Map<String, Object>>> d, LocalDate today) {
        new OpsCalculator(d, (ObjectNode) schema.get("settings").deepCopy(), schema.get("packages"), today).run();
        return OpsCalculator.num(d.get("Sales").get(0), "monthly_instalment");
    }

    @Test
    void powerFollowsConfirmedInstalments() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        LocalDate today = LocalDate.of(2026, 12, 10);
        double inst = run(schema, data(schema, List.of(), List.of()), today);
        assertTrue(inst > 0);
        Map<String, Object> box = row("box_id", "SDB-0001", "box_serial", "G203-1", "sim_iccid", "8988000000000000001", "customer", "Ada Obi",
                "sale_id", "SL-0001", "status", "Installed");
        // 2 of 3 due instalments confirmed, the third pending: paid up to 1 Dec + 2 grace days, so off on 10 Dec
        List<Map<String, Object>> pays = List.of(
                row("sale_id", "SL-0001", "payment_type", "Instalment", "amount", inst, "payment_status", "Confirmed"),
                row("sale_id", "SL-0001", "payment_type", "Instalment", "amount", inst, "payment_status", "Confirmed"),
                row("sale_id", "SL-0001", "payment_type", "Instalment", "amount", inst, "payment_status", "Pending"));
        run(schema, data(schema, pays, List.of(box)), today);
        assertEquals("2026-12-03", box.get("paid_until"));
        assertEquals("2026-12-01", box.get("next_due_date"));
        assertTrue(String.valueOf(box.get("power")).startsWith("Off"));
        assertEquals(1, ((Number) box.get("instalments_behind")).intValue());
        assertEquals("CUS-0001", box.get("customer_id"));
        assertEquals("OK", box.get("check"));
        // within the grace days the power stays on
        run(schema, data(schema, pays, List.of(box)), LocalDate.of(2026, 12, 3));
        assertEquals("On", box.get("power"));
        // confirming the third instalment: paid up to 1 Jan + 2 days
        List<Map<String, Object>> three = new ArrayList<>(pays.subList(0, 2));
        three.add(row("sale_id", "SL-0001", "payment_type", "Instalment", "amount", inst, "payment_status", "Confirmed"));
        run(schema, data(schema, three, List.of(box)), today);
        assertEquals("2027-01-03", box.get("paid_until"));
        assertEquals("On", box.get("power"));
    }

    /** A sale may have two (or more) boxes: each passes the checks and they all switch together on the sale's payments. */
    @Test
    void twoBoxesOnOneSaleSwitchTogether() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        LocalDate today = LocalDate.of(2026, 12, 10);
        double inst = run(schema, data(schema, List.of(), List.of()), today);
        Map<String, Object> a = row("box_serial", "G203-1", "sim_iccid", "8988 0001", "sale_id", "SL-0001", "status", "Installed");
        Map<String, Object> b = row("box_serial", "G203-2", "sim_iccid", "8988 0002", "sale_id", "SL-0001", "status", "Installed");
        List<Map<String, Object>> pays = List.of(row("sale_id", "SL-0001", "payment_type", "Instalment", "amount", inst, "payment_status", "Confirmed"));
        run(schema, data(schema, pays, List.of(a, b)), today);
        assertEquals("OK", a.get("check"));
        assertEquals("OK", b.get("check"));
        assertTrue(String.valueOf(a.get("power")).startsWith("Off"));
        assertEquals(a.get("power"), b.get("power"));
        assertEquals(a.get("paid_until"), b.get("paid_until"));

        // the Shutdown boxes report: each box with its account, and the sale listed as having two boxes
        Map<String, Object> rep = new OpsReports(null, null).build("shutdown_boxes", Map.of(),
                new OpsReports.Ctx(data(schema, pays, List.of(a, b)), schema.get("settings"), today));
        @SuppressWarnings("unchecked") List<Map<String, Object>> blocks = (List<Map<String, Object>>) rep.get("blocks");
        Map<String, Object> multi = blocks.stream().filter(x -> "Accounts with more than one box".equals(x.get("title"))).findFirst().orElseThrow();
        @SuppressWarnings("unchecked") List<Map<String, Object>> mrows = (List<Map<String, Object>>) multi.get("rows");
        assertEquals("SL-0001", mrows.get(0).get("sale_id"));
        assertEquals(2, mrows.get(0).get("boxes"));
        Map<String, Object> allT = blocks.stream().filter(x -> "All boxes".equals(x.get("title"))).findFirst().orElseThrow();
        @SuppressWarnings("unchecked") List<Map<String, Object>> arows = (List<Map<String, Object>>) allT.get("rows");
        assertEquals("Ada Obi", arows.get(0).get("customer"));
        assertEquals("Financed", arows.get(0).get("sale_type"));
    }

    @Test
    void paidOffCashSalesAndChecks() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        LocalDate today = LocalDate.of(2026, 12, 10);
        double inst = run(schema, data(schema, List.of(), List.of()), today);
        List<Map<String, Object>> all = new ArrayList<>();
        for (int i = 0; i < 12; i++) all.add(row("sale_id", "SL-0001", "payment_type", "Instalment", "amount", inst, "payment_status", "Confirmed"));
        Map<String, Object> a = row("box_serial", "G203-1", "sim_iccid", "8988 0001", "sale_id", "SL-0001", "status", "Installed");
        Map<String, Object> cash = row("box_serial", "G203-2", "sim_iccid", "8988 0002", "sale_id", "SL-0002", "status", "Installed");
        Map<String, Object> sameSim = row("box_serial", "G203-3", "sim_iccid", "89880001", "status", "In stock");
        Map<String, Object> noSale = row("box_serial", "G203-4", "sim_iccid", "8988 0004", "sale_id", "SL-9999", "status", "Installed");
        run(schema, data(schema, all, List.of(a, cash, sameSim, noSale)), today);
        assertEquals("Unlocked for good (paid off)", a.get("power"));
        assertEquals("On (not a financed sale)", cash.get("power"));
        assertEquals("Not in use", sameSim.get("power"));
        assertEquals("This SIM is on another box", sameSim.get("check"));
        assertEquals("Sale ID not found on Sales", noSale.get("check"));
    }

    @Test
    void reportedPaymentPausesTheShutoffOnceAndApproversCanKeepPowerOn() throws Exception {
        JsonNode schema = res("ops/ops-schema.json");
        LocalDate today = LocalDate.of(2026, 12, 10); // 12:00 in the calculation
        double inst = run(schema, data(schema, List.of(), List.of()), today);
        List<Map<String, Object>> two = List.of(
                row("sale_id", "SL-0001", "payment_type", "Instalment", "amount", inst, "payment_status", "Confirmed"),
                row("sale_id", "SL-0001", "payment_type", "Instalment", "amount", inst, "payment_status", "Confirmed"));
        Map<String, Object> box = row("box_serial", "G203-1", "sim_iccid", "8988 0001", "sale_id", "SL-0001", "status", "Installed");
        // a cash instalment reported this morning, still pending: the shutoff waits 24 hours
        List<Map<String, Object>> p = new ArrayList<>(two);
        p.add(row("sale_id", "SL-0001", "payment_type", "Instalment", "method", "Cash", "amount", inst, "payment_status", "Pending", "reported_at", "2026-12-10 08:00"));
        run(schema, data(schema, p, List.of(box)), today);
        assertEquals("On: payment reported, waiting for confirmation", box.get("power"));
        assertEquals("2026-12-11 08:00", box.get("pause_until"));
        // reported yesterday morning: the 24 hours are over
        p.set(2, row("sale_id", "SL-0001", "payment_type", "Instalment", "method", "Bank transfer", "amount", inst, "payment_status", "Pending", "reported_at", "2026-12-09 08:00"));
        run(schema, data(schema, p, List.of(box)), today);
        assertTrue(String.valueOf(box.get("power")).startsWith("Off"));
        // once per instalment: a second report today does not start a new pause
        p.add(row("sale_id", "SL-0001", "payment_type", "Instalment", "method", "Cash", "amount", inst, "payment_status", "Pending", "reported_at", "2026-12-10 09:00"));
        run(schema, data(schema, p, List.of(box)), today);
        assertTrue(String.valueOf(box.get("power")).startsWith("Off"));
        // a rejected or reversed payment never counts, even if it covers the instalment
        List<Map<String, Object>> rev = new ArrayList<>(two);
        rev.add(row("sale_id", "SL-0001", "payment_type", "Instalment", "method", "Paystack (card or transfer)", "amount", inst, "payment_status", "Reversed"));
        run(schema, data(schema, rev, List.of(box)), today);
        assertTrue(String.valueOf(box.get("power")).startsWith("Off"));
        // part payment: arrears go down but the power stays off, unless an approver keeps it on
        List<Map<String, Object>> part = new ArrayList<>(two);
        part.add(row("sale_id", "SL-0001", "payment_type", "Instalment", "method", "Paystack (card or transfer)", "amount", inst / 2, "payment_status", "Confirmed"));
        run(schema, data(schema, part, List.of(box)), today);
        assertTrue(String.valueOf(box.get("power")).startsWith("Off"));
        assertEquals(inst / 2, ((Number) box.get("arrears")).doubleValue(), 0.02);
        box.put("override_until", "2026-12-15");
        box.put("override_by", "finance.lead");
        run(schema, data(schema, part, List.of(box)), today);
        assertEquals("On: approved by finance.lead until 2026-12-15", box.get("power"));
        run(schema, data(schema, part, List.of(box)), LocalDate.of(2026, 12, 16));
        assertTrue(String.valueOf(box.get("power")).startsWith("Off"));
    }
}
