package com.empire.investments.broadcast;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A message from Empire to everyone in the chosen groups (customers, technicians, staff ...), such as a holiday
 * greeting. It starts as a draft and goes out only when an admin approves it. {first_name} in the message is
 * replaced with each person's first name, so everyone sees it addressed to them.
 */
@Entity
@Table(name = "broadcasts")
public class Broadcast {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(nullable = false, length = 3000)
    private String message;

    /** Comma list of groups: CUSTOMER, TECHNICIAN, ..., STAFF, ADMINS. */
    @Column(nullable = false, length = 300)
    private String audiences;

    /** DRAFT, SENT or CANCELLED */
    @Column(nullable = false, length = 12)
    private String status;

    @Column(name = "holiday_id")
    private Long holidayId;

    /** The portal shows it as a banner until this date. */
    @Column(name = "show_until")
    private LocalDate showUntil;

    /** The day it goes out (at 8 a.m., or straight away if approved on or after that day); null = when approved. */
    @Column(name = "send_on")
    private LocalDate sendOn;

    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "approved_by", length = 100)
    private String approvedBy;
    @Column(name = "sent_at")
    private LocalDateTime sentAt;
    private Integer recipients;
    /** The admins were reminded the day before. */
    @Column(nullable = false)
    private boolean reminded;

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public String getAudiences() { return audiences; }
    public void setAudiences(String audiences) { this.audiences = audiences; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getHolidayId() { return holidayId; }
    public void setHolidayId(Long holidayId) { this.holidayId = holidayId; }
    public LocalDate getSendOn() { return sendOn; }
    public void setSendOn(LocalDate sendOn) { this.sendOn = sendOn; }
    public LocalDate getShowUntil() { return showUntil; }
    public void setShowUntil(LocalDate showUntil) { this.showUntil = showUntil; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public String getApprovedBy() { return approvedBy; }
    public void setApprovedBy(String approvedBy) { this.approvedBy = approvedBy; }
    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }
    public boolean isReminded() { return reminded; }
    public void setReminded(boolean reminded) { this.reminded = reminded; }
    public Integer getRecipients() { return recipients; }
    public void setRecipients(Integer recipients) { this.recipients = recipients; }
}
