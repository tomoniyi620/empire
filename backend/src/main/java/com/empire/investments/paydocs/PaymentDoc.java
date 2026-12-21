package com.empire.investments.paydocs;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A payment receipt or proof of payment, filed by business, month and money in / out, and linked to its payment record. */
@Entity
@Table(name = "payment_documents", indexes = {
        @Index(name = "idx_paydoc_date", columnList = "doc_date"),
        @Index(name = "idx_paydoc_link", columnList = "linked_sheet,linked_key"),
        @Index(name = "idx_paydoc_sha", columnList = "sha256")})
public class PaymentDoc {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "uploaded_at", nullable = false)
    private LocalDateTime uploadedAt;
    @Column(name = "uploaded_by", length = 50)
    private String uploadedBy;

    /** SOLAR, AUTOMOBILE or COMPANY */
    @Column(length = 20, nullable = false)
    private String business;
    /** IN (money received), OUT (money paid) or null when not known yet */
    @Column(length = 3)
    private String direction;
    @Column(name = "doc_date")
    private LocalDate docDate;
    private Double amount;
    /** Who paid us (money in) or whom we paid (money out). */
    @Column(length = 150)
    private String party;
    @Column(name = "transaction_ref", length = 80)
    private String transactionRef;
    @Column(length = 500)
    private String notes;

    @Column(name = "file_name", length = 150)
    private String fileName;
    @Column(name = "content_type", length = 60)
    private String contentType;
    @Column(name = "size_bytes")
    private long sizeBytes;
    @Column(name = "storage_key", length = 300, nullable = false)
    private String storageKey;
    @Column(length = 64)
    private String sha256;
    /** What was read from the file: "PDF text" or "Typed in". */
    @Column(name = "read_from", length = 20)
    private String readFrom;
    @Column(name = "extracted_text", columnDefinition = "TEXT")
    private String extractedText;

    @Column(name = "linked_sheet", length = 60)
    private String linkedSheet;
    @Column(name = "linked_key", length = 60)
    private String linkedKey;
    @Column(name = "linked_by", length = 50)
    private String linkedBy;
    @Column(name = "linked_at")
    private LocalDateTime linkedAt;
    /** What linking filled in on the payment record, e.g. "reference_receipt_no; payment_date". */
    @Column(name = "filled", length = 200)
    private String filled;

    /** Where it came from: null (filed by staff), PORTAL (proof of payment from a customer or fleet operator) or
     *  CLAIM (a receipt an employee paid out of pocket, for reimbursement). */
    @Column(length = 10)
    private String origin;
    /** Portal uploads: the portal role it was sent from, e.g. CUSTOMER or AUTO_VENDOR. */
    @Column(name = "submitter_role", length = 20)
    private String submitterRole;
    /** Claims: SUBMITTED, APPROVED, REJECTED or PAID. */
    @Column(name = "claim_status", length = 12)
    private String claimStatus;
    @Column(name = "decided_by", length = 50)
    private String decidedBy;
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;
    @Column(name = "decision_note", length = 300)
    private String decisionNote;
    /** Claims: how the employee was paid back. */
    @Column(name = "paid_ref", length = 80)
    private String paidRef;
    @Column(name = "paid_on")
    private LocalDate paidOn;

    public String getOrigin() { return origin; }
    public void setOrigin(String v) { origin = v; }
    public String getSubmitterRole() { return submitterRole; }
    public void setSubmitterRole(String v) { submitterRole = v; }
    public String getClaimStatus() { return claimStatus; }
    public void setClaimStatus(String v) { claimStatus = v; }
    public String getDecidedBy() { return decidedBy; }
    public void setDecidedBy(String v) { decidedBy = v; }
    public LocalDateTime getDecidedAt() { return decidedAt; }
    public void setDecidedAt(LocalDateTime v) { decidedAt = v; }
    public String getDecisionNote() { return decisionNote; }
    public void setDecisionNote(String v) { decisionNote = v; }
    public String getPaidRef() { return paidRef; }
    public void setPaidRef(String v) { paidRef = v; }
    public LocalDate getPaidOn() { return paidOn; }
    public void setPaidOn(LocalDate v) { paidOn = v; }

    public Long getId() { return id; }
    public LocalDateTime getUploadedAt() { return uploadedAt; }
    public void setUploadedAt(LocalDateTime v) { uploadedAt = v; }
    public String getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(String v) { uploadedBy = v; }
    public String getBusiness() { return business; }
    public void setBusiness(String v) { business = v; }
    public String getDirection() { return direction; }
    public void setDirection(String v) { direction = v; }
    public LocalDate getDocDate() { return docDate; }
    public void setDocDate(LocalDate v) { docDate = v; }
    public Double getAmount() { return amount; }
    public void setAmount(Double v) { amount = v; }
    public String getParty() { return party; }
    public void setParty(String v) { party = v; }
    public String getTransactionRef() { return transactionRef; }
    public void setTransactionRef(String v) { transactionRef = v; }
    public String getNotes() { return notes; }
    public void setNotes(String v) { notes = v; }
    public String getFileName() { return fileName; }
    public void setFileName(String v) { fileName = v; }
    public String getContentType() { return contentType; }
    public void setContentType(String v) { contentType = v; }
    public long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(long v) { sizeBytes = v; }
    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String v) { storageKey = v; }
    public String getSha256() { return sha256; }
    public void setSha256(String v) { sha256 = v; }
    public String getReadFrom() { return readFrom; }
    public void setReadFrom(String v) { readFrom = v; }
    public String getExtractedText() { return extractedText; }
    public void setExtractedText(String v) { extractedText = v; }
    public String getLinkedSheet() { return linkedSheet; }
    public void setLinkedSheet(String v) { linkedSheet = v; }
    public String getLinkedKey() { return linkedKey; }
    public void setLinkedKey(String v) { linkedKey = v; }
    public String getLinkedBy() { return linkedBy; }
    public void setLinkedBy(String v) { linkedBy = v; }
    public LocalDateTime getLinkedAt() { return linkedAt; }
    public void setLinkedAt(LocalDateTime v) { linkedAt = v; }
    public String getFilled() { return filled; }
    public void setFilled(String v) { filled = v; }
}
