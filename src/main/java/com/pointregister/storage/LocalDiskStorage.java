package com.pointregister.storage;

import org.springframework.http.MediaTypeFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * The default store: two folders on the API server's disk (carried over from Bluekios). Unlike the Bluekios version it
 * also signs upload and download links ({@link LocalLinks}), served by {@link LocalStorageController}, so dev and tests
 * use the same pre-signed flow as S3. Files are lost when the server is rebuilt, so production uses {@link S3Storage}.
 */
public class LocalDiskStorage implements ObjectStorage {
    private final Path publicRoot;
    private final Path privateRoot;
    private final String apiBaseUrl;
    private final LocalLinks links;

    public LocalDiskStorage(Path publicRoot, Path privateRoot, String apiBaseUrl, LocalLinks links) {
        this.publicRoot = publicRoot.toAbsolutePath().normalize();
        this.privateRoot = privateRoot.toAbsolutePath().normalize();
        this.apiBaseUrl = apiBaseUrl == null ? "" : apiBaseUrl.replaceAll("/+$", "");
        this.links = links;
    }

    @Override
    public String provider() {
        return "local";
    }

    public LocalLinks links() {
        return links;
    }

    public Path root(Bucket bucket) {
        return bucket == Bucket.PUBLIC ? publicRoot : privateRoot;
    }

    /** The file behind a key (refuses anything outside the bucket folder). */
    public Path file(Bucket bucket, String key) {
        Path root = root(bucket);
        Path p = root.resolve(ObjectStorage.checkKey(key)).normalize();
        if (!p.startsWith(root) || p.equals(root)) throw new IllegalArgumentException("Bad storage key");
        return p;
    }

    @Override
    public void put(Bucket bucket, String key, byte[] content, String contentType) {
        Path target = file(bucket, key);
        try {
            Files.createDirectories(target.getParent());
            Path tmp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            try {
                Files.write(tmp, content);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            throw new StorageException("Could not store the file", e);
        }
    }

    @Override
    public Optional<StoredObject> get(Bucket bucket, String key) {
        Path f = file(bucket, key);
        if (!Files.isRegularFile(f)) return Optional.empty();
        try {
            byte[] b = Files.readAllBytes(f);
            String type = MediaTypeFactory.getMediaType(f.getFileName().toString()).map(Object::toString).orElse("application/octet-stream");
            return Optional.of(new StoredObject(b, type, b.length));
        } catch (IOException e) {
            throw new StorageException("Could not read the file", e);
        }
    }

    @Override
    public Optional<Long> size(Bucket bucket, String key) {
        Path f = file(bucket, key);
        try {
            return Files.isRegularFile(f) ? Optional.of(Files.size(f)) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    @Override
    public void delete(Bucket bucket, String key) {
        try {
            Files.deleteIfExists(file(bucket, key));
        } catch (IOException e) {
            throw new StorageException("Could not delete the file", e);
        }
    }

    /** The configured API base URL, else the current request's (scheme, host, port and context path). */
    private String base() {
        if (!apiBaseUrl.isBlank()) return apiBaseUrl;
        try {
            return org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        } catch (IllegalStateException noRequest) {
            return "";
        }
    }

    @Override
    public String publicUrl(String key) {
        return base() + "/storage/local/public/" + ObjectStorage.checkKey(key);
    }

    @Override
    public Optional<String> signedUrl(Bucket bucket, String key, Duration ttl, String downloadName) {
        String token = links.sign(new LocalLinks.Link("get", bucket, ObjectStorage.checkKey(key), null, 0, Instant.now().plus(ttl)));
        return Optional.of(base() + "/storage/local/object?t=" + token);
    }

    @Override
    public boolean supportsDirectUpload() {
        return true;
    }

    @Override
    public Optional<PresignedUpload> presignUpload(Bucket bucket, String key, String contentType, long size, Duration ttl) {
        Instant expires = Instant.now().plus(ttl);
        String token = links.sign(new LocalLinks.Link("put", bucket, ObjectStorage.checkKey(key), contentType, size, expires));
        return Optional.of(new PresignedUpload(base() + "/storage/local/object?t=" + token, "PUT",
                Map.of("Content-Type", contentType), expires));
    }
}
