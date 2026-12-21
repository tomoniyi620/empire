package com.empire.investments.notify;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** A phone or computer that asked for notifications for a login (the browser's push subscription). */
@Entity
@Table(name = "push_subscriptions", indexes = @Index(name = "ix_push_user", columnList = "username"))
public class PushSubscription {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(length = 50, nullable = false)
    private String username;
    /** The push service address for this device; unique per browser install. */
    @Column(length = 700, nullable = false, unique = true)
    private String endpoint;
    @Column(length = 200, nullable = false)
    private String p256dh;
    @Column(length = 100, nullable = false)
    private String auth;
    @Column(name = "user_agent", length = 200)
    private String userAgent;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "last_sent_at")
    private LocalDateTime lastSentAt;

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public void setUsername(String v) { username = v; }
    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String v) { endpoint = v; }
    public String getP256dh() { return p256dh; }
    public void setP256dh(String v) { p256dh = v; }
    public String getAuth() { return auth; }
    public void setAuth(String v) { auth = v; }
    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String v) { userAgent = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime v) { createdAt = v; }
    public LocalDateTime getLastSentAt() { return lastSentAt; }
    public void setLastSentAt(LocalDateTime v) { lastSentAt = v; }
}
