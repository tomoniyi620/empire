package com.empire.investments.signature;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** A person's handwritten signature, drawn once with a finger or mouse, added to the documents they sign. */
@Entity
@Table(name = "signatures")
public class Signature {
    @Id
    @Column(length = 100)
    private String username;

    /** A PNG as a data URL (data:image/png;base64,...). */
    @Lob
    @Column(nullable = false, columnDefinition = "MEDIUMTEXT")
    private String image;

    @Column(name = "saved_at", nullable = false)
    private LocalDateTime savedAt;

    public String getUsername() { return username; }
    public void setUsername(String v) { username = v; }
    public String getImage() { return image; }
    public void setImage(String v) { image = v; }
    public LocalDateTime getSavedAt() { return savedAt; }
    public void setSavedAt(LocalDateTime v) { savedAt = v; }
}
