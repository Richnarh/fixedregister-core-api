package com.pointregister.sync.application;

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
import java.util.List;
import java.util.UUID;

/**
 * Clears what the sync API no longer needs, once a day: tombstones older than {@link SyncRules#TOMBSTONE_RETENTION}
 * (a device away longer starts again, see {@code SyncChangesService}) and revoked sessions older than
 * {@link SyncRules#REVOKED_SESSION_RETENTION} (every token of them has expired).
 * <p>
 * It runs with no signed-in person. Tombstones are tenant rows: {@code sync_orgs_with_old_tombstones} (V45) says which
 * organisations have some, and each is cleared with that organisation bound, as the overdue jobs do.
 */
@Component
class SyncCleanupJob {
    private static final Logger log = LoggerFactory.getLogger(SyncCleanupJob.class);

    private final CrudService cs;
    private final TransactionTemplate tx;

    SyncCleanupJob(CrudService cs, PlatformTransactionManager transactions) {
        this.cs = cs;
        this.tx = new TransactionTemplate(transactions);
    }

    @Scheduled(fixedDelayString = "PT24H", initialDelayString = "PT37M")
    void run() {
        clean(AppTime.now());
    }

    /** Clears what is older than the retention at {@code now}; returns how many rows went. */
    int clean(OffsetDateTime now) {
        OffsetDateTime tombstonesBefore = now.minus(SyncRules.TOMBSTONE_RETENTION);
        int removed = 0;
        Integer sessions = SystemContext.run(() -> tx.execute(s -> cs.sql("DELETE FROM revoked_session WHERE revoked_at < :before")
                .param("before", now.minus(SyncRules.REVOKED_SESSION_RETENTION))
                .update()));
        removed += sessions == null ? 0 : sessions;
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT sync_orgs_with_old_tombstones(CAST(:before AS timestamptz))")
                .param("before", tombstonesBefore)
                .list(r -> (UUID) r.get(0))));
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                Integer n = SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), org, null);
                    return cs.sql("DELETE FROM sync_tombstone WHERE organisation_id = :org AND created_at < :before")
                            .param("org", org)
                            .param("before", tombstonesBefore)
                            .update();
                }));
                removed += n == null ? 0 : n;
            } catch (RuntimeException e) {
                // one organisation's failure does not stop the others; it is tried again next run
                log.warn("Sync clean-up failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
        return removed;
    }
}
