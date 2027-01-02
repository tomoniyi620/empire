package com.empire.investments.ops;

import com.empire.investments.model.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** "Test account (training: left out of the books)": only a super admin sets or changes it. */
class SuperAdminOnlyTest {

    private static User as(User.Role role) {
        User u = new User();
        u.setRole(role);
        return u;
    }

    @Test
    void everyTestAccountColumnIsSuperAdminOnly() throws Exception {
        OpsSchema schema = new OpsSchema(new ObjectMapper());
        for (String sheet : new String[]{"Customers", "Suppliers", "Technicians", "Marketers",
                "Auto_Customers", "Auto_Vendors", "Auto_Clients", "Auto_Marketers", "Auto_Vehicles"})
            assertTrue(schema.superAdminOnlyKeys(sheet).contains("test_account"), sheet);
    }

    @Test
    void onlyASuperAdminChangesIt() throws Exception {
        OpsSchema schema = new OpsSchema(new ObjectMapper());
        User admin = as(User.Role.ADMIN), staff = as(User.Role.STAFF), sa = as(User.Role.SUPER_ADMIN);

        // an admin or staff member may save the record as long as the setting stays as it was (blank counts as No)
        OpsService.checkSuperAdminOnly(schema, "Customers", Map.of(), Map.of("full_name", "Ada"), admin);
        OpsService.checkSuperAdminOnly(schema, "Customers", Map.of(), Map.of("test_account", "No"), staff);
        OpsService.checkSuperAdminOnly(schema, "Customers", Map.of("test_account", "Yes"), Map.of("test_account", "Yes"), admin);

        // but not switch it on or off
        ResponseStatusException on = assertThrows(ResponseStatusException.class,
                () -> OpsService.checkSuperAdminOnly(schema, "Customers", Map.of(), Map.of("test_account", "Yes"), admin));
        assertEquals(403, on.getStatusCode().value());
        assertTrue(on.getReason().contains("Only a super admin"), on.getReason());
        assertThrows(ResponseStatusException.class,
                () -> OpsService.checkSuperAdminOnly(schema, "Auto_Customers", Map.of("test_account", "Yes"), Map.of("test_account", "No"), staff));

        // a super admin can
        OpsService.checkSuperAdminOnly(schema, "Customers", Map.of(), Map.of("test_account", "Yes"), sa);
        OpsService.checkSuperAdminOnly(schema, "Auto_Vehicles", Map.of("test_account", "Yes"), Map.of("test_account", "No"), sa);
    }
}
