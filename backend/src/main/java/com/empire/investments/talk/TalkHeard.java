package com.empire.investments.talk;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** Someone played a clip (for the log: who has heard it, and for unread counts). */
@Entity
@Table(name = "talk_heard", uniqueConstraints = @UniqueConstraint(name = "uk_talk_heard", columnNames = {"clip_id", "username"}),
        indexes = @Index(name = "idx_talk_heard_user", columnList = "username"))
public class TalkHeard {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "clip_id", nullable = false)
    private Long clipId;
    @Column(nullable = false, length = 100)
    private String username;
    @Column(name = "heard_at", nullable = false)
    private LocalDateTime heardAt;

    public TalkHeard() {}
    public TalkHeard(Long clipId, String username, LocalDateTime heardAt) {
        this.clipId = clipId;
        this.username = username;
        this.heardAt = heardAt;
    }
    public Long getId() { return id; }
    public Long getClipId() { return clipId; }
    public String getUsername() { return username; }
    public LocalDateTime getHeardAt() { return heardAt; }
}
