package com.empire.investments.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.*;

@Data
@NoArgsConstructor
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, unique = true, length = 100)
    private String email;

    @JsonIgnore
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private Role role = Role.ADMIN;

    /** Department for STAFF users (Sales, Finance, Operations). Null for admins. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20)
    private Department department;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @Column(name = "last_login_ip", length = 45)
    private String lastLoginIp;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Department getDepartment() { return department; }

    public void setDepartment(Department department) { this.department = department; }

    /** Outside portal users: the name of their row in Customers, Technicians, Suppliers or Marketers. */
    @Column(name = "party_name", length = 150)
    private String partyName;

    /** Staff and admins: their full name (greetings, payslips, who did what). */
    @Column(name = "full_name", length = 150)
    private String fullName;

    @Column(length = 30)
    private String phone;

    /** Staff: the signature put at the bottom of email they write in the app (null: the suggested one; empty: none). */
    @Column(name = "email_signature", columnDefinition = "TEXT")
    private String emailSignature;

    public String getEmailSignature() { return emailSignature; }
    public void setEmailSignature(String v) { emailSignature = v; }

    /** Set for portal accounts created by staff with a temporary password. */
    @Column(name = "must_change_password")
    private Boolean mustChangePassword;

    public String getPartyName() { return partyName; }

    public void setPartyName(String partyName) { this.partyName = partyName; }

    public Boolean getMustChangePassword() { return mustChangePassword; }

    public void setMustChangePassword(Boolean mustChangePassword) { this.mustChangePassword = mustChangePassword; }

    /**
     * More departments for a STAFF user, e.g. "SALES,AUTOMOBILE" for someone who works in both businesses. The user has
     * the access of every one of their departments.
     */
    @Column(name = "extra_departments", length = 200)
    private String extraDepartments;

    /** A manager (staff only): approves cash and UBA payments, reversals, power-on overrides and box codes, like Finance. */
    @Column(name = "manager")
    private Boolean manager;

    /** True for an active staff login marked as a manager. */
    public boolean manages() { return role == Role.STAFF && Boolean.TRUE.equals(manager); }

    /**
     * More portal roles on the same login, e.g. "CUSTOMER,MARKETER": a marketer who buys a system, an outside technician
     * who also refers clients, or a staff member who is also a customer. All use the same party name.
     */
    @Column(name = "extra_roles", length = 200)
    private String extraRoles;

    /** Set when this login was combined into another one (one sign-in for all of a person's portals). */
    @Column(name = "merged_into", length = 50)
    private String mergedInto;

    /** One-time sign-in link sent with a new or reset login: SHA-256 of the code (the code itself is never kept). */
    @JsonIgnore
    @Column(name = "sign_in_code_hash", length = 64)
    private String signInCodeHash;

    @JsonIgnore
    @Column(name = "sign_in_code_expires")
    private LocalDateTime signInCodeExpires;

    /**
     * The person's name in a role's tab when it is spelled differently from partyName, one "ROLE=Name" per line
     * (e.g. "Yakubu Musa" in Marketers but "Yakubu Musa Abdullahi" in Automobile Customers).
     */
    @Column(name = "role_party_names", length = 1000)
    private String rolePartyNames;

    /** Their name in this role's tab. */
    public String partyNameFor(Role r) {
        String n = r == null ? null : rolePartyNameMap().get(r.name());
        return n == null ? partyName : n;
    }

    /** Role -> name, only for roles whose name differs from partyName. */
    public Map<String, String> rolePartyNameMap() {
        Map<String, String> out = new LinkedHashMap<>();
        if (rolePartyNames == null) return out;
        for (String line : rolePartyNames.split("\n")) {
            int i = line.indexOf('=');
            if (i > 0 && i < line.length() - 1 && line.charAt(i - 1) != '+') out.put(line.substring(0, i).trim(), line.substring(i + 1).trim());
        }
        return out;
    }

    /**
     * More names in the same role, one "ROLE+=Name" line each: one person's login for themselves and their school or
     * company (two customers), coupled by the super admin. The portal switches between them.
     */
    public List<String> extraNamesFor(Role r) {
        List<String> out = new ArrayList<>();
        if (rolePartyNames == null || r == null) return out;
        String key = r.name() + "+=";
        for (String line : rolePartyNames.split("\n"))
            if (line.startsWith(key) && line.length() > key.length()) out.add(line.substring(key.length()).trim());
        return out;
    }

    /** Every name this login has in a role: the main one first. */
    public List<String> namesFor(Role r) {
        List<String> out = new ArrayList<>();
        String main = partyNameFor(r);
        if (main != null && !main.isBlank()) out.add(main);
        for (String n : extraNamesFor(r)) if (out.stream().noneMatch(x -> x.equalsIgnoreCase(n))) out.add(n);
        return out;
    }

    /** Goes by this name in this role (main or extra). */
    public boolean hasNameFor(Role r, String name) {
        if (name == null) return false;
        return namesFor(r).stream().anyMatch(n -> n.trim().equalsIgnoreCase(name.trim()));
    }

    public void addExtraName(Role r, String name) {
        String n = name == null ? "" : name.trim().replace("\n", " ");
        if (n.isEmpty() || hasNameFor(r, n)) return;
        rolePartyNames = (rolePartyNames == null || rolePartyNames.isBlank() ? "" : rolePartyNames + "\n") + r.name() + "+=" + n;
    }

    public void removeExtraName(Role r, String name) {
        if (rolePartyNames == null) return;
        StringBuilder sb = new StringBuilder();
        for (String line : rolePartyNames.split("\n")) {
            if (line.equalsIgnoreCase(r.name() + "+=" + (name == null ? "" : name.trim()))) continue;
            sb.append(sb.length() == 0 ? "" : "\n").append(line);
        }
        rolePartyNames = sb.length() == 0 ? null : sb.toString();
    }

    /** Sets their name in a role's tab; blank or the same as partyName clears it. Extra names are kept. */
    public void setPartyNameFor(Role r, String name) {
        Map<String, String> m = rolePartyNameMap();
        String n = name == null ? "" : name.trim().replace("\n", " ");
        if (n.isEmpty() || (partyName != null && n.equalsIgnoreCase(partyName.trim()))) m.remove(r.name());
        else m.put(r.name(), n);
        StringBuilder sb = new StringBuilder();
        for (var e : m.entrySet()) sb.append(sb.length() == 0 ? "" : "\n").append(e.getKey()).append('=').append(e.getValue());
        if (rolePartyNames != null)
            for (String line : rolePartyNames.split("\n")) if (line.contains("+=")) sb.append(sb.length() == 0 ? "" : "\n").append(line);
        rolePartyNames = sb.length() == 0 ? null : sb.toString();
    }

    /** Renames this person (their main name and their names in each role) from one name to another. */
    public boolean renameParty(String from, String to) {
        String f = from.trim(), t = to.trim().replace("\n", " ");
        boolean changed = false;
        if (partyName != null && partyName.trim().equalsIgnoreCase(f)) { partyName = t; changed = true; }
        if (rolePartyNames != null) {
            StringBuilder sb = new StringBuilder();
            for (String line : rolePartyNames.split("\n")) {
                int i = line.indexOf('=');
                if (i > 0 && line.substring(i + 1).trim().equalsIgnoreCase(f)) { line = line.substring(0, i + 1) + t; changed = true; }
                sb.append(sb.length() == 0 ? "" : "\n").append(line);
            }
            rolePartyNames = sb.toString();
        }
        return changed;
    }

    public String getMergedInto() { return mergedInto; }
    public void setMergedInto(String v) { mergedInto = v; }

    public boolean isPortalUser() {
        return role != null && role.isPortal();
    }

    /** Every department of a staff user (the main one first). */
    public Set<Department> departments() {
        Set<Department> out = new LinkedHashSet<>();
        if (role != Role.STAFF) return out;
        if (department != null) out.add(department);
        for (String d : split(extraDepartments))
            try { out.add(Department.valueOf(d)); } catch (IllegalArgumentException ignored) { /* old value */ }
        return out;
    }

    public boolean hasDepartment(Department d) {
        return d != null && departments().contains(d);
    }

    /** Works in the Automobile business (any of its departments). */
    public boolean inAuto() {
        return departments().stream().anyMatch(Department::isAuto);
    }

    /** Has at least one of the given departments. */
    public boolean hasAnyDepartment(Department... ds) {
        for (Department d : ds) if (hasDepartment(d)) return true;
        return false;
    }

    /** Every portal role of this login: the main role if it is a portal role, then the extra ones. */
    public List<Role> portalRoles() {
        Set<Role> out = new LinkedHashSet<>();
        if (role != null && role.isPortal()) out.add(role);
        for (String r : split(extraRoles))
            try { Role x = Role.valueOf(r); if (x.isPortal()) out.add(x); } catch (IllegalArgumentException ignored) { /* old value */ }
        return new ArrayList<>(out);
    }

    /**
     * A read-only copy of this user acting in one of their portal roles, for working out what that portal shows.
     * Never saved: changes to the account go through the real user.
     */
    /** Acting in a role under one of its names (an extra name, e.g. their school as a customer). */
    public User actingAs(Role r, String name) {
        User c = actingAs(r);
        if (name != null && hasNameFor(r, name))
            for (String n : namesFor(r)) if (n.equalsIgnoreCase(name.trim())) c.partyName = n;
        return c;
    }

    public User actingAs(Role r) {
        User c = new User();
        c.id = id; c.username = username; c.email = email; c.role = r; c.department = null; c.active = active;
        c.partyName = partyName; c.mustChangePassword = mustChangePassword; c.createdAt = createdAt;
        c.extraRoles = extraRoles; c.passwordHash = "";
        c.partyName = partyNameFor(r); c.rolePartyNames = rolePartyNames;
        return c;
    }

    private static List<String> split(String csv) {
        List<String> out = new ArrayList<>();
        if (csv == null) return out;
        for (String x : csv.split("[,\\s]+")) if (!x.isBlank()) out.add(x.trim().toUpperCase(Locale.ROOT));
        return out;
    }

    public enum Role {
        SUPER_ADMIN, ADMIN, STAFF, CUSTOMER, TECHNICIAN, SUPPLIER, MARKETER, AUTO_CUSTOMER, AUTO_CLIENT, AUTO_VENDOR, AUTO_MARKETER,
        /** A finance customer's guarantor: fills in their own Schedule D and documents (Agreement clause 5.7). */
        GUARANTOR;

        public boolean isPortal() {
            return this != SUPER_ADMIN && this != ADMIN && this != STAFF;
        }
    }

    public enum Department {
        SALES, FINANCE, OPERATIONS, LEGAL_HR, AUTOMOBILE, ACCOUNTS, AUTO_SALES, AUTO_FINANCE, AUTO_OPERATIONS,
        /** Health, Safety and Environment, for both businesses (Solar and Automobile). */
        SAFETY;

        /** The Automobile business's departments: AUTOMOBILE (all of it) and its Sales, Finance and Operations. */
        public boolean isAuto() {
            return this == AUTOMOBILE || this == AUTO_SALES || this == AUTO_FINANCE || this == AUTO_OPERATIONS;
        }
    }
}
