package com.empire.investments.controller;

import com.empire.investments.dto.UserDto;
import com.empire.investments.model.ActivityLog;
import com.empire.investments.model.User;
import com.empire.investments.repository.UserRepository;
import com.empire.investments.service.ActivityLogService;
import com.empire.investments.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/super-admin")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final ActivityLogService activityLogService;
    private final UserRepository userRepository;

    @GetMapping("/users")
    public ResponseEntity<List<User>> getAll() {
        return ResponseEntity.ok(userService.getAll());
    }

    @PostMapping("/users")
    public ResponseEntity<java.util.Map<String, Object>> create(@Valid @RequestBody UserDto dto,
                                        @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(userService.createWithWelcome(dto, user.getUsername()));
    }

    /** A one-time sign-in link to send a staff member with the app; body {"newPassword": true} also resets their password. */
    @PostMapping("/users/{id}/app-link")
    public ResponseEntity<java.util.Map<String, Object>> appLink(@PathVariable Long id,
                                        @RequestBody(required = false) java.util.Map<String, Object> body,
                                        @AuthenticationPrincipal UserDetails user) {
        boolean reset = body != null && Boolean.TRUE.equals(body.get("newPassword"));
        return ResponseEntity.ok(userService.appLink(id, reset, user.getUsername()));
    }

    @PutMapping("/users/{id}")
    public ResponseEntity<User> update(@PathVariable Long id,
                                        @RequestBody UserDto dto,
                                        @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(userService.update(id, dto, user.getUsername()));
    }

    @DeleteMapping("/users/{id}")
    public ResponseEntity<java.util.Map<String, Object>> delete(@PathVariable Long id,
                                        @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(java.util.Map.of("uploadsDeleted", userService.delete(id, user.getUsername())));
    }

    @GetMapping("/activity-logs")
    public ResponseEntity<Page<ActivityLog>> getActivityLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(activityLogService.getAll(
                PageRequest.of(page, size, Sort.by("createdAt").descending())));
    }

    @GetMapping("/activity-logs/user/{userId}")
    public ResponseEntity<Page<ActivityLog>> getUserActivityLogs(
            @PathVariable Long userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        User user = userRepository.findById(userId).orElseThrow();
        return ResponseEntity.ok(activityLogService.getByUser(user,
                PageRequest.of(page, size, Sort.by("createdAt").descending())));
    }
}
