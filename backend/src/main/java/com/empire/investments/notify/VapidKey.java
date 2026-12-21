package com.empire.investments.notify;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * The server's own key pair for web push (VAPID), made once on first use. The private key never leaves the server;
 * browsers get only the public key.
 */
@Entity
@Table(name = "push_vapid_keys")
public class VapidKey {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** Uncompressed P-256 public key, base64url. */
    @Column(name = "public_key", length = 200, nullable = false)
    private String publicKey;
    /** PKCS#8 private key, base64. */
    @Column(name = "private_key", length = 400, nullable = false)
    private String privateKey;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public Long getId() { return id; }
    public String getPublicKey() { return publicKey; }
    public void setPublicKey(String v) { publicKey = v; }
    public String getPrivateKey() { return privateKey; }
    public void setPrivateKey(String v) { privateKey = v; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime v) { createdAt = v; }
}
