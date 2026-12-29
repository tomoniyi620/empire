package com.empire.investments.mail;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A company mailbox the app reads and sends from (e.g. info@, support@, yusuf@), and the staff logins that use it.
 * One login can have several mailboxes, and a shared mailbox (support@) can be given to several logins.
 */
@Entity
@Table(name = "mailboxes")
public class Mailbox {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(length = 150, nullable = false, unique = true)
    private String address;
    /** Shown in the app, e.g. "Support". */
    @Column(length = 80)
    private String label;
    /** The mailbox password, encrypted (MailCrypto). Never sent to the browser. */
    @Column(name = "password_enc", columnDefinition = "TEXT", nullable = false)
    private String passwordEnc;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "mailbox_users", joinColumns = @JoinColumn(name = "mailbox_id"))
    @Column(name = "username", length = 50)
    private Set<String> users = new LinkedHashSet<>();
    @Column(nullable = false)
    private boolean active = true;
    /** New-mail alerts: the highest inbox UID already told about, for this UID validity. */
    @Column(name = "last_seen_uid")
    private Long lastSeenUid;
    @Column(name = "uid_validity")
    private Long uidValidity;
    /** Unread in the inbox at the last check (shown on the mail icon without asking the mail server each time). */
    @Column(name = "unread_inbox")
    private Integer unreadInbox;
    @Column(name = "last_check_at")
    private LocalDateTime lastCheckAt;
    @Column(name = "last_error", length = 300)
    private String lastError;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "created_by", length = 50)
    private String createdBy;

    public Long getId() { return id; }
    public String getAddress() { return address; }
    public void setAddress(String v) { address = v; }
    public String getLabel() { return label; }
    public void setLabel(String v) { label = v; }
    public String getPasswordEnc() { return passwordEnc; }
    public void setPasswordEnc(String v) { passwordEnc = v; }
    public Set<String> getUsers() { return users; }
    public void setUsers(Set<String> v) { users = v; }
    public boolean isActive() { return active; }
    public void setActive(boolean v) { active = v; }
    public Long getLastSeenUid() { return lastSeenUid; }
    public void setLastSeenUid(Long v) { lastSeenUid = v; }
    public Long getUidValidity() { return uidValidity; }
    public void setUidValidity(Long v) { uidValidity = v; }
    public int getUnreadInbox() { return unreadInbox == null ? 0 : unreadInbox; }
    public void setUnreadInbox(Integer v) { unreadInbox = v; }
    public LocalDateTime getLastCheckAt() { return lastCheckAt; }
    public void setLastCheckAt(LocalDateTime v) { lastCheckAt = v; }
    public String getLastError() { return lastError; }
    public void setLastError(String v) { lastError = v == null ? null : v.length() > 300 ? v.substring(0, 300) : v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime v) { createdAt = v; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String v) { createdBy = v; }
}
