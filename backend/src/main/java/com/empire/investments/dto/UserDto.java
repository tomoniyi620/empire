package com.empire.investments.dto;

import com.empire.investments.model.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class UserDto {
    private Long id;

    /** Staff and admins: full name and phone number. */
    @Size(max = 150)
    private String fullName;
    @Size(max = 30)
    private String phone;

    @NotBlank
    @Size(min = 3, max = 50)
    private String username;

    @NotBlank
    @Email
    private String email;

    @Size(min = 8)
    private String password;

    private User.Role role;
    private User.Department department;
    /** More departments for staff, e.g. [AUTOMOBILE] for someone who also works in the auto business. */
    private java.util.List<User.Department> extraDepartments;
    /** Staff who are also a customer, marketer etc.: their name in that portal's tab. Portal roles are added from Portal access. */
    private String partyName;
    /** Staff only: a manager approves payments, reversals, power-on overrides and box codes. */
    private Boolean manager;
    private boolean active;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
}
