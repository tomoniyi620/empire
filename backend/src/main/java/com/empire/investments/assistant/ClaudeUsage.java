package com.empire.investments.assistant;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** One call to Claude: who, for what, the tokens it used and what it cost (US dollars, at list price). */
@Entity
@Table(name = "claude_usage", indexes = @Index(name = "ix_claude_usage_at", columnList = "at"))
public class ClaudeUsage {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private LocalDateTime at;
    @Column(nullable = false, length = 100)
    private String username;
    /** Ask Empire, Video command or Music ideas. */
    @Column(nullable = false, length = 40)
    private String feature;
    @Column(name = "input_tokens") private long inputTokens;
    @Column(name = "output_tokens") private long outputTokens;
    @Column(name = "cache_write_tokens") private long cacheWriteTokens;
    @Column(name = "cache_read_tokens") private long cacheReadTokens;
    @Column(name = "web_searches") private long webSearches;
    @Column(name = "cost_usd", nullable = false) private double costUsd;

    public Long getId() { return id; }
    public LocalDateTime getAt() { return at; }
    public void setAt(LocalDateTime v) { at = v; }
    public String getUsername() { return username; }
    public void setUsername(String v) { username = v; }
    public String getFeature() { return feature; }
    public void setFeature(String v) { feature = v; }
    public long getInputTokens() { return inputTokens; }
    public void setInputTokens(long v) { inputTokens = v; }
    public long getOutputTokens() { return outputTokens; }
    public void setOutputTokens(long v) { outputTokens = v; }
    public long getCacheWriteTokens() { return cacheWriteTokens; }
    public void setCacheWriteTokens(long v) { cacheWriteTokens = v; }
    public long getCacheReadTokens() { return cacheReadTokens; }
    public void setCacheReadTokens(long v) { cacheReadTokens = v; }
    public long getWebSearches() { return webSearches; }
    public void setWebSearches(long v) { webSearches = v; }
    public double getCostUsd() { return costUsd; }
    public void setCostUsd(double v) { costUsd = v; }
}
