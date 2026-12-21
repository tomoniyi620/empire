package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** People reports: everyone in the tabs with their portal login status, last sign-in and masked bank details. */
class PeopleReportsTest {

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) out.put((String) kv[i], kv[i + 1]);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> table(Map<String, Object> r, String startsWith) {
        for (Object b : (List<Object>) r.get("blocks"))
            if (b instanceof Map<?, ?> t && String.valueOf(t.get("title")).startsWith(startsWith)) return (Map<String, Object>) t;
        throw new AssertionError("no table " + startsWith);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> rowOf(Map<String, Object> t, String key, String val) {
        return ((List<Map<String, Object>>) t.get("rows")).stream().filter(x -> val.equals(x.get(key))).findFirst().orElseThrow();
    }

    @Test
    void solarShowsLoginStatusAndMaskedBank() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Marketers", new ArrayList<>(List.of(
                m("marketer_id", "MKT-001", "name", "Bisi Ade", "bank_name", "GTBank", "account_no", "0123456789", "status", "Active"),
                m("marketer_id", "MKT-002", "name", "Kola Ojo", "status", "Active"))));
        d.put("Customers", new ArrayList<>(List.of(m("customer_id", "CUS-001", "full_name", "Ada Obi", "phone", "080"))));
        Map<String, List<PeopleReports.Login>> logins = Map.of(
                PeopleReports.key(User.Role.MARKETER, "bisi ade"), List.of(new PeopleReports.Login("bisi", LocalDateTime.of(2026, 12, 20, 9, 0), false)),
                PeopleReports.key(User.Role.CUSTOMER, "Ada Obi"), List.of(new PeopleReports.Login("ada", null, true)));
        Map<String, Object> r = PeopleReports.build(new OpsReports.Ctx(d, new ObjectMapper().createObjectNode(), LocalDate.of(2026, 12, 21)), logins, false);

        Map<String, Object> mk = table(r, "Marketers");
        assertEquals("Marketers (2)", mk.get("title"));
        Map<String, Object> bisi = rowOf(mk, "name", "Bisi Ade");
        assertEquals("GTBank ••••6789", bisi.get("bank"));
        assertEquals("Active", bisi.get("portal"));
        assertEquals("2026-12-20", bisi.get("last_sign_in"));
        Map<String, Object> kola = rowOf(mk, "name", "Kola Ojo");
        assertEquals("Not given", kola.get("bank"));
        assertEquals("No login", kola.get("portal"));
        assertEquals("Never signed in", rowOf(table(r, "Customers"), "full_name", "Ada Obi").get("portal"));
        assertFalse(String.valueOf(r).contains("0123456789"));
    }

    @Test
    void autoListsVendorsFleetClientsAndSuppliers() {
        Map<String, List<Map<String, Object>>> d = new HashMap<>();
        d.put("Auto_Vendors", new ArrayList<>(List.of(m("vendor_id", "VEN-001", "vendor_name", "Fast Fleet Ltd", "fleet_cars", 3))));
        d.put("Auto_Suppliers", new ArrayList<>(List.of(m("supplier_id", "SUP-001", "supplier_name", "Parts Co"))));
        Map<String, Object> r = PeopleReports.build(new OpsReports.Ctx(d, new ObjectMapper().createObjectNode(), LocalDate.of(2026, 12, 21)), Map.of(), true);
        assertEquals("No login", rowOf(table(r, "Vendors"), "vendor_name", "Fast Fleet Ltd").get("portal"));
        Map<String, Object> sup = rowOf(table(r, "Suppliers"), "supplier_name", "Parts Co");
        assertFalse(sup.containsKey("portal")); // no portal for Automobile suppliers
        assertEquals("Fleet clients (car owners) (0)", table(r, "Fleet clients").get("title"));
    }
}
