package com.empire.investments.ops;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** One payment reminder that went out (invoice, instalment or referral payout, and which stage), so each is sent once. */
@Entity
@Table(name = "due_payment_reminders", uniqueConstraints = @UniqueConstraint(name = "uk_due_reminder", columnNames = {"reminder_key"}))
public class DueReminder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** e.g. "inv|INV-0003|2026-12-20|due" or "inst|SL-0002|4|soon". */
    @Column(name = "reminder_key", length = 120, nullable = false)
    private String reminderKey;
    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt;

    public Long getId() { return id; }
    public String getReminderKey() { return reminderKey; }
    public void setReminderKey(String v) { reminderKey = v; }
    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime v) { sentAt = v; }
}
