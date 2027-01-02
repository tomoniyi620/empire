package com.empire.investments.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** A client's share for a month is due on their due day the month after, less instalments, whether or not the vendor paid. */
class ClientPaymentsDueTest {

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]);
        return r;
    }

    private static Map<String, List<Map<String, Object>>> data(Map<String, Object> client) {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Auto_Clients", new ArrayList<>(List.of(client)));
        d.put("Auto_Fleet_Cars", new ArrayList<>(List.of(m("fleet_car_id", "FLT-901", "client_car_owner", "Test Owner",
                "vehicle_year_make_model", "2010 Test Car", "plate_number", "TST-000-AA", "start_date", "2026-12-01",
                "end_date", "2030-12-31", "monthly_rate_from_vendor", 250000, "mgmt_fee", 0.2, "status", "Active",
                "charge_vat_on_fee_yes_no", "No", "payment_due_day", 1))));
        d.put("Auto_Client_Loans", new ArrayList<>(List.of(
                m("loan_no", "PB-901", "fleet_car_id", "FLT-901", "repayment_method", "Deducted from monthly share",
                        "monthly_instalment", 20000, "first_repayment_month", "2026-12-02", "balance", 88000),
                m("loan_no", "PB-902", "fleet_car_id", "FLT-901", "repayment_method", "Deducted from monthly share",
                        "monthly_instalment", 30000, "first_repayment_month", "2026-12-02", "balance", 168000))));
        d.put("Auto_Vendor_Payments", new ArrayList<>());   // the vendor has not paid for December
        d.put("Auto_Client_Payments", new ArrayList<>());
        return d;
    }

    private static List<Map<String, Object>> due(Map<String, List<Map<String, Object>>> d, LocalDate today) {
        OpsReports.Ctx c = new OpsReports.Ctx(d, new ObjectMapper().createObjectNode(), today);
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) AutoReports.clientPaymentsDue(c).get("rows");
        return rows;
    }

    @Test
    void decemberShareIsDueOnTheDueDayInJanuaryLessInstalments() {
        // due day blank on the client: the car's vendor due day (the 1st)
        List<Map<String, Object>> rows = due(data(m("client_name", "Test Owner")), LocalDate.of(2027, 1, 1));
        assertEquals(1, rows.size());
        Map<String, Object> r = rows.get(0);
        assertEquals("Dec 2026", r.get("for_month"));
        assertEquals("2027-01-01", r.get("due_date"));
        assertEquals(200000.0, r.get("share"));          // 250,000 less the 20% fee, no VAT
        assertEquals(50000.0, r.get("instalments"));     // 20,000 + 30,000
        assertEquals(150000.0, r.get("owed"));
        assertEquals(2, ((List<?>) r.get("recover")).size());
    }

    @Test
    void notDueBeforeTheClientsOwnDueDay() {
        assertTrue(due(data(m("client_name", "Test Owner", "payment_due_day", 5)), LocalDate.of(2027, 1, 4)).isEmpty());
        assertEquals(1, due(data(m("client_name", "Test Owner", "payment_due_day", 5)), LocalDate.of(2027, 1, 5)).size());
    }

    @Test
    void aRecordedPaymentSettlesTheMonth() {
        Map<String, List<Map<String, Object>>> d = data(m("client_name", "Test Owner"));
        d.get("Auto_Client_Payments").add(m("fleet_car_id", "FLT-901", "for_month", "Dec 2026", "amount_paid_to_client", 150000,
                "loan_no", "PB-901", "loan_repayment", 20000));
        d.get("Auto_Client_Payments").add(m("fleet_car_id", "FLT-901", "for_month", "Dec 2026", "amount_paid_to_client", 0,
                "loan_no", "PB-902", "loan_repayment", 30000));
        assertTrue(due(d, LocalDate.of(2027, 1, 2)).isEmpty());
        // part paid: the rest is still due
        d.get("Auto_Client_Payments").remove(1);
        List<Map<String, Object>> rows = due(d, LocalDate.of(2027, 1, 2));
        assertEquals(30000.0, rows.get(0).get("owed"));
    }
}
