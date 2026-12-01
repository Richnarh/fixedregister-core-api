package com.pointregister.movement.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.movement.domain.Movement;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Announces overdue movements by email (in transit past the expected date, or with a third party past the return
 * date) to the requester and to the members who approve movements at either branch. Each movement is announced
 * once per expected date: extending it re-arms the alert.
 * <p>
 * It runs with no signed-in person. Row-level security hides every organisation from it, so it asks
 * {@code movement_orgs_with_overdue} (V32) which organisations have something to announce, then works in each one
 * with that organisation bound, under row-level security like any request.
 */
@Component
class MovementOverdueJob {
    private static final Logger log = LoggerFactory.getLogger(MovementOverdueJob.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy");
    static final String APPROVER_PERMISSION = "MOVEMENT_APPROVE";

    private final CrudService cs;
    private final AccessService access;
    private final com.pointregister.notification.application.NotificationService notices;
    private final TransactionTemplate tx;

    MovementOverdueJob(CrudService cs, AccessService access, com.pointregister.notification.application.NotificationService notices, PlatformTransactionManager transactions) {
        this.cs = cs;
        this.access = access;
        this.notices = notices;
        this.tx = new TransactionTemplate(transactions);
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT10M")
    void run() {
        alertOverdue(AppTime.now().toLocalDate());
    }

    /** Announces what is overdue today; returns how many movements were announced. */
    int alertOverdue(LocalDate today) {
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT movement_orgs_with_overdue(CAST(:today AS date))")
                .param("today", today)
                .list(r -> (UUID) r.get(0))));
        int announced = 0;
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                Integer n = SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), org, null);
                    return alertIn(org, today);
                }));
                announced += n == null ? 0 : n;
            } catch (RuntimeException e) {
                // one organisation's failure does not stop the others; it is tried again next run
                log.warn("Overdue movement alerts failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
        return announced;
    }

    private int alertIn(UUID org, LocalDate today) {
        List<Movement> due = Movement.query(cs.getEm())
                .where(Movement._organisationId, org)
                .andWhereIn(Movement._status, List.of(Movement.Status.IN_TRANSIT, Movement.Status.WITH_THIRD_PARTY))
                .andWhereIsNull(Movement._deletedAt)
                .list().stream()
                .filter(m -> m.getExpectedOn() != null && m.getExpectedOn().isBefore(today)
                        && (m.getOverdueAlertedOn() == null || m.getOverdueAlertedOn().isBefore(m.getExpectedOn())))
                .toList();
        if (due.isEmpty()) return 0;
        Map<UUID, String> branchNames = new HashMap<>();
        Set<UUID> ids = new HashSet<>();
        due.forEach(m -> {
            ids.add(m.getFromBranchId());
            if (m.getToBranchId() != null) ids.add(m.getToBranchId());
        });
        Branch.query(cs.getEm()).whereIn(Branch._id, ids).list().forEach(b -> branchNames.put(b.getId(), b.getName()));
        Map<UUID, String> parties = new HashMap<>();
        List<UUID> partyIds = due.stream().map(Movement::getThirdPartyId).filter(Objects::nonNull).distinct().toList();
        if (!partyIds.isEmpty()) {
            com.pointregister.movement.domain.ThirdParty.query(cs.getEm()).whereIn(com.pointregister.movement.domain.ThirdParty._id, partyIds)
                    .list().forEach(t -> parties.put(t.getId(), t.getName()));
        }
        for (Movement m : due) {
            // claim the alert first: with two app instances only the one whose update lands sends the emails
            int claimed = cs.sql("UPDATE movement SET overdue_alerted_on = :today WHERE id = :id"
                            + " AND (overdue_alerted_on IS NULL OR overdue_alerted_on < expected_on)")
                    .param("today", today)
                    .param("id", m.getId())
                    .update();
            if (claimed == 0) continue;
            long assets = cs.sql("SELECT count(*) FROM movement_item WHERE movement_id = :m AND status = 'DISPATCHED' AND deleted_at IS NULL")
                    .param("m", m.getId())
                    .scalar(Long.class);
            String what = describe(m, assets, branchNames, parties);
            List<UUID> branches = new ArrayList<>();
            branches.add(m.getFromBranchId());
            if (m.getToBranchId() != null) branches.add(m.getToBranchId());
            List<UUID> requester = m.getRequestedByMembershipId() == null ? List.of() : List.of(m.getRequestedByMembershipId());
            // only approvers who can see the whole movement: every sector of its assets
            List<String> sectors = cs.sql("SELECT DISTINCT a.sector_code FROM movement_item i JOIN asset a"
                            + " ON a.organisation_id = i.organisation_id AND a.id = i.asset_id WHERE i.movement_id = :m AND i.deleted_at IS NULL")
                    .param("m", m.getId())
                    .list(r -> r.getString(0));
            List<UUID> to = access.recipients(org, APPROVER_PERMISSION, branches, sectors, requester).stream()
                    .map(AccessService.Recipient::membershipId).toList();
            notices.publish(com.pointregister.notification.application.NotificationService.Event.of("MOVEMENT_OVERDUE", org, to, "Overdue: movement " + m.getNumber(),
                    "Movement " + m.getNumber() + " is overdue: " + what + ". Open it to receive the assets, report a difference or move the expected date.")
                    .about("movement", m.getId(), "/movements/" + m.getId()).branch(m.getFromBranchId())
                    .once("MOVEMENT_OVERDUE:" + m.getId() + ":" + m.getExpectedOn()));
            cs.sql("""
                            INSERT INTO movement_step (id, organisation_id, movement_id, step, occurred_at, actor_email, data, created_at, created_by)
                            VALUES (:id, :org, :m, 'OVERDUE_ALERTED', now(), 'system', CAST(:data AS jsonb), now(), 'system')""")
                    .param("id", JavaUtils.genId())
                    .param("org", org)
                    .param("m", m.getId())
                    .param("data", "{\"expectedOn\":\"" + m.getExpectedOn() + "\"}")
                    .update();
        }
        return due.size();
    }

    static String describe(Movement m, long assets, Map<UUID, String> branches, Map<UUID, String> parties) {
        String count = assets + (assets == 1 ? " asset" : " assets");
        String from = branches.getOrDefault(m.getFromBranchId(), "its branch");
        String date = DATE.format(m.getExpectedOn());
        return switch (m.getType()) {
            case THIRD_PARTY -> count + " with " + parties.getOrDefault(m.getThirdPartyId(), "a third party")
                    + ", due back at " + from + " on " + date;
            case WITHIN_BRANCH -> count + " being moved within " + from + ", expected on " + date;
            case DISPOSAL -> count + " leaving " + from + " for disposal, expected on " + date;
            case BRANCH_TO_BRANCH -> count + " in transit from " + from + " to "
                    + branches.getOrDefault(m.getToBranchId(), "another branch") + ", expected on " + date;
            case ORG_TRANSFER -> count + " in transit from " + from + " to "
                    + (m.getToOrganisationName() == null ? "another organisation" : m.getToOrganisationName())
                    + (m.getReference() == null ? "" : " (transfer " + m.getReference() + ")") + ", expected on " + date;
        };
    }
}
