package com.empire.investments.notify;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Admin notice to all staff: goes to every staff member and admin, needs a title and message, keeps links on this site. */
class StaffNoticeTest {

    private final Notifier notifier = mock(Notifier.class);
    private final StaffNoticeController c = new StaffNoticeController(notifier);

    @Test
    void sendsToAllStaffAndAdmins() {
        when(notifier.staffOf(anyCollection(), eq(true))).thenReturn(Set.of("adaeze", "chidi", "ngozi"));
        Map<String, Object> out = c.notifyStaff(Map.of("title", "Watch", "body", "Onboarding video",
                "url", "/videos/staff-onboarding.mp4"), null);
        assertEquals(3, out.get("sent"));
        verify(notifier).send(eq(Set.of("adaeze", "chidi", "ngozi")), isNull(), eq("Watch"),
                eq("Onboarding video"), eq("/videos/staff-onboarding.mp4"));
    }

    @Test
    void portalNoticeGoesToThatRoleOnly() {
        when(notifier.portalUsers(com.empire.investments.model.User.Role.CUSTOMER)).thenReturn(Set.of("bisi"));
        Map<String, Object> out = c.notifyPortal(Map.of("role", "CUSTOMER", "title", "T", "body", "B",
                "url", "/videos/portal-guide-customer.mp4"), null);
        assertEquals(1, out.get("sent"));
        verify(notifier).send(eq(Set.of("bisi")), isNull(), eq("T"), eq("B"), eq("/videos/portal-guide-customer.mp4"));
        assertThrows(ResponseStatusException.class, () -> c.notifyPortal(Map.of("role", "STAFF", "title", "T", "body", "B"), null));
        assertThrows(ResponseStatusException.class, () -> c.notifyPortal(Map.of("role", "NOPE", "title", "T", "body", "B"), null));
    }

    @Test
    void needsTextAndRejectsOutsideLinks() {
        assertThrows(ResponseStatusException.class, () -> c.notifyStaff(Map.of("title", " ", "body", "x"), null));
        when(notifier.staffOf(anyCollection(), eq(true))).thenReturn(Set.of("adaeze"));
        c.notifyStaff(Map.of("title", "T", "body", "B", "url", "https://evil.example"), null);
        verify(notifier).send(any(), isNull(), eq("T"), eq("B"), eq("/staff/"));
        assertEquals("https://www.empireinvestmentsintl.com/login/", StaffNoticeController.link("https://www.empireinvestmentsintl.com/login/", "/"));
        assertEquals("/", StaffNoticeController.link("https://www.empireinvestmentsintl.com.evil.example/", "/"));
    }
}
