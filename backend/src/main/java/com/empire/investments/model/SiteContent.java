package com.empire.investments.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@Entity
@Table(name = "site_content", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"section", "content_key"})
})
public class SiteContent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String section;

    @Column(name = "content_key", nullable = false, length = 100)
    private String contentKey;

    @Column(columnDefinition = "LONGTEXT")
    private String value;

    @Enumerated(EnumType.STRING)
    @Column(name = "content_type", length = 20)
    private ContentType contentType = ContentType.TEXT;

    @Column(name = "label", length = 200)
    private String label;

    @Column(name = "updated_by")
    private Long updatedBy;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public enum ContentType {
        TEXT, HTML, IMAGE_URL, URL
    }
}
