package com.empire.investments.portal;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * A form filled in on an outside portal: finance application, Schedule C sign-off, MOU acceptance,
 * QA/QC checklist, installed equipment record, PO confirmation, marketer details, a new lead,
 * a customer's problem report or anyone's feedback.
 * Staff review each one; approving copies the agreed details into the operations tabs.
 */
@Entity
@Table(name = "portal_submissions", indexes = {
        @Index(name = "ix_ps_owner", columnList = "owner_username"),
        @Index(name = "ix_ps_status", columnList = "status")})
public class PortalSubmission {

    public enum Type {
        FINANCE_APPLICATION, SCHEDULE_C_CUSTOMER, MOU_ACCEPTANCE, QAQC, SCHEDULE_C_INSTALLER,
        PO_CONFIRMATION, MARKETER_PROFILE, LEAD, ISSUE_REPORT, FEEDBACK, SITE_ASSESSMENT,
        /** A solar marketer bringing in another marketer (Sales approves; the recruiter earns an override on their sales). */
        MARKETER_REFERRAL,
        /** A guarantor's own Schedule D, details and documents, for a customer's finance application (Finance verifies). */
        GUARANTOR_FORM
    }

    public enum Status { DRAFT, SUBMITTED, APPROVED, REJECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_username", nullable = false, length = 50)
    private String ownerUsername;

    @Column(name = "owner_role", nullable = false, length = 20)
    private String ownerRole;

    @Column(name = "party_name", length = 150)
    private String partyName;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(nullable = false, length = 30)
    private Type type;

    /** Sale ID, WO number or PO number the form is about (empty for profile and leads). */
    @Column(name = "ref_key", length = 60)
    private String refKey;

    @Enumerated(EnumType.STRING)
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private Status status = Status.DRAFT;

    @Lob
    @Column(name = "data_json", nullable = false, columnDefinition = "LONGTEXT")
    private String dataJson = "{}";

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    @Column(name = "reviewed_by", length = 50)
    private String reviewedBy;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "review_note", length = 1000)
    private String reviewNote;

    /** What approving did, e.g. "Created lead LD-0007". */
    @Column(name = "result_note", length = 1000)
    private String resultNote;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public String getOwnerUsername() { return ownerUsername; }
    public void setOwnerUsername(String v) { ownerUsername = v; }
    public String getOwnerRole() { return ownerRole; }
    public void setOwnerRole(String v) { ownerRole = v; }
    public String getPartyName() { return partyName; }
    public void setPartyName(String v) { partyName = v; }
    public Type getType() { return type; }
    public void setType(Type v) { type = v; }
    public String getRefKey() { return refKey; }
    public void setRefKey(String v) { refKey = v; }
    public Status getStatus() { return status; }
    public void setStatus(Status v) { status = v; }
    public String getDataJson() { return dataJson; }
    public void setDataJson(String v) { dataJson = v; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime v) { submittedAt = v; }
    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String v) { reviewedBy = v; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime v) { reviewedAt = v; }
    public String getReviewNote() { return reviewNote; }
    public void setReviewNote(String v) { reviewNote = v; }
    public String getResultNote() { return resultNote; }
    public void setResultNote(String v) { resultNote = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
