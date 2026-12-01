package com.pointregister.notification.application;

import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.notification.domain.Delivery;
import com.pointregister.notification.domain.Notification;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

/**
 * The daily digest, at 07:30 in Accra: each member who chose the digest gets one email of their waiting notices,
 * grouped by type and branch, queued like any delivery (the worker sends it). The notices are then no longer waiting,
 * so a second run sends nothing.
 */
@Component
class DigestJob {
    private static final Logger log = LoggerFactory.getLogger(DigestJob.class);

    private final CrudService cs;
    private final NotificationService notifications;
    private final TransactionTemplate tx;

    DigestJob(CrudService cs, NotificationService notifications, PlatformTransactionManager tm) {
        this.cs = cs;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(cron = "0 30 7 * * *", zone = "Africa/Accra")
    void run() {
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT notification_orgs_with_digest()").list(r -> (UUID) r.get(0))));
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), org, null);
                    digest(org);
                    return null;
                }));
            } catch (RuntimeException e) {
                log.warn("Digest failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
    }

    /** One digest per member with waiting notices (bound to the organisation). */
    void digest(UUID org) {
        List<Notification> waiting = cs.getEm().createQuery(
                        "SELECT n FROM Notification n WHERE n.organisationId = :org AND n.digestPending = true AND n.deletedAt IS NULL"
                                + " ORDER BY n.recipientMembershipId, n.typeKey, n.createdAt", Notification.class)
                .setParameter("org", org).setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE).getResultList();
        Map<UUID, List<Notification>> byMember = new LinkedHashMap<>();
        waiting.forEach(n -> byMember.computeIfAbsent(n.getRecipientMembershipId(), k -> new ArrayList<>()).add(n));
        Map<UUID, String> branchNames = new HashMap<>();
        cs.sql("SELECT id, name FROM branch WHERE organisation_id = :org").param("org", org).list(r -> branchNames.put((UUID) r.get(0), r.getString(1)));
        for (Map.Entry<UUID, List<Notification>> e : byMember.entrySet()) {
            List<Notification> list = e.getValue();
            String body = DigestText.body(list.stream().map(n -> new DigestText.Item(n.getTypeKey(), branchNames.get(n.getBranchId()), n.getTitle(),
                    n.getLink())).toList());
            List<NotificationService.Recipient> who = notifications.recipients(org, List.of(e.getKey()));
            if (!who.isEmpty() && who.getFirst().email() != null) {
                // the digest is a notification of its own (read at once: its items are in the bell already), sent by email
                UUID id = JavaUtils.genId();
                cs.sql("""
                                INSERT INTO notification (id, organisation_id, recipient_membership_id, type_key, urgency, title, body, read_at,
                                                          digest_pending, created_at, created_by)
                                VALUES (:id, :org, :m, :type, 'LOW', :title, :body, now(), false, now(), 'system')""")
                        .param("id", id).param("org", org).param("m", e.getKey()).param("type", list.getFirst().getTypeKey())
                        .param("title", "Your daily digest: " + list.size() + (list.size() == 1 ? " notice" : " notices"))
                        .param("body", body.length() > 4000 ? body.substring(0, 3997) + "..." : body).update();
                Delivery d = new Delivery();
                d.setId(JavaUtils.genId());
                d.setOrganisationId(org);
                d.setNotificationId(id);
                d.setChannel(Delivery.Channel.EMAIL);
                d.setToAddress(who.getFirst().email());
                d.setStatus(Delivery.Status.QUEUED);
                d.setNextAttemptAt(AppTime.now());
                cs.save(d);
            }
            list.forEach(n -> {
                n.setDigestPending(false);
                cs.save(n);
            });
        }
        cs.flush();
    }

    /** The digest's text: the notices grouped by type, then branch. */
    static final class DigestText {
        record Item(String type, String branch, String title, String link) {
        }

        static String body(List<Item> items) {
            Map<String, Map<String, List<Item>>> grouped = new TreeMap<>();
            for (Item i : items) {
                grouped.computeIfAbsent(i.type(), k -> new TreeMap<>()).computeIfAbsent(i.branch() == null ? "" : i.branch(), k -> new ArrayList<>()).add(i);
            }
            StringBuilder b = new StringBuilder();
            grouped.forEach((type, byBranch) -> {
                b.append(label(type)).append('\n');
                byBranch.forEach((branch, list) -> {
                    if (!branch.isEmpty()) b.append("  ").append(branch).append('\n');
                    list.forEach(i -> b.append(branch.isEmpty() ? "  - " : "    - ").append(i.title()).append('\n'));
                });
                b.append('\n');
            });
            return b.toString().strip();
        }

        /** MAINTENANCE_WO_ASSIGNED reads "Maintenance wo assigned". */
        static String label(String type) {
            String s = type.replace('_', ' ').toLowerCase(Locale.ROOT);
            return Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
    }
}
