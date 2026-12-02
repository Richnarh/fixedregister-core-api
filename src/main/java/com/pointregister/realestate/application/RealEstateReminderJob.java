package com.pointregister.realestate.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.notification.application.NotificationService;
import com.pointregister.realestate.domain.ReDocument;
import com.pointregister.realestate.domain.ReLease;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * Every morning, leases ending within {@value RealEstateRules#LEASE_WARNING_DAYS} days and documents expiring within
 * {@value RealEstateRules#DOCUMENT_WARNING_DAYS} days (or past) are announced once per date to the property managers of
 * the place's branch.
 */
@Component
public class RealEstateReminderJob {
    private static final Logger log = LoggerFactory.getLogger(RealEstateReminderJob.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy");

    private final CrudService cs;
    private final AccessService access;
    private final NotificationService notices;
    private final TransactionTemplate tx;

    RealEstateReminderJob(CrudService cs, AccessService access, NotificationService notices, PlatformTransactionManager transactions) {
        this.cs = cs;
        this.access = access;
        this.notices = notices;
        this.tx = new TransactionTemplate(transactions);
    }

    @Scheduled(cron = "0 45 6 * * *", zone = "Africa/Accra")
    void run() {
        remind(AppTime.today());
    }

    /** Announces what is due by {@code today}; returns how many. */
    public int remind(LocalDate today) {
        LocalDate until = today.plusDays(Math.max(RealEstateRules.LEASE_WARNING_DAYS, RealEstateRules.DOCUMENT_WARNING_DAYS));
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT re_orgs_with_dates_due(CAST(:until AS date))")
                .param("until", until).list(r -> (UUID) r.get(0))));
        int sent = 0;
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                Integer n = SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), org, null);
                    return leases(org, today) + documents(org, today);
                }));
                sent += n == null ? 0 : n;
            } catch (RuntimeException e) {
                log.warn("Property reminders failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
        return sent;
    }

    private int leases(UUID org, LocalDate today) {
        int sent = 0;
        for (ReLease l : ReLease.query(cs.getEm()).where(ReLease._organisationId, org).andWhere(ReLease._status, ReLease.Status.ACTIVE)
                .andWhereIsNull(ReLease._deletedAt).list()) {
            if (l.getEndsOn().isAfter(today.plusDays(RealEstateRules.LEASE_WARNING_DAYS)) || l.getEndsOn().equals(l.getAlertedFor())) continue;
            int claimed = cs.sql("UPDATE re_lease SET alerted_for = ends_on WHERE id = :id AND alerted_for IS DISTINCT FROM ends_on")
                    .param("id", l.getId()).update();
            if (claimed == 0) continue;
            Object[] place = place(l.getLocationId());
            boolean ended = l.getEndsOn().isBefore(today);
            String title = (ended ? "Lease ended: " : "Lease ends soon: ") + place[0] + " (" + l.getTenantName() + ")";
            String body = "The lease of " + place[0] + " to " + l.getTenantName() + (ended ? " ended on " : " ends on ") + DATE.format(l.getEndsOn())
                    + ". " + (ended ? "Renew it or record that the tenant has left." : "Agree a renewal or plan the handover.");
            notices.publish(NotificationService.Event.of("RE_LEASE_ENDING", org, managers(org, (UUID) place[1]), title, body)
                    .about("re_lease", l.getId(), "/real-estate/leases/" + l.getId()).branch((UUID) place[1])
                    .once("RE_LEASE:" + l.getId() + ":" + l.getEndsOn()));
            sent++;
        }
        return sent;
    }

    private int documents(UUID org, LocalDate today) {
        int sent = 0;
        for (ReDocument d : ReDocument.query(cs.getEm()).where(ReDocument._organisationId, org).andWhereIsNull(ReDocument._deletedAt).list()) {
            if (d.getExpiresOn() == null || d.getExpiresOn().isAfter(today.plusDays(RealEstateRules.DOCUMENT_WARNING_DAYS))
                    || d.getExpiresOn().equals(d.getAlertedFor())) continue;
            int claimed = cs.sql("UPDATE re_document SET alerted_for = expires_on WHERE id = :id AND alerted_for IS DISTINCT FROM expires_on")
                    .param("id", d.getId()).update();
            if (claimed == 0) continue;
            Object[] place = place(d.getLocationId());
            boolean expired = d.getExpiresOn().isBefore(today);
            String title = (expired ? "Expired: " : "Expires soon: ") + d.getTitle();
            String body = d.getTitle() + " for " + place[0] + (expired ? " expired on " : " expires on ") + DATE.format(d.getExpiresOn())
                    + ". File the renewed document in the vault.";
            notices.publish(NotificationService.Event.of("RE_DOCUMENT_EXPIRING", org, managers(org, (UUID) place[1]), title, body)
                    .about("re_document", d.getId(), "/real-estate/documents/" + d.getId()).branch((UUID) place[1])
                    .once("RE_DOCUMENT:" + d.getId() + ":" + d.getExpiresOn()));
            sent++;
        }
        return sent;
    }

    /** The place's name and branch. */
    private Object[] place(UUID location) {
        return cs.sql("SELECT name, branch_id FROM location WHERE id = :id").param("id", location)
                .list(r -> new Object[]{r.getString(0), r.get(1)}).stream().findFirst().orElse(new Object[]{"a property", null});
    }

    private List<UUID> managers(UUID org, UUID branch) {
        return access.recipients(org, "PROPERTY_MANAGE", branch == null ? List.of() : List.of(branch), List.of(), List.of())
                .stream().map(AccessService.Recipient::membershipId).toList();
    }
}
