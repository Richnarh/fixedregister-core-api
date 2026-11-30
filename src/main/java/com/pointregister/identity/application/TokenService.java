package com.pointregister.identity.application;

import com.pointregister.access.domain.Membership;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.identity.domain.RefreshToken;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Issues access tokens and keeps refresh tokens: a random 256-bit value stored only as its SHA-256 hash, valid
 * 30 days from its last use (sliding) and rotated on every use. Presenting a token that was already rotated revokes
 * its whole family and signs the person out everywhere that sign-in reached.
 */
@Service
public class TokenService {
    private final CrudService cs;
    private final JwtService jwt;
    private final Duration refreshTtl;

    public TokenService(CrudService cs, JwtService jwt, @Value("${auth.refresh-token-ttl:P30D}") Duration refreshTtl) {
        this.cs = cs;
        this.jwt = jwt;
        this.refreshTtl = refreshTtl;
    }

    /** A new access token and refresh token. */
    public record Issued(String accessToken, long expiresIn, String refreshToken, RefreshToken stored) {
    }

    /** Signs a session in: a new refresh-token family. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.pointregister.exception.ApiError.class)
    public Issued start(Membership membership, List<String> amr, Instant authTime, HttpServletRequest request) {
        return issue(membership, amr, authTime, JavaUtils.genId(), request);
    }

    private Issued issue(Membership membership, List<String> amr, Instant authTime, UUID familyId, HttpServletRequest request) {
        String raw = JavaUtils.generateRandomToken();
        OffsetDateTime now = AppTime.now();
        RefreshToken token = new RefreshToken();
        token.setUserId(membership.getUserId());
        token.setOrganisationId(membership.getOrganisationId());
        token.setTokenHash(JavaUtils.sha256(raw));
        token.setFamilyId(familyId);
        token.setAmr(String.join(",", amr));
        token.setAuthTime(authTime.atOffset(java.time.ZoneOffset.UTC));
        token.setLastUsedAt(now);
        token.setExpiresAt(now.plus(refreshTtl));
        if (request != null) {
            token.setIp(request.getRemoteAddr());
            token.setUserAgent(truncate(request.getHeader("User-Agent")));
            token.setDeviceName(UserAgents.describe(request.getHeader("User-Agent")));
        }
        cs.save(token);
        String access = jwt.issue(membership.getUserId(), membership.getOrganisationId(), membership.getId(),
                membership.getRoleCode(), amr, authTime, false, familyId);
        return new Issued(access, jwt.accessTokenTtl().toSeconds(), raw, token);
    }

    /** An access token that only reaches two-factor setup, and no refresh token: the organisation requires 2FA. */
    public String enrolOnly(Membership membership, List<String> amr, Instant authTime) {
        return jwt.issue(membership.getUserId(), membership.getOrganisationId(), membership.getId(),
                membership.getRoleCode(), amr, authTime, true);
    }

    public long accessTokenSeconds() {
        return jwt.accessTokenTtl().toSeconds();
    }

    /** The stored token for a raw value, locked for rotation; 401 when unknown. Callers check revocation, then expiry. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.pointregister.exception.ApiError.class)
    public RefreshToken lockForRotation(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiError(HttpStatus.UNAUTHORIZED, "Sign in to continue.", "REFRESH_MISSING");
        }
        RefreshToken token = RefreshToken.query(cs.getEm())
                .where(RefreshToken._tokenHash, JavaUtils.sha256(raw))
                .forUpdate()
                .execute();
        if (token == null) {
            throw new ApiError(HttpStatus.UNAUTHORIZED, "Your session has ended. Sign in again.", "REFRESH_INVALID");
        }
        return token;
    }

    /** Rotates {@code old} into a new token of the same family, for {@code membership} (its role may have changed). */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.pointregister.exception.ApiError.class)
    public Issued rotate(RefreshToken old, Membership membership, HttpServletRequest request) {
        List<String> amr = old.getAmr() == null || old.getAmr().isBlank() ? List.of() : Arrays.asList(old.getAmr().split(","));
        Issued next = issue(membership, amr, old.getAuthTime().toInstant(), old.getFamilyId(), request);
        old.setRevokedAt(AppTime.now());
        old.setReplacedById(next.stored().getId());
        cs.save(old);
        return next;
    }

    /**
     * An access token for the membership, without rotating anything (a refresh retry inside the grace window, a
     * re-authentication), of the session {@code familyId}.
     */
    public String accessOnly(Membership membership, List<String> amr, Instant authTime, UUID familyId) {
        return jwt.issue(membership.getUserId(), membership.getOrganisationId(), membership.getId(),
                membership.getRoleCode(), amr, authTime, false, familyId);
    }

    /** The family's newest token that is still active (locked for rotation), or null. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.pointregister.exception.ApiError.class)
    public RefreshToken activeHead(UUID familyId) {
        return RefreshToken.query(cs.getEm())
                .where(RefreshToken._familyId, familyId)
                .andWhereIsNull(RefreshToken._revokedAt)
                .andWhere(RefreshToken._expiresAt, ">", AppTime.now())
                .orderByDesc(RefreshToken._createdAt)
                .limit(1)
                .forUpdate()
                .execute();
    }

    /** Whether the session (family) still has a token that can refresh. */
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public boolean familyActive(UUID familyId) {
        return familyId != null && cs.sql("SELECT count(*) FROM refresh_token WHERE family_id = :family AND revoked_at IS NULL "
                        + "AND expires_at > now()")
                .param("family", familyId)
                .scalar(Long.class) > 0;
    }

    /** Revokes every still-active token of the family; returns how many. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.pointregister.exception.ApiError.class)
    public int revokeFamily(UUID familyId) {
        return cs.sql("UPDATE refresh_token SET revoked_at = now(), updated_at = now(), version = version + 1 "
                        + "WHERE family_id = :family AND revoked_at IS NULL")
                .param("family", familyId)
                .update();
    }

    /** Revokes all of a person's sessions (e.g. after a password reset). */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.pointregister.exception.ApiError.class)
    public int revokeAllOf(UUID userId) {
        return cs.sql("UPDATE refresh_token SET revoked_at = now(), updated_at = now(), version = version + 1 "
                        + "WHERE user_id = :user AND revoked_at IS NULL")
                .param("user", userId)
                .update();
    }

    private static String truncate(String s) {
        return s == null || s.length() <= 512 ? s : s.substring(0, 512);
    }
}
