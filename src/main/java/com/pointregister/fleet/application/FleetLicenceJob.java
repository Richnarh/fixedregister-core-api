package com.pointregister.fleet.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.fleet.domain.FleetDriver;
import com.pointregister.notification.application.NotificationService;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Every morning, drivers whose licence expires within {@value FleetRules#LICENCE_WARNING_DAYS} days (or has expired) are
 * announced once per expiry date to the fleet managers of their branch, and to the driver when they are a member.
 */
@Component
public class FleetLicenceJob {
    private static final Logger log = LoggerFactory.getLogger(FleetLicenceJob.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy");

    private final CrudService cs;
    private final AccessService access;
    private final NotificationService notices;
    private final TransactionTemplate tx;

    FleetLicenceJob(CrudService cs, AccessService access, NotificationService notices, PlatformTransactionManager transactions) {
        this.cs = cs;
        this.access = access;
        this.notices = notices;
        this.tx = new TransactionTemplate(transactions);
    }

    @Scheduled(cron = "0 30 6 * * *", zone = "Africa/Accra")
    void run() {
        remind(AppTime.today());
    }

    /** Announces the licences due by {@code today}; returns how many. */
    public int remind(LocalDate today) {
        LocalDate until = today.plusDays(FleetRules.LICENCE_WARNING_DAYS);
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT fleet_orgs_with_licences_due(CAST(:until AS date))")
                .param("until", until).list(r -> (UUID) r.get(0))));
        int sent = 0;
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                Integer n = SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), org, null);
                    return remindIn(org, today, until);
                }));
                sent += n == null ? 0 : n;
            } catch (RuntimeException e) {
                // one organisation's failure does not stop the others; tried again tomorrow
                log.warn("Licence reminders failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
        return sent;
    }

    private int remindIn(UUID org, LocalDate today, LocalDate until) {
        int sent = 0;
        for (FleetDriver d : FleetDriver.query(cs.getEm()).where(FleetDriver._organisationId, org).andWhere(FleetDriver._status, FleetDriver.Status.ACTIVE)
                .andWhereIsNull(FleetDriver._deletedAt).list()) {
            if (d.getLicenceExpiry().isAfter(until) || d.getLicenceExpiry().equals(d.getLicenceAlertedFor())) continue;
            // claimed first: with two app instances only one sends
            int claimed = cs.sql("""
                            UPDATE fleet_driver SET licence_alerted_for = licence_expiry
                            WHERE id = :id AND licence_alerted_for IS DISTINCT FROM licence_expiry""")
                    .param("id", d.getId()).update();
            if (claimed == 0) continue;
            List<UUID> to = new ArrayList<>(access.recipients(org, "FLEET_MANAGE", List.of(d.getBranchId()), List.of(),
                    d.getMembershipId() == null ? List.of() : List.of(d.getMembershipId())).stream().map(AccessService.Recipient::membershipId).toList());
            boolean expired = d.getLicenceExpiry().isBefore(today);
            String title = (expired ? "Licence expired: " : "Licence expires soon: ") + d.getFullName();
            String body = d.getFullName() + "'s driving licence (" + d.getLicenceNumber() + ") " + (expired ? "expired" : "expires") + " on "
                    + DATE.format(d.getLicenceExpiry()) + ". " + (expired ? "They may not start a trip until it is renewed." : "Remind them to renew it.");
            notices.publish(NotificationService.Event.of("FLEET_LICENCE_EXPIRING", org, to, title, body)
                    .about("fleet_driver", d.getId(), "/fleet/drivers/" + d.getId()).branch(d.getBranchId())
                    .once("FLEET_LICENCE:" + d.getId() + ":" + d.getLicenceExpiry()));
            sent++;
        }
        return sent;
    }
}
