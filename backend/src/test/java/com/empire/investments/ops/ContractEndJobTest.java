package com.empire.investments.ops;

import com.empire.investments.model.User;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ContractEndJobTest {

    private static Map<String, Object> emp(String name, String type, String end, String email, String phone) {
        Map<String, Object> m = new HashMap<>();
        m.put("full_name", name);
        m.put("employment_type", type);
        m.put("end_date", end);
        m.put("email", email);
        m.put("phone", phone);
        return m;
    }

    private static User user(String username, User.Role role, String email, String phone) {
        User u = new User();
        u.setUsername(username);
        u.setRole(role);
        u.setEmail(email);
        u.setPhone(phone);
        u.setActive(true);
        return u;
    }

    @Test
    void onlyContractAndConsultantWhoseEndDateHasPassed() {
        LocalDate today = LocalDate.of(2027, 3, 1);
        Map<String, List<Map<String, Object>>> d = Map.of(
                "Employees", List.of(
                        emp("Test Consultant", "Consultant", "2027-02-28", "c@example.com", ""),
                        emp("Test Contract Today", "Contract", "2027-03-01", "t@example.com", ""),   // ends today: still working today
                        emp("Test Full Time", "Full-time", "2027-01-01", "f@example.com", ""),
                        emp("Test No End", "Contract", "", "n@example.com", "")),
                "Auto_Employees", List.of(emp("Test Auto Contract", "Contract", "2026-12-31", "", "0000 000 0001")));
        List<String> names = ContractEndJob.ended(d, today).stream().map(ContractEndJob.Ended::name).toList();
        assertEquals(List.of("Test Consultant", "Test Auto Contract"), names);
    }

    @Test
    void signInFoundByEmailThenPhoneButNeverAnAdmin() {
        List<User> all = List.of(
                user("testadmin", User.Role.ADMIN, "c@example.com", ""),
                user("teststaff", User.Role.STAFF, "C@Example.com", ""),
                user("testphone", User.Role.STAFF, "", "+234 000 000 0001"));
        ContractEndJob.Ended byEmail = new ContractEndJob.Ended("A", "c@example.com", "", LocalDate.of(2027, 1, 1), "Consultant");
        assertEquals("teststaff", ContractEndJob.signIn(byEmail, all).orElseThrow().getUsername());
        ContractEndJob.Ended byPhone = new ContractEndJob.Ended("B", "", "0000 000 0001", LocalDate.of(2027, 1, 1), "Contract");
        assertEquals("testphone", ContractEndJob.signIn(byPhone, all).orElseThrow().getUsername());
        ContractEndJob.Ended adminOnly = new ContractEndJob.Ended("C", "x@example.com", "", LocalDate.of(2027, 1, 1), "Contract");
        assertTrue(ContractEndJob.signIn(adminOnly, List.of(user("a", User.Role.ADMIN, "x@example.com", ""))).isEmpty());
    }
}
