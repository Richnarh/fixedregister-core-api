package com.pointregister.inventory.application;

import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.inventory.domain.InventoryRules;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Takes the month-end inventory snapshots. It looks every hour, so a run missed on the first of the month is taken on
 * the next one (its {@code taken_at} says when).
 * <p>
 * It runs with no signed-in person: {@code inventory_orgs_due} (V37) gives it the ids of the organisations still
 * without the month's snapshot, and each is then taken in its own transaction with that organisation bound, under
 * row-level security.
 */
@Component
class InventorySnapshotJob {
    private static final Logger log = LoggerFactory.getLogger(InventorySnapshotJob.class);

    private final CrudService cs;
    private final TransactionTemplate tx;

    InventorySnapshotJob(CrudService cs, PlatformTransactionManager transactions) {
        this.cs = cs;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Just after midnight (UTC) on the first of the month, so the snapshot is as close to the month's end as it can be. */
    @Scheduled(cron = "30 0 0 1 * *", zone = "UTC")
    void atMonthStart() {
        takeDue(AppTime.now().toLocalDate());
    }

    /** Every hour after that, for a run missed (the app was down): {@code taken_at} then says how late it is. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT15M")
    void catchUp() {
        takeDue(AppTime.now().toLocalDate());
    }

    /** Takes the previous month's snapshot of every organisation still without it; returns how many were taken. */
    int takeDue(LocalDate today) {
        LocalDate period = InventoryRules.previousMonthEnd(today);
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT inventory_orgs_due(CAST(:period AS date))")
                .param("period", period)
                .list(r -> (UUID) r.get(0))));
        int taken = 0;
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                Boolean done = SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), org, null);
                    return take(org, period);
                }));
                if (Boolean.TRUE.equals(done)) taken++;
            } catch (RuntimeException e) {
                // one organisation's failure does not stop the others; it is tried again next hour
                log.warn("Inventory snapshot failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
        return taken;
    }

    /** One organisation's snapshot, in the bound transaction; false when another instance took it first. */
    private boolean take(UUID org, LocalDate period) {
        UUID runId = com.pointregister.utils.JavaUtils.genId();
        // one statement: the run (unique per organisation and month, so only one instance takes it) and its rows
        InventorySql.Query q = InventorySql.takeSnapshot(org, runId, period, AppTime.now());
        cs.sql(q.sql()).params(q.params()).update();
        return cs.sql("SELECT count(*) FROM inventory_snapshot_run WHERE id = :id").param("id", runId).scalar(Long.class) > 0;
    }

}
