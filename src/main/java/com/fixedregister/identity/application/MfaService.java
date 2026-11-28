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
@Transactional(readOnly = true, noRollbackFor = com.fixedregister.exception.ApiError.class)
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
    /** Set after construction: AuthService depends on this service too. */
    private FailureCounter failures;

    /** Counts a failed sign-in (AuthService), without a constructor cycle. */
    public interface FailureCounter {
        void countFailure(AppUser user, OffsetDateTime now, String method);
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setFailureCounter(@org.springframework.context.annotation.Lazy FailureCounter failures) {
        this.failures = failures;
    }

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
        // with an authenticator already confirmed this stages its replacement (a new phone); confirming the new one
        // needs a code from the current one or a recovery code, and swaps them
        AppUser user = cs.getById(AppUser.class, RequestContext.requireRecentAuth().userId());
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
    public TotpConfirmed confirmTotp(String code, String currentCode) {
        RequestContext ctx = RequestContext.requireRecentAuth();
        AppUser user = cs.getById(AppUser.class, ctx.userId());
        List<MfaFactor> current = MfaFactor.query(cs.getEm())
                .where(MfaFactor._userId, user.getId())
                .andWhere(MfaFactor._type, MfaFactor.Type.TOTP)
                .andWhereIsNotNull(MfaFactor._confirmedAt)
                .list();
        if (!current.isEmpty()) {
            if (JavaUtils.trimToNull(currentCode) == null) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a code from your current authenticator, or a recovery code.", "CURRENT_CODE_REQUIRED");
            }
            requireCodeOrRecovery(user, currentCode, ctx.organisationId());
        }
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
        current.forEach(cs::delete);
        boolean firstFactor = !user.isMfaEnabled();
        user.setMfaEnabled(true);
        cs.save(user);
        List<String> codes = firstFactor || unusedRecoveryCodes(user.getId()) == 0 ? newRecoveryCodes(user.getId()) : null;
        // sessions started without the second factor end: every device signs in again with it
        tokens.revokeAllOf(user.getId());
        cs.flush();
        audit.record(ctx.organisationId(), user.getId(), current.isEmpty() ? "MFA_ENROLLED" : "MFA_REPLACED", "app_user",
                user.getId(), Map.of("type", "TOTP"));
        mailer.sendSecurityNotice(user.getEmail(), user.getFullName(), current.isEmpty()
                ? "Two-factor authentication was turned on for your account."
                : "Your authenticator app was replaced; the old one no longer works.");
        return new TotpConfirmed(factor.getId(), codes, null);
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
        if (factor.isConfirmed() && confirmedFactors(user.getId()) <= 1 && requiredByPolicy(user.getId())) {
            throw new ApiError(HttpStatus.CONFLICT, "An organisation you belong to requires two-factor authentication. "
                    + "Add another authenticator before removing this one.", "MFA_REQUIRED_BY_POLICY");
        }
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
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.fixedregister.exception.ApiError.class)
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
            failures.countFailure(user, now, "mfa");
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

    /**
     * Whether any organisation the person is an active member of requires two-factor authentication for their role.
     * Their memberships and organisations are readable through the own_memberships and org_switcher policies.
     */
    private boolean requiredByPolicy(UUID userId) {
        Long count = cs.sql("""
                        SELECT count(*) FROM membership m JOIN organisation o ON o.id = m.organisation_id
                        WHERE m.user_id = :user AND m.status = 'ACTIVE' AND o.status = 'ACTIVE'
                          AND (o.mfa_policy = 'EVERYONE' OR (o.mfa_policy = 'ADMINS' AND m.role_code IN ('OWNER', 'ADMIN')))""")
                .param("user", userId)
                .scalar(Long.class);
        return count != null && count > 0;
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
