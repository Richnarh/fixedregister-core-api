package com.pointregister.transfer.application;

import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.transfer.domain.OrgTransfer;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Warns the receiver's accepters two days before a transfer waiting for them expires, once per sending. It runs with
 * no signed-in person: {@code org_transfers_expiring} (V48) names the transfers due a warning; each is read and marked
 * with its receiver bound, under row-level security.
 */
@Component
class TransferExpiryJob {
    private static final Logger log = LoggerFactory.getLogger(TransferExpiryJob.class);
    static final Duration WARN_BEFORE = Duration.ofDays(2);

    private final CrudService cs;
    private final TransferNotifications notifications;
    private final TransactionTemplate tx;

    TransferExpiryJob(CrudService cs, TransferNotifications notifications, PlatformTransactionManager tm) {
        this.cs = cs;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelayString = "PT30M", initialDelayString = "PT5M")
    void run() {
        warn(AppTime.now());
    }

    private record Due(UUID transferId, UUID receiver) {
    }

    /** Warns of every transfer expiring within two days of {@code now} not yet warned of; returns how many. */
    int warn(OffsetDateTime now) {
        List<Due> due = SystemContext.run(() -> tx.execute(s -> cs.sql(
                        "SELECT transfer_id, receiver_org_id FROM org_transfers_expiring(:at, CAST(:within AS interval))")
                .param("at", now)
                .param("within", WARN_BEFORE.toHours() + " hours")
                .list(r -> new Due((UUID) r.get(0), (UUID) r.get(1)))));
        int warned = 0;
        for (Due d : due == null ? List.<Due>of() : due) {
            try {
                Boolean sent = SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), d.receiver(), null);
                    // marked first: two runs at once warn once (the row lock orders them)
                    int marked = cs.sql("""
                                    UPDATE org_transfer SET expiry_warned_at = :at WHERE id = :id AND status = 'PENDING_RECEIVER'
                                    AND (expiry_warned_at IS NULL OR expiry_warned_at < sent_at)""")
                            .param("at", now).param("id", d.transferId()).update();
                    if (marked == 0) return false;
                    OrgTransfer t = cs.findById(OrgTransfer.class, d.transferId()).orElse(null);
                    if (t == null) return false;
                    notifications.onEvent(t, "EXPIRING", Map.of());
                    return true;
                }));
                if (Boolean.TRUE.equals(sent)) warned++;
            } catch (RuntimeException e) {
                log.warn("Transfer expiry warning failed: {}", e.getClass().getSimpleName());
            }
        }
        return warned;
    }
}
