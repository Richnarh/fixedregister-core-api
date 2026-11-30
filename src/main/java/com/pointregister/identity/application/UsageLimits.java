package com.pointregister.identity.application;

import com.pointregister.utils.RequestContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Limits on heavy work by a signed-in member, per membership (429 {@code RATE_LIMITED} with {@code Retry-After}).
 * Called by the controllers before the service's transaction opens, as {@link AuthLimits} is.
 * <ul>
 *   <li>File uploads: upload tickets and confirmations, together (default 120 a minute: a batch of photos).</li>
 *   <li>Label PDFs, which are CPU-heavy (default 10 a minute).</li>
 * </ul>
 */
@Component
public class UsageLimits {
    private final RateLimiter limiter;
    private final int uploadsPerMinute;
    private final int labelsPerMinute;

    public UsageLimits(RateLimiter limiter,
                       @Value("${pointregister.rate-limits.uploads-per-minute:120}") int uploadsPerMinute,
                       @Value("${pointregister.rate-limits.labels-per-minute:10}") int labelsPerMinute) {
        this.limiter = limiter;
        this.uploadsPerMinute = uploadsPerMinute;
        this.labelsPerMinute = labelsPerMinute;
    }

    public void upload() {
        limiter.consume(RateLimiter.bucket("upload", who()), uploadsPerMinute, Duration.ofMinutes(1),
                "Too many uploads. Wait a minute and try again.");
    }

    public void labels() {
        limiter.consume(RateLimiter.bucket("labels", who()), labelsPerMinute, Duration.ofMinutes(1),
                "Too many label sheets at once. Wait a minute and try again.");
    }

    /** The membership (a support session counts as its admin's). */
    private static String who() {
        RequestContext ctx = RequestContext.current();
        if (ctx.isSupport()) return "support:" + ctx.support().adminId();
        return String.valueOf(ctx.membershipId());
    }
}
