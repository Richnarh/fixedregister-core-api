package com.pointregister.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Storage settings. Every value comes from an environment variable with a safe
 * local default, so a fresh checkout stores files on disk exactly as before.
 */
@Component
public class StorageProperties {
    private final String provider;
    private final String endpoint;
    private final String region;
    private final String accessKey;
    private final String secretKey;
    private final String publicBucket;
    private final String privateBucket;
    private final String publicBaseUrl;
    private final long maxUploadBytes;
    private final int uploadLinkSeconds;
    private final int downloadLinkSeconds;
    private final String signingKey;

    public StorageProperties(@Value("${storage.provider:local}") String provider,
                             @Value("${storage.s3.endpoint:}") String endpoint,
                             @Value("${storage.s3.region:auto}") String region,
                             @Value("${storage.s3.access-key:}") String accessKey,
                             @Value("${storage.s3.secret-key:}") String secretKey,
                             @Value("${storage.s3.public-bucket:}") String publicBucket,
                             @Value("${storage.s3.private-bucket:}") String privateBucket,
                             @Value("${storage.public-base-url:}") String publicBaseUrl,
                             @Value("${storage.upload.max-bytes:15728640}") long maxUploadBytes,
                             @Value("${storage.upload.link-seconds:300}") int uploadLinkSeconds,
                             @Value("${storage.download.link-seconds:300}") int downloadLinkSeconds,
                             @Value("${storage.signing-key:}") String signingKey) {
        this.provider = provider == null || provider.isBlank() ? "local" : provider.trim().toLowerCase(java.util.Locale.ROOT);
        this.endpoint = trim(endpoint);
        this.region = region == null || region.isBlank() ? "auto" : region.trim();
        this.accessKey = trim(accessKey);
        this.secretKey = trim(secretKey);
        this.publicBucket = trim(publicBucket);
        this.privateBucket = trim(privateBucket);
        this.publicBaseUrl = trim(publicBaseUrl).replaceAll("/+$", "");
        this.maxUploadBytes = maxUploadBytes;
        this.uploadLinkSeconds = uploadLinkSeconds;
        this.downloadLinkSeconds = downloadLinkSeconds;
        this.signingKey = trim(signingKey);
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    public String provider() { return provider; }
    public String endpoint() { return endpoint; }
    public String region() { return region; }
    public String accessKey() { return accessKey; }
    public String secretKey() { return secretKey; }
    public String publicBucket() { return publicBucket; }
    public String privateBucket() { return privateBucket; }
    public String publicBaseUrl() { return publicBaseUrl; }
    public long maxUploadBytes() { return maxUploadBytes; }
    public int uploadLinkSeconds() { return uploadLinkSeconds; }
    public int downloadLinkSeconds() { return downloadLinkSeconds; }
    public String signingKey() { return signingKey; }

    public boolean isS3() {
        return provider.equals("r2") || provider.equals("s3");
    }
}
