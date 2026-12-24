package com.empire.investments.talk;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** One walkie-talkie voice clip: who spoke, in which channel, when and for how long. The audio is in private storage. */
@Entity
@Table(name = "talk_clips", indexes = {@Index(name = "idx_talk_channel", columnList = "channel"), @Index(name = "idx_talk_created", columnList = "created_at")})
public class TalkClip {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 120)
    private String channel;
    @Column(name = "from_user", nullable = false, length = 100)
    private String fromUser;
    @Column(name = "from_name", length = 150)
    private String fromName;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "duration_ms")
    private int durationMs;
    @Column(name = "content_type", length = 60)
    private String contentType;
    @Column(name = "size_bytes")
    private long sizeBytes;
    @Column(name = "storage_key", length = 200)
    private String storageKey;
    /** Kept: not deleted after 90 days (an admin chose to save it, with a reason). */
    @Column(name = "kept")
    private Boolean kept;
    @Column(name = "kept_by", length = 100)
    private String keptBy;
    @Column(name = "kept_at")
    private LocalDateTime keptAt;
    @Column(name = "kept_reason", length = 300)
    private String keptReason;

    public Long getId() { return id; }
    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }
    public String getFromUser() { return fromUser; }
    public void setFromUser(String fromUser) { this.fromUser = fromUser; }
    public String getFromName() { return fromName; }
    public void setFromName(String fromName) { this.fromName = fromName; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public int getDurationMs() { return durationMs; }
    public void setDurationMs(int durationMs) { this.durationMs = durationMs; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String storageKey) { this.storageKey = storageKey; }
    public boolean isKept() { return Boolean.TRUE.equals(kept); }
    public void setKept(boolean kept) { this.kept = kept; }
    public String getKeptBy() { return keptBy; }
    public void setKeptBy(String keptBy) { this.keptBy = keptBy; }
    public LocalDateTime getKeptAt() { return keptAt; }
    public void setKeptAt(LocalDateTime keptAt) { this.keptAt = keptAt; }
    public String getKeptReason() { return keptReason; }
    public void setKeptReason(String keptReason) { this.keptReason = keptReason; }
}
