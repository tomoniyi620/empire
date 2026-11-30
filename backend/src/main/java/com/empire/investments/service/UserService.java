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

    public List<User> getAll() {
        return userRepository.findAll();
    }

    public User getById(Long id) {
        return userRepository.findById(id).orElseThrow(() -> new RuntimeException("User not found: " + id));
    }

    @Transactional
    public User create(UserDto dto, String createdByUsername) {
        if (userRepository.existsByUsername(dto.getUsername())) {
            throw new IllegalArgumentException("Username already exists");
        }
        if (userRepository.existsByEmail(dto.getEmail())) {
            throw new IllegalArgumentException("Email already exists");
        }
        User user = new User();
        user.setUsername(dto.getUsername());
        user.setEmail(dto.getEmail());
        user.setPasswordHash(passwordEncoder.encode(dto.getPassword()));
        user.setRole(dto.getRole() != null ? dto.getRole() : User.Role.ADMIN);
        user.setActive(true);
        User saved = userRepository.save(user);

        userRepository.findByUsername(createdByUsername).ifPresent(creator ->
                activityLogService.log(creator, ActivityLog.ActionType.USER_CREATE,
                        "Created user: " + dto.getUsername(), "User", saved.getId(), null));
        return saved;
    }

    @Transactional
    public User update(Long id, UserDto dto, String updatedByUsername) {
        User user = getById(id);
        if (dto.getEmail() != null) user.setEmail(dto.getEmail());
        if (dto.getPassword() != null && !dto.getPassword().isBlank()) {
            user.setPasswordHash(passwordEncoder.encode(dto.getPassword()));
        }
        if (dto.getRole() != null) user.setRole(dto.getRole());
        user.setActive(dto.isActive());
        User saved = userRepository.save(user);

        userRepository.findByUsername(updatedByUsername).ifPresent(updater ->
                activityLogService.log(updater, ActivityLog.ActionType.USER_UPDATE,
                        "Updated user: " + user.getUsername(), "User", id, null));
        return saved;
    }

    @Transactional
    public void delete(Long id, String deletedByUsername) {
        User user = getById(id);
        userRepository.delete(user);
        userRepository.findByUsername(deletedByUsername).ifPresent(deleter ->
                activityLogService.log(deleter, ActivityLog.ActionType.USER_DELETE,
                        "Deleted user: " + user.getUsername(), "User", id, null));
    }
}
