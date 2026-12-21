package com.empire.investments.notify;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** One "the ball is in your court" notice for a login, shown under the bell and sent to their phones. */
@Entity
@Table(name = "notifications", indexes = @Index(name = "ix_notice_user", columnList = "username, created_at"))
public class Notice {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(length = 50, nullable = false)
    private String username;
    @Column(length = 150, nullable = false)
    private String title;
    @Column(length = 500)
    private String body;
    /** Page to open, e.g. /staff/sheet/?s=Leads */
    @Column(length = 300)
    private String url;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "read_at")
    private LocalDateTime readAt;

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public void setUsername(String v) { username = v; }
    public String getTitle() { return title; }
    public void setTitle(String v) { title = v; }
    public String getBody() { return body; }
    public void setBody(String v) { body = v; }
    public String getUrl() { return url; }
    public void setUrl(String v) { url = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime v) { createdAt = v; }
    public LocalDateTime getReadAt() { return readAt; }
    public void setReadAt(LocalDateTime v) { readAt = v; }
}
