package com.empire.investments.portal;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * One message in the conversation between a portal user (customer, technician, supplier or marketer)
 * and Empire. Each portal login has one conversation, keyed by its username.
 */
@Entity
@Table(name = "portal_messages", indexes = {
        @Index(name = "ix_pm_thread", columnList = "thread_username"),
        @Index(name = "ix_pm_role", columnList = "party_role")})
public class PortalMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The portal user's username: one conversation per portal login. */
    @Column(name = "thread_username", nullable = false, length = 50)
    private String threadUsername;

    @Column(name = "party_role", nullable = false, length = 20)
    private String partyRole;

    @Column(name = "party_name", length = 150)
    private String partyName;

    /** True when Empire staff wrote it, false when the portal user did. */
    @Column(name = "from_staff", nullable = false)
    private boolean fromStaff;

    /** Username of whoever wrote it. */
    @Column(nullable = false, length = 50)
    private String author;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    /** Optional photo or PDF, stored as a private portal document. */
    @Column(name = "document_id")
    private Long documentId;

    /** When the other side opened it. */
    @Column(name = "read_at")
    private LocalDateTime readAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public String getThreadUsername() { return threadUsername; }
    public void setThreadUsername(String v) { threadUsername = v; }
    public String getPartyRole() { return partyRole; }
    public void setPartyRole(String v) { partyRole = v; }
    public String getPartyName() { return partyName; }
    public void setPartyName(String v) { partyName = v; }
    public boolean isFromStaff() { return fromStaff; }
    public void setFromStaff(boolean v) { fromStaff = v; }
    public String getAuthor() { return author; }
    public void setAuthor(String v) { author = v; }
    public String getBody() { return body; }
    public void setBody(String v) { body = v; }
    public Long getDocumentId() { return documentId; }
    public void setDocumentId(Long v) { documentId = v; }
    public LocalDateTime getReadAt() { return readAt; }
    public void setReadAt(LocalDateTime v) { readAt = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
