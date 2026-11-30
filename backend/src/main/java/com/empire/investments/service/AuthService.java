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

    @Transactional
    public LoginResponse login(LoginRequest request, HttpServletRequest httpRequest) {
        Authentication auth = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword())
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
        String token = tokenProvider.generateToken(auth);

        User user = userRepository.findByUsername(request.getUsername()).orElseThrow();
        user.setLastLoginAt(LocalDateTime.now());
        user.setLastLoginIp(getClientIp(httpRequest));
        userRepository.save(user);

        activityLogService.log(user, ActivityLog.ActionType.LOGIN,
                "Login from " + getClientIp(httpRequest), null, null, getClientIp(httpRequest));

        return new LoginResponse(token, user.getUsername(), user.getEmail(), user.getRole().name());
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
