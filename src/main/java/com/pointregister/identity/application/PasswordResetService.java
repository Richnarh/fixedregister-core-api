package com.pointregister.identity.application;

import com.pointregister.access.domain.Membership;
import com.pointregister.audit.application.AuditService;
import com.pointregister.config.TenantSession;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.identity.domain.AppUser;
import com.pointregister.identity.domain.EmailToken;
import com.pointregister.identity.domain.UserIdentity;
import com.pointregister.notification.Mailer;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Forgotten passwords: an emailed 6-digit code and a link, valid 1 hour. A reset signs the person out everywhere
 * (every refresh token is revoked, and access tokens issued before it are refused at once); the sign-in lock stays,
 * and two-factor authentication still applies at the next sign-in. {@link #forgot} answers the same whether or not the email has an account.
 */
@Service
public class PasswordResetService {
    static final Duration TTL = Duration.ofHours(1);
    static final int MAX_CODES_PER_WINDOW = 3;
    static final Duration CODE_WINDOW = Duration.ofMinutes(15);
    static final int MAX_CODE_ATTEMPTS = 5;
    /** Wrong codes per person per day, across all their reset codes. */
    static final int MAX_WRONG_CODES_PER_DAY = 20;

    private final CrudService cs;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy policy;
    private final TokenService tokens;
    private final AuditService audit;
    private final Mailer mailer;

    public PasswordResetService(CrudService cs, PasswordEncoder passwordEncoder, PasswordPolicy policy, TokenService tokens,
                                AuditService audit, Mailer mailer) {
        this.cs = cs;
        this.passwordEncoder = passwordEncoder;
        this.policy = policy;
        this.tokens = tokens;
        this.audit = audit;
        this.mailer = mailer;
    }

    /** Sends a reset code and link if the email has an account; silently does nothing otherwise. */
    @Transactional
    public void forgot(String email, HttpServletRequest http) {
        AppUser user = AppUser.query(cs.getEm()).where(AppUser._email, AuthService.normaliseEmail(email)).execute();
        if (user == null || user.getStatus() == AppUser.Status.DISABLED) return;
        long recent = EmailToken.query(cs.getEm())
                .where(EmailToken._userId, user.getId())
                .andWhere(EmailToken._purpose, EmailToken.Purpose.RESET)
                .andWhere(EmailToken._createdAt, ">", AppTime.now().minus(CODE_WINDOW))
                .count();
        // over the limit nothing is sent, and the answer stays the same, so it reveals nothing
        if (recent >= MAX_CODES_PER_WINDOW) return;
        // only the newest code works
        expireOpenCodes(user.getId());
        String code = JavaUtils.getOtp();
        String link = JavaUtils.generateRandomToken();
        EmailToken token = new EmailToken();
        UUID id = token.ensureId();
        token.setUserId(user.getId());
        token.setPurpose(EmailToken.Purpose.RESET);
        token.setTokenHash(JavaUtils.sha256(link));
        token.setCodeHash(JavaUtils.sha256(id + ":" + code));
        token.setExpiresAt(AppTime.now().plus(TTL));
        cs.save(token);
        mailer.sendPasswordReset(user.getEmail(), user.getFullName(), code, link);
    }

    /**
     * Sets a new password with the link's {@code token}, or with {@code email} and the emailed {@code code}. Wrong
     * codes count (5 per code), so this transaction does not roll back on {@code ApiError}.
     */
    @Transactional(noRollbackFor = ApiError.class)
    public void reset(String token, String email, String code, String newPassword, HttpServletRequest http) {
        OffsetDateTime now = AppTime.now();
        EmailToken resetToken;
        if (JavaUtils.trimToNull(token) != null) {
            resetToken = EmailToken.query(cs.getEm())
                    .where(EmailToken._tokenHash, JavaUtils.sha256(token.trim()))
                    .andWhere(EmailToken._purpose, EmailToken.Purpose.RESET)
                    .forUpdate()
                    .execute();
            if (resetToken == null || !resetToken.isUsable(now)) throw invalid();
        } else if (JavaUtils.trimToNull(email) != null && JavaUtils.trimToNull(code) != null) {
            AppUser user = AppUser.query(cs.getEm()).where(AppUser._email, AuthService.normaliseEmail(email)).execute();
            resetToken = user == null ? null : EmailToken.query(cs.getEm())
                    .where(EmailToken._userId, user.getId())
                    .andWhere(EmailToken._purpose, EmailToken.Purpose.RESET)
                    .andWhereIsNull(EmailToken._usedAt)
                    .andWhere(EmailToken._expiresAt, ">", now)
                    .orderByDesc(EmailToken._createdAt)
                    .limit(1)
                    .forUpdate()
                    .execute();
            if (resetToken == null || resetToken.getAttempts() >= MAX_CODE_ATTEMPTS || wrongCodesToday(user.getId()) >= MAX_WRONG_CODES_PER_DAY) {
                throw invalid();
            }
            if (!JavaUtils.constantTimeEquals(resetToken.getCodeHash(), JavaUtils.sha256(resetToken.getId() + ":" + code.trim()))) {
                resetToken.setAttempts(resetToken.getAttempts() + 1);
                cs.save(resetToken);
                throw invalid();
            }
        } else {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Open the link from the email, or enter your email and the code.", "CODE_REQUIRED");
        }
        // the policy is checked before the code is used up, so a weak password can be corrected and retried
        policy.check(newPassword);

        AppUser user = cs.getById(AppUser.class, resetToken.getUserId());
        resetToken.setUsedAt(now);
        cs.save(resetToken);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        // the lock stays: it also counts wrong second-factor codes, which a reset must not wipe
        // 6: access tokens issued before now stop working at their next request
        user.setSessionsRevokedAt(now);
        // the code reached the inbox, so the address is proven
        if (!user.isEmailVerified()) user.setEmailVerifiedAt(now);
        cs.save(user);
        if (UserIdentity.query(cs.getEm()).where(UserIdentity._userId, user.getId())
                .andWhere(UserIdentity._provider, UserIdentity.Provider.PASSWORD).count() == 0) {
            UserIdentity identity = new UserIdentity();
            identity.setUserId(user.getId());
            identity.setProvider(UserIdentity.Provider.PASSWORD);
            identity.setProviderSubject(user.getId().toString());
            identity.setProviderEmail(user.getEmail());
            cs.save(identity);
        }
        expireOpenCodes(user.getId());
        tokens.revokeAllOf(user.getId());
        cs.flush();
        audit.recordForUser(user.getId(), "PASSWORD_RESET", null);
        mailer.sendSecurityNotice(user.contactEmail(), user.getFullName(),
                "Your password was changed, and you were signed out on every device.");
    }

    private long wrongCodesToday(UUID userId) {
        Long n = cs.sql("SELECT coalesce(sum(attempts), 0) FROM email_token WHERE user_id = :user AND purpose = 'RESET' "
                        + "AND created_at > now() - interval '1 day'")
                .param("user", userId)
                .scalar(Long.class);
        return n == null ? 0 : n;
    }

    private void expireOpenCodes(UUID userId) {
        cs.sql("UPDATE email_token SET used_at = now(), updated_at = now(), version = version + 1 "
                        + "WHERE user_id = :user AND purpose = 'RESET' AND used_at IS NULL")
                .param("user", userId)
                .update();
    }

    private static ApiError invalid() {
        return new ApiError(HttpStatus.BAD_REQUEST, "This code or link is no longer valid. Ask for a new one.", "CODE_INVALID");
    }
}
