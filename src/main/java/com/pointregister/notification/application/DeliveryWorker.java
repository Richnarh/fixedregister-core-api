package com.pointregister.notification.application;

import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.EmailSendException;
import com.pointregister.factory.EmailService;
import com.pointregister.notification.SmsSender;
import com.pointregister.notification.domain.Delivery;
import com.pointregister.notification.domain.Notification;
import com.pointregister.notification.domain.NotificationPreference;
import com.pointregister.notification.domain.NotificationSettings;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sends the outbox. Every 30 seconds (and right after a publish commits) it takes each organisation's due deliveries,
 * claiming them with FOR UPDATE SKIP LOCKED (several instances never send one twice), and sends each outside any
 * transaction:
 * <ul>
 *   <li>email with the organisation's name as sender, its reply-to and sign-off;</li>
 *   <li>text messages within the organisation's monthly allowance: past it (or with no gateway), the notice goes by
 *       email instead (FALLBACK) and the Owner and Admins are told once that month; each message sent records its
 *       cost;</li>
 *   <li>a failure is retried after 1, 5 and 30 minutes, then 2 and 6 hours; after the last it is FAILED with the
 *       provider's reason.</li>
 * </ul>
 * It runs with no signed-in person: {@code notification_orgs_due} (V53) names the organisations with something due.
 */
@Component
public class DeliveryWorker {
    private static final Logger log = LoggerFactory.getLogger(DeliveryWorker.class);
    private static final int BATCH = 50;
    /** How long one run sends before it stops; the claim's lease is 10 minutes. */
    private static final long SEND_WINDOW_NANOS = java.util.concurrent.TimeUnit.MINUTES.toNanos(6);
    private static final ExecutorService KICK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "notification-kick");
        t.setDaemon(true);
        return t;
    });

    private final CrudService cs;
    private final EmailService email;
    private final SmsSender sms;
    private final NotificationService notifications;
    private final TransactionTemplate tx;
    private final String webUrl;
    private final String smsProvider;
    private final BigDecimal smsCost;

    public DeliveryWorker(CrudService cs, EmailService email, SmsSender sms, NotificationService notifications, PlatformTransactionManager tm,
                          @Value("${app.web-url}") String webUrl, @Value("${notifications.sms.provider:gateway}") String smsProvider,
                          @Value("${notifications.sms.cost-per-message:0.035}") BigDecimal smsCost) {
        this.cs = cs;
        this.email = email;
        this.sms = sms;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.webUrl = webUrl.endsWith("/") ? webUrl.substring(0, webUrl.length() - 1) : webUrl;
        this.smsProvider = smsProvider;
        this.smsCost = smsCost;
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT1M")
    void run() {
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT notification_orgs_due(:at)").param("at", AppTime.now())
                .list(r -> (UUID) r.get(0))));
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            // one organisation's failure must not hold up the others
            try {
                sendDue(org);
            } catch (RuntimeException e) {
                log.warn("Notification sending failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
    }

    /** Sends the organisation's due deliveries soon, on a worker thread (after a publish commits). */
    void sendSoon(UUID org) {
        KICK.execute(() -> {
            try {
                sendDue(org);
            } catch (RuntimeException e) {
                log.warn("Notification sending failed: {}", e.getClass().getSimpleName());
            }
        });
    }

    /** What a claimed delivery needs to be sent. */
    record Job(UUID id, Delivery.Channel channel, String to, int attempts, String subject, String text, String senderName, String replyTo) {
    }

    /** Sends what is due in the organisation; returns how many went. */
    int sendDue(UUID org) {
        List<Job> jobs = SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), org, null);
            OffsetDateTime now = AppTime.now();
            List<UUID> ids = cs.sql("""
                            SELECT id FROM delivery WHERE organisation_id = :org AND status IN ('QUEUED', 'HELD_QUIET') AND deleted_at IS NULL
                              AND next_attempt_at <= :now ORDER BY next_attempt_at LIMIT :batch FOR UPDATE SKIP LOCKED""")
                    .param("org", org).param("now", now).param("batch", BATCH).list(r -> (UUID) r.get(0));
            if (ids.isEmpty()) return List.<Job>of();
            // claimed: another run leaves them alone until this one has recorded what happened
            cs.sql("UPDATE delivery SET next_attempt_at = :lease WHERE id IN (:ids)").param("lease", now.plusMinutes(10)).param("ids", ids).update();
            NotificationSettings settings = notifications.settings(org);
            String orgName = cs.sql("SELECT name FROM organisation WHERE id = :id").param("id", org).scalar(String.class);
            List<Job> out = new ArrayList<>();
            for (Delivery d : Delivery.query(cs.getEm()).whereIn(Delivery._id, ids).list()) {
                Notification n = cs.findById(Notification.class, d.getNotificationId()).orElse(null);
                if (n == null) continue;
                Map<String, String> vars = vars(n, orgName, settings, d);
                String subject = NotificationRules.render(template(n.getTypeKey(), "EMAIL", true), vars);
                String text = d.getChannel() == Delivery.Channel.SMS
                        ? NotificationRules.sms(NotificationRules.render(template(n.getTypeKey(), "SMS", false), vars), vars.get("link"))
                        : NotificationRules.render(template(n.getTypeKey(), "EMAIL", false), vars);
                out.add(new Job(d.getId(), d.getChannel(), d.getToAddress(), d.getAttempts(), subject, text,
                        settings.getSenderName() != null ? settings.getSenderName() : orgName, settings.getReplyTo()));
            }
            return out;
        }));
        int sent = 0;
        long started = System.nanoTime();
        for (Job j : jobs == null ? List.<Job>of() : jobs) {
            // stop well inside the lease: what is left is claimed again once it lapses, never sent twice by two runs
            if (System.nanoTime() - started > SEND_WINDOW_NANOS) break;
            if (send(org, j)) sent++;
        }
        return sent;
    }

    private boolean send(UUID org, Job j) {
        if (j.channel() == Delivery.Channel.SMS && !reserveSms(org, j)) return false;
        if (j.channel() == Delivery.Channel.EMAIL && !stillQueued(org, j)) return false;
        try {
            String providerId;
            String provider;
            if (j.channel() == Delivery.Channel.EMAIL) {
                providerId = email.builder().to(j.to()).subject(j.subject()).textContent(j.text()).fromName(j.senderName())
                        .replyTo(j.replyTo()).send();
                provider = email.providerName();
            } else {
                providerId = sms.sendTracked(j.to(), j.text());
                provider = smsProvider;
            }
            record(org, j.id(), d -> {
                d.setStatus(Delivery.Status.SENT);
                d.setAttempts(d.getAttempts() + 1);
                d.setProvider(provider);
                d.setProviderId(providerId);
                d.setSentAt(AppTime.now());
                d.setNextAttemptAt(null);
                d.setError(null);
                if (j.channel() == Delivery.Channel.SMS) d.setCost(smsCost);
            });
            return true;
        } catch (RuntimeException e) {
            boolean permanent = e instanceof EmailSendException ese && !ese.retryable;
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            record(org, j.id(), d -> {
                int attempts = d.getAttempts() + 1;
                d.setAttempts(attempts);
                d.setError(reason.length() > 1000 ? reason.substring(0, 1000) : reason);
                OffsetDateTime next = permanent ? null : NotificationRules.retryAt(AppTime.now(), attempts);
                // a text retried at night waits for the morning, as a first try would
                if (next != null && j.channel() == Delivery.Channel.SMS) next = quietRelease(org, d.getNotificationId(), next);
                if (next == null) {
                    d.setStatus(Delivery.Status.FAILED);
                    d.setNextAttemptAt(null);
                } else {
                    d.setStatus(Delivery.Status.QUEUED);
                    d.setNextAttemptAt(next);
                }
            });
            return false;
        }
    }

    /**
     * Counts a text message against the organisation's monthly allowance. Past it, or with no gateway, the delivery
     * becomes an email instead (FALLBACK) and the Owner and Admins hear of it once that month. False when it is not
     * to be sent as a text.
     */
    private boolean reserveSms(UUID org, Job j) {
        Boolean ok = SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), org, null);
            Delivery current = cs.findById(Delivery.class, j.id()).orElse(null);
            if (current == null || current.getStatus() != Delivery.Status.QUEUED && current.getStatus() != Delivery.Status.HELD_QUIET) {
                return false;
            }
            // consent and the verified number are checked again just before sending: an opt-out, a resend by an
            // administrator or a changed phone never reaches a number that did not agree to texts
            if (!consents(current.getNotificationId(), j.to())) {
                current.setStatus(Delivery.Status.FAILED);
                current.setNextAttemptAt(null);
                current.setError("No consent to text messages at this number.");
                cs.save(current);
                cs.flush();
                return false;
            }
            NotificationSettings st = notifications.settings(org);
            cs.getEm().refresh(st, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            LocalDate today = AppTime.now().atZoneSameInstant(NotificationRules.ZONE).toLocalDate();
            int used = NotificationRules.usedThisMonth(st.getUsageMonth(), st.getSmsUsed(), today);
            if (current.getAttempts() > 0 && sms.available()) return true; // a retry was counted on its first attempt
            if (sms.available() && used < st.getSmsAllowance()) {
                st.setUsageMonth(today.withDayOfMonth(1));
                st.setSmsUsed(used + 1);
                cs.save(st);
                return true;
            }
            Delivery d = cs.findById(Delivery.class, j.id()).orElseThrow();
            d.setStatus(Delivery.Status.FALLBACK);
            d.setNextAttemptAt(null);
            d.setError(sms.available() ? "The monthly text allowance is used: sent by email." : "No text gateway: sent by email.");
            cs.save(d);
            String to = cs.sql("""
                            SELECT u.email::text FROM notification n JOIN membership m ON m.id = n.recipient_membership_id
                            JOIN app_user u ON u.id = m.user_id WHERE n.id = :n""")
                    .param("n", d.getNotificationId()).scalar(String.class);
            if (to != null) {
                Delivery e = new Delivery();
                e.setId(JavaUtils.genId());
                e.setOrganisationId(org);
                e.setNotificationId(d.getNotificationId());
                e.setChannel(Delivery.Channel.EMAIL);
                e.setToAddress(to);
                e.setStatus(Delivery.Status.QUEUED);
                e.setNextAttemptAt(AppTime.now());
                cs.save(e);
            }
            if (sms.available() && !today.withDayOfMonth(1).equals(st.getAllowanceWarnedMonth())) {
                st.setAllowanceWarnedMonth(today.withDayOfMonth(1));
                cs.save(st);
                List<UUID> heads = cs.sql("SELECT id FROM membership WHERE organisation_id = :org AND status = 'ACTIVE' AND role_code IN ('OWNER', 'ADMIN')")
                        .param("org", org).list(r -> (UUID) r.get(0));
                notifications.publish(NotificationService.Event.of("SMS_ALLOWANCE_REACHED", org, heads,
                                "Text message allowance used for " + today.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH),
                                "The organisation has used its " + st.getSmsAllowance() + " text messages this month. Further texts go by email until next month.")
                        .about(null, null, "/settings/notifications").once("SMS_ALLOWANCE:" + today.withDayOfMonth(1)));
            }
            cs.flush();
            return false;
        }));
        if (!Boolean.TRUE.equals(ok)) sendSoon(org);
        return Boolean.TRUE.equals(ok);
    }

    /** Whether the notification's recipient is active and agrees to texts at {@code to}, their verified number. */
    private boolean consents(UUID notificationId, String to) {
        Long n = cs.sql("""
                        SELECT count(*) FROM notification n JOIN membership m ON m.id = n.recipient_membership_id AND m.status = 'ACTIVE'
                        JOIN app_user u ON u.id = m.user_id
                        JOIN sms_consent c ON c.organisation_id = m.organisation_id AND c.membership_id = m.id
                             AND c.withdrawn_at IS NULL AND c.deleted_at IS NULL
                        WHERE n.id = :n AND u.phone_verified_at IS NOT NULL AND u.phone_e164 = :to AND c.phone_e164 = :to""")
                .param("n", notificationId).param("to", to).scalar(Long.class);
        return n != null && n > 0;
    }

    /** False when the email delivery was withdrawn (failed, resent elsewhere) after it was claimed. */
    private boolean stillQueued(UUID org, Job j) {
        Boolean ok = SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), org, null);
            Delivery d = cs.findById(Delivery.class, j.id()).orElse(null);
            return d != null && (d.getStatus() == Delivery.Status.QUEUED || d.getStatus() == Delivery.Status.HELD_QUIET);
        }));
        return Boolean.TRUE.equals(ok);
    }

    /** {@code at}, or the end of the recipient's quiet hours when it falls in them (critical notices are not held). */
    private OffsetDateTime quietRelease(UUID org, UUID notificationId, OffsetDateTime at) {
        Notification n = cs.findById(Notification.class, notificationId).orElse(null);
        if (n == null || n.getUrgency() == Notification.Urgency.CRITICAL) return at;
        NotificationSettings settings = notifications.settings(org);
        NotificationPreference general = NotificationPreference.query(cs.getEm())
                .where(NotificationPreference._membershipId, n.getRecipientMembershipId()).andWhere(NotificationPreference._typeKey, "*")
                .andWhereIsNull(NotificationPreference._deletedAt).execute();
        java.time.LocalTime from = general != null && general.getQuietFrom() != null ? general.getQuietFrom() : settings.getQuietFrom();
        java.time.LocalTime to = general != null && general.getQuietTo() != null ? general.getQuietTo() : settings.getQuietTo();
        return NotificationRules.release(at, from, to);
    }

    private void record(UUID org, UUID deliveryId, java.util.function.Consumer<Delivery> change) {
        SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), org, null);
            Delivery d = cs.findById(Delivery.class, deliveryId).orElse(null);
            if (d == null) return null;
            change.accept(d);
            cs.save(d);
            cs.flush();
            return null;
        }));
    }

    private Map<String, String> vars(Notification n, String orgName, NotificationSettings settings, Delivery d) {
        Map<String, String> v = new HashMap<>();
        String name = cs.sql("""
                        SELECT COALESCE(NULLIF(btrim(u.full_name), ''), u.email::text) FROM membership m JOIN app_user u ON u.id = m.user_id
                        WHERE m.id = :m""").param("m", n.getRecipientMembershipId()).scalar(String.class);
        v.put("name", name == null ? "there" : name);
        v.put("title", n.getTitle());
        v.put("body", n.getBody());
        v.put("link", n.getLink() == null ? webUrl : webUrl + n.getLink());
        v.put("orgName", settings.getSenderName() != null ? settings.getSenderName() : orgName);
        v.put("signoff", settings.getSignoff() != null ? settings.getSignoff() : (orgName == null ? "" : orgName));
        return v;
    }

    /** The type's own template for the channel, else the generic one; the subject or the body. */
    private String template(String type, String channel, boolean subject) {
        return cs.sql("""
                        SELECT subject, body FROM notification_template WHERE type_key IN (:type, '*') AND channel = :channel AND language = 'en'
                        ORDER BY CASE WHEN type_key = '*' THEN 1 ELSE 0 END LIMIT 1""")
                .param("type", type).param("channel", channel)
                .list(r -> subject ? r.getString(0) : r.getString(1)).stream().findFirst().orElse(subject ? "{{title}}" : "{{body}}");
    }

    static ZoneId zone() {
        return NotificationRules.ZONE;
    }
}
