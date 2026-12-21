package com.empire.investments.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginResponse {
    private String token;
    private String username;
    private String email;
    private String role;
    /** SALES, FINANCE or OPERATIONS for staff users; null for admins. */
    private String department;
    /** True when a portal user must replace the temporary password. */
    private boolean mustChangePassword;
    /** Portal users: their name in Customers / Technicians / Suppliers / Marketers. */
    private String partyName;
    /** Every department of a staff user, main first. */
    private java.util.List<String> departments;
    /** Every portal role of this login (a staff login may have some too). */
    private java.util.List<String> roles;
}
