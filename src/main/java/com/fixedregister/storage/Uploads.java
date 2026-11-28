package com.fixedregister.storage;

import com.fixedregister.exception.ApiError;
import com.fixedregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Direct uploads for any module: a pre-signed ticket for one object under the organisation's key prefix, and the
 * checks that run when the client confirms it (the key is the organisation's, the object exists, its size is within
 * the limit, and its first bytes match the declared type, so a renamed executable is refused).
 * <p>
 * Keys look like {@code org/<orgId>/<area>/<uuid>.<ext>}; every check compares the prefix with the signed-in
 * organisation, so one organisation's keys can never be confirmed, linked or downloaded by another.
 */
@Service
public class Uploads {
    static final Duration UPLOAD_TTL = Duration.ofMinutes(10);
    static final Duration DOWNLOAD_TTL = Duration.ofMinutes(5);

    /** Where uploads land before they are confirmed: the only keys an upload link can write. */
    static final String INCOMING = "incoming/";

    public static final Map<String, String> IMAGE_TYPES = Map.of("image/png", "png", "image/jpeg", "jpg");
    public static final Map<String, String> DOCUMENT_TYPES = Map.of("image/png", "png", "image/jpeg", "jpg", "application/pdf", "pdf");

    private final ObjectStorage storage;

    public Uploads(ObjectStorage storage) {
        this.storage = storage;
    }

    /** What the client needs to upload: send {@code method} to {@code url} with {@code headers}, then confirm {@code key}. */
    public record Ticket(String key, String url, String method, Map<String, String> headers, Instant expiresAt) {
    }

    public Ticket ticket(UUID organisationId, String area, String contentType, long size, long maxBytes,
                         Map<String, String> allowedTypes) {
        String type = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        String ext = allowedTypes.get(type);
        if (ext == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "This file type is not accepted.", "FILE_TYPE_INVALID");
        }
        if (size <= 0 || size > maxBytes) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The file is too large (at most " + (maxBytes / (1024 * 1024)) + " MB).", "FILE_TOO_LARGE");
        }
        String key = prefix(organisationId, area) + INCOMING + JavaUtils.genId() + "." + ext;
        ObjectStorage.PresignedUpload upload = storage.presignUpload(ObjectStorage.Bucket.PRIVATE, key, type, size, UPLOAD_TTL)
                .orElseThrow(() -> new ApiError(HttpStatus.SERVICE_UNAVAILABLE, "Uploads are not available.", "STORAGE_UNAVAILABLE"));
        return new Ticket(key, upload.url(), upload.method(), upload.headers(), upload.expiresAt());
    }

    /**
     * Checks an uploaded key before it is used: an upload under the organisation's {@code area}, present, at most
     * {@code maxBytes}, and its content one of {@code allowedTypes} by its signature. 400 otherwise (404 for another
     * organisation's key). The checked bytes are copied to the returned final key, which no upload link can write
     * (a link stays valid for minutes and could otherwise replace the file after the check); the upload is deleted.
     */
    public String confirm(UUID organisationId, String area, String key, long maxBytes, Set<String> allowedTypes) {
        if (key == null || !key.startsWith(prefix(organisationId, area) + INCOMING)) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Upload not found", "NOT_FOUND");
        }
        ObjectStorage.checkKey(key);
        Optional<Long> size = storage.size(ObjectStorage.Bucket.PRIVATE, key);
        if (size.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, "Upload the file first.", "UPLOAD_MISSING");
        if (size.get() > maxBytes) {
            storage.delete(ObjectStorage.Bucket.PRIVATE, key);
            throw new ApiError(HttpStatus.BAD_REQUEST, "The file is too large.", "FILE_TOO_LARGE");
        }
        ObjectStorage.StoredObject object = storage.get(ObjectStorage.Bucket.PRIVATE, key)
                .orElseThrow(() -> new ApiError(HttpStatus.BAD_REQUEST, "Upload the file first.", "UPLOAD_MISSING"));
        byte[] content = object.content();
        String sniffed = sniff(content);
        if (content.length > maxBytes || sniffed == null || !allowedTypes.contains(sniffed)) {
            storage.delete(ObjectStorage.Bucket.PRIVATE, key);
            throw new ApiError(HttpStatus.BAD_REQUEST, "The file's content is not an accepted type.", "FILE_TYPE_INVALID");
        }
        String finalKey = prefix(organisationId, area) + key.substring((prefix(organisationId, area) + INCOMING).length());
        storage.put(ObjectStorage.Bucket.PRIVATE, finalKey, content, sniffed);
        storage.delete(ObjectStorage.Bucket.PRIVATE, key);
        return finalKey;
    }

    /** Whether a key is one of the organisation's confirmed files in {@code area}. */
    public static boolean isConfirmedKey(UUID organisationId, String area, String key) {
        return key != null && key.startsWith(prefix(organisationId, area)) && !key.startsWith(prefix(organisationId, area) + INCOMING);
    }

    /** A short-lived link to read the object, or null when there is no key. */
    public String downloadUrl(String key) {
        if (key == null) return null;
        return storage.signedUrl(ObjectStorage.Bucket.PRIVATE, key, DOWNLOAD_TTL, null).orElse(null);
    }

    public void delete(String key) {
        if (key != null) storage.delete(ObjectStorage.Bucket.PRIVATE, key);
    }

    public static String prefix(UUID organisationId, String area) {
        return "org/" + organisationId + "/" + area + "/";
    }

    /** The type a file's first bytes show: PNG, JPEG or PDF; null for anything else. */
    static String sniff(byte[] b) {
        if (b.length >= 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length >= 3 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8 && (b[2] & 0xff) == 0xFF) return "image/jpeg";
        if (b.length >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') return "application/pdf";
        return null;
    }
}
