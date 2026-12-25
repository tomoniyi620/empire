package com.empire.investments.sitephotos;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** One before or after installation photo on a work order: which step, who took it, when, where (GPS). Kept forever; only a super admin deletes. */
@Entity
@Table(name = "site_photos", indexes = {@Index(name = "idx_site_photo_wo", columnList = "wo_no")})
@Getter
@Setter
public class SitePhoto {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "wo_no", nullable = false, length = 40)
    private String woNo;
    /** The work order's row id: a number freed by a deletion and used again never picks up these photos. */
    @Column(name = "wo_key", length = 60)
    private String woKey;
    /** BEFORE or AFTER. */
    @Column(nullable = false, length = 10)
    private String phase;
    @Column(nullable = false, length = 40)
    private String step;
    @Column(nullable = false)
    private LocalDateTime at;
    @Column(nullable = false, length = 100)
    private String username;
    @Column(length = 150)
    private String fullName;
    private Double lat;
    private Double lng;
    private Double accuracyM;
    @Column(length = 120)
    private String noGpsReason;
    @Column(name = "storage_key", length = 200)
    private String storageKey;
    private long sizeBytes;
    @Column(length = 300)
    private String note;
    /** camera (taken in the app) or upload (chosen from the gallery); empty on photos from before uploads were allowed. */
    @Column(length = 10)
    private String source;
    /** For an uploaded photo: when the photo itself says it was taken. */
    private LocalDateTime takenAt;
}
