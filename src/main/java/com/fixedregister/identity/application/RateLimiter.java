package com.fixedregister.identity.application;

import com.fixedregister.exception.RateLimited;
import com.fixedregister.factory.CrudService;
import com.fixedregister.factory.QueryBuilder;
import com.fixedregister.factory.Row;
import com.fixedregister.utils.JavaUtils;
import jakarta.persistence.FlushModeType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;

/**
 * Sliding-window counters kept in {@code rate_limit_hit}, so every API instance shares them (carried over from
 * Bluekios). A bucket is a string such as {@code signin:<hash>}; {@link #bucket} hashes anything personal.
 * <p>
 * {@link #consume} records an event and throws 429 ({@link RateLimited}, with {@code Retry-After}) once the bucket
 * holds {@code limit} events inside {@code window}. Hits are written in their own transaction, so a rejected request
 * (whose transaction rolls back) still counts.
 */
@Component
public class RateLimiter {
    private final CrudService cs;
    /** Hits commit on their own (REQUIRES_NEW). */
    private final TransactionTemplate own;

    public RateLimiter(CrudService cs, PlatformTransactionManager txManager) {
        this.cs = cs;
        this.own = new TransactionTemplate(txManager);
        this.own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** A bucket name: the kind, then the SHA-256 of the parts (IP addresses and emails are never stored as such). */
    public static String bucket(String kind, String... parts) {
        return kind + ":" + JavaUtils.sha256(String.join("|", parts));
    }

    /**
     * A read of the counters on the caller's transaction. No entity maps {@code rate_limit_hit}, so the read must not
     * flush the caller's pending entities first.
     */
    private QueryBuilder<Row> read(String sql) {
        return cs.sql(sql).flushMode(FlushModeType.COMMIT);
    }

    /** Events in the bucket within the window. */
    public int count(String bucket, Duration window) {
        return own.execute(s -> {
            Integer n = read("SELECT count(*) FROM rate_limit_hit WHERE bucket = :bucket AND created_at > :since")
                    .param("bucket", bucket).param("since", Instant.now().minus(window))
                    .scalar(Integer.class);
            return n == null ? 0 : n;
        });
    }

    /** 429 when the bucket already holds {@code limit} events inside {@code window}. */
    public void check(String bucket, int limit, Duration window, String message) {
        if (count(bucket, window) < limit) return;
        Instant oldest = own.execute(s -> read("""
                        SELECT min(created_at) FROM (SELECT created_at FROM rate_limit_hit
                        WHERE bucket = :bucket AND created_at > :since ORDER BY created_at DESC LIMIT :limit) recent""")
                .param("bucket", bucket).param("since", Instant.now().minus(window)).param("limit", limit)
                .scalar(Instant.class));
        long wait = oldest == null ? window.toSeconds()
                : Math.max(1, Duration.between(Instant.now(), oldest.plus(window)).toSeconds());
        throw new RateLimited(message, wait);
    }

    public void hit(String bucket) {
        own.executeWithoutResult(s -> cs.sql("INSERT INTO rate_limit_hit (bucket, created_at) VALUES (:bucket, :at)")
                .param("bucket", bucket).param("at", Instant.now()).update());
    }

    /**
     * Throws 429 if the bucket is full; otherwise records this event. One transaction holding a lock on the bucket, so
     * parallel requests cannot all slip under the limit. Call it before the request's own transaction opens (the
     * controller), so a request never holds two pooled connections at once.
     */
    public void consume(String bucket, int limit, Duration window, String message) {
        Long wait = own.execute(s -> {
            cs.sql("SELECT pg_advisory_xact_lock(hashtextextended(:bucket, 0)) IS NOT NULL").param("bucket", bucket).scalar(Boolean.class);
            Instant since = Instant.now().minus(window);
            Integer n = read("SELECT count(*) FROM rate_limit_hit WHERE bucket = :bucket AND created_at > :since")
                    .param("bucket", bucket).param("since", since).scalar(Integer.class);
            if (n != null && n >= limit) {
                Instant oldest = read("""
                                SELECT min(created_at) FROM (SELECT created_at FROM rate_limit_hit
                                WHERE bucket = :bucket AND created_at > :since ORDER BY created_at DESC LIMIT :limit) recent""")
                        .param("bucket", bucket).param("since", since).param("limit", limit)
                        .scalar(Instant.class);
                return oldest == null ? window.toSeconds() : Math.max(1, Duration.between(Instant.now(), oldest.plus(window)).toSeconds());
            }
            cs.sql("INSERT INTO rate_limit_hit (bucket, created_at) VALUES (:bucket, :at)")
                    .param("bucket", bucket).param("at", Instant.now()).update();
            return null;
        });
        if (wait != null) throw new RateLimited(message, wait);
    }

    /** Drops hits older than a day, every hour; every window here is shorter. */
    @Scheduled(fixedDelay = 3_600_000, initialDelay = 600_000)
    @Transactional
    public void purgeOld() {
        cs.sql("DELETE FROM rate_limit_hit WHERE created_at < :before")
                .param("before", Instant.now().minus(Duration.ofDays(1))).update();
    }
}
