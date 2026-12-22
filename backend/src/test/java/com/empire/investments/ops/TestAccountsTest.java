package com.empire.investments.ops;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class TestAccountsTest {

    static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    static Map<String, List<Map<String, Object>>> data() {
        Map<String, List<Map<String, Object>>> d = new LinkedHashMap<>();
        d.put("Leads", new ArrayList<>(List.of(row("lead_id", "LD-0009", "lead_name", "Test Person"), row("lead_id", "LD-0001", "lead_name", "Real Person"))));
        d.put("Customers", new ArrayList<>(List.of(
                row("customer_id", "CUS-0009", "full_name", "Test Person", "test_account", "Yes", "lead_id_if_from_a_lead", "LD-0009"),
                row("customer_id", "CUS-0001", "full_name", "Real Person", "lead_id_if_from_a_lead", "LD-0001"))));
        d.put("Quotations", new ArrayList<>(List.of(row("quote_no", "QT-0009", "customer", "Test Person", "lead_id", "LD-0009"),
                row("quote_no", "QT-0001", "customer", "Real Person", "lead_id", "LD-0001"))));
        d.put("Quotation_Lines", new ArrayList<>(List.of(row("quote_no", "QT-0009", "line_key", "a"), row("quote_no", "QT-0001", "line_key", "b"))));
        d.put("Sales", new ArrayList<>(List.of(row("sale_id", "SL-0009", "customer", "Test Person"), row("sale_id", "SL-0001", "customer", "Real Person"))));
        d.put("Invoices", new ArrayList<>(List.of(row("invoice_no", "INV-0009", "sale_id", "SL-0009"), row("invoice_no", "INV-0001", "sale_id", "SL-0001"))));
        d.put("Invoice_Lines", new ArrayList<>(List.of(row("invoice_no", "INV-0009"), row("invoice_no", "INV-0001"))));
        d.put("Payments", new ArrayList<>(List.of(row("payment_id", "PAY-9", "sale_id", "SL-0009", "amount", 500000),
                row("payment_id", "PAY-1", "sale_id", "SL-0001", "amount", 300000),
                row("payment_id", "PAY-2", "invoice_no", "INV-0009", "amount", 1000))));
        d.put("Shutdown_Boxes", new ArrayList<>(List.of(row("box_id", "SDB-0001", "customer", "Test Person", "sale_id", "SL-0009"))));
        d.put("Employees", new ArrayList<>(List.of(row("employee_id", "EMP-1", "full_name", "Staff One"))));
        d.put("Suppliers", new ArrayList<>(List.of(row("supplier_id", "SUP-9", "supplier_name", "Test Supplier", "test_account", "Yes"),
                row("supplier_id", "SUP-1", "supplier_name", "Real Supplier"))));
        d.put("Technicians", new ArrayList<>(List.of(row("technician_id", "TEC-9", "name", "Test Tech", "test_account", "Yes"),
                row("technician_id", "TEC-1", "name", "Real Tech"))));
        d.put("Purchase_Orders", new ArrayList<>(List.of(row("po_no", "PO-9", "supplier", "Test Supplier"), row("po_no", "PO-8", "supplier", "Real Supplier", "quote_no", "QT-0009"),
                row("po_no", "PO-1", "supplier", "Real Supplier"))));
        d.put("PO_Lines", new ArrayList<>(List.of(row("po_no", "PO-9"), row("po_no", "PO-8"), row("po_no", "PO-1"))));
        d.put("Work_Orders", new ArrayList<>(List.of(row("wo_no", "WO-9", "sale_id", "SL-0009", "technician", "Real Tech"),
                row("wo_no", "WO-8", "sale_id", "SL-0001", "technician", "Test Tech"), row("wo_no", "WO-1", "sale_id", "SL-0001", "technician", "Real Tech"))));
        return d;
    }

    @Test
    void testAccountsLeaveTheBooks() throws Exception {
        OpsSchema schema = new OpsSchema(new ObjectMapper());
        Map<String, List<Map<String, Object>>> d = data();
        Map<String, List<Map<String, Object>>> b = TestAccounts.without(d, schema);
        for (String s : List.of("Leads", "Customers", "Quotations", "Quotation_Lines", "Sales", "Invoices", "Invoice_Lines", "Payments"))
            assertEquals(1, b.get(s).size(), s);
        assertEquals("Real Person", b.get("Customers").get(0).get("full_name"));
        assertEquals("PAY-1", b.get("Payments").get(0).get("payment_id"));
        assertEquals("LD-0001", b.get("Leads").get(0).get("lead_id"));
        assertTrue(b.get("Shutdown_Boxes").isEmpty());
        assertEquals(1, b.get("Employees").size());
        // a test supplier's or technician's orders, and orders for a test customer's quote or sale, go too
        assertEquals(List.of("PO-1"), b.get("Purchase_Orders").stream().map(r -> r.get("po_no")).toList());
        assertEquals(1, b.get("PO_Lines").size());
        assertEquals(List.of("WO-1"), b.get("Work_Orders").stream().map(r -> r.get("wo_no")).toList());
        assertEquals(List.of("Real Supplier"), b.get("Suppliers").stream().map(r -> r.get("supplier_name")).toList());
        assertEquals(1, b.get("Technicians").size());
        // the sheets themselves keep every row
        assertEquals(3, d.get("Payments").size());
        assertTrue(TestAccounts.testSale(d, "SL-0009"));
        assertFalse(TestAccounts.testSale(d, "SL-0001"));
        // no test account: the same data comes back
        d.get("Customers").get(0).put("test_account", "No");
        d.get("Suppliers").get(0).put("test_account", "No");
        d.get("Technicians").get(0).put("test_account", "No");
        assertSame(d, TestAccounts.without(d, schema));
    }

    /** A test marketer (training) leaves the books with their referral payments; a real marketer stays. */
    @Test
    void testMarketerLeavesTheBooks() throws Exception {
        OpsSchema schema = new OpsSchema(new ObjectMapper());
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        for (String s : schema.sheetNames()) d.put(s, new ArrayList<>());
        d.get("Marketers").add(row("marketer_id", "MKT-1", "name", "Real Marketer"));
        d.get("Marketers").add(row("marketer_id", "MKT-9", "name", "Test Marketer", "test_account", "Yes"));
        d.get("Referral_Payments").add(row("payment_no", "RFP-1", "marketer", "Real Marketer", "amount_paid", 100));
        d.get("Referral_Payments").add(row("payment_no", "RFP-9", "marketer", "Test Marketer", "amount_paid", 100));
        Map<String, List<Map<String, Object>>> b = TestAccounts.without(d, schema);
        assertEquals(List.of("Real Marketer"), b.get("Marketers").stream().map(r -> r.get("name")).toList());
        assertEquals(List.of("RFP-1"), b.get("Referral_Payments").stream().map(r -> r.get("payment_no")).toList());
        // Automobile: a test buyer's car sale and a test client's fleet car go too
        d.get("Auto_Customers").add(row("customer_id", "AC-9", "full_name", "Test Buyer", "test_account", "Yes"));
        d.get("Auto_Sales").add(row("car_id", "CAR-9", "buyer_name", "Test Buyer"));
        d.get("Auto_Sales").add(row("car_id", "CAR-1", "buyer_name", "Real Buyer"));
        d.get("Auto_Clients").add(row("client_id", "CL-9", "client_name", "Test Client", "test_account", "Yes"));
        d.get("Auto_Fleet_Cars").add(row("fleet_car_id", "FC-9", "client_car_owner", "Test Client"));
        b = TestAccounts.without(d, schema);
        assertEquals(List.of("CAR-1"), b.get("Auto_Sales").stream().map(r -> r.get("car_id")).toList());
        assertTrue(b.get("Auto_Fleet_Cars").isEmpty());
        // a test car leaves stock, with its sale and payments
        d.get("Auto_Vehicles").add(row("car_id", "CAR-7", "make", "Test", "test_account", "Yes"));
        d.get("Auto_Vehicles").add(row("car_id", "CAR-1", "make", "Real"));
        d.get("Auto_Sales").add(row("car_id", "CAR-7", "buyer_name", "Real Buyer"));
        d.get("Auto_Buyer_Payments").add(row("payment_id", "RB-7", "car_id", "CAR-7", "amount_received", 5));
        b = TestAccounts.without(d, schema);
        assertEquals(List.of("CAR-1"), b.get("Auto_Vehicles").stream().map(r -> r.get("car_id")).toList());
        assertEquals(List.of("CAR-1"), b.get("Auto_Sales").stream().map(r -> r.get("car_id")).toList());
        assertTrue(b.get("Auto_Buyer_Payments").isEmpty());
    }

    /** One test account (to delete it): its own row and everything linked to it, and nothing of another test account. */
    @Test
    void oneTestAccountAndItsLinkedRows() throws Exception {
        OpsSchema schema = new OpsSchema(new ObjectMapper());
        Map<String, List<Map<String, Object>>> d = data();
        for (Map.Entry<String, List<Map<String, Object>>> e : d.entrySet())
            for (int i = 0; i < e.getValue().size(); i++) e.getValue().get(i).put("_key", e.getKey() + "-" + i);
        Map<String, List<Map<String, Object>>> c = TestAccounts.linkedTo(d, schema, "Customers", "Customers-0");
        assertEquals(List.of("LD-0009"), c.get("Leads").stream().map(r -> r.get("lead_id")).toList());
        assertEquals(List.of("CUS-0009"), c.get("Customers").stream().map(r -> r.get("customer_id")).toList());
        assertEquals(List.of("QT-0009"), c.get("Quotations").stream().map(r -> r.get("quote_no")).toList());
        assertEquals(1, c.get("Quotation_Lines").size());
        assertEquals(List.of("SL-0009"), c.get("Sales").stream().map(r -> r.get("sale_id")).toList());
        assertEquals(List.of("INV-0009"), c.get("Invoices").stream().map(r -> r.get("invoice_no")).toList());
        assertEquals(List.of("PAY-9", "PAY-2"), c.get("Payments").stream().map(r -> r.get("payment_id")).toList());
        assertEquals(1, c.get("Shutdown_Boxes").size());
        assertEquals(List.of("PO-8"), c.get("Purchase_Orders").stream().map(r -> r.get("po_no")).toList());
        assertEquals(List.of("WO-9"), c.get("Work_Orders").stream().map(r -> r.get("wo_no")).toList());
        // the test supplier and technician (other test accounts) and the real rows stay
        assertFalse(c.containsKey("Suppliers"));
        assertFalse(c.containsKey("Technicians"));
        assertFalse(c.containsKey("Employees"));
        // the test supplier: its own PO and lines only
        Map<String, List<Map<String, Object>>> s = TestAccounts.linkedTo(d, schema, "Suppliers", "Suppliers-0");
        assertEquals(List.of("PO-9"), s.get("Purchase_Orders").stream().map(r -> r.get("po_no")).toList());
        assertEquals(1, s.get("PO_Lines").size());
        assertFalse(s.containsKey("Customers"));
        // the test technician: their own row only; WO-8 is a real customer's job, so it stays
        Map<String, List<Map<String, Object>>> t = TestAccounts.linkedTo(d, schema, "Technicians", "Technicians-0");
        assertEquals(List.of("Technicians"), new ArrayList<>(t.keySet()));
        // a real account is never picked
        assertTrue(TestAccounts.linkedTo(d, schema, "Customers", "Customers-1").isEmpty());
        assertTrue(TestAccounts.linkedTo(d, schema, "Employees", "Employees-0").isEmpty());
        // the drop-down: the three test accounts by name
        assertEquals(List.of("Test Person", "Test Supplier", "Test Tech"),
                TestAccounts.list(d, schema).stream().map(r -> r.get("name")).toList());
    }
}
