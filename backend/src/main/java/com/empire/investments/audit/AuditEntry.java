package com.empire.investments.audit;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** One thing a user did: signed in or out, added, changed or deleted a record, approved a form, uploaded a file... */
@Entity
@Table(name = "audit_log", indexes = {
        @Index(name = "idx_audit_at", columnList = "at"),
        @Index(name = "idx_audit_user", columnList = "username")})
public class AuditEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDateTime at;

    @Column(length = 50)
    private String username;

    @Column(length = 20)
    private String role;

    @Column(length = 20)
    private String department;

    @Column(length = 45)
    private String ip;

    @Column(length = 10)
    private String method;

    @Column(length = 300)
    private String path;

    @Column(length = 200)
    private String action;

    @Column(length = 200)
    private String target;

    @Column(columnDefinition = "TEXT")
    private String details;

    private int status;

    public Long getId() { return id; }
    public LocalDateTime getAt() { return at; }
    public void setAt(LocalDateTime at) { this.at = at; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
    public String getMethod() { return method; }
    public void setMethod(String method) { this.method = method; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getTarget() { return target; }
    public void setTarget(String target) { this.target = target; }
    public String getDetails() { return details; }
    public void setDetails(String details) { this.details = details; }
    public int getStatus() { return status; }
    public void setStatus(int status) { this.status = status; }
}
