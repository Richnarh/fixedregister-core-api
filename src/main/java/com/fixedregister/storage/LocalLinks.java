package com.fixedregister.storage;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/**
 * Signed, expiring links for the local disk store, so it offers the same pre-signed upload and download flow as S3:
 * {@code <op>|<bucket>|<key>|<contentType>|<size>|<expires>} signed with HMAC-SHA256 under the storage signing key.
 * A link names one object, one operation and (for uploads) the exact type and size.
 */
public final class LocalLinks {
    public record Link(String op, ObjectStorage.Bucket bucket, String key, String contentType, long size, Instant expiresAt) {
    }

    private static final Base64.Encoder ENC = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DEC = Base64.getUrlDecoder();

    private final byte[] key;

    public LocalLinks(byte[] key) {
        this.key = key.clone();
    }

    public String sign(Link link) {
        String payload = String.join("|", link.op(), link.bucket().name(), link.key(),
                link.contentType() == null ? "" : link.contentType(), Long.toString(link.size()),
                Long.toString(link.expiresAt().getEpochSecond()));
        return ENC.encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + "." + ENC.encodeToString(mac(payload));
    }

    /** The link a token stands for, or null when it is forged, malformed or expired. */
    public Link verify(String token, Instant now) {
        if (token == null) return null;
        int dot = token.indexOf('.');
        if (dot <= 0) return null;
        try {
            String payload = new String(DEC.decode(token.substring(0, dot)), StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(mac(payload), DEC.decode(token.substring(dot + 1)))) return null;
            String[] p = payload.split("\\|", -1);
            if (p.length != 6) return null;
            Link link = new Link(p[0], ObjectStorage.Bucket.valueOf(p[1]), ObjectStorage.checkKey(p[2]),
                    p[3].isEmpty() ? null : p[3], Long.parseLong(p[4]), Instant.ofEpochSecond(Long.parseLong(p[5])));
            return link.expiresAt().isAfter(now) ? link : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private byte[] mac(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
