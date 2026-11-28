package com.fixedregister.identity.application;

import com.fixedregister.audit.application.AuditService;
import com.fixedregister.config.TenantSession;
import com.fixedregister.exception.ApiError;
import com.fixedregister.factory.CrudService;
import com.fixedregister.identity.api.MfaRecords.*;
import com.fixedregister.identity.domain.AppUser;
import com.fixedregister.identity.domain.MfaChallenge;
import com.fixedregister.identity.domain.MfaFactor;
import com.fixedregister.identity.domain.RecoveryCode;
import com.fixedregister.utils.AppTime;
import com.fixedregister.utils.CurrentUser;
import com.fixedregister.utils.JavaUtils;
import com.fixedregister.utils.RequestContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Two-factor authentication: an authenticator app (TOTP) and single-use recovery codes, and the challenge a sign-in
 * must answer once the person has a confirmed factor.
 * <p>
 * Enrolling: {@link #startTotp} makes an unconfirmed factor and returns its secret; {@link #confirmTotp} checks a
 * first code, switches 2FA on and returns 10 recovery codes (once). Removing a factor or making new recovery codes
 * needs a recent sign-in and a current code.
 */
@Service
@Transactional(readOnly = true)
public class MfaService {
    static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);
    static final int MAX_CHALLENGE_ATTEMPTS = 5;
    static final int RECOVERY_CODES = 10;
    public static final List<String> METHODS = List.of("totp", "recovery_code");

    private final CrudService cs;
    private final SecretBox secrets;
    private final AuditService audit;
    private final TokenService tokens;
    private final com.fixedregister.notification.Mailer mailer;
    private final String issuer;

    public MfaService(CrudService cs, SecretBox secrets, AuditService audit, TokenService tokens,
                      com.fixedregister.notification.Mailer mailer,
                      @Value("${system.company-name:Asset Register}") String issuer) {
        this.cs = cs;
        this.secrets = secrets;
        this.audit = audit;
        this.tokens = tokens;
        this.mailer = mailer;
        this.issuer = issuer;
    }

    // ---- managing one's own factors (signed in)

    public MfaStatus status() {
        UUID userId = CurrentUser.id();
        AppUser user = cs.getById(AppUser.class, userId);
        List<FactorView> factors = MfaFactor.query(cs.getEm())
                .where(MfaFactor._userId, userId)
                .orderByAsc(MfaFactor._createdAt)
                .list().stream()
                .map(f -> new FactorView(f.getId(), f.getType().name(), f.isConfirmed(), f.getCreatedAt(), f.getLastUsedAt()))
                .toList();
        return new MfaStatus(user.isMfaEnabled(), factors, (int) unusedRecoveryCodes(userId));
    }

    @Transactional
    public TotpSetup startTotp() {
        AppUser user = cs.getById(AppUser.class, RequestContext.requireRecentAuth().userId());
        boolean hasConfirmed = MfaFactor.query(cs.getEm())
                .where(MfaFactor._userId, user.getId())
                .andWhere(MfaFactor._type, MfaFactor.Type.TOTP)
                .andWhereIsNotNull(MfaFactor._confirmedAt)
                .count() > 0;
        if (hasConfirmed) {
            throw new ApiError(HttpStatus.CONFLICT, "You already have an authenticator app. Remove it first to set up another.", "TOTP_EXISTS");
        }
        // an earlier unfinished setup is replaced
        MfaFactor.query(cs.getEm())
                .where(MfaFactor._userId, user.getId())
                .andWhere(MfaFactor._type, MfaFactor.Type.TOTP)
                .andWhereIsNull(MfaFactor._confirmedAt)
                .delete();
        String secret = Totp.newSecret();
        MfaFactor factor = new MfaFactor();
        factor.setUserId(user.getId());
        factor.setType(MfaFactor.Type.TOTP);
        factor.setSecretEncrypted(secrets.encrypt(secret));
        cs.save(factor);
        cs.flush();
        return new TotpSetup(factor.getId(), secret, Totp.uri(issuer, user.getEmail(), secret));
    }

    /** Confirms the authenticator with a first code; switches 2FA on. Recovery codes come back the first time only. */
    @Transactional(noRollbackFor = ApiError.class)
    public TotpConfirmed confirmTotp(String code) {
        AppUser user = cs.getById(AppUser.class, RequestContext.requireRecentAuth().userId());
        MfaFactor factor = MfaFactor.query(cs.getEm())
                .where(MfaFactor._userId, user.getId())
                .andWhere(MfaFactor._type, MfaFactor.Type.TOTP)
                .andWhereIsNull(MfaFactor._confirmedAt)
                .orderByDesc(MfaFactor._createdAt)
                .limit(1)
                .execute();
        if (factor == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Set up the authenticator app first.", "TOTP_NOT_STARTED");
        }
        OptionalLong step = Totp.verify(secrets.decrypt(factor.getSecretEncrypted()), code, AppTime.now().toInstant(), null);
        if (step.isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "That code is not right. Check the time on your phone and try again.", "CODE_INVALID");
        }
        factor.setConfirmedAt(AppTime.now());
        factor.setLastUsedStep(step.getAsLong());
        factor.setLastUsedAt(AppTime.now());
        cs.save(factor);
        boolean firstFactor = !user.isMfaEnabled();
        user.setMfaEnabled(true);
        cs.save(user);
        List<String> codes = firstFactor || unusedRecoveryCodes(user.getId()) == 0 ? newRecoveryCodes(user.getId()) : null;
        // sessions started without the second factor end: every device signs in again with it
        tokens.revokeAllOf(user.getId());
        cs.flush();
        audit.record(CurrentUser.organisationId(), user.getId(), "MFA_ENROLLED", "app_user", user.getId(), Map.of("type", "TOTP"));
        mailer.sendSecurityNotice(user.getEmail(), user.getFullName(), "Two-factor authentication was turned on for your account.");
        return new TotpConfirmed(factor.getId(), codes);
    }

    /** New recovery codes (the old ones stop working); needs a recent sign-in and a current code. */
    @Transactional(noRollbackFor = ApiError.class)
    public RecoveryCodes regenerateRecoveryCodes(String code) {
        RequestContext ctx = RequestContext.requireRecentAuth();
        AppUser user = cs.getById(AppUser.class, ctx.userId());
        if (!user.isMfaEnabled()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Turn on two-factor authentication first.", "MFA_NOT_ENABLED");
        }
        requireCodeOrRecovery(user, code, ctx.organisationId());
        List<String> codes = newRecoveryCodes(user.getId());
        cs.flush();
        audit.record(ctx.organisationId(), user.getId(), "RECOVERY_CODES_REGENERATED", "app_user", user.getId(), null);
        mailer.sendSecurityNotice(user.getEmail(), user.getFullName(), "New recovery codes were made for your account; the old ones no longer work.");
        return new RecoveryCodes(codes);
    }

    /**
     * Removes a factor; needs a recent sign-in and a current code. Removing the last confirmed factor turns 2FA off
     * and deletes the recovery codes.
     */
    @Transactional(noRollbackFor = ApiError.class)
    public MfaStatus removeFactor(UUID factorId, String code) {
        RequestContext ctx = RequestContext.requireRecentAuth();
        AppUser user = cs.getById(AppUser.class, ctx.userId());
        MfaFactor factor = MfaFactor.query(cs.getEm())
                .where(MfaFactor._id, factorId)
                .andWhere(MfaFactor._userId, user.getId())
                .execute();
        if (factor == null) throw new ApiError(HttpStatus.NOT_FOUND, "Factor not found with id: " + factorId, "NOT_FOUND");
        if (factor.isConfirmed()) requireCodeOrRecovery(user, code, ctx.organisationId());
        cs.delete(factor);
        cs.flush();
        long left = confirmedFactors(user.getId());
        if (left == 0 && user.isMfaEnabled()) {
            user.setMfaEnabled(false);
            cs.save(user);
            RecoveryCode.query(cs.getEm()).where(RecoveryCode._userId, user.getId()).delete();
        }
        cs.flush();
        audit.record(ctx.organisationId(), user.getId(), "MFA_REMOVED", "app_user", user.getId(),
                Map.of("type", factor.getType().name(), "mfaEnabled", user.isMfaEnabled()));
        mailer.sendSecurityNotice(user.getEmail(), user.getFullName(), user.isMfaEnabled()
                ? "An authenticator was removed from your account." : "Two-factor authentication was turned off for your account.");
        return status();
    }

    // ---- the sign-in challenge

    /** A view of an issued challenge: the client sends {@code challengeId} back with a code. */
    public record Challenge(String challengeId, List<String> methods) {
    }

    /** Issues a challenge after the first factor; the sign-in lands in {@code organisationId} once it is answered. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Challenge challenge(AppUser user, UUID organisationId, List<String> firstFactor) {
        String token = JavaUtils.generateRandomToken();
        MfaChallenge challenge = new MfaChallenge();
        challenge.setTokenHash(JavaUtils.sha256(token));
        challenge.setUserId(user.getId());
        challenge.setOrganisationId(organisationId);
        challenge.setAmr(String.join(",", firstFactor));
        challenge.setExpiresAt(AppTime.now().plus(CHALLENGE_TTL));
        cs.save(challenge);
        return new Challenge(token, unusedRecoveryCodes(user.getId()) > 0 ? METHODS : List.of("totp"));
    }

    /** An open challenge: whose, and where the sign-in will land. */
    public record Pending(UUID userId, UUID organisationId) {
    }

    /** The open challenge for a token, without using it; 401 when it is unknown, expired, used or exhausted. */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true, noRollbackFor = ApiError.class)
    public Pending pending(String challengeId) {
        MfaChallenge challenge = openChallenge(challengeId, false);
        return new Pending(challenge.getUserId(), challenge.getOrganisationId());
    }

    /** The answered challenge: who signs in, where, and with which first factor. */
    public record Answered(UUID userId, UUID organisationId, List<String> firstFactor, String method) {
    }

    /**
     * Checks a challenge's code (an authenticator code, or a recovery code which is then used up). 401 for an
     * unknown, expired, used or exhausted challenge or a wrong code. Wrong codes count, so callers don't roll back.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public Answered answer(MfaVerifyRequest request) {
        MfaChallenge challenge = openChallenge(request.challengeId(), true);
        OffsetDateTime now = AppTime.now();
        AppUser user = cs.getById(AppUser.class, challenge.getUserId());
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new com.fixedregister.exception.RateLimited("Too many failed sign-ins. Try again in a few minutes.",
                    java.time.Duration.between(now, user.getLockedUntil()).toSeconds());
        }
        // the sign-in's organisation, for its audit entries
        TenantSession.bind(cs.getEm(), challenge.getOrganisationId(), user.getId());
        String method;
        try {
            method = requireCode(user, request.code(), request.recoveryCode(), challenge.getOrganisationId());
        } catch (ApiError wrong) {
            challenge.setAttempts(challenge.getAttempts() + 1);
            cs.save(challenge);
            // across challenges too: a known password must not allow unlimited guesses at the second factor
            int failures = user.getFailedLogins() + 1;
            if (failures >= AuthService.MAX_FAILED_LOGINS) {
                user.setFailedLogins(0);
                user.setLockedUntil(now.plus(AuthService.LOCK_DURATION));
            } else {
                user.setFailedLogins(failures);
            }
            cs.save(user);
            throw wrong;
        }
        challenge.setUsedAt(now);
        cs.save(challenge);
        user.setFailedLogins(0);
        user.setLockedUntil(null);
        cs.save(user);
        List<String> first = challenge.getAmr() == null || challenge.getAmr().isBlank()
                ? List.of() : Arrays.asList(challenge.getAmr().split(","));
        return new Answered(user.getId(), challenge.getOrganisationId(), first, method);
    }

    // ---- helpers

    private MfaChallenge openChallenge(String challengeId, boolean lock) {
        var query = MfaChallenge.query(cs.getEm())
                .where(MfaChallenge._tokenHash, JavaUtils.sha256(challengeId == null ? "" : challengeId.trim()));
        if (lock) query.forUpdate();
        MfaChallenge challenge = query.execute();
        if (challenge == null || challenge.getUsedAt() != null || !challenge.getExpiresAt().isAfter(AppTime.now())
                || challenge.getAttempts() >= MAX_CHALLENGE_ATTEMPTS) {
            throw new ApiError(HttpStatus.UNAUTHORIZED, "This sign-in has expired. Sign in again.", "MFA_CHALLENGE_INVALID");
        }
        return challenge;
    }

    /** A 6-digit authenticator code, or else a recovery code. */
    private String requireCodeOrRecovery(AppUser user, String input, UUID organisationId) {
        String value = input == null ? "" : input.replaceAll("\\s", "");
        boolean totp = value.matches("\\d{6}");
        return requireCode(user, totp ? value : null, totp ? null : value, organisationId);
    }

    /**
     * Accepts an authenticator code (not one already used) or an unused recovery code, which is used up. Returns the
     * method used; 400/401 {@code CODE_INVALID} otherwise.
     */
    private String requireCode(AppUser user, String code, String recoveryCode, UUID organisationId) {
        if (JavaUtils.trimToNull(recoveryCode) != null) {
            String hash = recoveryHash(recoveryCode);
            RecoveryCode match = RecoveryCode.query(cs.getEm())
                    .where(RecoveryCode._userId, user.getId())
                    .andWhere(RecoveryCode._codeHash, hash)
                    .andWhereIsNull(RecoveryCode._usedAt)
                    .execute();
            if (match == null) throw wrongCode();
            match.setUsedAt(AppTime.now());
            cs.save(match);
            audit.record(organisationId, user.getId(), "RECOVERY_CODE_USED", "app_user", user.getId(),
                    Map.of("left", unusedRecoveryCodes(user.getId()) - 1));
            return "recovery_code";
        }
        if (JavaUtils.trimToNull(code) == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter the code from your authenticator app.", "CODE_REQUIRED");
        }
        for (MfaFactor factor : MfaFactor.query(cs.getEm())
                .where(MfaFactor._userId, user.getId())
                .andWhere(MfaFactor._type, MfaFactor.Type.TOTP)
                .andWhereIsNotNull(MfaFactor._confirmedAt)
                .list()) {
            OptionalLong step = Totp.verify(secrets.decrypt(factor.getSecretEncrypted()), code,
                    AppTime.now().toInstant(), factor.getLastUsedStep());
            if (step.isPresent()) {
                factor.setLastUsedStep(step.getAsLong());
                factor.setLastUsedAt(AppTime.now());
                cs.save(factor);
                return "totp";
            }
        }
        throw wrongCode();
    }

    private List<String> newRecoveryCodes(UUID userId) {
        RecoveryCode.query(cs.getEm()).where(RecoveryCode._userId, userId).delete();
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            String code = JavaUtils.crockford(5) + "-" + JavaUtils.crockford(5);
            RecoveryCode row = new RecoveryCode();
            row.setUserId(userId);
            row.setCodeHash(recoveryHash(code));
            cs.save(row);
            codes.add(code);
        }
        return codes;
    }

    private long unusedRecoveryCodes(UUID userId) {
        return RecoveryCode.query(cs.getEm())
                .where(RecoveryCode._userId, userId)
                .andWhereIsNull(RecoveryCode._usedAt)
                .count();
    }

    private long confirmedFactors(UUID userId) {
        return MfaFactor.query(cs.getEm())
                .where(MfaFactor._userId, userId)
                .andWhereIsNotNull(MfaFactor._confirmedAt)
                .count();
    }

    /** Recovery codes compare without case, spaces or dashes. */
    static String recoveryHash(String code) {
        return JavaUtils.sha256("recovery:" + code.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT));
    }

    private static ApiError wrongCode() {
        return new ApiError(HttpStatus.UNAUTHORIZED, "That code is not right. Try again.", "CODE_INVALID");
    }
}
