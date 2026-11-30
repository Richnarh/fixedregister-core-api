package com.pointregister.inventory.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.inventory.domain.InventoryRules;
import com.pointregister.movement.application.MovementFilter;
import com.pointregister.movement.application.MovementOverview;
import com.pointregister.movement.application.MovementService;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * The dashboard: the totals and the branch tree with counts (the inventory now), what needs attention (damaged,
 * missing, due for verification), and, for those who may view movements, what is away and the latest movements.
 * Everything within the person's branches and sectors; {@code branchId} narrows it to that branch and those below.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class DashboardService {
    /** An asset not seen by a stock-take (or registered) within this many days is due for verification. */
    static final int DEFAULT_VERIFY_DAYS = 365;
    static final int RECENT = 8;

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final InventoryService inventory;
    private final MovementOverview movementOverview;
    private final MovementService movements;

    public DashboardService(CrudService cs, AccessService access, BranchService branches, InventoryService inventory,
                            MovementOverview movementOverview, MovementService movements) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.inventory = inventory;
        this.movementOverview = movementOverview;
        this.movements = movements;
    }

    /** What needs attention: counts of reachable assets that are not disposed of. */
    public record Attention(long missing, long damagedOpenReports, long broken, long underRepair, long dueForVerification,
                            int verifyDays) {
    }

    /**
     * {@code totals} and {@code branches}: the inventory now (organisation, or the branch and those below it).
     * {@code movements} and {@code recentMovements} are null without {@code MOVEMENT_VIEW}.
     */
    public record Dashboard(UUID branchId, OffsetDateTime at, InventoryRules.Counts totals, List<InventoryService.Line> branches,
                            Attention attention, MovementOverview.Totals movements,
                            List<MovementService.MovementSummaryView> recentMovements) {
    }

    /** {@code GET /dashboard?branchId=&verifyDays=}. 404 {@code BRANCH_NOT_FOUND}; 400 {@code VERIFY_DAYS_INVALID}. */
    public Dashboard dashboard(UUID branchId, Integer verifyDays) {
        int days = verifyDays == null ? DEFAULT_VERIFY_DAYS : verifyDays;
        if (days < 1 || days > 3650) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Verification is due after 1 to 3650 days.", "VERIFY_DAYS_INVALID");
        }
        InventoryService.Inventory inv = branchId == null
                ? inventory.inventory(InventoryRules.Level.ORGANISATION, null, null, null, null)
                : inventory.inventory(InventoryRules.Level.BRANCH, branchId, null, null, null);
        String branchPath = branchId == null ? null : branches.getReachable(branchId).getPath();

        Attention attention = attention(branchPath, inv.total(), days);
        MovementOverview.Totals moving = null;
        List<MovementService.MovementSummaryView> recent = null;
        if (access.can("MOVEMENT_VIEW")) {
            moving = movementOverview.overview(branchId == null ? "organisation" : "branch", branchId, null).totals();
            MovementFilter f = new MovementFilter(null, null, true, branchId, null, null, null, null, null, null, null, null, null, null);
            recent = movements.list(f, PageRequest.of(0, RECENT), "requestedAt", true).pageResult();
        }
        return new Dashboard(branchId, AppTime.now(), inv.total(), inv.lines(), attention, moving, recent);
    }

    private Attention attention(String branchPath, InventoryRules.Counts total, int days) {
        long missing = total.byStatus().getOrDefault("MISSING", 0L);
        long underRepair = total.byStatus().getOrDefault("UNDER_REPAIR", 0L);
        Map<String, Object> p = new HashMap<>();
        String where = reach(branchPath, p);
        long broken = count("SELECT count(*) FROM asset a WHERE a.organisation_id = :org AND a.deleted_at IS NULL"
                + " AND a.status <> 'DISPOSED' AND a.current_condition = 'BROKEN'" + where, p);
        long damaged = count("SELECT count(DISTINCT d.asset_id) FROM damage_report d JOIN asset a ON a.id = d.asset_id"
                + " WHERE a.organisation_id = :org AND d.status = 'OPEN' AND d.deleted_at IS NULL AND a.deleted_at IS NULL"
                + " AND a.status <> 'DISPOSED'" + where, p);
        p.put("since", AppTime.now().minusDays(days));
        // last seen: a stock-take that counted it, else its registration
        long due = count("SELECT count(*) FROM asset a WHERE a.organisation_id = :org AND a.deleted_at IS NULL"
                + " AND a.status NOT IN ('DISPOSED', 'IN_TRANSIT', 'WITH_THIRD_PARTY') AND a.created_at < :since"
                + " AND NOT EXISTS (SELECT 1 FROM asset_event e WHERE e.organisation_id = a.organisation_id AND e.asset_id = a.id"
                + " AND e.event_type = 'STOCKTAKE_COUNTED' AND e.occurred_at >= :since)" + where, p);
        return new Attention(missing, damaged, broken, underRepair, due, days);
    }

    /** The person's reach (and the branch asked for) as conditions on {@code a}. */
    private String reach(String branchPath, Map<String, Object> p) {
        p.put("org", CurrentUser.organisationId());
        StringBuilder w = new StringBuilder();
        BranchScope scope = access.scope();
        if (!scope.all()) {
            List<UUID> ids = branches.reachableIds(scope);
            w.append(" AND a.branch_id IN (:reach)");
            p.put("reach", ids.isEmpty() ? List.of(new UUID(0, 0)) : ids);
        }
        SectorScope sectors = access.sectorScope();
        if (!sectors.all()) {
            w.append(" AND a.sector_code IN (:sectors)");
            p.put("sectors", sectors.codes().isEmpty() ? List.of("") : List.copyOf(sectors.codes()));
        }
        if (branchPath != null) {
            w.append(" AND a.branch_id IN (SELECT b.id FROM branch b WHERE b.organisation_id = :org AND b.path <@ CAST(:branchPath AS ltree))");
            p.put("branchPath", branchPath);
        }
        return w.toString();
    }

    private long count(String sql, Map<String, Object> p) {
        Long n = cs.sql(sql).params(p).scalar(Long.class);
        return n == null ? 0 : n;
    }
}
