package com.empire.investments.training;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** How much of one training video one staff member has watched (only the parts actually played count). */
@Entity
@Table(name = "training_video_watches", uniqueConstraints = @UniqueConstraint(name = "uk_video_watch", columnNames = {"username", "video_key"}))
public class VideoWatch {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 100)
    private String username;
    @Column(name = "video_key", nullable = false, length = 60)
    private String videoKey;
    /** Seconds actually played (skipping ahead adds nothing), never more than the video's length. */
    @Column(name = "watched_seconds", nullable = false)
    private double watchedSeconds;
    @Column(name = "duration_seconds", nullable = false)
    private double durationSeconds;
    @Column(name = "first_played", nullable = false)
    private LocalDateTime firstPlayed;
    @Column(name = "last_played", nullable = false)
    private LocalDateTime lastPlayed;
    /** When 90% had been played: the video counts as watched. */
    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public void setUsername(String v) { username = v; }
    public String getVideoKey() { return videoKey; }
    public void setVideoKey(String v) { videoKey = v; }
    public double getWatchedSeconds() { return watchedSeconds; }
    public void setWatchedSeconds(double v) { watchedSeconds = v; }
    public double getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(double v) { durationSeconds = v; }
    public LocalDateTime getFirstPlayed() { return firstPlayed; }
    public void setFirstPlayed(LocalDateTime v) { firstPlayed = v; }
    public LocalDateTime getLastPlayed() { return lastPlayed; }
    public void setLastPlayed(LocalDateTime v) { lastPlayed = v; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime v) { completedAt = v; }

    /** Share played, 0 to 1. */
    public double share() { return durationSeconds <= 0 ? 0 : Math.min(1, watchedSeconds / durationSeconds); }
}
