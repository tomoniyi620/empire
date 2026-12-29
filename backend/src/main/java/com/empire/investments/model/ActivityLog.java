package com.empire.investments.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@Entity
@Table(name = "activity_logs")
public class ActivityLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})  // the lazy login loads as plain JSON
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private ActionType action;

    @Column(columnDefinition = "TEXT")
    private String details;

    @Column(name = "resource_type", length = 50)
    private String resourceType;

    @Column(name = "resource_id")
    private Long resourceId;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public enum ActionType {
        LOGIN, LOGOUT,
        CONTENT_UPDATE, CONTENT_DELETE,
        PORTFOLIO_CREATE, PORTFOLIO_UPDATE, PORTFOLIO_DELETE,
        MEDIA_UPLOAD, MEDIA_DELETE,
        USER_CREATE, USER_UPDATE, USER_DELETE,
        SETTINGS_UPDATE
    }
}
