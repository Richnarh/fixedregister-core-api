package com.fixedregister.storage;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Cloudflare R2 (or any S3-compatible store) over plain HTTPS with SigV4 signing, path-style URLs
 * ({@code <endpoint>/<bucket>/<key>}). The public bucket sits behind a CDN ({@code STORAGE_PUBLIC_BASE_URL}); the
 * private one is only reached with signed requests and presigned links.
 */
public class S3Storage implements ObjectStorage {
    private final StorageProperties props;
    private final SigV4 signer;
    private final URI endpoint;
    private final HttpClient http;
    private final Clock clock;

    public S3Storage(StorageProperties props) {
        this(props, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(), Clock.systemUTC());
    }

    S3Storage(StorageProperties props, HttpClient http, Clock clock) {
        if (props.endpoint().isBlank() || props.accessKey().isBlank() || props.secretKey().isBlank()
                || props.publicBucket().isBlank() || props.privateBucket().isBlank()) {
            throw new IllegalStateException("STORAGE_PROVIDER=" + props.provider() + " needs STORAGE_S3_ENDPOINT, STORAGE_S3_ACCESS_KEY, "
                    + "STORAGE_S3_SECRET_KEY, STORAGE_PUBLIC_BUCKET and STORAGE_PRIVATE_BUCKET");
        }
        this.props = props;
        this.signer = new SigV4(props.accessKey(), props.secretKey(), props.region(), "s3");
        this.endpoint = URI.create(props.endpoint().replaceAll("/+$", ""));
        this.http = http;
        this.clock = clock;
    }

    @Override
    public String provider() {
        return props.provider();
    }

    private String bucket(Bucket b) {
        return b == Bucket.PUBLIC ? props.publicBucket() : props.privateBucket();
    }

    private String host() {
        return endpoint.getPort() > 0 ? endpoint.getHost() + ":" + endpoint.getPort() : endpoint.getHost();
    }

    private String path(Bucket b, String key) {
        String base = endpoint.getRawPath() == null ? "" : endpoint.getRawPath();
        return base + "/" + SigV4.encode(bucket(b), true) + "/" + SigV4.encode(ObjectStorage.checkKey(key), false);
    }

    private URI uri(String path, String query) {
        return URI.create(endpoint.getScheme() + "://" + host() + path + (query == null || query.isEmpty() ? "" : "?" + query));
    }

    private HttpResponse<byte[]> send(String method, Bucket b, String key, Map<String, String> headers, byte[] body) {
        String path = path(b, key);
        String hash = body == null ? SigV4.EMPTY_SHA256 : SigV4.sha256Hex(body);
        Map<String, String> signed = signer.sign(method, host(), path, Map.of(), headers, hash, clock.instant());
        HttpRequest.Builder rb = HttpRequest.newBuilder(uri(path, null)).timeout(Duration.ofSeconds(60));
        signed.forEach((k, v) -> {
            if (!k.equals("content-length")) rb.header(k, v);
        });
        rb.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        try {
            return http.send(rb.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new StorageException("Storage request failed: " + method + " " + key, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException("Storage request interrupted", e);
        }
    }

    @Override
    public void put(Bucket bucket, String key, byte[] content, String contentType) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("content-type", contentType == null ? "application/octet-stream" : contentType);
        HttpResponse<byte[]> r = send("PUT", bucket, key, h, content);
        if (r.statusCode() / 100 != 2) throw new StorageException("Storage refused the upload (" + r.statusCode() + ")", null);
    }

    @Override
    public Optional<StoredObject> get(Bucket bucket, String key) {
        HttpResponse<byte[]> r = send("GET", bucket, key, Map.of(), null);
        if (r.statusCode() == 404) return Optional.empty();
        if (r.statusCode() / 100 != 2) throw new StorageException("Storage read failed (" + r.statusCode() + ")", null);
        String type = r.headers().firstValue("content-type").orElse("application/octet-stream");
        return Optional.of(new StoredObject(r.body(), type, r.body().length));
    }

    @Override
    public Optional<Long> size(Bucket bucket, String key) {
        HttpResponse<byte[]> r = send("HEAD", bucket, key, Map.of(), null);
        if (r.statusCode() == 404) return Optional.empty();
        if (r.statusCode() / 100 != 2) throw new StorageException("Storage check failed (" + r.statusCode() + ")", null);
        return Optional.of(r.headers().firstValueAsLong("content-length").orElse(0L));
    }

    @Override
    public void delete(Bucket bucket, String key) {
        HttpResponse<byte[]> r = send("DELETE", bucket, key, Map.of(), null);
        if (r.statusCode() / 100 != 2 && r.statusCode() != 404) throw new StorageException("Storage delete failed (" + r.statusCode() + ")", null);
    }

    @Override
    public String publicUrl(String key) {
        ObjectStorage.checkKey(key);
        if (!props.publicBaseUrl().isBlank()) return props.publicBaseUrl() + "/" + SigV4.encode(key, false);
        return uri(path(Bucket.PUBLIC, key), null).toString();
    }

    @Override
    public Optional<String> signedUrl(Bucket bucket, String key, Duration ttl, String downloadName) {
        String path = path(bucket, key);
        Map<String, String> q = new LinkedHashMap<>();
        if (downloadName != null && !downloadName.isBlank()) {
            q.put("response-content-disposition", "inline; filename=\"" + downloadName.replaceAll("[^A-Za-z0-9 ._-]", "_") + "\"");
        }
        String query = signer.presign("GET", host(), path, q, Map.of(), ttl.toSeconds(), clock.instant());
        return Optional.of(uri(path, query).toString());
    }

    @Override
    public boolean supportsDirectUpload() {
        return true;
    }

    @Override
    public Optional<PresignedUpload> presignUpload(Bucket bucket, String key, String contentType, long size, Duration ttl) {
        String path = path(bucket, key);
        Map<String, String> h = new LinkedHashMap<>();
        h.put("content-type", contentType);
        h.put("content-length", Long.toString(size));
        Instant now = clock.instant();
        String query = signer.presign("PUT", host(), path, h, ttl.toSeconds(), now);
        // the browser sets Content-Length itself from the body; only Content-Type is for the caller to send
        return Optional.of(new PresignedUpload(uri(path, query).toString(), "PUT", Map.of("Content-Type", contentType), now.plus(ttl)));
    }
}
