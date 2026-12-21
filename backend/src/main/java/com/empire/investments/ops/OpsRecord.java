package com.empire.investments.ops;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * One row of an operations sheet (Leads, Sales, Payments, Work_Orders ...).
 * The typed-in values are kept as JSON, keyed by the column keys in ops-schema.json.
 * Calculated columns are never stored: OpsCalculator works them out on every read.
 */
@Entity
@Table(name = "ops_records",
        uniqueConstraints = @UniqueConstraint(name = "uk_ops_sheet_key", columnNames = {"sheet", "record_key"}),
        indexes = @Index(name = "ix_ops_sheet_row", columnList = "sheet,row_no"))
public class OpsRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 40)
    private String sheet;

    /** The record's ID as shown to people (SL-0001, PAY-00002 ...) or an internal key for line sheets. */
    @Column(name = "record_key", nullable = false, length = 60)
    private String recordKey;

    /** Position, matching the workbook row (1 = first data row). Keeps the workbook order. */
    @Column(name = "row_no", nullable = false)
    private int rowNo;

    @Lob
    @Column(name = "data_json", nullable = false, columnDefinition = "LONGTEXT")
    private String dataJson;

    @Column(name = "created_by", length = 50)
    private String createdBy;

    @Column(name = "updated_by", length = 50)
    private String updatedBy;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public String getSheet() { return sheet; }
    public void setSheet(String sheet) { this.sheet = sheet; }
    public String getRecordKey() { return recordKey; }
    public void setRecordKey(String recordKey) { this.recordKey = recordKey; }
    public int getRowNo() { return rowNo; }
    public void setRowNo(int rowNo) { this.rowNo = rowNo; }
    public String getDataJson() { return dataJson; }
    public void setDataJson(String dataJson) { this.dataJson = dataJson; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
