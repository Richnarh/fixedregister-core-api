package com.pointregister.notification.application;

import com.pointregister.asset.application.AssetService;
import com.pointregister.exception.ApiError;
import com.pointregister.maintenance.application.ServiceContractService;
import com.pointregister.notification.domain.TrackedDate;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.utils.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Recording a renewal, and the nightly reminder run.
 * <ul>
 *   <li>A renewal is recorded where the date lives (the asset's field, through the asset register; the contract's end
 *       date), with its evidence; the tracked date follows, and its reminders start again for the new date. A
 *       preventive due date is renewed by doing the work.</li>
 *   <li>Each night at 06:00 in Accra every organisation's tracked dates are refreshed from their sources and the
 *       reminders due that day published, each once.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class RenewalService {
    private static final Logger log = LoggerFactory.getLogger(RenewalService.class);

    private final CrudService cs;
    private final TrackedDateService tracked;
    private final AssetService assets;
    private final ServiceContractService contracts;
    private final TransactionTemplate tx;

    public RenewalService(CrudService cs, TrackedDateService tracked, AssetService assets, ServiceContractService contracts,
                          PlatformTransactionManager tm) {
        this.cs = cs;
        this.tracked = tracked;
        this.assets = assets;
        this.contracts = contracts;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** The new date and the evidence (the caller's own uploaded files: the new policy, certificate, contract). */
    public record Renewal(LocalDate dueDate, List<UUID> mediaIds) {
    }

    /**
     * {@code POST /tracked-dates/{id}/renew}. 400 {@code DATE_REQUIRED}, {@code DATE_INVALID} (not after the date it
     * renews); 404 {@code TRACKED_DATE_NOT_FOUND}; 409 {@code RENEW_BY_WORK} (a preventive due date), and the source's own.
     */
    @Transactional
    public TrackedDateService.TrackedView renew(UUID id, Renewal in) {
        TrackedDate t = tracked.tracked(id);
        if (in == null || in.dueDate() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Give the new date.", "DATE_REQUIRED");
        if (!in.dueDate().isAfter(t.getDueDate())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The new date comes after " + t.getDueDate() + ".", "DATE_INVALID");
        }
        List<UUID> files = in.mediaIds() == null ? List.of() : in.mediaIds().stream().filter(java.util.Objects::nonNull).distinct().toList();
        switch (t.getSource()) {
            case ASSET_FIELD -> {
                AssetService.AssetView a = assets.get(t.getAssetId());
                ObjectNode attributes = a.attributes() != null && a.attributes().isObject()
                        ? ((ObjectNode) a.attributes()).deepCopy() : TrackedDateService.JSON.createObjectNode();
                attributes.put(t.getKind(), in.dueDate().toString());
                assets.update(a.id(), new AssetService.AssetChange(a.version(), null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, attributes, null));
                for (UUID m : files) assets.attachMedia(a.id(), null, m, true);
            }
            case CONTRACT -> {
                ServiceContractService.ContractView c = contracts.get(t.getEntityId());
                contracts.update(c.id(), new ServiceContractService.ContractIn(c.version(), null, null, null, null, in.dueDate(), null, null, null,
                        null, null, null, null, null));
                if (!files.isEmpty()) contracts.attach(c.id(), files);
            }
            case PREVENTIVE -> throw new ApiError(HttpStatus.CONFLICT, "A preventive due date moves when its work is done.", "RENEW_BY_WORK");
        }
        tracked.renewed(t, in.dueDate());
        return tracked.view(t);
    }

    // ---- the nightly run

    @Scheduled(cron = "0 0 6 * * *", zone = "Africa/Accra")
    void nightly() {
        remindAll(AppTime.now().atZoneSameInstant(NotificationRules.ZONE).toLocalDate());
    }

    /** Refreshes and reminds every organisation; returns the notifications made. */
    int remindAll(LocalDate today) {
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT notification_active_orgs()").list(r -> (UUID) r.get(0))));
        int made = 0;
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                made += remindNow(org, today);
            } catch (RuntimeException e) {
                log.warn("Reminders failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
        return made;
    }

    /** Refreshes the organisation's tracked dates and sends the reminders due {@code today}, as the nightly job does; the notifications made. */
    public int remindNow(UUID org, LocalDate today) {
        Integer n = SystemContext.run(() -> tx.execute(s -> {
            TenantSession.bind(cs.getEm(), org, null);
            tracked.sync(org);
            return tracked.remind(org, today);
        }));
        return n == null ? 0 : n;
    }
}
