package com.empire.investments.notify;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.util.Arrays;
import java.util.Base64;

/**
 * Web push without outside libraries: the message is encrypted for the browser (RFC 8291, aes128gcm) so the push
 * service (Google, Apple, Microsoft, Mozilla) cannot read it, and the request is signed with the server's VAPID key
 * (RFC 8292).
 */
public final class WebPush {
    private WebPush() {}

    static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();
    static final Base64.Decoder B64URL_DEC = Base64.getUrlDecoder();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int RECORD_SIZE = 4096;

    /** P-256 curve parameters. */
    static ECParameterSpec curve() {
        try {
            AlgorithmParameters p = AlgorithmParameters.getInstance("EC");
            p.init(new ECGenParameterSpec("secp256r1"));
            return p.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static KeyPair newKeyPair() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
            return g.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 65-byte uncompressed point: 0x04 || X || Y. */
    static byte[] raw(ECPublicKey k) {
        byte[] out = new byte[65];
        out[0] = 4;
        copy32(k.getW().getAffineX(), out, 1);
        copy32(k.getW().getAffineY(), out, 33);
        return out;
    }

    private static void copy32(BigInteger v, byte[] dst, int at) {
        byte[] b = v.toByteArray();
        if (b.length > 32) b = Arrays.copyOfRange(b, b.length - 32, b.length);
        System.arraycopy(b, 0, dst, at + 32 - b.length, b.length);
    }

    static ECPublicKey publicKey(byte[] raw) {
        if (raw.length != 65 || raw[0] != 4) throw new IllegalArgumentException("Not an uncompressed P-256 key");
        try {
            ECPoint w = new ECPoint(new BigInteger(1, Arrays.copyOfRange(raw, 1, 33)), new BigInteger(1, Arrays.copyOfRange(raw, 33, 65)));
            return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(w, curve()));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static ECPrivateKey privateKey(byte[] pkcs8) {
        try {
            return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static byte[] hmac(byte[] key, byte[]... parts) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            for (byte[] p : parts) m.update(p);
            return m.doFinal();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.writeBytes(p);
        return o.toByteArray();
    }

    /**
     * Encrypts a payload for one browser subscription (RFC 8291 with the aes128gcm content coding of RFC 8188).
     * uaPublic is the subscription's p256dh key and authSecret its auth secret.
     */
    public static byte[] encrypt(byte[] payload, byte[] uaPublic, byte[] authSecret) {
        return encrypt(payload, uaPublic, authSecret, newKeyPair(), randomSalt());
    }

    static byte[] randomSalt() {
        byte[] s = new byte[16];
        RANDOM.nextBytes(s);
        return s;
    }

    static byte[] encrypt(byte[] payload, byte[] uaPublic, byte[] authSecret, KeyPair as, byte[] salt) {
        try {
            byte[] asPublic = raw((ECPublicKey) as.getPublic());
            KeyAgreement ka = KeyAgreement.getInstance("ECDH");
            ka.init(as.getPrivate());
            ka.doPhase(publicKey(uaPublic), true);
            byte[] ecdh = ka.generateSecret();

            byte[] prkKey = hmac(authSecret, ecdh);
            byte[] keyInfo = concat("WebPush: info".getBytes(StandardCharsets.US_ASCII), new byte[]{0}, uaPublic, asPublic);
            byte[] ikm = hmac(prkKey, keyInfo, new byte[]{1});

            byte[] prk = hmac(salt, ikm);
            byte[] cek = Arrays.copyOf(hmac(prk, "Content-Encoding: aes128gcm".getBytes(StandardCharsets.US_ASCII), new byte[]{0, 1}), 16);
            byte[] nonce = Arrays.copyOf(hmac(prk, "Content-Encoding: nonce".getBytes(StandardCharsets.US_ASCII), new byte[]{0, 1}), 12);

            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
            byte[] ct = c.doFinal(concat(payload, new byte[]{2}));   // 0x02: last (and only) record, no padding

            ByteBuffer header = ByteBuffer.allocate(16 + 4 + 1 + asPublic.length);
            header.put(salt).putInt(RECORD_SIZE).put((byte) asPublic.length).put(asPublic);
            return concat(header.array(), ct);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The Authorization header value: "vapid t=<signed JWT>, k=<public key>". */
    public static String vapidAuthorization(String endpoint, String subject, byte[] vapidPublic, ECPrivateKey vapidPrivate, long nowSeconds) {
        URI u = URI.create(endpoint);
        String aud = u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
        String header = B64URL.encodeToString("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        String claims = B64URL.encodeToString(("{\"aud\":\"" + aud + "\",\"exp\":" + (nowSeconds + 12 * 3600)
                + ",\"sub\":\"" + subject + "\"}").getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + claims;
        try {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initSign(vapidPrivate);
            s.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            byte[] jose = derToJose(s.sign());
            return "vapid t=" + signingInput + "." + B64URL.encodeToString(jose) + ", k=" + B64URL.encodeToString(vapidPublic);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** ECDSA signature from DER (SEQUENCE of two INTEGERs) to the 64-byte R || S form JWT uses. */
    static byte[] derToJose(byte[] der) {
        int i = 2;
        if ((der[1] & 0x80) != 0) i += der[1] & 0x7f;     // long-form length (not used for P-256, but be safe)
        byte[] out = new byte[64];
        for (int part = 0; part < 2; part++) {
            if (der[i] != 0x02) throw new IllegalArgumentException("Bad signature");
            int len = der[i + 1];
            byte[] v = Arrays.copyOfRange(der, i + 2, i + 2 + len);
            copy32(new BigInteger(1, v), out, part * 32);
            i += 2 + len;
        }
        return out;
    }
}
