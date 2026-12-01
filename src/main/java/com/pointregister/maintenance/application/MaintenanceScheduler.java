package com.pointregister.maintenance.application;

import com.pointregister.asset.application.AssetLedger;
import com.pointregister.config.SystemContext;
import com.pointregister.config.TenantSession;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.domain.*;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Turns plans into preventive work orders when they fall due (inside the lead time), at 01:00 Africa/Accra every
 * night for every organisation with an active plan, and straight away for an asset when a meter reading is entered.
 * <p>
 * Each plan and asset has a state row (its last service and next due point), locked while it is checked, so the
 * nightly run and a reading never both create the work: and a unique index refuses a second open work order of a plan
 * for an asset anyway. Assets disposed of, transferred out or deleted are skipped; nothing is created on a blackout
 * date. The work order starts OPEN with the plan's checklist and, when set, its default assignee or vendor proposed.
 */
@Component
public class MaintenanceScheduler {
    private static final Logger log = LoggerFactory.getLogger(MaintenanceScheduler.class);

    private final CrudService cs;
    private final MaintenancePlanService plans;
    private final WorkOrderService workOrders;
    private final AssetLedger ledger;
    private final TransactionTemplate tx;

    public MaintenanceScheduler(CrudService cs, MaintenancePlanService plans, WorkOrderService workOrders, AssetLedger ledger,
                                PlatformTransactionManager transactions) {
        this.cs = cs;
        this.plans = plans;
        this.workOrders = workOrders;
        this.ledger = ledger;
        this.tx = new TransactionTemplate(transactions);
    }

    @Scheduled(cron = "0 0 1 * * *", zone = "Africa/Accra")
    void nightly() {
        runAll(AppTime.today());
    }

    /** Every organisation with an active plan, each in its own transaction; returns how many work orders were created. */
    public int runAll(LocalDate today) {
        List<UUID> orgs = SystemContext.run(() -> tx.execute(s -> cs.sql("SELECT maintenance_orgs_with_plans()").list(r -> (UUID) r.get(0))));
        int created = 0;
        for (UUID org : orgs == null ? List.<UUID>of() : orgs) {
            try {
                Integer n = SystemContext.run(() -> tx.execute(s -> {
                    TenantSession.bind(cs.getEm(), org, null);
                    return runOrg(org, today);
                }));
                created += n == null ? 0 : n;
            } catch (RuntimeException e) {
                // one organisation's failure does not stop the others; tomorrow's run tries again
                log.warn("Maintenance scheduling failed for an organisation: {}", e.getClass().getSimpleName());
            }
        }
        return created;
    }

    /** One organisation's plans (bound by the caller). */
    int runOrg(UUID org, LocalDate today) {
        int created = 0;
        List<MaintenancePlan> active = MaintenancePlan.query(cs.getEm()).where(MaintenancePlan._organisationId, org)
                .andWhere(MaintenancePlan._active, true).andWhereIsNull(MaintenancePlan._deletedAt).list();
        for (MaintenancePlan p : active) {
            for (UUID asset : plans.assetsOf(p)) created += check(p, asset, today);
        }
        return created;
    }

    /** After a meter reading: the plans of this asset are checked at once (in the caller's transaction). */
    @Transactional(propagation = Propagation.MANDATORY)
    public int checkAsset(UUID org, UUID assetId, LocalDate today) {
        List<UUID> planIds = cs.sql("""
                        SELECT p.id FROM maintenance_plan p
                        JOIN asset a ON a.id = :asset
                        LEFT JOIN asset_category pc ON pc.id = p.category_id
                        LEFT JOIN asset_category ac ON ac.id = a.category_id
                        LEFT JOIN branch pb ON pb.id = p.branch_id
                        LEFT JOIN branch ab ON ab.id = a.branch_id
                        WHERE p.organisation_id = :org AND p.active AND p.deleted_at IS NULL
                          AND (p.asset_id = a.id OR (p.category_id IS NOT NULL AND ac.path <@ pc.path AND ab.path <@ pb.path))""")
                .param("org", org).param("asset", assetId).list(r -> (UUID) r.get(0));
        int created = 0;
        for (UUID id : planIds) {
            MaintenancePlan p = cs.getEm().find(MaintenancePlan.class, id);
            if (p != null && plans.assetsOf(p).contains(assetId)) created += check(p, assetId, today);
        }
        return created;
    }

    /** Works out the asset's due point under the plan and creates the work order when it is due; returns 1 when it did. */
    int check(MaintenancePlan p, UUID assetId, LocalDate today) {
        PlanAssetState s = lockedState(p, assetId);
        BigDecimal current = p.getMeterFieldKey() == null ? null : latest(assetId, p.getMeterFieldKey());
        // a meter plan counts from the first reading it sees when the asset was never serviced under it
        if (p.getMeterInterval() != null && s.getLastDoneMeter() == null && current != null) s.setLastDoneMeter(current);
        LocalDate start = s.getCreatedAt() == null ? today : s.getCreatedAt().atZoneSameInstant(ZoneOffset.UTC).toLocalDate();
        LocalDate dueDate = p.getCalendarInterval() == null ? null
                : MaintenanceRules.nextCalendarDue(p.getBasis(), p.getAnchorDate(), start, s.getLastDoneAt(), p.getCalendarInterval(),
                p.getCalendarUnit());
        BigDecimal dueMeter = MaintenanceRules.nextMeterDue(s.getLastDoneMeter(), p.getMeterInterval());
        LocalDate projected = dueMeter == null ? null
                : MaintenanceRules.projectDate(current, today, MaintenanceRules.dailyUse(readings(assetId, p.getMeterFieldKey(), today)), dueMeter);
        s.setNextDueDate(dueDate);
        s.setNextDueMeter(dueMeter);
        s.setProjectedDueDate(projected);
        cs.save(s);
        cs.flush();

        if (hasOpenWork(p.getId(), assetId)) return 0;
        if (!MaintenanceRules.dueNow(p.getRule(), dueDate, dueMeter, p.getLeadDays(), p.getLeadMeter(), today, current)) return 0;
        if (MaintenanceRules.inBlackout(MaintenancePlanService.blackoutOf(p), today)) return 0;

        AssetLedger.AssetRef asset = ledger.find(assetId);
        WorkOrder.Type type = switch (p.getPlanType()) {
            case PREVENTIVE -> WorkOrder.Type.PREVENTIVE;
            case INSPECTION -> WorkOrder.Type.INSPECTION;
            case CALIBRATION -> WorkOrder.Type.CALIBRATION;
        };
        WorkOrder w = workOrders.open(p.getOrganisationId(), asset, type, p.getPriority(), p.getName(), p.getDescription(), null);
        w.setPlanId(p.getId());
        w.setDueDate(p.getRule() == MaintenancePlan.Rule.METER ? projected : MaintenanceRules.earliest(dueDate, projected));
        w.setDueMeter(dueMeter);
        w.setAssigneeMembershipId(p.getDefaultAssigneeMembershipId());
        w.setVendorId(p.getDefaultVendorId());
        cs.save(w);
        cs.flush();
        workOrders.copyTasks(w, plans.tasksOf(p.getId()));
        workOrders.step(w, "FROM_PLAN", w.getStatus(), w.getStatus(), null, java.util.Map.of("planId", p.getId().toString(),
                "dueDate", String.valueOf(w.getDueDate()), "dueMeter", String.valueOf(dueMeter)));
        return 1;
    }

    /** The plan and asset's state row, created when missing (an upsert) and locked for this check. */
    private PlanAssetState lockedState(MaintenancePlan p, UUID assetId) {
        cs.sql("""
                        INSERT INTO plan_asset_state (id, organisation_id, plan_id, asset_id) VALUES (:id, :org, :plan, :asset)
                        ON CONFLICT (organisation_id, plan_id, asset_id) DO NOTHING""")
                .param("id", JavaUtils.genId()).param("org", p.getOrganisationId()).param("plan", p.getId()).param("asset", assetId)
                .update();
        PlanAssetState s = plans.state(p.getId(), assetId);
        cs.getEm().refresh(s, LockModeType.PESSIMISTIC_WRITE);
        return s;
    }

    private boolean hasOpenWork(UUID planId, UUID assetId) {
        return WorkOrder.query(cs.getEm()).where(WorkOrder._planId, planId).andWhere(WorkOrder._assetId, assetId)
                .andWhereIn(WorkOrder._status, List.copyOf(MaintenanceRules.OPEN)).andWhereIsNull(WorkOrder._deletedAt).count() > 0;
    }

    private BigDecimal latest(UUID assetId, String key) {
        MeterReading r = MeterReading.query(cs.getEm()).where(MeterReading._assetId, assetId).andWhere(MeterReading._fieldKey, key)
                .andWhereIsNull(MeterReading._deletedAt).orderByDesc(MeterReading._readAt).limit(1).execute();
        return r == null ? null : r.getValue();
    }

    /** The last 30 days' readings, since the last reset. */
    private List<MaintenanceRules.Reading> readings(UUID assetId, String key, LocalDate today) {
        OffsetDateTime since = today.minusDays(30).atStartOfDay().atOffset(ZoneOffset.UTC);
        List<MeterReading> list = MeterReading.query(cs.getEm()).where(MeterReading._assetId, assetId).andWhere(MeterReading._fieldKey, key)
                .andWhere(MeterReading._readAt, ">=", since).andWhereIsNull(MeterReading._deletedAt).orderByAsc(MeterReading._readAt).list();
        int from = 0;
        for (int i = 0; i < list.size(); i++) if (list.get(i).isIsReset()) from = i;
        return list.subList(from, list.size()).stream()
                .map(r -> new MaintenanceRules.Reading(r.getReadAt().atZoneSameInstant(ZoneOffset.UTC).toLocalDate(), r.getValue())).toList();
    }
}
