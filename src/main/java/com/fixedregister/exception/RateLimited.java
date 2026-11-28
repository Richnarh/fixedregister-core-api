package com.fixedregister.exception;

import org.springframework.http.HttpStatus;

/** 429 with a {@code Retry-After} header (seconds). {@code details} is "rate_limited". */
public class RateLimited extends ApiError {
    private final long retryAfterSeconds;

    public RateLimited(String message, long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, message, "rate_limited");
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
