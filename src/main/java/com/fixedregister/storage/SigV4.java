package com.fixedregister.storage;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * AWS Signature Version 4 for S3-compatible stores (Cloudflare R2, AWS S3, MinIO): request headers and presigned
 * query strings. Small on purpose, so the API needs no SDK; checked against the examples in the AWS S3 docs
 * (SigV4Test).
 */
public final class SigV4 {
    public static final String UNSIGNED = "UNSIGNED-PAYLOAD";
    public static final String EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private final String accessKey;
    private final String secretKey;
    private final String region;
    private final String service;

    public SigV4(String accessKey, String secretKey, String region, String service) {
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.region = region;
        this.service = service;
    }

    /**
     * Headers to send (Authorization, x-amz-date, x-amz-content-sha256 plus the given ones) for a request to
     * {@code host}{@code path}. {@code headers} are signed as given (lower-cased names).
     */
    public Map<String, String> sign(String method, String host, String path, Map<String, String> query,
                                    Map<String, String> headers, String payloadSha256, Instant now) {
        String amzDate = STAMP.format(now);
        TreeMap<String, String> h = new TreeMap<>();
        headers.forEach((k, v) -> h.put(k.toLowerCase(Locale.ROOT), v.trim()));
        h.put("host", host);
        h.put("x-amz-date", amzDate);
        h.put("x-amz-content-sha256", payloadSha256);
        String signedHeaders = String.join(";", h.keySet());
        String canonical = method + "\n" + path + "\n" + canonicalQuery(query) + "\n" + canonicalHeaders(h) + "\n"
                + signedHeaders + "\n" + payloadSha256;
        String scope = amzDate.substring(0, 8) + "/" + region + "/" + service + "/aws4_request";
        String signature = signature(amzDate, scope, canonical);
        Map<String, String> out = new LinkedHashMap<>(h);
        out.remove("host");
        out.put("authorization", "AWS4-HMAC-SHA256 Credential=" + accessKey + "/" + scope + ", SignedHeaders=" + signedHeaders
                + ", Signature=" + signature);
        return out;
    }

    /**
     * A presigned URL's query string (without "?"): anyone holding it may send {@code method} to {@code path} with
     * exactly the signed {@code headers} (besides host) until it expires.
     */
    public String presign(String method, String host, String path, Map<String, String> headers, long expiresSeconds, Instant now) {
        return presign(method, host, path, Map.of(), headers, expiresSeconds, now);
    }

    /** {@link #presign} with extra signed query parameters (e.g. {@code response-content-disposition}). */
    public String presign(String method, String host, String path, Map<String, String> extraQuery, Map<String, String> headers,
                          long expiresSeconds, Instant now) {
        String amzDate = STAMP.format(now);
        String scope = amzDate.substring(0, 8) + "/" + region + "/" + service + "/aws4_request";
        TreeMap<String, String> h = new TreeMap<>();
        headers.forEach((k, v) -> h.put(k.toLowerCase(Locale.ROOT), v.trim()));
        h.put("host", host);
        String signedHeaders = String.join(";", h.keySet());
        TreeMap<String, String> q = new TreeMap<>(extraQuery);
        q.put("X-Amz-Algorithm", "AWS4-HMAC-SHA256");
        q.put("X-Amz-Credential", accessKey + "/" + scope);
        q.put("X-Amz-Date", amzDate);
        q.put("X-Amz-Expires", Long.toString(expiresSeconds));
        q.put("X-Amz-SignedHeaders", signedHeaders);
        String canonical = method + "\n" + path + "\n" + canonicalQuery(q) + "\n" + canonicalHeaders(h) + "\n"
                + signedHeaders + "\n" + UNSIGNED;
        q.put("X-Amz-Signature", signature(amzDate, scope, canonical));
        return canonicalQuery(q);
    }

    private String signature(String amzDate, String scope, String canonical) {
        String toSign = "AWS4-HMAC-SHA256\n" + amzDate + "\n" + scope + "\n" + sha256Hex(canonical.getBytes(StandardCharsets.UTF_8));
        byte[] k = hmac(("AWS4" + secretKey).getBytes(StandardCharsets.UTF_8), amzDate.substring(0, 8));
        k = hmac(k, region);
        k = hmac(k, service);
        k = hmac(k, "aws4_request");
        return HexFormat.of().formatHex(hmac(k, toSign));
    }

    private static String canonicalHeaders(TreeMap<String, String> h) {
        StringBuilder sb = new StringBuilder();
        h.forEach((k, v) -> sb.append(k).append(':').append(v.replaceAll("\\s+", " ")).append('\n'));
        return sb.toString();
    }

    private static String canonicalQuery(Map<String, String> query) {
        if (query == null || query.isEmpty()) return "";
        TreeMap<String, String> sorted = new TreeMap<>();
        query.forEach((k, v) -> sorted.put(encode(k, true), encode(v == null ? "" : v, true)));
        StringBuilder sb = new StringBuilder();
        sorted.forEach((k, v) -> {
            if (!sb.isEmpty()) sb.append('&');
            sb.append(k).append('=').append(v);
        });
        return sb.toString();
    }

    /** RFC 3986 encoding as SigV4 wants it; "/" is kept in paths. */
    public static String encode(String s, boolean encodeSlash) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xFF);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.' || c == '~'
                    || (c == '/' && !encodeSlash)) {
                sb.append(c);
            } else {
                sb.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return sb.toString();
    }

    public static String sha256Hex(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
