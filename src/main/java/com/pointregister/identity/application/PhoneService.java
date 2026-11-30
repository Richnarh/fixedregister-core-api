package com.pointregister.identity.application;

import com.pointregister.audit.application.AuditService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.identity.domain.AppUser;
import com.pointregister.identity.domain.MfaFactor;
import com.pointregister.identity.domain.PhoneOtp;
import com.pointregister.notification.Mailer;
import com.pointregister.notification.TextMessages;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.RequestContext;
import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The person's phone number, proved by an SMS code ({@code POST /me/phone}, {@code /me/phone/verify}). Numbers are
 * stored in E.164 with Ghana (+233) as the default region, so 024 123 4567 becomes +233241234567. The number on the
 * account changes only once the new one is verified; text-message sign-in codes then stop, as they went to the old one.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class PhoneService {
    static final String DEFAULT_REGION = "GH";
    private static final PhoneNumberUtil PHONES = PhoneNumberUtil.getInstance();

    private final CrudService cs;
    private final TextMessages texts;
    private final Mailer mailer;
    private final AuditService audit;

    public PhoneService(CrudService cs, TextMessages texts, Mailer mailer, AuditService audit) {
        this.cs = cs;
        this.texts = texts;
        this.mailer = mailer;
        this.audit = audit;
    }

    /** E.164 for a mobile number typed in any common form; 400 {@code PHONE_INVALID} or {@code PHONE_NOT_MOBILE}. */
    public static String normalise(String raw) {
        Phonenumber.PhoneNumber number;
        try {
            number = PHONES.parse(raw == null ? "" : raw.trim(), DEFAULT_REGION);
        } catch (NumberParseException e) {
            throw invalid();
        }
        if (!PHONES.isValidNumber(number)) throw invalid();
        PhoneNumberUtil.PhoneNumberType type = PHONES.getNumberType(number);
        if (type != PhoneNumberUtil.PhoneNumberType.MOBILE && type != PhoneNumberUtil.PhoneNumberType.FIXED_LINE_OR_MOBILE) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a mobile number: the code is sent by text message.", "PHONE_NOT_MOBILE");
        }
        return PHONES.format(number, PhoneNumberUtil.PhoneNumberFormat.E164);
    }

    /**
     * Sends a code to the number; the account's number is unchanged until it is verified. Needs a recent sign-in:
     * a new number ends the SMS backup, so an old stolen session must not be able to change it.
     */
    @Transactional
    public OneTimeCodes.Sent start(String raw) {
        texts.requireAvailable();
        UUID userId = RequestContext.requireRecentAuth().userId();
        AppUser user = cs.getById(AppUser.class, userId);
        String phone = normalise(raw);
        if (phone.equals(user.getPhoneE164()) && user.getPhoneVerifiedAt() != null) {
            throw new ApiError(HttpStatus.CONFLICT, "This number is already verified.", "PHONE_ALREADY_VERIFIED");
        }
        OneTimeCodes.lock(cs, "phone-otp:" + userId);
        OffsetDateTime now = AppTime.now();
        List<PhoneOtp> recent = PhoneOtp.query(cs.getEm())
                .where(PhoneOtp._userId, userId)
                .andWhere(PhoneOtp._createdAt, ">", now.minus(OneTimeCodes.WINDOW))
                .orderByDesc(PhoneOtp._createdAt)
                .list();
        OneTimeCodes.checkSend(recent.stream().map(PhoneOtp::getCreatedAt).toList());
        // an earlier code stops working once a new one is sent
        recent.stream().filter(o -> o.getVerifiedAt() == null && o.getExpiresAt().isAfter(now)).forEach(o -> {
            o.setExpiresAt(now);
            cs.save(o);
        });
        String code = OneTimeCodes.newCode();
        PhoneOtp otp = new PhoneOtp();
        otp.setUserId(userId);
        otp.setPhoneE164(phone);
        otp.setCodeHash(OneTimeCodes.hash(scope(userId, phone), code));
        otp.setExpiresAt(now.plus(OneTimeCodes.TTL));
        cs.save(otp);
        cs.flush();
        texts.sendPhoneCode(phone, code);
        return OneTimeCodes.sent(TextMessages.mask(phone), OneTimeCodes.TTL);
    }

    /** Checks the latest code; on success the number is saved as verified. Wrong codes count, so this never rolls back. */
    @Transactional(noRollbackFor = ApiError.class)
    public void verify(String code) {
        RequestContext ctx = RequestContext.requireRecentAuth();
        AppUser user = cs.getById(AppUser.class, ctx.userId());
        OffsetDateTime now = AppTime.now();
        PhoneOtp otp = PhoneOtp.query(cs.getEm())
                .where(PhoneOtp._userId, user.getId())
                .andWhereIsNull(PhoneOtp._verifiedAt)
                .andWhere(PhoneOtp._expiresAt, ">", now)
                .andWhere(PhoneOtp._attempts, "<", OneTimeCodes.MAX_ATTEMPTS)
                .orderByDesc(PhoneOtp._createdAt)
                .limit(1)
                .forUpdate()
                .execute();
        if (otp == null) throw OneTimeCodes.expired();
        if (!OneTimeCodes.matches(otp.getCodeHash(), scope(user.getId(), otp.getPhoneE164()), code)) {
            otp.setAttempts(otp.getAttempts() + 1);
            cs.save(otp);
            throw OneTimeCodes.wrong();
        }
        otp.setVerifiedAt(now);
        cs.save(otp);
        String previous = user.getPhoneVerifiedAt() == null ? null : user.getPhoneE164();
        user.setPhoneE164(otp.getPhoneE164());
        user.setPhoneVerifiedAt(now);
        cs.save(user);
        boolean changed = previous != null && !Objects.equals(previous, otp.getPhoneE164());
        boolean smsFactorRemoved = false;
        if (changed) {
            // text-message codes went to the old number: that factor ends, and is set up again on the new one
            for (MfaFactor factor : MfaFactor.query(cs.getEm())
                    .where(MfaFactor._userId, user.getId())
                    .andWhere(MfaFactor._type, MfaFactor.Type.SMS)
                    .list()) {
                smsFactorRemoved |= factor.isConfirmed();
                cs.delete(factor);
            }
        }
        cs.flush();
        audit.record(ctx.organisationId(), user.getId(), changed ? "PHONE_CHANGED" : "PHONE_VERIFIED", "app_user", user.getId(),
                Map.of("smsFactorRemoved", smsFactorRemoved));
        if (changed) {
            mailer.sendSecurityNotice(user.contactEmail(), user.getFullName(), smsFactorRemoved
                    ? "The phone number on your account was changed. Text message sign-in codes are off until you turn them on again."
                    : "The phone number on your account was changed.");
        }
    }

    private static String scope(UUID userId, String phone) {
        return "phone:" + userId + ":" + phone;
    }

    private static ApiError invalid() {
        return new ApiError(HttpStatus.BAD_REQUEST, "Enter a valid phone number, for example 024 123 4567.", "PHONE_INVALID");
    }
}
