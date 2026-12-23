package com.empire.investments.broadcast;

import com.empire.investments.model.User;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GreetingTest {

    private static User user(String username, String party, User.Role role) {
        User u = new User();
        u.setUsername(username);
        u.setPartyName(party);
        u.setRole(role);
        return u;
    }

    @Test
    void greetsEachPersonByTheirFirstName() {
        assertEquals("Adaeze", BroadcastService.firstName(user("x1", "ADAEZE Okafor", User.Role.CUSTOMER)));
        assertEquals("Bola", BroadcastService.firstName(user("x2", "Chief Bola Ade", User.Role.CUSTOMER)));
        assertEquals("Ngozi", BroadcastService.firstName(user("ngozi", null, User.Role.ADMIN)));
        assertEquals("Tunde", BroadcastService.firstName(user("tunde.k", "", User.Role.STAFF)));
        User staff = user("ngozi", null, User.Role.STAFF);
        staff.setFullName("Adaobi Ngozi Eze");
        assertEquals("Adaobi", BroadcastService.firstName(staff));
        assertEquals("friend", BroadcastService.firstName(user("superadmin", null, User.Role.SUPER_ADMIN)));
        assertEquals("Dear Ada,\nHi", BroadcastService.personalise("Dear {first_name},\nHi", "Ada"));
    }

    @Test
    void groupsAndAudiences() {
        assertTrue(BroadcastService.groupsOf(user("a", null, User.Role.SUPER_ADMIN)).contains("ADMINS"));
        assertTrue(BroadcastService.groupsOf(user("s", null, User.Role.STAFF)).contains("STAFF"));
        assertTrue(BroadcastService.groupsOf(user("c", "Ada", User.Role.CUSTOMER)).contains("CUSTOMER"));
        assertEquals(List.of("CUSTOMER", "STAFF"), BroadcastService.parseGroups("customer, STAFF,nonsense,CUSTOMER"));
        assertEquals(List.of("TECHNICIAN"), BroadcastService.parseGroups(List.of("technician")));
    }

    @Test
    void everyHolidayHasAPersonalGreeting() {
        for (Holiday h : HolidayCalendar.defaults()) {
            assertTrue(h.getGreeting().contains("{first_name}"), h.getName());
            assertFalse(HolidayCalendar.titleFor(h.getName()).isBlank());
        }
    }
}
