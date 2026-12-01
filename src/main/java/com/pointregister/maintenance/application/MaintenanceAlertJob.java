package com.pointregister.maintenance.application;

import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.domain.WorkOrder;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Service-level alerts, every 15 minutes: an open work order whose response (start) or completion target is about to
 * be missed (the last quarter of its window) or was missed, and preventive work past its due date. Each alert is sent
 * once per work order and target ({@code work_order.sla_alerts}, V50): a new target (re-assigned, a moved due date)
 * re-arms it.
 * <p>
 * It runs with no signed-in person: {@code maintenance_orgs_with_open_work} (V50) names the organisations with open
 * work; each is worked on with that organisation bound, under row-level security.
 */
@Component
class MaintenanceAlertJob {
    private static final Logger log = LoggerFactory.getLogger(MaintenanceAlertJob.class);

    private final CrudService cs;
    private final MaintenanceNotifications notifications;
    private final TransactionTemplate tx;

    MaintenanceAlertJob(CrudService cs, MaintenanceNotifications notifications, PlatformTransactionManager tm) {
        this.cs = cs;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT3M")
    void run() {
        alert(AppTime.now());
    }

    /**
     * The alerts due for a work order now, of those not yet sent. RESPONSE_*: assigned and not yet started;
     * COMPLETION_*: assigned, in progress or on hold; *_SOON in the last quarter of the window from {@code from} (when
     * it was assigned) to the target; PREVENTIVE_OVERDUE: preventive work open past its due date.
     */
    static List<String> due(WorkOrder.Status status, WorkOrder.Type type, OffsetDateTime from, OffsetDateTime responseDue,
                            OffsetDateTime completionDue, LocalDate dueDate, OffsetDateTime now, LocalDate today, Set<String> sent) {
        List<String> out = new ArrayList<>();
        if (status == WorkOrder.Status.ASSIGNED && responseDue != null) {
            add(out, sent, window("RESPONSE", from, responseDue, now));
        }
        if (EnumSet.of(WorkOrder.Status.ASSIGNED, WorkOrder.Status.IN_PROGRESS, WorkOrder.Status.ON_HOLD).contains(status) && completionDue != null) {
            add(out, sent, window("COMPLETION", from, completionDue, now));
        }
        if (type == WorkOrder.Type.PREVENTIVE && MaintenanceRules.OPEN.contains(status) && dueDate != null && dueDate.isBefore(today)) {
            add(out, sent, "PREVENTIVE_OVERDUE");
        }
        return out;
    }

    /** {@code kind}_BREACHED past the target, {@code kind}_SOON in its window's last quarter, else null. */
    static String window(String kind, OffsetDateTime from, OffsetDateTime due, OffsetDateTime now) {
        if (now.isAfter(due)) return kind + "_BREACHED";
        Duration whole = from == null || !from.isBefore(due) ? Duration.ofHours(4) : Duration.between(from, due);
        return !now.isBefore(due.minus(whole.dividedBy(4))) ? kind + "_SOON" : null;
    }

    private static void add(List<String> out, Set<String> sent, String alert) {
        if (alert == null || sent.contains(alert)) return;
        // a breach already announced makes its warning pointless
        if (alert.endsWith("_SOON") && sent.contains(alert.replace("_SOON", "_BREACHED"))) return;
        out.add(alert);
    }

    /**
     * An alert as stored: its name and the target it was sent for ("RESPONSE_SOON@1796120000"), so a new target (the
     * work re-assigned, its due date moved) is alerted afresh.
     */
    static String key(String alert, WorkOrder w) {
        return alert + "@" + target(alert, w.getResponseDueAt(), w.getCompletionDueAt(), w.getDueDate());
    }

    static String target(String alert, OffsetDateTime responseDue, OffsetDateTime completionDue, LocalDate dueDate) {
        if (alert.startsWith("RESPONSE")) return responseDue == null ? "" : String.valueOf(responseDue.toEpochSecond());
        if (alert.startsWith("COMPLETION")) return completionDue == null ? "" : String.valueOf(completionDue.toEpochSecond());
        return dueDate == null ? "" : dueDate.toString();
    }

    /** Of the stored alerts, the names of those sent for the work order's current targets. */
    static Set<String> sentFor(Set<String> stored, WorkOrder w) {
        Set<String> out = new HashSet<>();
        for (String k : stored) {
            int at = k.indexOf('@');
            if (at < 0) continue;
            String name = k.substring(0, at);
            if (k.equals(key(name, w))) out.add(name);
        }
        return out;
    }

    /** Sends every alert due now; returns how many were sent. */
    int alert(OffsetDateTime now) {
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT maintenance_orgs_with_open_work()")
                .list(r -> (UUID) r.get(0))));
        int sent = 0;
        LocalDate today = now.atZoneSameInstant(MaintenanceNotifications.ZONE).toLocalDate();
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                Integer n = SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), org, null);
                    return alertIn(org, now, today);
                }));
                sent += n == null ? 0 : n;
            } catch (RuntimeException e) {
                log.warn("Maintenance alerts failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
        return sent;
    }

    private int alertIn(UUID org, OffsetDateTime now, LocalDate today) {
        record Row(UUID id, Set<String> sent) {
        }
        List<Row> rows = cs.sql("""
                        SELECT id, array_to_string(sla_alerts, ',') FROM work_order
                        WHERE organisation_id = :org AND deleted_at IS NULL
                          AND status IN ('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD')
                          AND ((response_due_at IS NOT NULL AND status = 'ASSIGNED')
                               OR completion_due_at IS NOT NULL OR (type = 'PREVENTIVE' AND due_date < :today))
                        ORDER BY id""")
                .param("org", org).param("today", today)
                .list(r -> new Row((UUID) r.get(0), r.getString(1) == null || r.getString(1).isEmpty()
                        ? Set.of() : new HashSet<>(Arrays.asList(r.getString(1).split(",")))));
        int n = 0;
        for (Row row : rows) {
            WorkOrder w = cs.findById(WorkOrder.class, row.id()).orElse(null);
            if (w == null) continue;
            for (String alert : due(w.getStatus(), w.getType(), w.getAssignedAt(), w.getResponseDueAt(), w.getCompletionDueAt(),
                    w.getDueDate(), now, today, sentFor(row.sent(), w))) {
                // marked first, in the same transaction: two runs at once send it once (the update locks the row)
                String key = key(alert, w);
                int marked = cs.sql("UPDATE work_order SET sla_alerts = array_append(sla_alerts, :alert) WHERE id = :id"
                                + " AND NOT (:alert = ANY (sla_alerts))")
                        .param("alert", key).param("id", w.getId()).update();
                if (marked == 0) continue;
                notifications.alert(w, alert);
                n++;
            }
        }
        return n;
    }
}
