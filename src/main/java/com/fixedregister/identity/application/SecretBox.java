package com.fixedregister.identity.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;

/**
 * AES-256-GCM for 2FA secrets at rest (carried over from Bluekios). The key comes from {@code MFA_ENCRYPTION_KEY}
 * (any string of 32+ bytes; it is hashed to 256 bits). Production and staging refuse to start without it; elsewhere
 * a random key is used, so secrets enrolled locally stop working after a restart.
 * <p>
 * Stored form (bytea): one version byte (1), the 12-byte IV, then ciphertext and tag. The version byte leaves room
 * for rotating the key.
 */
@Component
public class SecretBox {
    private static final Logger log = LoggerFactory.getLogger(SecretBox.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte VERSION = 1;

    private final SecretKeySpec key;

    public SecretBox(@Value("${auth.mfa.encryption-key:}") String mfaKey, Environment env) {
        String material = mfaKey == null || mfaKey.isBlank() ? null : mfaKey.trim();
        if (material == null) {
            List<String> profiles = Arrays.asList(env.getActiveProfiles());
            if (profiles.contains("prod") || profiles.contains("staging")) {
                throw new IllegalStateException("MFA_ENCRYPTION_KEY must be set in staging and production");
            }
            log.warn("auth.mfa.encryption-key is not set: using a random key (local use only; 2FA secrets reset on restart)");
            byte[] random = new byte[32];
            RANDOM.nextBytes(random);
            material = java.util.HexFormat.of().formatHex(random);
        } else if (material.length() < 32) {
            throw new IllegalStateException("MFA_ENCRYPTION_KEY must be at least 32 characters");
        }
        this.key = new SecretKeySpec(sha256(material), "AES");
    }

    public byte[] encrypt(String plain) {
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[1 + iv.length + ct.length];
            out[0] = VERSION;
            System.arraycopy(iv, 0, out, 1, iv.length);
            System.arraycopy(ct, 0, out, 1 + iv.length, ct.length);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("encryption failed", e);
        }
    }

    public String decrypt(byte[] stored) {
        try {
            if (stored == null || stored.length < 1 + 12 + 16 || stored[0] != VERSION) {
                throw new IllegalArgumentException("unknown secret format");
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, stored, 1, 12));
            return new String(c.doFinal(stored, 13, stored.length - 13), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("decryption failed", e);
        }
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
