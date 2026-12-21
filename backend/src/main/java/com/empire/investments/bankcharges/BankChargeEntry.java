package com.empire.investments.bankcharges;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One outgoing transfer the app has charged bank charges for (each transfer is charged once). */
@Entity
@Table(name = "bank_charge_entries", uniqueConstraints = @UniqueConstraint(name = "uk_bank_charge_entry", columnNames = {"entry_key"}))
public class BankChargeEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** sheet|key|part|n, e.g. "Expenses|EXP-0004|pay|1" or "Purchase_Orders|PO-0002|deposit|2". */
    @Column(name = "entry_key", length = 160, nullable = false)
    private String entryKey;
    @Column(length = 7, nullable = false)
    private String month;
    @Column(name = "source_sheet", length = 40, nullable = false)
    private String sourceSheet;
    @Column(name = "source_key", length = 40, nullable = false)
    private String sourceKey;
    @Column(length = 20, nullable = false)
    private String part;
    @Column(name = "tx_date")
    private LocalDate txDate;
    private double amount;
    private double fee;
    private double vat;
    private double stamp;
    private double levy;
    /** What it was for, e.g. "Expense: Office rent to Bola". */
    @Column(length = 200)
    private String label;
    /** The row the charge is booked on: the month's Bank charges expense, or a bank charges misc cost. */
    @Column(name = "charged_to", length = 40)
    private String chargedTo;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public String getEntryKey() { return entryKey; }
    public void setEntryKey(String v) { entryKey = v; }
    public String getMonth() { return month; }
    public void setMonth(String v) { month = v; }
    public String getSourceSheet() { return sourceSheet; }
    public void setSourceSheet(String v) { sourceSheet = v; }
    public String getSourceKey() { return sourceKey; }
    public void setSourceKey(String v) { sourceKey = v; }
    public String getPart() { return part; }
    public void setPart(String v) { part = v; }
    public LocalDate getTxDate() { return txDate; }
    public void setTxDate(LocalDate v) { txDate = v; }
    public double getAmount() { return amount; }
    public void setAmount(double v) { amount = v; }
    public double getFee() { return fee; }
    public void setFee(double v) { fee = v; }
    public double getVat() { return vat; }
    public void setVat(double v) { vat = v; }
    public double getStamp() { return stamp; }
    public void setStamp(double v) { stamp = v; }
    public double getLevy() { return levy; }
    public void setLevy(double v) { levy = v; }
    public String getLabel() { return label; }
    public void setLabel(String v) { label = v; }
    public String getChargedTo() { return chargedTo; }
    public void setChargedTo(String v) { chargedTo = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime v) { createdAt = v; }
    public double total() { return fee + vat + stamp + levy; }
}
