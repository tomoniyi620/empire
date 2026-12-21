package com.empire.investments.notify;

import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/** Web push encryption checked by decrypting as a browser would (RFC 8291), and the VAPID token by its signature. */
class WebPushTest {

    /** The browser side of RFC 8291: decrypt with the subscription's private key and auth secret. */
    static byte[] decrypt(byte[] body, KeyPair ua, byte[] auth) throws Exception {
        ByteBuffer b = ByteBuffer.wrap(body);
        byte[] salt = new byte[16];
        b.get(salt);
        int rs = b.getInt();
        assertEquals(4096, rs);
        byte[] asPublic = new byte[b.get()];
        b.get(asPublic);
        byte[] ct = new byte[b.remaining()];
        b.get(ct);

        byte[] uaPublic = WebPush.raw((ECPublicKey) ua.getPublic());
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(ua.getPrivate());
        ka.doPhase(WebPush.publicKey(asPublic), true);
        byte[] ecdh = ka.generateSecret();
        byte[] prkKey = WebPush.hmac(auth, ecdh);
        byte[] ikm = WebPush.hmac(prkKey, WebPush.concat("WebPush: info".getBytes(StandardCharsets.US_ASCII), new byte[]{0}, uaPublic, asPublic), new byte[]{1});
        byte[] prk = WebPush.hmac(salt, ikm);
        byte[] cek = Arrays.copyOf(WebPush.hmac(prk, "Content-Encoding: aes128gcm".getBytes(StandardCharsets.US_ASCII), new byte[]{0, 1}), 16);
        byte[] nonce = Arrays.copyOf(WebPush.hmac(prk, "Content-Encoding: nonce".getBytes(StandardCharsets.US_ASCII), new byte[]{0, 1}), 12);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] plain = c.doFinal(ct);
        assertEquals(2, plain[plain.length - 1], "last record delimiter");
        return Arrays.copyOf(plain, plain.length - 1);
    }

    @Test
    void browserCanDecryptWhatWeSend() throws Exception {
        KeyPair ua = WebPush.newKeyPair();
        byte[] auth = WebPush.randomSalt();
        byte[] payload = "{\"title\":\"New lead: Yakubu\",\"body\":\"Gwarinpa ₦\"}".getBytes(StandardCharsets.UTF_8);
        byte[] body = WebPush.encrypt(payload, WebPush.raw((ECPublicKey) ua.getPublic()), auth);
        assertArrayEquals(payload, decrypt(body, ua, auth));
    }

    @Test
    void publicKeyRoundTrips() {
        KeyPair k = WebPush.newKeyPair();
        byte[] raw = WebPush.raw((ECPublicKey) k.getPublic());
        assertEquals(65, raw.length);
        assertEquals(((ECPublicKey) k.getPublic()).getW(), WebPush.publicKey(raw).getW());
    }

    @Test
    void vapidTokenIsSignedAndAddressedToThePushService() throws Exception {
        KeyPair k = WebPush.newKeyPair();
        byte[] pub = WebPush.raw((ECPublicKey) k.getPublic());
        String h = WebPush.vapidAuthorization("https://fcm.googleapis.com/fcm/send/abc", "https://www.empireinvestmentsintl.com",
                pub, (ECPrivateKey) k.getPrivate(), 1_000_000L);
        assertTrue(h.startsWith("vapid t="));
        String jwt = h.substring(8, h.indexOf(", k="));
        assertEquals(WebPush.B64URL.encodeToString(pub), h.substring(h.indexOf(", k=") + 4));
        String[] parts = jwt.split("\\.");
        String claims = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        assertTrue(claims.contains("\"aud\":\"https://fcm.googleapis.com\""), claims);
        assertTrue(claims.contains("\"exp\":" + (1_000_000L + 12 * 3600)), claims);
        // R || S back to DER and verify
        byte[] sig = Base64.getUrlDecoder().decode(parts[2]);
        assertEquals(64, sig.length);
        byte[] r = new BigInteger(1, Arrays.copyOf(sig, 32)).toByteArray(), s = new BigInteger(1, Arrays.copyOfRange(sig, 32, 64)).toByteArray();
        byte[] der = WebPush.concat(new byte[]{0x30, (byte) (4 + r.length + s.length), 0x02, (byte) r.length}, r, new byte[]{0x02, (byte) s.length}, s);
        Signature v = Signature.getInstance("SHA256withECDSA");
        v.initVerify(k.getPublic());
        v.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertTrue(v.verify(der));
    }
}
