package com.empire.investments.controller;

import com.empire.investments.dto.LoginRequest;
import com.empire.investments.dto.LoginResponse;
import com.empire.investments.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final com.empire.investments.repository.UserRepository userRepository;

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request,
                                               HttpServletRequest httpRequest) {
        com.empire.investments.audit.Audit.attemptedUser(request.getUsername());
        return ResponseEntity.ok(authService.login(request, httpRequest));
    }

    @PostMapping("/link-login")
    public ResponseEntity<LoginResponse> linkLogin(@RequestBody java.util.Map<String, String> body, HttpServletRequest httpRequest) {
        com.empire.investments.audit.Audit.attemptedUser(body.get("username"));
        return ResponseEntity.ok(authService.linkLogin(body.get("username"), body.get("code"), httpRequest));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal UserDetails user,
                                       HttpServletRequest request) {
        if (user != null) authService.logout(user.getUsername(), request);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(@AuthenticationPrincipal UserDetails user) {
        if (user == null) return ResponseEntity.status(401).build();
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("username", user.getUsername());
        body.put("role", user.getAuthorities().iterator().next().getAuthority().replace("ROLE_", ""));
        userRepository.findByUsername(user.getUsername()).ifPresent(u -> {
            body.put("department", u.getDepartment() == null ? null : u.getDepartment().name());
            body.put("mustChangePassword", Boolean.TRUE.equals(u.getMustChangePassword()));
            body.put("partyName", u.getPartyName());
            body.put("departments", u.departments().stream().map(Enum::name).toList());
            body.put("roles", u.portalRoles().stream().map(Enum::name).toList());
        });
        return ResponseEntity.ok(body);
    }
}
