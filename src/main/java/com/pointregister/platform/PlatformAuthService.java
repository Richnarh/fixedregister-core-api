package com.pointregister.platform;

import com.pointregister.exception.ApiError;
import com.pointregister.identity.application.JwtService;
import com.pointregister.identity.application.PasswordPolicy;
import com.pointregister.identity.application.SecretBox;
import com.pointregister.identity.application.Totp;
import com.pointregister.utils.JavaUtils;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Platform staff sign-in: separate accounts ({@code platform_admin}), a password and a mandatory authenticator app.
 * The first sign-in enrols the authenticator; every sign-in then answers a code. A platform token ({@code typ}
 * platform, 30 minutes, no refresh) reaches only {@code /platform/**}; it can never pass as a tenant token.
 * <p>
 * The first admin is created at startup from {@code platform.bootstrap.email} and {@code platform.bootstrap.password}
 * when no admin with that email exists.
 */
@Service
public class PlatformAuthService implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(PlatformAuthService.class);
    static final String STEP = "platform-step";
    public static final String PLATFORM = "platform";
    static final Duration STEP_TTL = Duration.ofMinutes(5);
    static final Duration TOKEN_TTL = Duration.ofMinutes(30);
    static final int MAX_FAILURES = 10;
    static final Duration LOCK = Duration.ofMinutes(15);

    private final PlatformDb db;
    private final PasswordEncoder passwords;
    private final PasswordPolicy policy;
    private final SecretBox secrets;
    private final JwtService jwt;
    private final PlatformAudit audit;
    private final String bootstrapEmail;
    private final String bootstrapPassword;
    private final String issuer;
    private final String dummyHash;

    public PlatformAuthService(PlatformDb db, PasswordEncoder passwords, PasswordPolicy policy, SecretBox secrets, JwtService jwt,
                               PlatformAudit audit,
                               @Value("${platform.bootstrap.email:}") String bootstrapEmail,
                               @Value("${platform.bootstrap.password:}") String bootstrapPassword,
                               @Value("${system.company-name:Point Register}") String issuer) {
        this.db = db;
        this.passwords = passwords;
        this.policy = policy;
        this.secrets = secrets;
        this.jwt = jwt;
        this.audit = audit;
        this.bootstrapEmail = bootstrapEmail == null ? "" : bootstrapEmail.trim().toLowerCase(Locale.ROOT);
        this.bootstrapPassword = bootstrapPassword;
        this.issuer = issuer + " Platform";
        this.dummyHash = passwords.encode(JavaUtils.generateRandomToken());
    }

    /** The signed-in platform admin of a request. */
    public record PlatformAdmin(UUID id, String email) {
    }

    /** The first step's answer: a step token, and for a first sign-in the authenticator to enrol. */
    public record StepResponse(String stepToken, boolean enrolmentRequired, String secret, String otpauthUri) {
    }

    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!db.enabled() || bootstrapEmail.isBlank() || bootstrapPassword == null || bootstrapPassword.isBlank()) return;
        policy.check(bootstrapPassword);
        db.inTransaction(jdbc -> {
            Integer existing = jdbc.queryForObject("SELECT count(*) FROM platform_admin WHERE email = ?", Integer.class, bootstrapEmail);
            if (existing != null && existing == 0) {
                jdbc.update("INSERT INTO platform_admin (id, email, password_hash, status, created_at) VALUES (?, ?, ?, 'ACTIVE', now())",
                        JavaUtils.genId(), bootstrapEmail, passwords.encode(bootstrapPassword));
                log.info("Platform admin {} created; the authenticator is set up at the first sign-in", com.pointregister.utils.LogMasks.email(bootstrapEmail));
            }
            return null;
        });
    }

    /** First step: email and password. Answers a step token (and, the first time, the authenticator to set up). */
    public StepResponse login(String email, String password, HttpServletRequest http) {
        String normalised = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        // failures are written and committed, then thrown: the transaction would roll them back otherwise
        Object result = db.inTransaction(jdbc -> {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, password_hash, mfa_secret_encrypted, mfa_last_step, status, failed_logins, locked_until "
                            + "FROM platform_admin WHERE email = ? FOR UPDATE", normalised);
            if (rows.isEmpty()) {
                passwords.matches(password, dummyHash);
                audit.write(jdbc, null, "PLATFORM_SIGN_IN_FAILED", null, Map.of("step", "password", "reason", "unknown email"), http);
                return invalid();
            }
            Map<String, Object> admin = rows.getFirst();
            UUID id = (UUID) admin.get("id");
            if (locked(admin)) {
                // answered like a wrong password, so a lock reveals nothing about which emails exist
                passwords.matches(password, dummyHash);
                audit.write(jdbc, id, "PLATFORM_SIGN_IN_FAILED", null, Map.of("step", "password", "reason", "locked"), http);
                return invalid();
            }
            if (!"ACTIVE".equals(admin.get("status")) || !passwords.matches(password, (String) admin.get("password_hash"))) {
                countFailure(jdbc, id, ((Number) admin.get("failed_logins")).intValue());
                audit.write(jdbc, id, "PLATFORM_SIGN_IN_FAILED", null, Map.of("step", "password"), http);
                return invalid();
            }
            boolean enrolled = admin.get("mfa_last_step") != null && admin.get("mfa_secret_encrypted") != null;
            String secret = null;
            if (!enrolled) {
                // a pending secret is shown again rather than replaced, so a second sign-in cannot swap it unnoticed
                byte[] pending = (byte[]) admin.get("mfa_secret_encrypted");
                secret = pending != null ? secrets.decrypt(pending) : Totp.newSecret();
                if (pending == null) {
                    jdbc.update("UPDATE platform_admin SET mfa_secret_encrypted = ?, updated_at = now() WHERE id = ?", secrets.encrypt(secret), id);
                }
            }
            String step = jwt.issueStep(STEP, id.toString(), Map.of("email", normalised), STEP_TTL);
            return new StepResponse(step, !enrolled, secret, secret == null ? null : Totp.uri(issuer, normalised, secret));
        });
        if (result instanceof ApiError error) throw error;
        return (StepResponse) result;
    }

    /** Second step: the authenticator code (which also confirms a first enrolment). Answers the platform token. */
    public TokenResponse verify(String stepToken, String code, HttpServletRequest http) {
        Claims claims;
        try {
            claims = jwt.parseStep(stepToken, STEP);
        } catch (JwtException | IllegalArgumentException e) {
            throw new ApiError(HttpStatus.UNAUTHORIZED, "This sign-in has expired. Sign in again.", "MFA_CHALLENGE_INVALID");
        }
        UUID id = UUID.fromString(claims.getSubject());
        String email = claims.get("email", String.class);
        Object result = db.inTransaction(jdbc -> {
            Map<String, Object> admin = jdbc.queryForMap(
                    "SELECT mfa_secret_encrypted, mfa_last_step, status, failed_logins, locked_until FROM platform_admin WHERE id = ? FOR UPDATE", id);
            requireUnlocked(admin);
            if (!"ACTIVE".equals(admin.get("status")) || admin.get("mfa_secret_encrypted") == null) throw invalid();
            Long last = admin.get("mfa_last_step") == null ? null : ((Number) admin.get("mfa_last_step")).longValue();
            OptionalLong matched = Totp.verify(secrets.decrypt((byte[]) admin.get("mfa_secret_encrypted")), code, Instant.now(), last);
            if (matched.isEmpty()) {
                countFailure(jdbc, id, ((Number) admin.get("failed_logins")).intValue());
                audit.write(jdbc, id, "PLATFORM_SIGN_IN_FAILED", null, Map.of("step", "code"), http);
                return new ApiError(HttpStatus.UNAUTHORIZED, "That code is not right. Try again.", "CODE_INVALID");
            }
            jdbc.update("UPDATE platform_admin SET mfa_last_step = ?, failed_logins = 0, locked_until = NULL, last_login_at = now(), "
                    + "updated_at = now() WHERE id = ?", matched.getAsLong(), id);
            audit.write(jdbc, id, last == null ? "PLATFORM_MFA_ENROLLED" : "PLATFORM_SIGN_IN", null, null, http);
            String token = jwt.issueStep(PLATFORM, id.toString(), Map.of("email", email), TOKEN_TTL);
            return new TokenResponse(token, "Bearer", TOKEN_TTL.toSeconds());
        });
        if (result instanceof ApiError error) throw error;
        return (TokenResponse) result;
    }

    /** The admin behind a platform token, if it is valid and the account still active; null otherwise. */
    public PlatformAdmin authenticate(String token) {
        try {
            Claims claims = jwt.parseStep(token, PLATFORM);
            UUID id = UUID.fromString(claims.getSubject());
            String status = db.inTransaction(jdbc -> jdbc.queryForList("SELECT status FROM platform_admin WHERE id = ?", String.class, id)
                    .stream().findFirst().orElse(null));
            return "ACTIVE".equals(status) ? new PlatformAdmin(id, claims.get("email", String.class)) : null;
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean locked(Map<String, Object> admin) {
        Object locked = admin.get("locked_until");
        Instant until = locked instanceof Timestamp t ? t.toInstant() : locked instanceof java.time.OffsetDateTime o ? o.toInstant() : null;
        return until != null && until.isAfter(Instant.now());
    }

    private static void requireUnlocked(Map<String, Object> admin) {
        if (locked(admin)) throw new ApiError(HttpStatus.UNAUTHORIZED, "This sign-in has expired. Sign in again.", "MFA_CHALLENGE_INVALID");
    }

    private static void countFailure(JdbcTemplate jdbc, UUID id, int failures) {
        int next = failures + 1;
        if (next >= MAX_FAILURES) {
            jdbc.update("UPDATE platform_admin SET failed_logins = 0, locked_until = ? WHERE id = ?",
                    Timestamp.from(Instant.now().plus(LOCK)), id);
        } else {
            jdbc.update("UPDATE platform_admin SET failed_logins = ? WHERE id = ?", next, id);
        }
    }

    private static ApiError invalid() {
        return new ApiError(HttpStatus.UNAUTHORIZED, "The email or password is not right.", "INVALID_CREDENTIALS");
    }
}
