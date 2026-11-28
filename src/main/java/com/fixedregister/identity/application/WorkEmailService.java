package com.fixedregister.identity.application;

import com.fixedregister.audit.application.AuditService;
import com.fixedregister.exception.ApiError;
import com.fixedregister.factory.CrudService;
import com.fixedregister.identity.domain.AppUser;
import com.fixedregister.identity.domain.EmailToken;
import com.fixedregister.identity.domain.MfaFactor;
import com.fixedregister.identity.domain.UserIdentity;
import com.fixedregister.notification.Mailer;
import com.fixedregister.utils.AppTime;
import com.fixedregister.utils.JavaUtils;
import com.fixedregister.utils.RequestContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * A work email for people who signed in with Apple's "Hide my email" ({@code @privaterelay.appleid.com}): proved by
 * an emailed code, then used for notices and email sign-in codes ({@link AppUser#contactEmail()}). It is never a
 * sign-in email, so it may match another account's.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class WorkEmailService {
    static final String RELAY_DOMAIN = "@privaterelay.appleid.com";
    /** Email is slower than SMS: the code lives 15 minutes (the other limits are those of {@link OneTimeCodes}). */
    static final Duration TTL = Duration.ofMinutes(15);

    private final CrudService cs;
    private final Mailer mailer;
    private final AuditService audit;

    public WorkEmailService(CrudService cs, Mailer mailer, AuditService audit) {
        this.cs = cs;
        this.mailer = mailer;
        this.audit = audit;
    }

    /** Whether the person signs in with an Apple relay address (and so is asked for a work email). */
    public boolean isRelayUser(AppUser user) {
        if (isRelay(user.getEmail())) return true;
        return UserIdentity.query(cs.getEm())
                .where(UserIdentity._userId, user.getId())
                .andWhere(UserIdentity._privateRelay, true)
                .count() > 0;
    }

    /** Whether a relay user still has no verified work email. */
    public boolean needsWorkEmail(AppUser user) {
        return user.getNotificationEmailVerifiedAt() == null && isRelayUser(user);
    }

    /**
     * Sends a code to the work email; the address is saved only once the code comes back. Needs a recent sign-in:
     * notices and email sign-in codes follow the contact email.
     */
    @Transactional
    public OneTimeCodes.Sent start(String rawEmail) {
        UUID userId = RequestContext.requireRecentAuth().userId();
        AppUser user = cs.getById(AppUser.class, userId);
        if (!isRelayUser(user)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Your sign-in email already reaches you.", "WORK_EMAIL_NOT_NEEDED");
        }
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        if (isRelay(email)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter an email address that is not an Apple relay address.", "WORK_EMAIL_RELAY");
        }
        if (email.equals(user.getNotificationEmail()) && user.getNotificationEmailVerifiedAt() != null) {
            throw new ApiError(HttpStatus.CONFLICT, "This work email is already verified.", "WORK_EMAIL_ALREADY_VERIFIED");
        }
        OneTimeCodes.lock(cs, "work-email:" + userId);
        OffsetDateTime now = AppTime.now();
        List<EmailToken> recent = EmailToken.query(cs.getEm())
                .where(EmailToken._userId, userId)
                .andWhere(EmailToken._purpose, EmailToken.Purpose.WORK_EMAIL)
                .andWhere(EmailToken._createdAt, ">", now.minus(OneTimeCodes.WINDOW))
                .orderByDesc(EmailToken._createdAt)
                .list();
        OneTimeCodes.checkSend(recent.stream().map(EmailToken::getCreatedAt).toList());
        recent.stream().filter(t -> t.getUsedAt() == null && t.getExpiresAt().isAfter(now)).forEach(t -> {
            t.setExpiresAt(now);
            cs.save(t);
        });
        String code = OneTimeCodes.newCode();
        EmailToken token = new EmailToken();
        token.ensureId();
        token.setUserId(userId);
        token.setPurpose(EmailToken.Purpose.WORK_EMAIL);
        token.setEmail(email);
        // the table needs a link hash; this flow has no link, so it is a random value nobody holds
        token.setTokenHash(JavaUtils.sha256(JavaUtils.generateRandomToken()));
        token.setCodeHash(OneTimeCodes.hash(scope(token), code));
        token.setExpiresAt(now.plus(TTL));
        cs.save(token);
        cs.flush();
        mailer.sendWorkEmailCode(email, user.getFullName(), code);
        return OneTimeCodes.sent(MfaService.maskEmail(email), TTL);
    }

    /**
     * Checks the latest code; on success the address becomes the person's contact email. Email sign-in codes went to
     * the old one: that backup ends and is turned on again by the person (as with a new phone number).
     */
    @Transactional(noRollbackFor = ApiError.class)
    public void verify(String code) {
        RequestContext ctx = RequestContext.requireRecentAuth();
        AppUser user = cs.getById(AppUser.class, ctx.userId());
        EmailToken token = EmailToken.query(cs.getEm())
                .where(EmailToken._userId, user.getId())
                .andWhere(EmailToken._purpose, EmailToken.Purpose.WORK_EMAIL)
                .andWhereIsNull(EmailToken._usedAt)
                .andWhere(EmailToken._expiresAt, ">", AppTime.now())
                .andWhere("attempts", "<", OneTimeCodes.MAX_ATTEMPTS)
                .orderByDesc(EmailToken._createdAt)
                .limit(1)
                .forUpdate()
                .execute();
        if (token == null) throw OneTimeCodes.expired();
        if (!OneTimeCodes.matches(token.getCodeHash(), scope(token), code)) {
            token.setAttempts(token.getAttempts() + 1);
            cs.save(token);
            throw OneTimeCodes.wrong();
        }
        token.setUsedAt(AppTime.now());
        cs.save(token);
        String previous = user.contactEmail();
        user.setNotificationEmail(token.getEmail());
        user.setNotificationEmailVerifiedAt(AppTime.now());
        cs.save(user);
        boolean emailFactorRemoved = false;
        if (!previous.equalsIgnoreCase(token.getEmail())) {
            for (MfaFactor factor : MfaFactor.query(cs.getEm())
                    .where(MfaFactor._userId, user.getId())
                    .andWhere(MfaFactor._type, MfaFactor.Type.EMAIL)
                    .list()) {
                emailFactorRemoved |= factor.isConfirmed();
                cs.delete(factor);
            }
        }
        cs.flush();
        audit.record(ctx.organisationId(), user.getId(), "WORK_EMAIL_VERIFIED", "app_user", user.getId(),
                Map.of("emailFactorRemoved", emailFactorRemoved));
        // the address that received notices until now hears about the change
        mailer.sendSecurityNotice(previous, user.getFullName(), emailFactorRemoved
                ? "A work email was added to your account; notices now go there. Email sign-in codes are off until you turn them on again."
                : "A work email was added to your account; notices now go there.");
    }

    static boolean isRelay(String email) {
        return email != null && email.trim().toLowerCase(Locale.ROOT).endsWith(RELAY_DOMAIN);
    }

    private static String scope(EmailToken token) {
        return "work-email:" + token.getUserId() + ":" + token.getId() + ":" + token.getEmail();
    }
}
