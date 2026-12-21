package com.empire.investments.portal;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/** A file uploaded on a portal (ID, bank statement, site photo, supplier invoice ...). Stored privately. */
@Entity
@Table(name = "portal_documents", indexes = {
        @Index(name = "ix_pd_owner", columnList = "owner_username"),
        @Index(name = "ix_pd_submission", columnList = "submission_id")})
public class PortalDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_username", nullable = false, length = 50)
    private String ownerUsername;

    @Column(name = "owner_role", nullable = false, length = 20)
    private String ownerRole;

    @Column(name = "party_name", length = 150)
    private String partyName;

    @Column(name = "submission_id")
    private Long submissionId;

    /** e.g. ID, BVN_SLIP, PROOF_OF_ADDRESS, BANK_STATEMENT, HR_LETTER, GUARANTOR_1_ID, SITE_PHOTO, SUPPLIER_INVOICE */
    @Column(name = "doc_type", nullable = false, length = 40)
    private String docType;

    @Column(name = "storage_key", nullable = false, length = 300)
    private String storageKey;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "content_type", length = 100)
    private String contentType;

    @Column(name = "size_bytes")
    private long sizeBytes;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public String getOwnerUsername() { return ownerUsername; }
    public void setOwnerUsername(String v) { ownerUsername = v; }
    public String getOwnerRole() { return ownerRole; }
    public void setOwnerRole(String v) { ownerRole = v; }
    public String getPartyName() { return partyName; }
    public void setPartyName(String v) { partyName = v; }
    public Long getSubmissionId() { return submissionId; }
    public void setSubmissionId(Long v) { submissionId = v; }
    public String getDocType() { return docType; }
    public void setDocType(String v) { docType = v; }
    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String v) { storageKey = v; }
    public String getFileName() { return fileName; }
    public void setFileName(String v) { fileName = v; }
    public String getContentType() { return contentType; }
    public void setContentType(String v) { contentType = v; }
    public long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(long v) { sizeBytes = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
