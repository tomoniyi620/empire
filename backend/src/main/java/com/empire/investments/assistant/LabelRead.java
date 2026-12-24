package com.empire.investments.assistant;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** One use of the label reader: who, when, for which site assessment, where (GPS), what was read, the cost, and the photo (geotagged, in private storage). */
@Entity
@Table(name = "label_reads", indexes = {@Index(name = "idx_label_assessment", columnList = "assessment_id"), @Index(name = "idx_label_at", columnList = "at")})
@Getter
@Setter
public class LabelRead {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private LocalDateTime at;
    @Column(nullable = false, length = 100)
    private String username;
    @Column(length = 150)
    private String fullName;
    @Column(name = "assessment_id", length = 40)
    private String assessmentId;
    @Column(length = 20)
    private String kind;
    private Double lat;
    private Double lng;
    /** How close the phone's GPS fix is, in metres. */
    private Double accuracyM;
    /** Why there is no position, e.g. "Location turned off". */
    @Column(length = 120)
    private String noGpsReason;
    @Column(name = "storage_key", length = 200)
    private String storageKey;
    @Column(name = "fields_json", length = 2000)
    private String fieldsJson;
    private double costUsd;
    @Column(length = 20)
    private String outcome;
    /** When the photo was deleted (30 days after the installation is complete, or 60 days after the assessment with no installation). */
    private LocalDateTime photoDeletedAt;
    /** Saved by an admin, with a reason: never deleted automatically (only a super admin deletes it). */
    private Boolean kept;
    @Column(length = 100)
    private String keptBy;
    private LocalDateTime keptAt;
    @Column(length = 300)
    private String keptReason;

    public boolean isKept() { return Boolean.TRUE.equals(kept); }
}
