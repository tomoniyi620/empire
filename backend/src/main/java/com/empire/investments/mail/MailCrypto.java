package com.empire.investments.mail;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Mailbox passwords are kept encrypted (AES-256-GCM) in the database. The key is a separate file on the server
 * (empire.mail.key-file, by default /root/.empire-mail-key), made the first time it is needed and readable only by
 * the app's user, so a copy of the database alone does not give away any mailbox password.
 */
@Component
public class MailCrypto {

    private final String keyFile;
    private final SecureRandom random = new SecureRandom();
    private volatile byte[] key;

    public MailCrypto(@Value("${empire.mail.key-file:${EMPIRE_MAIL_KEY_FILE:/root/.empire-mail-key}}") String keyFile) {
        this.keyFile = keyFile;
    }

    private synchronized byte[] key() {
        if (key != null) return key;
        try {
            Path p = Path.of(keyFile);
            if (Files.exists(p)) {
                byte[] k = Base64.getDecoder().decode(Files.readString(p, StandardCharsets.US_ASCII).trim());
                if (k.length != 32) throw new IllegalStateException("The mailbox key file is damaged");
                key = k;
                return key;
            }
            byte[] k = new byte[32];
            random.nextBytes(k);
            if (p.getParent() != null) Files.createDirectories(p.getParent());
            Files.writeString(p, Base64.getEncoder().encodeToString(k), StandardCharsets.US_ASCII);
            try { Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException ignored) { }
            key = k;
            return key;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Could not read or make the mailbox key file", e);
        }
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key(), "AES"), new GCMParameterSpec(128, iv));
            byte[] out = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[iv.length + out.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(out, 0, all, iv.length, out.length);
            return Base64.getEncoder().encodeToString(all);
        } catch (Exception e) {
            throw new IllegalStateException("Could not encrypt the mailbox password", e);
        }
    }

    public String decrypt(String stored) {
        try {
            byte[] all = Base64.getDecoder().decode(stored);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key(), "AES"), new GCMParameterSpec(128, all, 0, 12));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Could not read the mailbox password (was the key file changed?)", e);
        }
    }
}
