package com.pointregister.notification.application;

import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.notification.domain.*;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * What members and Admins see of notifications: the bell and its centre, each member's choices (channels per type,
 * digest, quiet hours, text message opt-in), the organisation's settings and the delivery log, and the providers'
 * delivery reports.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class NotificationCentre {
    private final CrudService cs;
    private final NotificationService notifications;
    private final DeliveryWorker worker;
    private final TransactionTemplate system;
    private final Map<String, String> webhookSecrets;

    public NotificationCentre(CrudService cs, NotificationService notifications, DeliveryWorker worker, PlatformTransactionManager tm,
                              @Value("${notifications.webhook-secret.sms:}") String smsSecret,
                              @Value("${notifications.webhook-secret.email:}") String emailSecret) {
        this.cs = cs;
        this.notifications = notifications;
        this.worker = worker;
        this.system = new TransactionTemplate(tm);
        this.system.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.webhookSecrets = Map.of("sms", smsSecret, "email", emailSecret);
    }

    // ---- the bell

    public record NotificationView(UUID id, String type, String urgency, String title, String body, String entityType, UUID entityId,
                                   String link, UUID branchId, boolean read, OffsetDateTime createdAt) {
    }

    /** {@code GET /notifications?unread=}: the signed-in member's, newest first. */
    public PagedResult<NotificationView> list(Boolean unread, Pageable pageable) {
        Pagination<Notification> pagination = new Pagination<>(Notification.class, cs);
        PagedResult<Notification> page = pagination.page(pageable, qb -> {
            qb.where(Notification._recipientMembershipId, CurrentUser.membershipId()).andWhereIsNull(Notification._deletedAt);
            if (Boolean.TRUE.equals(unread)) qb.andWhereIsNull(Notification._readAt);
            qb.orderByDesc(Notification._createdAt).thenByDesc(Notification._id);
        });
        return pagination.map(page, n -> new NotificationView(n.getId(), n.getTypeKey(), n.getUrgency().name(), n.getTitle(), n.getBody(),
                n.getEntityType(), n.getEntityId(), n.getLink(), n.getBranchId(), n.getReadAt() != null, n.getCreatedAt()));
    }

    /** {@code GET /notifications/unread-count}: the bell's badge. */
    public long unreadCount() {
        Long n = cs.sql("SELECT count(*) FROM notification WHERE recipient_membership_id = :m AND read_at IS NULL AND deleted_at IS NULL")
                .param("m", CurrentUser.membershipId()).scalar(Long.class);
        return n == null ? 0 : n;
    }

    /** {@code POST /notifications/{id}/read}: one of the member's own (404 {@code NOTIFICATION_NOT_FOUND} otherwise). */
    @Transactional
    public long read(UUID id) {
        int n = cs.sql("UPDATE notification SET read_at = now() WHERE id = :id AND recipient_membership_id = :m AND read_at IS NULL")
                .param("id", id).param("m", CurrentUser.membershipId()).update();
        if (n == 0) {
            Long mine = cs.sql("SELECT count(*) FROM notification WHERE id = :id AND recipient_membership_id = :m").param("id", id)
                    .param("m", CurrentUser.membershipId()).scalar(Long.class);
            if (mine == null || mine == 0) throw new ApiError(HttpStatus.NOT_FOUND, "Notification not found", "NOTIFICATION_NOT_FOUND");
        }
        return unreadCount();
    }

    /** {@code POST /notifications/read-all}. */
    @Transactional
    public long readAll() {
        cs.sql("UPDATE notification SET read_at = now() WHERE recipient_membership_id = :m AND read_at IS NULL")
                .param("m", CurrentUser.membershipId()).update();
        return 0;
    }

    // ---- the member's choices

    public record TypeChoice(String type, String group, String description, String urgency, boolean mandatory, boolean digestible,
                             List<String> defaults, List<String> channels, Boolean digest) {
    }

    public record Preferences(List<TypeChoice> types, Boolean digest, LocalTime quietFrom, LocalTime quietTo, boolean smsOptedIn,
                              String smsPhone, boolean phoneVerified) {
    }

    public record TypeChange(String type, List<String> channels, Boolean digest) {
    }

    /** {@code types}: only those sent change ({@code channels} null: back to the defaults). */
    public record PreferencesChange(List<TypeChange> types, Boolean digest, LocalTime quietFrom, LocalTime quietTo, Boolean clearQuiet) {
    }

    /** {@code GET /me/notification-preferences}. */
    public Preferences preferences() {
        UUID m = CurrentUser.membershipId();
        Map<String, NotificationPreference> mine = new HashMap<>();
        NotificationPreference.query(cs.getEm()).where(NotificationPreference._membershipId, m).andWhereIsNull(NotificationPreference._deletedAt)
                .list().forEach(p -> mine.put(p.getTypeKey(), p));
        List<TypeChoice> types = cs.sql("""
                        SELECT key, grp, description, urgency, mandatory, digestible, array_to_string(default_channels, ',') AS channels
                        FROM notification_type ORDER BY grp, key""")
                .list(r -> {
                    NotificationPreference p = mine.get(r.getString(0));
                    List<String> defaults = List.of(r.getString(6).split(","));
                    return new TypeChoice(r.getString(0), r.getString(1), r.getString(2), r.getString(3), Boolean.TRUE.equals(r.get(4)),
                            Boolean.TRUE.equals(r.get(5)), defaults,
                            p == null || p.getChannels() == null ? defaults : List.of(p.getChannels()), p == null ? null : p.getDigest());
                });
        NotificationPreference general = mine.get("*");
        Object[] phone = phone();
        SmsConsent consent = liveConsent(m);
        return new Preferences(types, general == null ? null : general.getDigest(), general == null ? null : general.getQuietFrom(),
                general == null ? null : general.getQuietTo(), consent != null, consent == null ? (String) phone[0] : consent.getPhoneE164(),
                phone[1] != null);
    }

    /** {@code PUT /me/notification-preferences}. 400 {@code TYPE_UNKNOWN}, {@code CHANNELS_INVALID}; 409 {@code TYPE_MANDATORY}. */
    @Transactional
    public Preferences setPreferences(PreferencesChange in) {
        UUID m = CurrentUser.membershipId();
        for (TypeChange c : in.types() == null ? List.<TypeChange>of() : in.types()) {
            NotificationService.Type t = notifications.type(c.type());
            if (t == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Unknown notice " + c.type() + ".", "TYPE_UNKNOWN");
            List<String> channels = NotificationRules.checkChoice(c.channels(), t.defaults(), t.mandatory());
            NotificationPreference p = preference(m, c.type());
            p.setChannels(channels == null ? null : channels.toArray(String[]::new));
            p.setDigest(c.digest());
            cs.save(p);
        }
        if (in.digest() != null || in.quietFrom() != null || in.quietTo() != null || Boolean.TRUE.equals(in.clearQuiet())) {
            NotificationPreference g = preference(m, "*");
            if (in.digest() != null) g.setDigest(in.digest());
            if (Boolean.TRUE.equals(in.clearQuiet())) {
                g.setQuietFrom(null);
                g.setQuietTo(null);
            } else if (in.quietFrom() != null || in.quietTo() != null) {
                if (in.quietFrom() == null || in.quietTo() == null) {
                    throw new ApiError(HttpStatus.BAD_REQUEST, "Give both ends of the quiet hours.", "QUIET_HOURS_INVALID");
                }
                g.setQuietFrom(in.quietFrom());
                g.setQuietTo(in.quietTo());
            }
            cs.save(g);
        }
        cs.flush();
        return preferences();
    }

    private NotificationPreference preference(UUID member, String type) {
        NotificationPreference p = NotificationPreference.query(cs.getEm()).where(NotificationPreference._membershipId, member)
                .andWhere(NotificationPreference._typeKey, type).andWhereIsNull(NotificationPreference._deletedAt).execute();
        if (p != null) return p;
        p = new NotificationPreference();
        p.setId(JavaUtils.genId());
        p.setOrganisationId(CurrentUser.organisationId());
        p.setMembershipId(member);
        p.setTypeKey(type);
        return p;
    }

    // ---- text message opt-in

    /** {@code POST /me/sms-consent}: texts to the member's verified phone (409 {@code PHONE_NOT_VERIFIED}). */
    @Transactional
    public Preferences optIn() {
        Object[] phone = phone();
        if (phone[0] == null || phone[1] == null) {
            throw new ApiError(HttpStatus.CONFLICT, "Verify your phone number first.", "PHONE_NOT_VERIFIED");
        }
        UUID m = CurrentUser.membershipId();
        SmsConsent live = liveConsent(m);
        if (live != null && live.getPhoneE164().equals(phone[0])) return preferences();
        if (live != null) {
            live.setWithdrawnAt(AppTime.now());
            cs.save(live);
            cs.flush();
        }
        SmsConsent c = new SmsConsent();
        c.setId(JavaUtils.genId());
        c.setOrganisationId(CurrentUser.organisationId());
        c.setMembershipId(m);
        c.setPhoneE164((String) phone[0]);
        c.setConsentedAt(AppTime.now());
        c.setSource("WEB");
        cs.save(c);
        cs.flush();
        return preferences();
    }

    /** {@code DELETE /me/sms-consent}: no more texts (queued ones are not sent: the worker sends only to a live opt-in's number). */
    @Transactional
    public Preferences optOut() {
        SmsConsent live = liveConsent(CurrentUser.membershipId());
        if (live != null) {
            live.setWithdrawnAt(AppTime.now());
            cs.save(live);
            cs.sql("""
                            UPDATE delivery SET status = 'FAILED', error = 'Opted out of text messages', next_attempt_at = NULL
                            WHERE channel = 'SMS' AND status IN ('QUEUED', 'HELD_QUIET') AND notification_id IN
                              (SELECT id FROM notification WHERE recipient_membership_id = :m)""").param("m", CurrentUser.membershipId()).update();
            cs.flush();
        }
        return preferences();
    }

    private SmsConsent liveConsent(UUID member) {
        return SmsConsent.query(cs.getEm()).where(SmsConsent._membershipId, member).andWhereIsNull(SmsConsent._withdrawnAt)
                .andWhereIsNull(SmsConsent._deletedAt).execute();
    }

    /** The signed-in person's phone and when it was verified. */
    private Object[] phone() {
        return cs.sql("SELECT phone_e164, phone_verified_at FROM app_user WHERE id = :u").param("u", CurrentUser.id())
                .list(r -> new Object[]{r.getString(0), r.get(1)}).stream().findFirst().orElse(new Object[2]);
    }

    // ---- the organisation's settings and the delivery log

    public record SettingsView(String senderName, String replyTo, String signoff, LocalTime quietFrom, LocalTime quietTo, int smsAllowance,
                               int smsUsedThisMonth, long version) {
    }

    /** {@code clearQuiet: true} switches the organisation's quiet hours off (texts go at any hour unless a member sets their own). */
    public record SettingsChange(Long version, String senderName, String replyTo, String signoff, LocalTime quietFrom, LocalTime quietTo,
                                 Boolean clearQuiet) {
    }

    /** {@code GET /organisation/notification-settings}. */
    @Transactional
    public SettingsView settings() {
        NotificationSettings s = notifications.settings(CurrentUser.organisationId());
        return view(s);
    }

    /**
     * {@code PUT /organisation/notification-settings}: sender name, reply-to, sign-off, quiet hours (the allowance is the
     * plan's). 400 {@code EMAIL_INVALID}, {@code TEXT_TOO_LONG}, {@code QUIET_HOURS_INVALID}; 409 {@code VERSION_CONFLICT}.
     */
    @Transactional
    public SettingsView setSettings(SettingsChange in) {
        NotificationSettings s = notifications.settings(CurrentUser.organisationId());
        if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        cs.getEm().refresh(s, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (in.version() != s.getVersion()) throw new ApiError(HttpStatus.CONFLICT, "Changed by someone else. Reload it.", "VERSION_CONFLICT");
        if (in.senderName() != null) s.setSenderName(text(in.senderName(), 120));
        if (in.replyTo() != null) {
            String r = JavaUtils.trimToNull(in.replyTo());
            if (r != null && (r.length() > 254 || !r.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Enter an email address for replies.", "EMAIL_INVALID");
            }
            s.setReplyTo(r);
        }
        if (in.signoff() != null) s.setSignoff(text(in.signoff(), 500));
        if (Boolean.TRUE.equals(in.clearQuiet())) {
            // equal ends: never quiet (the columns are required)
            s.setQuietFrom(LocalTime.MIDNIGHT);
            s.setQuietTo(LocalTime.MIDNIGHT);
        } else if (in.quietFrom() != null || in.quietTo() != null) {
            if (in.quietFrom() == null || in.quietTo() == null) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Give both ends of the quiet hours.", "QUIET_HOURS_INVALID");
            }
            s.setQuietFrom(in.quietFrom());
            s.setQuietTo(in.quietTo());
        }
        cs.save(s);
        cs.flush();
        return view(s);
    }

    private SettingsView view(NotificationSettings s) {
        int used = NotificationRules.usedThisMonth(s.getUsageMonth(), s.getSmsUsed(),
                AppTime.now().atZoneSameInstant(NotificationRules.ZONE).toLocalDate());
        // no quiet hours: shown as none
        boolean none = s.getQuietFrom() == null || s.getQuietFrom().equals(s.getQuietTo());
        return new SettingsView(s.getSenderName(), s.getReplyTo(), s.getSignoff(), none ? null : s.getQuietFrom(), none ? null : s.getQuietTo(),
                s.getSmsAllowance(), used,
                s.getVersion());
    }

    public record DeliveryView(UUID id, UUID notificationId, String type, String title, String recipient, String channel, String toAddress,
                               String status, int attempts, String provider, String error, java.math.BigDecimal cost, OffsetDateTime createdAt,
                               OffsetDateTime sentAt, OffsetDateTime deliveredAt) {
    }

    /** {@code GET /organisation/deliveries?status=&channel=}: the delivery log, newest first. */
    public PagedResult<DeliveryView> deliveries(Delivery.Status status, Delivery.Channel channel, Pageable pageable) {
        StringBuilder sql = new StringBuilder("SELECT d.id FROM delivery d WHERE d.deleted_at IS NULL");
        Map<String, Object> p = new HashMap<>();
        if (status != null) {
            sql.append(" AND d.status = :status");
            p.put("status", status.name());
        }
        if (channel != null) {
            sql.append(" AND d.channel = :channel");
            p.put("channel", channel.name());
        }
        sql.append(" ORDER BY d.created_at DESC, d.id");
        PagedResult<UUID> ids = Pagination.nativePage(cs.sql(sql.toString()).params(p), pageable, r -> (UUID) r.get(0));
        if (ids.pageResult().isEmpty()) return Pagination.withContent(ids, List.of());
        Map<UUID, DeliveryView> byId = new HashMap<>();
        cs.sql("""
                        SELECT d.id, d.notification_id, n.type_key, n.title, COALESCE(NULLIF(btrim(u.full_name), ''), u.email::text) AS who,
                               d.channel, d.to_address, d.status, d.attempts, d.provider, d.error, d.cost, d.created_at, d.sent_at, d.delivered_at
                        FROM delivery d JOIN notification n ON n.id = d.notification_id JOIN membership m ON m.id = n.recipient_membership_id
                        JOIN app_user u ON u.id = m.user_id WHERE d.id IN (:ids)""")
                .param("ids", ids.pageResult())
                .list(r -> byId.put((UUID) r.get(0), new DeliveryView((UUID) r.get(0), (UUID) r.get(1), r.getString(2), r.getString(3), r.getString(4),
                        r.getString(5), r.getString(6), r.getString(7), r.getInt(8), r.getString(9), r.getString(10), r.getBigDecimal(11),
                        r.getOffsetDateTime(12), r.getOffsetDateTime(13), r.getOffsetDateTime(14))));
        return Pagination.withContent(ids, ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).toList());
    }

    /** {@code POST /organisation/deliveries/{id}/resend}: a failed delivery queued again (409 {@code DELIVERY_NOT_FAILED}). */
    @Transactional
    public DeliveryView resend(UUID id) {
        Delivery d = cs.findById(Delivery.class, id).filter(x -> x.getDeletedAt() == null)
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Delivery not found", "DELIVERY_NOT_FOUND"));
        if (d.getStatus() != Delivery.Status.FAILED) throw new ApiError(HttpStatus.CONFLICT, "Only a failed delivery is sent again.", "DELIVERY_NOT_FAILED");
        d.setStatus(Delivery.Status.QUEUED);
        d.setAttempts(0);
        d.setError(null);
        d.setNextAttemptAt(AppTime.now());
        cs.save(d);
        cs.flush();
        UUID orgId = CurrentUser.organisationId();
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        worker.sendSoon(orgId);
                    }
                });
        return new DeliveryView(d.getId(), d.getNotificationId(), null, null, null, d.getChannel().name(), d.getToAddress(), d.getStatus().name(),
                d.getAttempts(), d.getProvider(), null, d.getCost(), d.getCreatedAt(), d.getSentAt(), d.getDeliveredAt());
    }

    // ---- providers' delivery reports

    /** A provider's report: the message, DELIVERED or FAILED, the reason, the cost it charged. */
    public record Report(String providerId, String status, String error, java.math.BigDecimal cost) {
    }

    /**
     * {@code POST /webhooks/{sms|email}/{provider}}: checked by the HMAC-SHA256 of the body with the channel's secret
     * (404 when no secret is set, 401 {@code SIGNATURE_INVALID} when it does not match), then recorded on the delivery.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void report(String channel, String provider, byte[] body, String signature, Report in) {
        String secret = webhookSecrets.get(channel);
        if (secret == null || secret.isBlank()) throw new ApiError(HttpStatus.NOT_FOUND, "Not found", "NOT_FOUND");
        if (!validSignature(secret, body, signature)) throw new ApiError(HttpStatus.UNAUTHORIZED, "Bad signature.", "SIGNATURE_INVALID");
        if (in == null || in.providerId() == null) return;
        record Found(UUID org, UUID id) {
        }
        Found f = SystemContext.run(() -> system.execute(s -> cs.sql("SELECT organisation_id, delivery_id FROM delivery_find(:p, :id)")
                .param("p", provider).param("id", in.providerId()).list(r -> new Found((UUID) r.get(0), (UUID) r.get(1)))
                .stream().findFirst().orElse(null)));
        if (f == null) return;
        SystemContext.run(() -> system.execute(s -> {
            TenantSession.bind(cs.getEm(), f.org(), null);
            Delivery d = cs.findById(Delivery.class, f.id()).orElse(null);
            // the channel's secret speaks for its own deliveries only
            if (d == null || !d.getChannel().name().equalsIgnoreCase(channel)) return null;
            // reports only move a sent delivery forward: a late or replayed FAILED never undoes DELIVERED
            if (d.getStatus() != Delivery.Status.SENT) return null;
            if ("DELIVERED".equalsIgnoreCase(in.status())) {
                d.setStatus(Delivery.Status.DELIVERED);
                d.setDeliveredAt(AppTime.now());
            } else if ("FAILED".equalsIgnoreCase(in.status())) {
                d.setStatus(Delivery.Status.FAILED);
                String err = JavaUtils.trimToNull(in.error());
                d.setError(err == null ? "Reported failed by the provider" : err.length() > 1000 ? err.substring(0, 1000) : err);
            }
            if (in.cost() != null && in.cost().signum() >= 0) d.setCost(in.cost());
            cs.save(d);
            cs.flush();
            return null;
        }));
    }

    static boolean validSignature(String secret, byte[] body, String signature) {
        if (signature == null || body == null) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = HexFormat.of().formatHex(mac.doFinal(body));
            String given = signature.startsWith("sha256=") ? signature.substring(7) : signature;
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    private static String text(String s, int max) {
        String t = JavaUtils.trimToNull(s);
        if (t != null && t.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", "TEXT_TOO_LONG");
        return t;
    }
}
