package com.empire.investments.service;

import com.empire.investments.dto.LoginRequest;
import com.empire.investments.dto.LoginResponse;
import com.empire.investments.model.ActivityLog;
import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import com.empire.investments.security.JwtTokenProvider;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;
    private final UserRepository userRepository;
    private final ActivityLogService activityLogService;
    private final PasswordEncoder passwordEncoder;

    /**
     * The username as stored. Typed with or without its dot, with spaces or in capitals ("Chika.Obi",
     * "chikaobi", "chika obi") it still finds the one login it can only mean; if two logins differ only
     * by such characters, the exact spelling is needed.
     */
    String resolveUsername(String typed) {
        String t = typed == null ? "" : typed.trim();
        if (t.isEmpty() || userRepository.findByUsername(t).isPresent()) return t;
        String key = squash(t);
        if (key.isEmpty()) return t;
        java.util.List<User> same = userRepository.findAll().stream().filter(u -> squash(u.getUsername()).equals(key)).toList();
        return same.size() == 1 ? same.get(0).getUsername() : t;
    }

    private static String squash(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9@_-]", "");
    }

    @Transactional
    public LoginResponse login(LoginRequest request, HttpServletRequest httpRequest) {
        String username = resolveUsername(request.getUsername());
        // an old username combined into another login: with the right password, say which username to use now
        userRepository.findByUsername(username).ifPresent(old -> {
            if (old.getMergedInto() != null && request.getPassword() != null
                    && passwordEncoder.matches(request.getPassword(), old.getPasswordHash()))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "You now have one login for all your Empire portals. Sign in as " + old.getMergedInto() + ".");
        });
        Authentication auth = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(username, request.getPassword())
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
        String token = tokenProvider.generateToken(auth);

        User user = userRepository.findByUsername(username).orElseThrow();
        user.setLastLoginAt(LocalDateTime.now());
        user.setLastLoginIp(getClientIp(httpRequest));
        userRepository.save(user);

        activityLogService.log(user, ActivityLog.ActionType.LOGIN,
                "Login from " + getClientIp(httpRequest), null, null, getClientIp(httpRequest));

        return new LoginResponse(token, user.getUsername(), user.getEmail(), user.getRole().name(),
                user.getDepartment() == null ? null : user.getDepartment().name(),
                Boolean.TRUE.equals(user.getMustChangePassword()), user.getPartyName(),
                user.departments().stream().map(Enum::name).toList(),
                user.portalRoles().stream().map(Enum::name).toList());
    }

    /** SHA-256 in hex, for one-time sign-in codes. */
    public static String sha256(String s) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Sign in with the one-time link from the welcome message. The code works once, until it expires. */
    @Transactional
    public LoginResponse linkLogin(String typedUsername, String code, HttpServletRequest httpRequest) {
        ResponseStatusException bad = new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "This sign-in link has been used or has expired. Sign in with the username and temporary password in your message.");
        if (code == null || code.isBlank()) throw bad;
        User user = userRepository.findByUsername(resolveUsername(typedUsername)).orElseThrow(() -> bad);
        if (!user.isActive() || user.getMergedInto() != null || user.getSignInCodeHash() == null
                || user.getSignInCodeExpires() == null || user.getSignInCodeExpires().isBefore(LocalDateTime.now())
                || !java.security.MessageDigest.isEqual(user.getSignInCodeHash().getBytes(), sha256(code.trim()).getBytes()))
            throw bad;
        user.setSignInCodeHash(null);
        user.setSignInCodeExpires(null);
        user.setLastLoginAt(LocalDateTime.now());
        user.setLastLoginIp(getClientIp(httpRequest));
        userRepository.save(user);
        activityLogService.log(user, ActivityLog.ActionType.LOGIN,
                "Login with the one-time link from " + getClientIp(httpRequest), null, null, getClientIp(httpRequest));
        return new LoginResponse(tokenProvider.generateToken(user.getUsername()), user.getUsername(), user.getEmail(), user.getRole().name(),
                user.getDepartment() == null ? null : user.getDepartment().name(),
                Boolean.TRUE.equals(user.getMustChangePassword()), user.getPartyName(),
                user.departments().stream().map(Enum::name).toList(),
                user.portalRoles().stream().map(Enum::name).toList());
    }

    @Transactional
    public void logout(String username, HttpServletRequest request) {
        userRepository.findByUsername(username).ifPresent(user ->
                activityLogService.log(user, ActivityLog.ActionType.LOGOUT,
                        "Logout", null, null, getClientIp(request)));
        SecurityContextHolder.clearContext();
    }

    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) ip = request.getHeader("X-Real-IP");
        if (ip == null || ip.isBlank()) ip = request.getRemoteAddr();
        if (ip != null && ip.contains(",")) ip = ip.split(",")[0].trim();
        return ip;
    }
}
