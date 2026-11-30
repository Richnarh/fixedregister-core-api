package com.pointregister.inventory.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.inventory.application.AssetFlowRules.Line;
import com.pointregister.inventory.application.AssetFlowRules.State;
import com.pointregister.inventory.domain.InventoryRules;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Predicate;

/**
 * The asset flow report: the inventory at the start of {@code from} (the opening), what came in and went out until the
 * end of {@code to}, and the inventory then (the closing), by count and cost per currency. Both inventories are
 * rebuilt from the ledger as the inventory's "as at" does. The scope is the organisation, a branch and those below it,
 * a sector or a category and those below it, always within the person's branches and sectors. An asset that moves to
 * a branch out of the person's reach is a transfer out, not a disappearance.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class AssetFlowService {
    /** Longest period of one report. */
    static final int MAX_DAYS = 366 * 5;

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;

    public AssetFlowService(CrudService cs, AccessService access, BranchService branches) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
    }

    public record LineView(Line line, long assets, Map<String, BigDecimal> cost) {
    }

    public record Report(LocalDate from, LocalDate to, InventoryRules.Level level, UUID id, String sector, List<LineView> lines,
                         boolean balances) {
    }

    public record FlowAsset(UUID id, String code, String name, Line line, UUID openingBranchId, UUID closingBranchId,
                            BigDecimal openingCost, BigDecimal closingCost, String currency) {
    }

    /** {@code GET /reports/asset-flow}. See {@link AssetFlowRules} for the lines. */
    public Report report(LocalDate from, LocalDate to, String level, UUID id, String sector) {
        Computed c = compute(from, to, level, id, sector);
        AssetFlowRules.Flow flow = AssetFlowRules.flow(c.placements(), c.open(), c.close(), c.transients());
        List<LineView> lines = flow.lines().entrySet().stream()
                .map(e -> new LineView(e.getKey(), e.getValue().assets(), e.getValue().cost())).toList();
        return new Report(c.from(), c.to(), c.level(), id, c.sector(), lines, flow.balances());
    }

    /**
     * {@code GET /reports/asset-flow/assets?line=}: the assets behind one line (OPENING and CLOSING too), by code then
     * name, a page at a time.
     */
    public PagedResult<FlowAsset> assets(LocalDate from, LocalDate to, String level, UUID id, String sector, Line line, int page, int size) {
        if (line == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the line.", "LINE_REQUIRED");
        Computed c = compute(from, to, level, id, sector);
        List<AssetFlowRules.Placement> picked = c.placements().stream().filter(p -> switch (line) {
            case OPENING -> p.opening();
            case CLOSING -> p.closing();
            default -> p.line() == line || p.exit() == line;
        }).toList();
        Map<UUID, String[]> names = new HashMap<>();
        if (!picked.isEmpty()) {
            cs.sql("SELECT id, code, name FROM asset WHERE organisation_id = :org AND id IN (:ids)")
                    .param("org", CurrentUser.organisationId())
                    .param("ids", picked.stream().map(AssetFlowRules.Placement::assetId).toList())
                    .list(r -> new Object[]{r.get(0), r.get(1), r.get(2)})
                    .forEach(r -> names.put((UUID) r[0], new String[]{(String) r[1], (String) r[2]}));
        }
        List<FlowAsset> all = picked.stream().map(p -> {
            State o = p.exit() != null ? c.transients().get(p.assetId()) : c.open().get(p.assetId());
            State cl = p.exit() != null ? null : c.close().get(p.assetId());
            String[] n = names.getOrDefault(p.assetId(), new String[]{null, null});
            return new FlowAsset(p.assetId(), n[0], n[1], line, o == null ? null : o.branchId(), cl == null ? null : cl.branchId(),
                    o == null ? null : o.cost(), cl == null ? null : cl.cost(),
                    cl != null ? cl.currency() : o != null ? o.currency() : null);
        }).sorted(Comparator.comparing((FlowAsset f) -> f.code() == null ? "￿" : f.code())
                .thenComparing(f -> Objects.toString(f.name(), "")).thenComparing(f -> f.id().toString())).toList();
        int p = Math.max(0, page);
        int s = Math.min(Math.max(1, size), 200);
        int start = Math.min(all.size(), p * s);
        int end = Math.min(all.size(), start + s);
        return new PagedResult<>(all.subList(start, end), p, s, all.size(), (int) Math.ceil(all.size() / (double) s));
    }

    // ---- computing

    private record Computed(LocalDate from, LocalDate to, InventoryRules.Level level, String sector,
                            Map<UUID, State> open, Map<UUID, State> close, Map<UUID, State> transients,
                            List<AssetFlowRules.Placement> placements) {
    }

    private Computed compute(LocalDate from, LocalDate to, String levelName, UUID id, String sectorName) {
        LocalDate today = AppTime.today();
        if (from == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the first day.", "FROM_REQUIRED");
        LocalDate end = to == null ? today : to;
        if (from.isAfter(end)) throw new ApiError(HttpStatus.BAD_REQUEST, "The first day is after the last.", "PERIOD_INVALID");
        if (end.isAfter(today)) throw new ApiError(HttpStatus.BAD_REQUEST, "The date cannot be in the future.", "DATE_INVALID");
        if (java.time.temporal.ChronoUnit.DAYS.between(from, end) > MAX_DAYS) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A report covers at most five years.", "PERIOD_TOO_LONG");
        }
        InventoryRules.Level level = levelName == null || levelName.isBlank() ? InventoryRules.Level.ORGANISATION : InventoryRules.level(levelName);
        String sector = sectorName == null || sectorName.isBlank() ? null : sectorName.strip().toUpperCase(Locale.ROOT);
        if (sector != null) access.requireSector(sector);

        // the subtree asked for
        Set<UUID> branchSubtree = null;
        Set<UUID> categorySubtree = null;
        switch (level) {
            case ORGANISATION -> {
                if (id != null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a branch with level=branch.", "LEVEL_INVALID");
            }
            case BRANCH -> {
                if (id == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the branch.", "BRANCH_REQUIRED");
                branchSubtree = ids("SELECT id FROM branch WHERE organisation_id = :org AND path <@ CAST(:path AS ltree)",
                        branches.getReachable(id).getPath());
            }
            case SECTOR -> {
                if (sector == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the sector.", "SECTOR_REQUIRED");
            }
            case CATEGORY -> {
                if (id == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the category.", "CATEGORY_REQUIRED");
                String path = cs.sql("SELECT path::text FROM asset_category WHERE organisation_id = :org AND id = :id AND deleted_at IS NULL")
                        .param("org", CurrentUser.organisationId()).param("id", id).scalar(String.class);
                String catSector = cs.sql("SELECT sector_code FROM asset_category WHERE organisation_id = :org AND id = :id")
                        .param("org", CurrentUser.organisationId()).param("id", id).scalar(String.class);
                if (path == null || !access.sectorScope().reaches(catSector)) {
                    throw new ApiError(HttpStatus.NOT_FOUND, "Category not found", "CATEGORY_NOT_FOUND");
                }
                categorySubtree = ids("SELECT id FROM asset_category WHERE organisation_id = :org AND path <@ CAST(:path AS ltree)", path);
            }
            default -> throw new ApiError(HttpStatus.BAD_REQUEST, "Choose organisation, branch, sector or category.", "LEVEL_INVALID");
        }

        // what the person reaches
        BranchScope scope = access.scope();
        Set<UUID> reachable = scope.all() ? null : new HashSet<>(branches.reachableIds(scope));
        SectorScope sectors = access.sectorScope();
        Set<UUID> finalBranchSubtree = branchSubtree;
        Predicate<UUID> branchInScope = b -> b != null && (reachable == null || reachable.contains(b))
                && (finalBranchSubtree == null || finalBranchSubtree.contains(b));
        Set<UUID> finalCategorySubtree = categorySubtree;
        Predicate<State> inScope = s -> branchInScope.test(s.branchId()) && sectors.reaches(s.sectorCode())
                && (sector == null || sector.equals(s.sectorCode()))
                && (finalCategorySubtree == null || finalCategorySubtree.contains(s.categoryId()));

        OffsetDateTime openAt = InventoryRules.moment(from.minusDays(1), today);
        OffsetDateTime closeAt = InventoryRules.moment(end, today);
        Map<UUID, State> open = states(openAt);
        Map<UUID, State> close = states(closeAt);
        Map<UUID, String> exits = exitTypes(openAt, closeAt);

        Set<UUID> assetIds = new LinkedHashSet<>(open.keySet());
        assetIds.addAll(close.keySet());
        List<AssetFlowRules.Placement> placements = new ArrayList<>();
        for (UUID a : assetIds) {
            AssetFlowRules.Placement p = AssetFlowRules.place(a, open.get(a), close.get(a), inScope, branchInScope, exits.get(a));
            if (p != null) placements.add(p);
        }
        // disposed of within the period without being there at the opening: came and went
        List<UUID> cameAndWent = exits.keySet().stream().filter(a -> !open.containsKey(a) && !close.containsKey(a)).toList();
        Map<UUID, State> transients = disposedStates(cameAndWent);
        for (UUID a : cameAndWent) {
            AssetFlowRules.Placement p = AssetFlowRules.placeTransient(a, transients.get(a), inScope, exits.get(a));
            if (p != null) placements.add(p);
        }
        return new Computed(from, end, level, sector, open, close, transients, placements);
    }

    /** Every asset of the organisation at that moment (null: now), not disposed of; reach is applied afterwards. */
    private Map<UUID, State> states(OffsetDateTime at) {
        Map<String, Object> p = new LinkedHashMap<>();
        InventorySql.From from = InventorySql.source(CurrentUser.organisationId(), at, InventorySql.Reach.everything(), p);
        Map<UUID, State> out = new HashMap<>();
        cs.sql("SELECT inv.id, inv.branch_id, inv.sector_code, inv.category_id, inv.cost, inv.currency FROM " + from.sql()
                        + " WHERE true" + from.reach())
                .params(p)
                .list(r -> r)
                .forEach(r -> out.put((UUID) r.get(0), new State((UUID) r.get(1), (String) r.get(2), (UUID) r.get(3),
                        (BigDecimal) r.get(4), (String) r.get(5))));
        return out;
    }

    /**
     * The assets as they were disposed of: a disposed asset is not changed again, so its row holds its branch, sector,
     * category and cost at disposal.
     */
    private Map<UUID, State> disposedStates(List<UUID> ids) {
        Map<UUID, State> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        cs.sql("SELECT id, branch_id, sector_code, category_id, acquisition_cost, currency FROM asset"
                        + " WHERE organisation_id = :org AND id IN (:ids) AND deleted_at IS NULL")
                .param("org", CurrentUser.organisationId())
                .param("ids", ids)
                .list(r -> r)
                .forEach(r -> out.put((UUID) r.get(0), new State((UUID) r.get(1), (String) r.get(2), (UUID) r.get(3),
                        (BigDecimal) r.get(4), (String) r.get(5))));
        return out;
    }

    /** The exit type of each asset disposed of between the two moments. */
    private Map<UUID, String> exitTypes(OffsetDateTime after, OffsetDateTime until) {
        StringBuilder sql = new StringBuilder("""
                SELECT asset_id, CASE WHEN event_type = 'TRANSFERRED_OUT' THEN 'TRANSFERRED_OUT' ELSE data->>'type' END
                FROM asset_event
                WHERE organisation_id = :org AND event_type IN ('DISPOSED', 'TRANSFERRED_OUT') AND occurred_at > :after""");
        Map<String, Object> p = new HashMap<>();
        p.put("org", CurrentUser.organisationId());
        p.put("after", after);
        if (until != null) {
            sql.append(" AND occurred_at <= :until");
            p.put("until", until);
        }
        Map<UUID, String> out = new HashMap<>();
        cs.sql(sql.toString()).params(p).list(r -> new Object[]{r.get(0), r.get(1)}).forEach(r -> out.put((UUID) r[0], (String) r[1]));
        return out;
    }

    private Set<UUID> ids(String sql, String path) {
        return new HashSet<>(cs.sql(sql).param("org", CurrentUser.organisationId()).param("path", path).list(r -> (UUID) r.get(0)));
    }
}
