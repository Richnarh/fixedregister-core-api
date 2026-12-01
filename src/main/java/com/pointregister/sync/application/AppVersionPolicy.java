package com.pointregister.sync.application;

import com.pointregister.factory.CrudService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;

/**
 * The oldest mobile app version still supported: set in the platform console ({@code platform_setting}
 * {@value #KEY}), else the server setting {@code pointregister.mobile.min-app-version}. Read on every request that
 * sends {@code X-App-Version}, so it is kept for a minute.
 */
@Component
public class AppVersionPolicy {
    public static final String KEY = "mobile.min_app_version";
    static final Duration CACHE = Duration.ofMinutes(1);

    private final CrudService cs;
    private final TransactionTemplate readOnly;
    private final String fallback;
    private volatile String cached;
    private volatile Instant readAt = Instant.EPOCH;

    public AppVersionPolicy(CrudService cs, PlatformTransactionManager tm,
                            @Value("${pointregister.mobile.min-app-version:1.0.0}") String fallback) {
        this.cs = cs;
        this.readOnly = new TransactionTemplate(tm);
        this.readOnly.setReadOnly(true);
        this.fallback = fallback;
    }

    /** The minimum version now (the console's, else the server setting's). */
    public String minimum() {
        Instant now = Instant.now();
        if (cached != null && readAt.plus(CACHE).isAfter(now)) return cached;
        String value;
        try {
            value = readOnly.execute(s -> cs.sql("SELECT value FROM platform_setting WHERE key = :key").param("key", KEY).scalar(String.class));
        } catch (RuntimeException e) {
            // the database out of reach must not let every old app through, nor lock every app out: keep the last value
            return cached != null ? cached : fallback;
        }
        cached = value != null && SyncRules.validVersion(value) ? value : fallback;
        readAt = now;
        return cached;
    }

    /** Forgets the kept value (the console just changed it). */
    public void refresh() {
        readAt = Instant.EPOCH;
    }
}
