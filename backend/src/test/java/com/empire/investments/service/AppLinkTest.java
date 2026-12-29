package com.empire.investments.service;

import com.empire.investments.dto.UserDto;
import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Sending staff the app: a new login gets a temporary password and a one-time link; "Send app link" keeps the password. */
class AppLinkTest {

    private final UserRepository repo = mock(UserRepository.class);
    private final BCryptPasswordEncoder enc = new BCryptPasswordEncoder(4);
    private final UserService service = new UserService(repo, enc, mock(ActivityLogService.class), mock(com.empire.investments.notify.PushSubscriptionRepository.class),
            mock(com.empire.investments.repository.ActivityLogRepository.class), mock(UserUploads.class));

    @Test
    void newStaffLoginGetsTemporaryPasswordAndLink() {
        when(repo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findByUsername(any())).thenReturn(Optional.empty());
        UserDto dto = new UserDto();
        dto.setUsername("adaeze");
        dto.setEmail("adaeze@example.com");
        dto.setRole(User.Role.STAFF);
        dto.setDepartment(User.Department.SALES);
        Map<String, Object> out = service.createWithWelcome(dto, "superadmin");
        String temp = (String) out.get("tempPassword");
        String code = (String) out.get("signInCode");
        assertEquals("adaeze", out.get("username"));
        assertEquals(10, temp.length());
        assertEquals(24, code.length());
        var saved = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(repo, atLeastOnce()).save(saved.capture());
        User u = saved.getValue();
        assertTrue(enc.matches(temp, u.getPasswordHash()));
        assertTrue(u.getMustChangePassword());
        assertEquals(AuthService.sha256(code), u.getSignInCodeHash());
        assertNotNull(u.getSignInCodeExpires());
    }

    @Test
    void appLinkKeepsThePasswordUnlessAskedAndNeverForTheSuperAdmin() {
        User u = new User();
        u.setId(7L);
        u.setUsername("bayo");
        u.setRole(User.Role.STAFF);
        u.setActive(true);
        u.setPasswordHash(enc.encode("Bayo12345"));
        when(repo.findById(7L)).thenReturn(Optional.of(u));
        when(repo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(repo.findByUsername(any())).thenReturn(Optional.empty());

        Map<String, Object> keep = service.appLink(7L, false, "superadmin");
        assertFalse(keep.containsKey("tempPassword"));
        assertTrue(enc.matches("Bayo12345", u.getPasswordHash())); // old password still works
        assertEquals(AuthService.sha256((String) keep.get("signInCode")), u.getSignInCodeHash());

        Map<String, Object> reset = service.appLink(7L, true, "superadmin");
        assertTrue(enc.matches((String) reset.get("tempPassword"), u.getPasswordHash()));
        assertTrue(u.getMustChangePassword());

        User boss = new User();
        boss.setId(1L);
        boss.setUsername("superadmin");
        boss.setRole(User.Role.SUPER_ADMIN);
        boss.setActive(true);
        when(repo.findById(1L)).thenReturn(Optional.of(boss));
        assertThrows(IllegalArgumentException.class, () -> service.appLink(1L, true, "superadmin"));
        assertNull(boss.getPasswordHash());
    }
}
