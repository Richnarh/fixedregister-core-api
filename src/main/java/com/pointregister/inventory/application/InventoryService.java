package com.pointregister.inventory.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.catalogue.application.SectorService;
import com.pointregister.catalogue.domain.AssetCategory;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.factory.Row;
import com.pointregister.inventory.domain.InventoryRules;
import com.pointregister.inventory.domain.InventoryRules.Counts;
import com.pointregister.inventory.domain.InventoryRules.Level;
import com.pointregister.location.application.LocationService;
import com.pointregister.location.domain.Location;
import com.pointregister.movement.application.MovementService;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * The inventory at every level (the organisation's branch tree, one branch's tree, a branch's locations, custodians,
 * sectors, categories), now or "as at" the end of a past day rebuilt from the asset ledger, and the assets behind each
 * number with where they are now. Only what the person reaches is counted: their branches and sectors. Assets in
 * transit or with a third party still count, where they belong; disposed ones do not.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class InventoryService {

    /** One line of the inventory: its own counts and, in a tree, the counts of everything below it too. */
    public record Line(String id, String name, String parentId, int depth, Counts own, Counts rolledUp) {
    }

    public record Inventory(Level level, UUID id, LocalDate asAt, OffsetDateTime countedAt, Counts total, List<Line> lines) {
    }

    /**
     * The drill-down's narrowing; every part optional. {@code branchId} takes the branch and those below it, or that
     * branch only with {@code exactBranch} (as the location level counts).
     */
    public record AssetFilter(UUID branchId, UUID locationId, Boolean noLocation, UUID custodianMembershipId,
                              Boolean noCustodian, String sector, UUID categoryId, List<String> statuses, Boolean exactBranch) {
        public AssetFilter(UUID branchId, UUID locationId, Boolean noLocation, UUID custodianMembershipId, Boolean noCustodian,
                           String sector, UUID categoryId, List<String> statuses) {
            this(branchId, locationId, noLocation, custodianMembershipId, noCustodian, sector, categoryId, statuses, null);
        }
    }

    /** Where an asset is: its location, or the movement it is on. {@code kind} LOCATION, IN_TRANSIT, WITH_THIRD_PARTY, LEAVING, MISSING. */
    public record WhereNow(String kind, String text, UUID movementId, String movementNumber) {
    }

    public record InventoryAsset(UUID id, String code, String name, String sectorCode, UUID categoryId, String categoryName,
                                 UUID branchId, String branchName, UUID locationId, String locationName,
                                 UUID custodianMembershipId, String custodianName, String status, String condition,
                                 BigDecimal cost, String currency, LocalDate acquisitionDate, WhereNow whereNow) {
    }

    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final LocationService locations;
    private final SectorService sectors;
    private final MovementService movements;

    public InventoryService(CrudService cs, AccessService access, BranchService branches, LocationService locations,
                            SectorService sectors, MovementService movements) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.locations = locations;
        this.sectors = sectors;
        this.movements = movements;
    }

    // ---- the inventory

    /**
     * The inventory by {@code level}:
     * <ul>
     *   <li>ORGANISATION: every reachable branch, each with its own assets and those of the branches below it;</li>
     *   <li>BRANCH: the same for the branch {@code id} and everything below it;</li>
     *   <li>LOCATION: the locations of branch {@code branchId} (or below location {@code id}), rolled up, and the
     *       branch's assets in no location;</li>
     *   <li>CUSTODIAN: by holder, and the assets nobody holds;</li>
     *   <li>SECTOR: by sector;</li>
     *   <li>CATEGORY: the categories (below {@code id}), rolled up.</li>
     * </ul>
     * {@code branchId} narrows every level to that branch and those below it (LOCATION: that branch only), {@code sector}
     * to one sector.
     */
    public Inventory inventory(Level level, UUID id, UUID branchId, String sector, LocalDate asAt) {
        OffsetDateTime at = InventoryRules.moment(asAt, AppTime.now().toLocalDate());
        InventorySql.Reach reach = reach();
        String sectorCode = sector(sector);
        String branchPath = branchId == null ? null : branches.getReachable(branchId).getPath();
        return switch (level) {
            case ORGANISATION, BRANCH -> byBranch(level, id, branchPath, sectorCode, at, asAt, reach);
            case LOCATION -> byLocation(id, branchId, sectorCode, at, asAt, reach);
            case CUSTODIAN -> flat(level, "custodian_membership_id", new InventorySql.Narrow(branchPath, null, sectorCode, null, null),
                    at, asAt, reach, keys -> access.memberNames(keys.stream().map(UUID::fromString).toList()).entrySet().stream()
                            .collect(java.util.stream.Collectors.toMap(e -> e.getKey().toString(), Map.Entry::getValue)),
                    "Nobody");
            case SECTOR -> flat(level, "sector_code", new InventorySql.Narrow(branchPath, null, sectorCode, null, null), at, asAt,
                    reach, keys -> sectorNames(), "");
            case CATEGORY -> byCategory(id, branchPath, sectorCode, at, asAt, reach);
        };
    }

    private Inventory byBranch(Level level, UUID id, String narrowPath, String sector, OffsetDateTime at, LocalDate asAt,
                               InventorySql.Reach reach) {
        if (level == Level.ORGANISATION && id != null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a branch with level=branch.", "LEVEL_INVALID");
        }
        if (level == Level.BRANCH && id == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the branch.", "BRANCH_REQUIRED");
        String root = id == null ? narrowPath : branches.getReachable(id).getPath();
        Map<UUID, Counts> own = uuidCounts(InventorySql.grouped(CurrentUser.organisationId(), at, reach,
                new InventorySql.Narrow(root, null, sector, null, null), "branch_id"));
        BranchScope scope = access.scope();
        var q = Branch.query(cs.getEm()).where(Branch._organisationId, CurrentUser.organisationId()).andWhereIsNull(Branch._deletedAt);
        if (!scope.all()) {
            List<UUID> ids = branches.reachableIds(scope);
            q.andWhereIn(Branch._id, ids.isEmpty() ? List.of(new UUID(0, 0)) : ids);
        }
        List<Branch> tree = q.list().stream().filter(b -> root == null || InventoryRules.inSubtree(b.getPath(), root))
                .sorted(Comparator.comparing(Branch::getPath)).toList();
        List<InventoryRules.Node> nodes = tree.stream().map(b -> new InventoryRules.Node(b.getId(), b.getPath(), b.getParentId())).toList();
        Map<UUID, Counts> rolled = InventoryRules.rollUp(nodes, own);
        int base = root == null ? 0 : InventoryRules.depth(root) - 1;
        Set<UUID> inTree = new HashSet<>();
        tree.forEach(b -> inTree.add(b.getId()));
        // a parent outside the lines (out of reach, or above the branch asked for) is not named
        List<Line> lines = tree.stream().map(b -> new Line(b.getId().toString(), b.getName(),
                inTree.contains(b.getParentId()) ? str(b.getParentId()) : null,
                InventoryRules.depth(b.getPath()) - base, own.getOrDefault(b.getId(), Counts.zero()), rolled.get(b.getId()))).toList();
        return new Inventory(level, id, asAt, at, total(own.values()), lines);
    }

    private Inventory byLocation(UUID id, UUID branchId, String sector, OffsetDateTime at, LocalDate asAt, InventorySql.Reach reach) {
        UUID branch = branchId;
        String root = null;
        if (id != null) {
            LocationService.LocationRef ref = locations.requireReachable(id);
            if (branch != null && !branch.equals(ref.branchId())) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "That location belongs to another branch.", "LOCATION_BRANCH_MISMATCH");
            }
            branch = ref.branchId();
            root = ref.path();
        }
        if (branch == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the branch.", "BRANCH_REQUIRED");
        branches.getReachable(branch);
        Map<UUID, Counts> own = uuidCounts(InventorySql.grouped(CurrentUser.organisationId(), at, reach,
                new InventorySql.Narrow(null, branch, sector, null, null), "location_id"));
        String rootPath = root;
        List<Location> tree = Location.query(cs.getEm()).where(Location._branchId, branch).list().stream()
                .filter(l -> rootPath == null || InventoryRules.inSubtree(l.getPath(), rootPath))
                // locations removed since still show when they hold assets
                .filter(l -> l.getDeletedAt() == null || own.containsKey(l.getId()))
                .sorted(Comparator.comparing(Location::getPath)).toList();
        List<InventoryRules.Node> nodes = tree.stream().map(l -> new InventoryRules.Node(l.getId(), l.getPath(), l.getParentId())).toList();
        Map<UUID, Counts> rolled = InventoryRules.rollUp(nodes, own);
        int base = root == null ? 0 : InventoryRules.depth(root) - 1;
        Set<UUID> inLocTree = new HashSet<>();
        tree.forEach(l -> inLocTree.add(l.getId()));
        List<Line> lines = new ArrayList<>(tree.stream().map(l -> new Line(l.getId().toString(), l.getName(),
                inLocTree.contains(l.getParentId()) ? str(l.getParentId()) : null,
                InventoryRules.depth(l.getPath()) - base, own.getOrDefault(l.getId(), Counts.zero()), rolled.get(l.getId()))).toList());
        Counts total;
        if (root == null) {
            // the branch's assets in no location
            Counts none = own.getOrDefault(null, Counts.zero());
            lines.add(new Line(null, "No location", null, 1, none, none));
            total = total(own.values());
        } else {
            Set<UUID> inTree = new HashSet<>();
            tree.forEach(l -> inTree.add(l.getId()));
            total = total(own.entrySet().stream().filter(e -> e.getKey() != null && inTree.contains(e.getKey())).map(Map.Entry::getValue).toList());
        }
        return new Inventory(Level.LOCATION, id, asAt, at, total, lines);
    }

    private Inventory byCategory(UUID id, String branchPath, String sector, OffsetDateTime at, LocalDate asAt, InventorySql.Reach reach) {
        SectorScope sectorScope = access.sectorScope();
        String root = null;
        String rootSector = sector;
        if (id != null) {
            AssetCategory c = cs.findById(AssetCategory.class, id)
                    .filter(x -> x.getDeletedAt() == null && sectorScope.reaches(x.getSectorCode()))
                    .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Category not found with id: " + id, "CATEGORY_NOT_FOUND"));
            if (sector != null && !sector.equals(c.getSectorCode())) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "That category belongs to another sector.", "CATEGORY_SECTOR_MISMATCH");
            }
            root = c.getPath();
            rootSector = c.getSectorCode();
        }
        Map<UUID, Counts> own = uuidCounts(InventorySql.grouped(CurrentUser.organisationId(), at, reach,
                new InventorySql.Narrow(branchPath, null, rootSector, root, null), "category_id"));
        String rootPath = root, s = rootSector;
        List<AssetCategory> tree = AssetCategory.query(cs.getEm()).where(AssetCategory._organisationId, CurrentUser.organisationId())
                .list().stream()
                .filter(c -> sectorScope.reaches(c.getSectorCode()) && (s == null || s.equals(c.getSectorCode())))
                .filter(c -> rootPath == null || InventoryRules.inSubtree(c.getPath(), rootPath))
                // categories removed since still show when they hold assets
                .filter(c -> c.getDeletedAt() == null || own.containsKey(c.getId()))
                .sorted(Comparator.comparing(AssetCategory::getSectorCode).thenComparing(AssetCategory::getPath)).toList();
        // a category's tree is per sector: roll up within its sector
        Map<UUID, Counts> rolled = new HashMap<>();
        tree.stream().collect(java.util.stream.Collectors.groupingBy(AssetCategory::getSectorCode)).values().forEach(group ->
                rolled.putAll(InventoryRules.rollUp(group.stream().map(c -> new InventoryRules.Node(c.getId(), c.getPath(),
                        c.getParentId())).toList(), own)));
        int base = root == null ? 0 : InventoryRules.depth(root) - 1;
        Set<UUID> inCatTree = new HashSet<>();
        tree.forEach(c -> inCatTree.add(c.getId()));
        List<Line> lines = tree.stream().map(c -> new Line(c.getId().toString(), c.getName(),
                inCatTree.contains(c.getParentId()) ? str(c.getParentId()) : null,
                InventoryRules.depth(c.getPath()) - base, own.getOrDefault(c.getId(), Counts.zero()), rolled.get(c.getId()))).toList();
        return new Inventory(Level.CATEGORY, id, asAt, at, total(own.values()), lines);
    }

    /** A level with no tree: one line per value of {@code column}, named by {@code names}, the empty value as {@code noneName}. */
    private Inventory flat(Level level, String column, InventorySql.Narrow narrow, OffsetDateTime at, LocalDate asAt,
                           InventorySql.Reach reach, java.util.function.Function<Set<String>, Map<String, String>> names, String noneName) {
        Map<String, Counts> own = new LinkedHashMap<>();
        run(InventorySql.grouped(CurrentUser.organisationId(), at, reach, narrow, column)).forEach(r -> {
            String key = r.get("key") == null ? null : String.valueOf(r.get("key"));
            own.merge(key, Counts.zero().plus(r.getString("status"), r.getString("currency"), r.longValue("assets"),
                    r.getBigDecimal("cost")), Counts::plus);
        });
        Set<String> keys = new HashSet<>(own.keySet());
        keys.remove(null);
        Map<String, String> labels = keys.isEmpty() ? Map.of() : names.apply(keys);
        List<Line> lines = own.entrySet().stream()
                .map(e -> new Line(e.getKey(), e.getKey() == null ? noneName : labels.getOrDefault(e.getKey(), e.getKey()), null, 1,
                        e.getValue(), e.getValue()))
                .sorted(Comparator.comparing((Line l) -> l.id() == null).thenComparing(Comparator.comparingLong((Line l) -> l.own().assets()).reversed()))
                .toList();
        return new Inventory(level, null, asAt, at, total(own.values()), lines);
    }

    // ---- for other modules (the asset flow report)

    /** One asset as it was (or is): where, held by whom, status, condition, sector, category and cost. */
    public record AssetState(UUID assetId, UUID branchId, UUID locationId, UUID custodianMembershipId, String status,
                             String condition, String sectorCode, UUID categoryId, BigDecimal cost, String currency) {
    }

    /**
     * Every asset of the inventory at that moment ({@code at} null: now), rebuilt from the ledger, within the signed-in
     * person's branches and sectors; disposed assets and those registered after it are left out. {@code branchId}
     * (and below) and {@code sector} narrow it, as in {@link #inventory}.
     */
    public List<AssetState> statesAt(OffsetDateTime at, UUID branchId, String sector) {
        if (at != null && at.isAfter(AppTime.now())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The moment cannot be in the future.", "DATE_INVALID");
        }
        String branchPath = branchId == null ? null : branches.getReachable(branchId).getPath();
        Map<String, Object> p = new LinkedHashMap<>();
        InventorySql.From from = InventorySql.source(CurrentUser.organisationId(), at, reach(), p);
        String sql = "SELECT inv.* FROM " + from.sql() + " WHERE true" + from.reach()
                + InventorySql.narrow(new InventorySql.Narrow(branchPath, null, sector(sector), null, null), p) + " ORDER BY inv.id";
        return cs.sql(sql).params(p).list(r -> new AssetState((UUID) r.get("id"), (UUID) r.get("branch_id"),
                (UUID) r.get("location_id"), (UUID) r.get("custodian_membership_id"), r.getString("status"),
                r.getString("current_condition"), r.getString("sector_code"), (UUID) r.get("category_id"),
                r.getBigDecimal("cost"), r.getString("currency")));
    }

    // ---- the assets behind a number

    /** The assets counted under the filter, now or as at, each with where it is now (or was then). */
    public PagedResult<InventoryAsset> assets(AssetFilter f, LocalDate asAt, Pageable pageable) {
        OffsetDateTime at = InventoryRules.moment(asAt, AppTime.now().toLocalDate());
        InventorySql.Query q = assetQuery(f, at);
        var sql = cs.sql(q.sql()).params(q.params());
        PagedResult<Row> page = Pagination.nativePage(sql, pageable, r -> r);
        return Pagination.withContent(page, views(page.pageResult(), at));
    }

    /**
     * The same, all of them (a report or export), at most {@code max}: 400 {@code TOO_MANY_ASSETS} past it, so a report
     * is never silently cut short.
     */
    public List<InventoryAsset> assetList(AssetFilter f, LocalDate asAt, int max) {
        OffsetDateTime at = InventoryRules.moment(asAt, AppTime.now().toLocalDate());
        InventorySql.Query q = assetQuery(f, at);
        List<Row> rows = cs.sql(q.sql()).params(q.params()).setMaxResults(max + 1).list(r -> r);
        if (rows.size() > max) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "More than " + max + " assets: narrow the report by branch or sector.",
                    "TOO_MANY_ASSETS");
        }
        List<InventoryAsset> out = new ArrayList<>(rows.size());
        // names and "where now" are looked up a page at a time
        for (int i = 0; i < rows.size(); i += 1000) out.addAll(views(rows.subList(i, Math.min(rows.size(), i + 1000)), at));
        return out;
    }

    private InventorySql.Query assetQuery(AssetFilter f, OffsetDateTime at) {
        InventorySql.Reach reach = reach();
        String branchPath = f.branchId() == null ? null : branches.getReachable(f.branchId()).getPath();
        if (f.locationId() != null) locations.requireReachable(f.locationId());
        String categoryPath = null;
        if (f.categoryId() != null) {
            SectorScope sectorScope = access.sectorScope();
            categoryPath = cs.findById(AssetCategory.class, f.categoryId())
                    .filter(x -> sectorScope.reaches(x.getSectorCode()))
                    .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Category not found with id: " + f.categoryId(), "CATEGORY_NOT_FOUND"))
                    .getPath();
        }
        List<String> statuses = f.statuses() == null ? null : f.statuses().stream().filter(Objects::nonNull)
                .map(x -> x.strip().toUpperCase(Locale.ROOT)).distinct().toList();
        return InventorySql.assets(CurrentUser.organisationId(), at, reach,
                Boolean.TRUE.equals(f.exactBranch()) && f.branchId() != null
                        ? new InventorySql.Narrow(null, f.branchId(), sector(f.sector()), categoryPath, statuses)
                        : new InventorySql.Narrow(branchPath, null, sector(f.sector()), categoryPath, statuses), f.locationId(),
                Boolean.TRUE.equals(f.noLocation()), f.custodianMembershipId(), Boolean.TRUE.equals(f.noCustodian()));
    }

    private List<InventoryAsset> views(List<Row> rows, OffsetDateTime at) {
        if (rows.isEmpty()) return List.of();
        Set<UUID> ids = new LinkedHashSet<>(), branchIds = new HashSet<>(), locationIds = new HashSet<>(), custodians = new HashSet<>(),
                categoryIds = new HashSet<>();
        for (Row r : rows) {
            ids.add((UUID) r.get("id"));
            branchIds.add((UUID) r.get("branch_id"));
            if (r.get("location_id") != null) locationIds.add((UUID) r.get("location_id"));
            if (r.get("custodian_membership_id") != null) custodians.add((UUID) r.get("custodian_membership_id"));
            categoryIds.add((UUID) r.get("category_id"));
        }
        Map<UUID, String> branchNames = new HashMap<>(), locationNames = new HashMap<>(), categoryNames = new HashMap<>();
        Branch.query(cs.getEm()).whereIn(Branch._id, branchIds).list().forEach(b -> branchNames.put(b.getId(), b.getName()));
        if (!locationIds.isEmpty()) Location.query(cs.getEm()).whereIn(Location._id, locationIds).list().forEach(l -> locationNames.put(l.getId(), l.getName()));
        AssetCategory.query(cs.getEm()).whereIn(AssetCategory._id, categoryIds).list().forEach(c -> categoryNames.put(c.getId(), c.getName()));
        Map<UUID, String> holders = access.memberNames(custodians);
        Map<UUID, MovementService.Away> away = movements.awayAt(ids, at);
        return rows.stream().map(r -> {
            UUID id = (UUID) r.get("id");
            UUID branch = (UUID) r.get("branch_id");
            UUID location = (UUID) r.get("location_id");
            UUID custodian = (UUID) r.get("custodian_membership_id");
            String status = r.getString("status");
            WhereNow where = whereNow(status, away.get(id), branchNames.get(branch), locationNames.get(location));
            return new InventoryAsset(id, r.getString("code"), r.getString("name"), r.getString("sector_code"),
                    (UUID) r.get("category_id"), categoryNames.get((UUID) r.get("category_id")), branch, branchNames.get(branch), location,
                    locationNames.get(location), custodian, holders.get(custodian), status, r.getString("current_condition"),
                    r.getBigDecimal("cost"), r.getString("currency"), r.getLocalDate("acquisition_date"), where);
        }).toList();
    }

    /** "Where now": the movement an away asset is on, else missing, else its location (or just its branch). */
    static WhereNow whereNow(String status, MovementService.Away away, String branchName, String locationName) {
        if (away != null) {
            String kind = switch (away.type()) {
                case THIRD_PARTY -> "WITH_THIRD_PARTY";
                case DISPOSAL -> "LEAVING";
                default -> "IN_TRANSIT";
            };
            String text = switch (away.type()) {
                case THIRD_PARTY -> "Held by " + nz(away.destination(), "a third party");
                case DISPOSAL -> "Leaving for disposal" + (away.destination() == null ? "" : " (" + away.destination() + ")");
                case WITHIN_BRANCH -> "Being moved within " + nz(branchName, "its branch");
                case BRANCH_TO_BRANCH -> "In transit to " + nz(away.destination(), "another branch");
                case ORG_TRANSFER -> "In transit to " + nz(away.destination(), "another organisation");
            };
            return new WhereNow(kind, text, away.movementId(), away.number());
        }
        if ("MISSING".equals(status)) return new WhereNow("MISSING", "Missing", null, null);
        String place = locationName == null ? nz(branchName, "") : locationName + (branchName == null ? "" : ", " + branchName);
        return new WhereNow("LOCATION", place, null, null);
    }

    // ---- helpers

    InventorySql.Reach reach() {
        BranchScope scope = access.scope();
        SectorScope sectorScope = access.sectorScope();
        return new InventorySql.Reach(scope.all() ? null : branches.reachableIds(scope),
                sectorScope.all() ? null : sectorScope.filter(sectorScope.codes()));
    }

    /** A sector asked for: upper-cased and within the person's sectors (404 {@code SECTOR_NOT_FOUND} otherwise). */
    private String sector(String input) {
        if (input == null || input.isBlank()) return null;
        String code = input.strip().toUpperCase(Locale.ROOT);
        access.requireSector(code);
        return code;
    }

    private Map<String, String> sectorNames() {
        Map<String, String> names = new HashMap<>();
        sectors.sectors().forEach(s -> names.put(s.code(), s.name()));
        return names;
    }

    private List<Row> run(InventorySql.Query q) {
        return cs.sql(q.sql()).params(q.params()).list(r -> r);
    }

    private Map<UUID, Counts> uuidCounts(InventorySql.Query q) {
        Map<UUID, Counts> own = new HashMap<>();
        for (Row r : run(q)) {
            UUID key = (UUID) r.get("key");
            own.merge(key, Counts.zero().plus(r.getString("status"), r.getString("currency"), r.longValue("assets"),
                    r.getBigDecimal("cost")), Counts::plus);
        }
        return own;
    }

    private static Counts total(Collection<Counts> counts) {
        Counts t = Counts.zero();
        for (Counts c : counts) t = t.plus(c);
        return t;
    }

    private static String str(UUID id) {
        return id == null ? null : id.toString();
    }

    private static String nz(String s, String otherwise) {
        return s == null ? otherwise : s;
    }
}
