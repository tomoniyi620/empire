package com.empire.investments.recorddocs;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** A document attached to one record of a tab (a contract, licence, certificate, letter ...). Kept in private storage. */
@Entity
@Table(name = "record_documents", indexes = @Index(name = "idx_recdoc_record", columnList = "sheet,record_key"))
public class RecordDoc {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 60, nullable = false)
    private String sheet;
    @Column(name = "record_key", length = 60, nullable = false)
    private String recordKey;

    @Column(name = "file_name", length = 150)
    private String fileName;
    @Column(name = "content_type", length = 100)
    private String contentType;
    @Column(name = "size_bytes")
    private long sizeBytes;
    @Column(name = "storage_key", length = 300, nullable = false)
    private String storageKey;

    @Column(name = "uploaded_by", length = 50)
    private String uploadedBy;
    @Column(name = "uploaded_at", nullable = false)
    private LocalDateTime uploadedAt;

    public Long getId() { return id; }
    public String getSheet() { return sheet; }
    public void setSheet(String v) { sheet = v; }
    public String getRecordKey() { return recordKey; }
    public void setRecordKey(String v) { recordKey = v; }
    public String getFileName() { return fileName; }
    public void setFileName(String v) { fileName = v; }
    public String getContentType() { return contentType; }
    public void setContentType(String v) { contentType = v; }
    public long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(long v) { sizeBytes = v; }
    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String v) { storageKey = v; }
    public String getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(String v) { uploadedBy = v; }
    public LocalDateTime getUploadedAt() { return uploadedAt; }
    public void setUploadedAt(LocalDateTime v) { uploadedAt = v; }
}
