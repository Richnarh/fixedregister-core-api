package com.pointregister.inventory.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.inventory.domain.InventoryRules;
import com.pointregister.movement.application.MovementOverview;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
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

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final InventoryService inventory;
    private final MovementOverview movementOverview;

    public DashboardService(CrudService cs, AccessService access, BranchService branches, InventoryService inventory,
                            MovementOverview movementOverview) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.inventory = inventory;
        this.movementOverview = movementOverview;
    }

    /** What needs attention: counts of reachable assets that are not disposed of. */
    public record Attention(long missing, long damagedOpenReports, long broken, long underRepair, long dueForVerification,
                            int verifyDays) {
    }

    /**
     * {@code totals} and {@code branches}: the inventory now (organisation, or the branch and those below it).
     * {@code movements} (what is away, overdue, expected today, open exceptions and the latest movements) is null
     * without {@code MOVEMENT_VIEW}.
     */
    public record Dashboard(UUID branchId, OffsetDateTime at, InventoryRules.Counts totals, List<InventoryService.Line> branches,
                            Attention attention, MovementOverview.DashboardTiles movements) {
    }

    public Dashboard dashboard(UUID branchId, Integer verifyDays) {
        return dashboard(branchId, verifyDays, null);
    }

    /**
     * {@code GET /dashboard?branchId=&sector=&verifyDays=}: the active branch (and those below it) and the active
     * sector narrow every figure. 404 {@code BRANCH_NOT_FOUND}, {@code SECTOR_NOT_FOUND}; 400 {@code VERIFY_DAYS_INVALID}.
     */
    public Dashboard dashboard(UUID branchId, Integer verifyDays, String sector) {
        String code = sector == null || sector.isBlank() ? null : sector.strip().toUpperCase(java.util.Locale.ROOT);
        if (code != null) access.requireSector(code);
        int days = verifyDays == null ? DEFAULT_VERIFY_DAYS : verifyDays;
        if (days < 1 || days > 3650) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Verification is due after 1 to 3650 days.", "VERIFY_DAYS_INVALID");
        }
        InventoryService.Inventory inv = branchId == null
                ? inventory.inventory(InventoryRules.Level.ORGANISATION, null, null, code, null)
                : inventory.inventory(InventoryRules.Level.BRANCH, branchId, null, code, null);
        String branchPath = branchId == null ? null : branches.getReachable(branchId).getPath();

        Attention attention = attention(branchPath, code, inv.total(), days);
        MovementOverview.DashboardTiles moving = !access.can("MOVEMENT_VIEW") ? null
                : code == null ? movementOverview.dashboard(branchId) : movementOverview.dashboard(branchId, code);
        return new Dashboard(branchId, AppTime.now(), inv.total(), inv.lines(), attention, moving);
    }

    private Attention attention(String branchPath, String sector, InventoryRules.Counts total, int days) {
        long missing = total.byStatus().getOrDefault("MISSING", 0L);
        long underRepair = total.byStatus().getOrDefault("UNDER_REPAIR", 0L);
        Map<String, Object> p = new HashMap<>();
        String where = reach(branchPath, p);
        if (sector != null) {
            where += " AND a.sector_code = :activeSector";
            p.put("activeSector", sector);
        }
        long broken = count("SELECT count(*) FROM asset a WHERE a.organisation_id = :org AND a.deleted_at IS NULL"
                + " AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT') AND a.current_condition = 'BROKEN'" + where, p);
        long damaged = count("SELECT count(DISTINCT d.asset_id) FROM damage_report d JOIN asset a ON a.id = d.asset_id"
                + " WHERE a.organisation_id = :org AND d.status = 'OPEN' AND d.deleted_at IS NULL AND a.deleted_at IS NULL"
                + " AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')" + where, p);
        p.put("since", AppTime.now().minusDays(days));
        // last seen: a stock-take that counted it, else its registration
        long due = count("SELECT count(*) FROM asset a WHERE a.organisation_id = :org AND a.deleted_at IS NULL"
                + " AND a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT', 'IN_TRANSIT', 'WITH_THIRD_PARTY') AND a.created_at < :since"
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
