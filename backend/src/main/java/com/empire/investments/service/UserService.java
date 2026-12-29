package com.empire.investments.service;

import com.empire.investments.dto.UserDto;
import com.empire.investments.model.ActivityLog;
import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ActivityLogService activityLogService;
    private final com.empire.investments.notify.PushSubscriptionRepository pushSubscriptions;
    private final com.empire.investments.repository.ActivityLogRepository activityLogs;
    private final UserUploads uploads;

    public List<User> getAll() {
        return userRepository.findAll();
    }

    public User getById(Long id) {
        return userRepository.findById(id).orElseThrow(() -> new RuntimeException("User not found: " + id));
    }

    @Transactional
    public User create(UserDto dto, String createdByUsername) {
        if (dto.getUsername() != null && dto.getUsername().trim().toLowerCase().startsWith("deleted#"))
            throw new IllegalArgumentException("Choose another username");
        if (userRepository.existsByUsername(dto.getUsername())) {
            throw new IllegalArgumentException("Username already exists");
        }
        if (userRepository.existsByEmail(dto.getEmail())) {
            throw new IllegalArgumentException("Email already exists");
        }
        User user = new User();
        user.setUsername(dto.getUsername());
        user.setEmail(dto.getEmail());
        user.setFullName(blankToNull(dto.getFullName()));
        user.setPhone(blankToNull(dto.getPhone()));
        // no password typed: a temporary one. Either way they choose their own the first time they sign in.
        String password = dto.getPassword() == null || dto.getPassword().isBlank() ? tempPassword() : dto.getPassword();
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setMustChangePassword(true);
        if (dto.getRole() != null && isPortalRole(dto.getRole())) {
            throw new IllegalArgumentException("Create customer, technician, supplier and marketer logins from the staff app (Portal access)");
        }
        user.setRole(dto.getRole() != null ? dto.getRole() : User.Role.ADMIN);
        user.setDepartment(dto.getRole() == User.Role.STAFF ? dto.getDepartment() : null);
        if (user.getRole() == User.Role.STAFF && user.getDepartment() == null) {
            throw new IllegalArgumentException("Staff users need a department");
        }
        applyExtras(user, dto);
        user.setActive(true);
        User saved = userRepository.save(user);
        com.empire.investments.audit.Audit.note("Created a user", saved.getUsername(), "role: " + saved.getRole() + (saved.getDepartment() == null ? "" : "; department: " + depts(saved)));

        userRepository.findByUsername(createdByUsername).ifPresent(creator ->
                activityLogService.log(creator, ActivityLog.ActionType.USER_CREATE,
                        "Created user: " + dto.getUsername(), "User", saved.getId(), null));
        return saved;
    }

    /** Creates the login and returns what the welcome message needs: username, temporary password and a one-time sign-in code. */
    @Transactional
    public java.util.Map<String, Object> createWithWelcome(UserDto dto, String createdByUsername) {
        if (dto.getPassword() == null || dto.getPassword().isBlank()) dto.setPassword(tempPassword());
        String password = dto.getPassword();
        User saved = create(dto, createdByUsername);
        String code = issueSignInCode(saved);
        userRepository.save(saved);
        return welcome(saved, password, code);
    }

    /**
     * A new one-time sign-in link for a staff or admin login, to send with the app. Their password stays the same
     * unless newPassword: then a temporary one replaces it and they choose their own after signing in.
     * Not for the super admin's own login, and not for portal logins (Portal access sends theirs).
     */
    @Transactional
    public java.util.Map<String, Object> appLink(Long id, boolean newPassword, String byUsername) {
        User u = getById(id);
        if (u.getRole() == User.Role.SUPER_ADMIN) throw new IllegalArgumentException("Super admin logins do not get sign-in links");
        if (u.isPortalUser()) throw new IllegalArgumentException("Send customer, technician, supplier and marketer logins from Portal access");
        if (!u.isActive() || u.getMergedInto() != null) throw new IllegalArgumentException("Turn this login on first");
        String password = null;
        if (newPassword) {
            password = tempPassword();
            u.setPasswordHash(passwordEncoder.encode(password));
            u.setMustChangePassword(true);
        }
        String code = issueSignInCode(u);
        userRepository.save(u);
        com.empire.investments.audit.Audit.note(newPassword ? "Gave a login a new temporary password and app link" : "Made an app sign-in link", u.getUsername(), null);
        userRepository.findByUsername(byUsername).ifPresent(by ->
                activityLogService.log(by, ActivityLog.ActionType.USER_UPDATE, "App sign-in link for: " + u.getUsername(), "User", id, null));
        return welcome(u, password, code);
    }

    private static java.util.Map<String, Object> welcome(User u, String password, String code) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("role", u.getRole().name());
        m.put("partyName", u.getPartyName());
        m.put("fullName", u.getFullName());
        m.put("phone", u.getPhone());
        if (password != null) m.put("tempPassword", password);
        m.put("signInCode", code);
        return m;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();
    private static final String CHARS = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";

    private static String randomText(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
        return sb.toString();
    }

    static String tempPassword() { return randomText(10); }

    /** A one-time code for the sign-in link: works once, for 7 days. Only its hash is kept. */
    static String issueSignInCode(User u) {
        String code = randomText(24);
        u.setSignInCodeHash(AuthService.sha256(code));
        u.setSignInCodeExpires(java.time.LocalDateTime.now().plusDays(7));
        return code;
    }

    @Transactional
    public User update(Long id, UserDto dto, String updatedByUsername) {
        User user = getById(id);
        String before = "email: " + user.getEmail() + "; role: " + user.getRole() + "; department: " + depts(user) + "; active: " + user.isActive();
        boolean newPassword = dto.getPassword() != null && !dto.getPassword().isBlank();
        if (dto.getEmail() != null) user.setEmail(dto.getEmail());
        if (dto.getFullName() != null) user.setFullName(blankToNull(dto.getFullName()));
        if (dto.getPhone() != null) user.setPhone(blankToNull(dto.getPhone()));
        if (dto.getPassword() != null && !dto.getPassword().isBlank()) {
            user.setPasswordHash(passwordEncoder.encode(dto.getPassword()));
        }
        if (dto.getRole() != null && dto.getRole() != user.getRole()
                && (isPortalRole(dto.getRole()) || user.isPortalUser())) {
            throw new IllegalArgumentException("Portal logins are managed from the staff app (Portal access)");
        }
        if (dto.getRole() != null) user.setRole(dto.getRole());
        if (user.getRole() == User.Role.STAFF) {
            if (dto.getDepartment() != null) user.setDepartment(dto.getDepartment());
            if (user.getDepartment() == null) {
                throw new IllegalArgumentException("Staff users need a department");
            }
        } else if (!user.isPortalUser()) {
            user.setDepartment(null);
        }
        applyExtras(user, dto);
        user.setActive(dto.isActive());
        User saved = userRepository.save(user);
        if (!saved.isActive()) stopNotifications(saved.getUsername());
        String after = "email: " + saved.getEmail() + "; role: " + saved.getRole() + "; department: " + depts(saved) + "; active: " + saved.isActive();
        com.empire.investments.audit.Audit.note("Changed a user", saved.getUsername(), (before.equals(after) ? "" : "Before: " + before + "\nAfter: " + after)
                + (newPassword ? (before.equals(after) ? "" : "\n") + "Password changed" : ""));

        userRepository.findByUsername(updatedByUsername).ifPresent(updater ->
                activityLogService.log(updater, ActivityLog.ActionType.USER_UPDATE,
                        "Updated user: " + user.getUsername(), "User", id, null));
        return saved;
    }

    @Transactional
    public java.util.Map<String, Integer> delete(Long id, String deletedByUsername) {
        User user = getById(id);
        if (user.getUsername().equalsIgnoreCase(deletedByUsername))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "You cannot delete your own login");
        if (user.getRole() == User.Role.SUPER_ADMIN && user.isActive()
                && userRepository.findAll().stream().filter(u -> u.getRole() == User.Role.SUPER_ADMIN && u.isActive()).count() <= 1)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "This is the only super admin login: add another one before deleting it");
        // its history stays (marked with its username); everything it uploaded is deleted (owner, 2026-12-28),
        // except website pictures still in use on the website
        activityLogs.detach(user, user.getUsername());
        java.util.Map<String, Integer> removed = new java.util.LinkedHashMap<>(uploads.delete(user));
        removed.putAll(uploads.release(user));   // a later login with the same username inherits nothing
        com.empire.investments.audit.Audit.note("Deleted a user", user.getUsername(), "role: " + user.getRole() + (user.getDepartment() == null ? "" : "; department: " + user.getDepartment()));
        userRepository.delete(user);
        stopNotifications(user.getUsername());
        userRepository.findByUsername(deletedByUsername).ifPresent(deleter ->
                activityLogService.log(deleter, ActivityLog.ActionType.USER_DELETE,
                        "Deleted user: " + user.getUsername() + (removed.isEmpty() ? "" : "; uploads deleted: " + removed), "User", id, null));
        return removed;
    }

    /** A switched-off or deleted login's phones and computers stop getting its notifications at once. */
    private void stopNotifications(String username) {
        pushSubscriptions.deleteAll(pushSubscriptions.findByUsername(username));
    }

    /** Extra departments (staff only) and, for staff who are also customers etc., the name they appear under. */
    private static void applyExtras(User user, UserDto dto) {
        if (user.getRole() != User.Role.STAFF) {
            if (!user.isPortalUser()) user.setExtraDepartments(null);
            user.setManager(null);
            return;
        }
        if (dto.getExtraDepartments() != null) {
            java.util.List<String> extra = dto.getExtraDepartments().stream()
                    .filter(d -> d != null && d != user.getDepartment()).distinct().map(Enum::name).toList();
            user.setExtraDepartments(extra.isEmpty() ? null : String.join(",", extra));
        }
        if (dto.getManager() != null) user.setManager(dto.getManager() ? Boolean.TRUE : null);
        if (dto.getPartyName() != null) {
            String p = dto.getPartyName().trim();
            if (p.isEmpty() && user.getExtraRoles() != null && !user.getExtraRoles().isBlank())
                throw new IllegalArgumentException("Take their portal roles off first (Portal access), then clear the name");
            user.setPartyName(p.isEmpty() ? null : p);
        }
    }

    private static String depts(User u) {
        return (u.departments().isEmpty() ? String.valueOf(u.getDepartment())
                : String.join(", ", u.departments().stream().map(Enum::name).toList())) + (u.manages() ? "; manager" : "");
    }

    private static boolean isPortalRole(User.Role r) {
        return r != null && r.isPortal();
    }
}
