package com.pointregister.asset.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.CustodyAssignment;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Reminds about overdue check-outs by email, once per check-out: the member holding the asset, and the members who
 * manage custody (CUSTODY_MANAGE) and reach the asset's branch and sector.
 * <p>
 * It runs with no signed-in person. Row-level security hides every organisation from it, so it asks
 * {@code custody_orgs_with_overdue} (V38) which organisations have something to announce, then works in each one with
 * that organisation bound, as the movements' overdue job does.
 */
@Component
class CustodyOverdueJob {
    private static final Logger log = LoggerFactory.getLogger(CustodyOverdueJob.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy");
    static final String MANAGER_PERMISSION = "CUSTODY_MANAGE";

    private final CrudService cs;
    private final AccessService access;
    private final com.pointregister.notification.application.NotificationService notices;
    private final TransactionTemplate tx;

    CustodyOverdueJob(CrudService cs, AccessService access, com.pointregister.notification.application.NotificationService notices, PlatformTransactionManager transactions) {
        this.cs = cs;
        this.access = access;
        this.notices = notices;
        this.tx = new TransactionTemplate(transactions);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT12M")
    void run() {
        remind(AppTime.now());
    }

    /** Reminds about what is overdue at {@code now}; returns how many check-outs were announced. */
    int remind(OffsetDateTime now) {
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT custody_orgs_with_overdue(CAST(:at AS timestamptz))")
                .param("at", now)
                .list(r -> (UUID) r.get(0))));
        int announced = 0;
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                Integer n = SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), org, null);
                    return remindIn(org, now);
                }));
                announced += n == null ? 0 : n;
            } catch (RuntimeException e) {
                // one organisation's failure does not stop the others; it is tried again next run
                log.warn("Overdue check-out reminders failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
        return announced;
    }

    private int remindIn(UUID org, OffsetDateTime now) {
        List<CustodyAssignment> due = CustodyAssignment.query(cs.getEm())
                .where(CustodyAssignment._organisationId, org)
                .andWhere(CustodyAssignment._kind, CustodyAssignment.Kind.CHECKOUT)
                .andWhereIsNull(CustodyAssignment._returnedAt)
                .andWhereIsNull(CustodyAssignment._deletedAt)
                .list().stream()
                .filter(c -> c.getOverdueAlertedAt() == null && CustodyRules.overdue(c.getKind(), c.getDueAt(), c.getReturnedAt(), now))
                .toList();
        int sent = 0;
        for (CustodyAssignment c : due) {
            // claim the reminder first: with two app instances only the one whose update lands sends the emails
            int claimed = cs.sql("UPDATE custody_assignment SET overdue_alerted_at = :now WHERE id = :id AND overdue_alerted_at IS NULL")
                    .param("now", now)
                    .param("id", c.getId())
                    .update();
            if (claimed == 0) continue;
            Asset a = cs.findById(Asset.class, c.getAssetId()).orElse(null);
            if (a == null || a.getDeletedAt() != null) continue;
            String holder = access.memberNamesIn(org, List.of(c.getMembershipId())).getOrDefault(c.getMembershipId(), "a member");
            String what = describe(a.getName(), a.getCode(), holder, c.getDueAt());
            List<UUID> to = access.recipients(org, MANAGER_PERMISSION, List.of(a.getBranchId()), List.of(a.getSectorCode()),
                    List.of(c.getMembershipId())).stream().map(AccessService.Recipient::membershipId).toList();
            notices.publish(com.pointregister.notification.application.NotificationService.Event.of("CHECKOUT_OVERDUE", org, to, "Overdue: " + what.split(",")[0],
                    "This check-out is overdue: " + what + ". Check the asset in, or agree a new date and check it out again.")
                    .about("asset", a.getId(), "/assets/" + a.getId()).branch(a.getBranchId()).once("CHECKOUT_OVERDUE:" + c.getId()));
            sent++;
        }
        return sent;
    }

    static String describe(String name, String code, String holder, OffsetDateTime dueAt) {
        String asset = code == null ? name : name + " (" + code + ")";
        return asset + ", checked out to " + holder + ", due on " + DATE.format(dueAt.atZoneSameInstant(AppTime.ZONE));
    }
}
