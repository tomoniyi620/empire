package com.empire.investments.mail;

import com.empire.investments.model.User;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SignatureTest {

    @Test
    void suggestedHasNameDepartmentAndCompany() {
        User u = new User();
        u.setUsername("testuser");
        u.setFullName("Test Person");
        u.setDepartment(User.Department.SALES);
        String s = MailController.suggestedSignature(u);
        assertEquals("Test Person\nSales\nEmpire International Limited\n11 Crescent C Close, House 7, Kado Estate, Abuja\n"
                + "+234 906 605 9936 | www.empireinvestmentsintl.com", s);
    }

    @Test
    void noNameUsesUsernameAndNoDepartmentLine() {
        User u = new User();
        u.setUsername("testuser");
        String s = MailController.suggestedSignature(u);
        assertTrue(s.startsWith("testuser\nEmpire International Limited\n"), s);
    }

    @Test
    void everyDepartmentHasAName() {
        for (User.Department d : User.Department.values()) assertNotNull(MailController.department(d));
    }
}
