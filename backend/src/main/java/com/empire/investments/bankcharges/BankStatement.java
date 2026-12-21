package com.empire.investments.bankcharges;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** A month of bank charges: the Bank charges expense row the app keeps, and the bank statement Accounts submits. */
@Entity
@Table(name = "bank_statements", uniqueConstraints = @UniqueConstraint(name = "uk_bank_statement_month", columnNames = {"month"}))
public class BankStatement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(length = 7, nullable = false)
    private String month;
    /** The Expenses row holding the month's bank charges (not those on misc costs). */
    @Column(name = "expense_key", length = 40)
    private String expenseKey;
    @Column(name = "file_name", length = 160)
    private String fileName;
    @Column(name = "content_type", length = 120)
    private String contentType;
    @Column(name = "storage_key", length = 300)
    private String storageKey;
    @Column(name = "size_bytes")
    private Long sizeBytes;
    /** Totals typed from the statement; null until submitted. */
    @Column(name = "stmt_fees")
    private Double stmtFees;
    @Column(name = "stmt_vat")
    private Double stmtVat;
    @Column(name = "stmt_stamp")
    private Double stmtStamp;
    @Column(name = "stmt_levy")
    private Double stmtLevy;
    @Column(length = 1000)
    private String notes;
    @Column(name = "submitted_by", length = 80)
    private String submittedBy;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    public Long getId() { return id; }
    public String getMonth() { return month; }
    public void setMonth(String v) { month = v; }
    public String getExpenseKey() { return expenseKey; }
    public void setExpenseKey(String v) { expenseKey = v; }
    public String getFileName() { return fileName; }
    public void setFileName(String v) { fileName = v; }
    public String getContentType() { return contentType; }
    public void setContentType(String v) { contentType = v; }
    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String v) { storageKey = v; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long v) { sizeBytes = v; }
    public Double getStmtFees() { return stmtFees; }
    public void setStmtFees(Double v) { stmtFees = v; }
    public Double getStmtVat() { return stmtVat; }
    public void setStmtVat(Double v) { stmtVat = v; }
    public Double getStmtStamp() { return stmtStamp; }
    public void setStmtStamp(Double v) { stmtStamp = v; }
    public Double getStmtLevy() { return stmtLevy; }
    public void setStmtLevy(Double v) { stmtLevy = v; }
    public String getNotes() { return notes; }
    public void setNotes(String v) { notes = v; }
    public String getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(String v) { submittedBy = v; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime v) { submittedAt = v; }
    public boolean submitted() { return stmtFees != null; }
}
