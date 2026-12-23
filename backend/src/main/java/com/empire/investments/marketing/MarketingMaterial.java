package com.empire.investments.marketing;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * A video, picture or PDF that Empire gives its marketers to download and share on social media, with a suggested
 * caption. The file is kept in public storage so a marketer can also share its link.
 */
@Entity
@Table(name = "marketing_materials")
public class MarketingMaterial {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String title;

    /** Suggested words for the post. */
    @Column(length = 2000)
    private String caption;

    /** VIDEO, IMAGE or PDF */
    @Column(nullable = false, length = 10)
    private String kind;

    /** SOLAR (solar marketers), AUTO (automobile marketers) or BOTH */
    @Column(nullable = false, length = 10)
    private String audience;

    @Column(name = "file_name", length = 160)
    private String fileName;
    @Column(name = "content_type", length = 60)
    private String contentType;
    @Column(name = "size_bytes")
    private long sizeBytes;
    @Column(name = "storage_key", nullable = false, length = 300)
    private String storageKey;
    @Column(nullable = false, length = 500)
    private String url;

    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** Times marketers downloaded or shared it. */
    @Column(nullable = false)
    private int downloads;

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCaption() { return caption; }
    public void setCaption(String caption) { this.caption = caption; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public String getAudience() { return audience; }
    public void setAudience(String audience) { this.audience = audience; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String storageKey) { this.storageKey = storageKey; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public int getDownloads() { return downloads; }
    public void setDownloads(int downloads) { this.downloads = downloads; }
}
