package com.empire.investments.ops;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One "your fleet payment is late" notice, so each missed due date is sent once. */
@Entity
@Table(name = "fleet_payment_reminders",
        uniqueConstraints = @UniqueConstraint(name = "uk_fleet_reminder", columnNames = {"fleet_car_id", "due_date"}))
public class FleetReminder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "fleet_car_id", length = 30, nullable = false)
    private String fleetCarId;
    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;
    @Column(name = "vendor", length = 150)
    private String vendor;
    private Double amount;
    /** How many portal logins got the message (0: the operator has no portal login). */
    @Column(name = "portal_messages")
    private int portalMessages;
    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt;

    public Long getId() { return id; }
    public String getFleetCarId() { return fleetCarId; }
    public void setFleetCarId(String v) { fleetCarId = v; }
    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate v) { dueDate = v; }
    public String getVendor() { return vendor; }
    public void setVendor(String v) { vendor = v; }
    public Double getAmount() { return amount; }
    public void setAmount(Double v) { amount = v; }
    public int getPortalMessages() { return portalMessages; }
    public void setPortalMessages(int v) { portalMessages = v; }
    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime v) { sentAt = v; }
}
