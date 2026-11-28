package com.fixedregister.identity.application;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;

/**
 * The rate limits of the public auth endpoints. Applied by the controller before the request's transaction opens,
 * so a limited request never holds a pooled connection while it waits for another.
 * <ul>
 *   <li>sign-in: per IP and email (default 5 a minute), and per IP across all emails (30 a minute);</li>
 *   <li>sign-up: per IP (3 an hour);</li>
 *   <li>password reset requests and attempts: per IP (10 an hour).</li>
 * </ul>
 */
@Component
public class AuthLimits {
    private final RateLimiter limiter;
    private final int signinPerMinute;
    private final int signinPerIpPerMinute;
    private final int signupPerHour;
    private final int resetPerHour;
    private final int noncePerMinute;

    public AuthLimits(RateLimiter limiter,
                      @Value("${auth.rate-limits.signin-per-minute:5}") int signinPerMinute,
                      @Value("${auth.rate-limits.signin-per-ip-per-minute:30}") int signinPerIpPerMinute,
                      @Value("${auth.rate-limits.signup-per-hour:3}") int signupPerHour,
                      @Value("${auth.rate-limits.password-reset-per-hour:10}") int resetPerHour,
                      @Value("${auth.rate-limits.nonce-per-minute:20}") int noncePerMinute) {
        this.noncePerMinute = noncePerMinute;
        this.limiter = limiter;
        this.signinPerMinute = signinPerMinute;
        this.signinPerIpPerMinute = signinPerIpPerMinute;
        this.signupPerHour = signupPerHour;
        this.resetPerHour = resetPerHour;
    }

    public void signin(HttpServletRequest http, String email) {
        String ip = http.getRemoteAddr();
        String who = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        String message = "Too many sign-in attempts. Wait a minute and try again.";
        limiter.consume(RateLimiter.bucket("signin-ip", ip), signinPerIpPerMinute, Duration.ofMinutes(1), message);
        limiter.consume(RateLimiter.bucket("signin", ip, who), signinPerMinute, Duration.ofMinutes(1), message);
    }

    public void signup(HttpServletRequest http) {
        limiter.consume(RateLimiter.bucket("signup", http.getRemoteAddr()), signupPerHour, Duration.ofHours(1),
                "Too many sign-ups from this network. Try again later.");
    }

    /** Nonces for Google and Apple sign-in: per IP (default 20 a minute). */
    public void nonce(HttpServletRequest http) {
        limiter.consume(RateLimiter.bucket("nonce", http.getRemoteAddr()), noncePerMinute, Duration.ofMinutes(1),
                "Too many sign-in attempts. Wait a minute and try again.");
    }

    public void passwordReset(HttpServletRequest http) {
        limiter.consume(RateLimiter.bucket("reset", http.getRemoteAddr()), resetPerHour, Duration.ofHours(1),
                "Too many password reset requests. Try again later.");
    }
}
