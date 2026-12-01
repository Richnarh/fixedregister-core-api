package com.pointregister.maintenance.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.location.application.LocationService;
import com.pointregister.maintenance.domain.Part;
import com.pointregister.maintenance.domain.PartMovement;
import com.pointregister.maintenance.domain.PartStock;
import com.pointregister.maintenance.domain.Store;
import com.pointregister.movement.application.ThirdPartyService;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Stores, the part catalogue and stock.
 * <ul>
 *   <li>A store is a stock-holding place in a branch (optionally one of its locations). Its stock is seen and moved by
 *       whoever reaches its branch (404 otherwise).</li>
 *   <li>The part catalogue is the organisation's: part number (unique), name, unit, category, the asset categories or
 *       assets it fits, the preferred vendor.</li>
 *   <li>Stock per part and store: receive (at a unit cost: the moving average moves), adjust (with a reason), transfer
 *       between stores (out at the sender's average, in at that cost), and, on work orders, issue and return
 *       ({@link WorkOrderCostService}). Stock never goes below zero; a store below its part's minimum alerts its
 *       managers, and the stock view suggests what to reorder.</li>
 * </ul>
 * Reading needs MAINTENANCE_VIEW; changing PARTS_MANAGE (the controller).
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class PartsService {
    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final LocationService locations;
    private final ThirdPartyService thirdParties;
    private final PartStockLedger ledger;
    private final MaintenanceNotifications notifications;

    public PartsService(CrudService cs, AccessService access, BranchService branches, LocationService locations,
                        ThirdPartyService thirdParties, PartStockLedger ledger, MaintenanceNotifications notifications) {
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.locations = locations;
        this.thirdParties = thirdParties;
        this.ledger = ledger;
        this.notifications = notifications;
    }

    // ---- requests and views

    public record StoreIn(Long version, String name, UUID branchId, UUID locationId, Boolean clearLocation, Boolean active) {
    }

    public record StoreView(UUID id, String name, UUID branchId, String branchName, UUID locationId, boolean active, int parts,
                            int belowMinimum, BigDecimal value, long version) {
    }

    /** {@code compatible}: {"categoryIds": [...], "assetIds": [...]}. */
    public record PartIn(Long version, String partNumber, String name, String unit, String category, JsonNode compatible,
                         UUID preferredVendorId, Boolean clearVendor, Boolean active) {
    }

    public record PartView(UUID id, String partNumber, String name, String unit, String category, JsonNode compatible,
                           UUID preferredVendorId, boolean active, BigDecimal onHand, BigDecimal value, boolean belowMinimum, long version) {
    }

    public record StockView(UUID storeId, String storeName, UUID branchId, BigDecimal quantity, BigDecimal avgCost, BigDecimal value,
                            BigDecimal minLevel, BigDecimal reorderLevel, boolean belowMinimum, BigDecimal reorderSuggestion, long version) {
    }

    public record Levels(Long version, UUID storeId, BigDecimal minLevel, BigDecimal reorderLevel) {
    }

    public enum MovementKind { RECEIVE, ADJUST, TRANSFER }

    /**
     * A stock movement. RECEIVE: {@code quantity} at {@code unitCost} into {@code storeId}. ADJUST: {@code quantity}
     * signed (a count found more or fewer) with a {@code reason}; more is valued at the store's average. TRANSFER:
     * {@code quantity} from {@code storeId} to {@code toStoreId}.
     */
    public record MovementIn(MovementKind kind, UUID partId, UUID storeId, UUID toStoreId, BigDecimal quantity, BigDecimal unitCost,
                             String reference, String reason) {
    }

    public record MovementView(UUID id, UUID partId, String partNumber, String partName, UUID storeId, String storeName,
                               PartMovement.Type type, BigDecimal quantity, BigDecimal unitCost, BigDecimal value, UUID workOrderId,
                               UUID counterpartStoreId, UUID transferRef, String reference, String reason, OffsetDateTime at,
                               String by) {
    }

    // ---- stores

    /** {@code GET /stores}: the stores in reach (a branch: it and those below it), by name. */
    public List<StoreView> stores(UUID branchId, Boolean active) {
        List<UUID> within = reachWithin(branchId);
        List<Store> list = Store.query(cs.getEm()).whereIsNull(Store._deletedAt).orderByAsc(Store._name).list().stream()
                .filter(s -> within == null || within.contains(s.getBranchId()))
                .filter(s -> active == null || s.isActive() == active).toList();
        return storeViews(list);
    }

    /** {@code POST /stores}. 400 {@code NAME_REQUIRED}, {@code BRANCH_REQUIRED}; 404 {@code BRANCH_NOT_FOUND}, {@code LOCATION_NOT_FOUND}. */
    @Transactional
    public StoreView createStore(StoreIn in) {
        if (in.branchId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the store's branch.", "BRANCH_REQUIRED");
        Branch branch = reachableBranch(in.branchId());
        Store s = new Store();
        s.setId(JavaUtils.genId());
        s.setOrganisationId(CurrentUser.organisationId());
        s.setBranchId(branch.getId());
        s.setName(name(in.name(), 120));
        if (in.locationId() != null) s.setLocationId(locations.requireUnderBranch(in.locationId(), branch.getId()).id());
        s.setActive(true);
        cs.save(s);
        cs.flush();
        return storeViews(List.of(s)).getFirst();
    }

    /** {@code PATCH /stores/{id}}: name, location, open or closed (a store keeps its branch). */
    @Transactional
    public StoreView updateStore(UUID id, StoreIn in) {
        Store s = store(id);
        lockAt(s, in.version(), s::getVersion);
        if (in.branchId() != null && !in.branchId().equals(s.getBranchId())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A store keeps its branch: make a new one and transfer the stock.", "BRANCH_LOCKED");
        }
        if (in.name() != null) s.setName(name(in.name(), 120));
        if (in.locationId() != null) s.setLocationId(locations.requireUnderBranch(in.locationId(), s.getBranchId()).id());
        else if (Boolean.TRUE.equals(in.clearLocation())) s.setLocationId(null);
        if (in.active() != null) s.setActive(in.active());
        cs.save(s);
        cs.flush();
        return storeViews(List.of(s)).getFirst();
    }

    // ---- the catalogue

    /** {@code GET /parts}: by part number; {@code q} in the number or name; {@code branchId} narrows the stock totals to its stores and those below. */
    public PagedResult<PartView> parts(String q, String category, Boolean active, Boolean belowMinimum, UUID branchId, Pageable pageable) {
        StringBuilder sql = new StringBuilder("SELECT p.id FROM part p WHERE p.deleted_at IS NULL");
        Map<String, Object> params = new HashMap<>();
        String query = JavaUtils.trimToNull(q);
        if (query != null) {
            sql.append(" AND (p.part_number ILIKE :q OR p.name ILIKE :q)");
            params.put("q", "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        if (category != null && !category.isBlank()) {
            sql.append(" AND lower(p.category) = lower(:category)");
            params.put("category", category.strip());
        }
        if (active != null) {
            sql.append(" AND p.active = :active");
            params.put("active", active);
        }
        // the branch switcher: stock in the stores of that branch and those below it
        List<UUID> stores = storesWithin(branchId);
        if (Boolean.TRUE.equals(belowMinimum)) {
            sql.append(" AND EXISTS (SELECT 1 FROM part_stock s WHERE s.part_id = p.id AND s.store_id IN (:stores) AND s.deleted_at IS NULL"
                    + " AND s.min_level IS NOT NULL AND s.quantity < s.min_level)");
            params.put("stores", stores.isEmpty() ? List.of(new UUID(0, 0)) : stores);
        }
        sql.append(" ORDER BY lower(p.part_number), p.id");
        PagedResult<UUID> ids = Pagination.nativePage(cs.sql(sql.toString()).params(params), pageable, r -> (UUID) r.get(0));
        Map<UUID, Part> byId = new HashMap<>();
        if (!ids.pageResult().isEmpty()) Part.query(cs.getEm()).whereIn(Part._id, ids.pageResult()).list().forEach(p -> byId.put(p.getId(), p));
        List<Part> page = ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).toList();
        return Pagination.withContent(ids, partViews(page, stores));
    }

    public PartView part(UUID id) {
        return partViews(List.of(partEntity(id)), reachableStoreIds()).getFirst();
    }

    /** {@code POST /parts}. 400 {@code PART_NUMBER_REQUIRED}, {@code NAME_REQUIRED}, {@code COMPATIBLE_INVALID}; 409 {@code PART_NUMBER_TAKEN}. */
    @Transactional
    public PartView createPart(PartIn in) {
        Part p = new Part();
        p.setId(JavaUtils.genId());
        p.setOrganisationId(CurrentUser.organisationId());
        p.setPartNumber(partNumber(in.partNumber(), null));
        p.setName(name(in.name(), 200));
        p.setUnit(unit(in.unit()));
        p.setCategory(category(in.category()));
        p.setCompatible(compatible(in.compatible()));
        if (in.preferredVendorId() != null) p.setPreferredVendorId(vendor(in.preferredVendorId()));
        p.setActive(true);
        cs.save(p);
        cs.flush();
        return part(p.getId());
    }

    /** {@code PATCH /parts/{id}}: only the values sent change. */
    @Transactional
    public PartView updatePart(UUID id, PartIn in) {
        Part p = partEntity(id);
        lockAt(p, in.version(), p::getVersion);
        if (in.partNumber() != null) p.setPartNumber(partNumber(in.partNumber(), p.getId()));
        if (in.name() != null) p.setName(name(in.name(), 200));
        if (in.unit() != null) p.setUnit(unit(in.unit()));
        if (in.category() != null) p.setCategory(category(in.category()));
        if (in.compatible() != null) p.setCompatible(compatible(in.compatible()));
        if (in.preferredVendorId() != null) p.setPreferredVendorId(vendor(in.preferredVendorId()));
        else if (Boolean.TRUE.equals(in.clearVendor())) p.setPreferredVendorId(null);
        if (in.active() != null) p.setActive(in.active());
        cs.save(p);
        cs.flush();
        return part(p.getId());
    }

    // ---- stock

    /** {@code GET /parts/{id}/stock}: each store in reach that holds (or set levels for) the part. */
    public List<StockView> stock(UUID partId) {
        partEntity(partId);
        List<UUID> stores = reachableStoreIds();
        if (stores.isEmpty()) return List.of();
        Map<UUID, Store> byId = new HashMap<>();
        Store.query(cs.getEm()).whereIn(Store._id, stores).list().forEach(s -> byId.put(s.getId(), s));
        return PartStock.query(cs.getEm()).where(PartStock._partId, partId).andWhereIn(PartStock._storeId, stores)
                .andWhereIsNull(PartStock._deletedAt).list().stream()
                .sorted(Comparator.comparing(s -> byId.get(s.getStoreId()).getName()))
                .map(s -> stockView(s, byId.get(s.getStoreId()))).toList();
    }

    /** {@code PATCH /parts/{id}/stock}: a store's minimum and reorder levels (null clears). 400 {@code LEVEL_INVALID}. */
    @Transactional
    public StockView setLevels(UUID partId, Levels in) {
        partEntity(partId);
        Store store = store(in.storeId());
        if (in.version() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read (0 for a part the store never had).",
                "VERSION_REQUIRED");
        PartStock s = ledger.lock(partId, store.getId());
        if (in.version() != s.getVersion()) throw versionConflict();
        BigDecimal min = level(in.minLevel());
        BigDecimal reorder = level(in.reorderLevel());
        if (min != null && reorder != null && reorder.compareTo(min) < 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The reorder level is at least the minimum.", "LEVEL_INVALID");
        }
        s.setMinLevel(min);
        s.setReorderLevel(reorder);
        cs.save(s);
        cs.flush();
        return stockView(s, store);
    }

    /**
     * {@code POST /part-movements}: a receipt, an adjustment or a transfer between stores. 400 {@code KIND_REQUIRED},
     * {@code QUANTITY_INVALID}, {@code COST_INVALID}, {@code REASON_REQUIRED} (an adjustment), {@code SAME_STORE}; 404
     * {@code PART_NOT_FOUND}, {@code STORE_NOT_FOUND}; 409 {@code STOCK_INSUFFICIENT}, {@code STORE_CLOSED},
     * {@code PART_INACTIVE}.
     */
    @Transactional
    public List<MovementView> move(MovementIn in) {
        if (in.kind() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say what kind of movement it is.", "KIND_REQUIRED");
        Part part = activePart(in.partId());
        Store store = openStore(in.storeId());
        String reference = MaintenanceRules.note(in.reference(), 120);
        String reason = MaintenanceRules.note(in.reason(), 500);
        // every check before the first stock row is touched (a refused movement leaves nothing behind)
        if (in.kind() == MovementKind.ADJUST) {
            if (in.quantity() == null || in.quantity().signum() == 0) StockRules.requirePositive(in.quantity());
            StockRules.requirePositive(in.quantity().abs());
            if (reason == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say why the stock is adjusted.", "REASON_REQUIRED");
            if (in.unitCost() != null) cost(in.unitCost());
        } else {
            StockRules.requirePositive(in.quantity());
        }
        if (in.kind() == MovementKind.RECEIVE) cost(in.unitCost());
        if (in.kind() == MovementKind.TRANSFER) {
            Store to = openStore(in.toStoreId());
            if (to.getId().equals(store.getId())) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose another store.", "SAME_STORE");
        }
        List<PartStockLedger.Moved> moved = new ArrayList<>();
        switch (in.kind()) {
            case RECEIVE -> moved.add(ledger.in(part.getId(), store.getId(), PartMovement.Type.RECEIVE, in.quantity(), cost(in.unitCost()),
                    new PartStockLedger.Context(null, null, null, reference, reason)));
            case ADJUST -> {
                if (reason == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say why the stock is adjusted.", "REASON_REQUIRED");
                if (in.quantity() == null || in.quantity().signum() == 0) StockRules.requirePositive(in.quantity());
                PartStockLedger.Context ctx = new PartStockLedger.Context(null, null, null, reference, reason);
                if (in.quantity().signum() > 0) {
                    // more found: valued at the store's average (or the cost given for a part it never had)
                    BigDecimal avg = ledger.lock(part.getId(), store.getId()).getAvgCost();
                    BigDecimal at = in.unitCost() != null ? cost(in.unitCost()) : avg;
                    moved.add(ledger.in(part.getId(), store.getId(), PartMovement.Type.ADJUST, in.quantity(), at, ctx));
                } else {
                    moved.add(ledger.out(part.getId(), store.getId(), PartMovement.Type.ADJUST, in.quantity().negate(), ctx, alert(part, store)));
                }
            }
            case TRANSFER -> {
                Store to = openStore(in.toStoreId());
                if (to.getId().equals(store.getId())) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose another store.", "SAME_STORE");
                UUID ref = JavaUtils.genId();
                // locked in a fixed order (by id), so two transfers either way between two stores cannot deadlock
                if (store.getId().compareTo(to.getId()) < 0) {
                    ledger.lock(part.getId(), store.getId());
                    ledger.lock(part.getId(), to.getId());
                } else {
                    ledger.lock(part.getId(), to.getId());
                    ledger.lock(part.getId(), store.getId());
                }
                PartStockLedger.Moved out = ledger.out(part.getId(), store.getId(), PartMovement.Type.TRANSFER_OUT, in.quantity(),
                        new PartStockLedger.Context(null, to.getId(), ref, reference, reason), alert(part, store));
                moved.add(out);
                moved.add(ledger.in(part.getId(), to.getId(), PartMovement.Type.TRANSFER_IN, in.quantity(), out.unitCost(),
                        new PartStockLedger.Context(null, store.getId(), ref, reference, reason)));
            }
        }
        cs.flush();
        return movementViews(moved.stream().map(PartStockLedger.Moved::movement).toList());
    }

    /** {@code GET /part-movements}: newest first, of stores in reach (a part, a store, a work order). */
    public PagedResult<MovementView> movements(UUID partId, UUID storeId, UUID workOrderId, UUID branchId, Pageable pageable) {
        List<UUID> stores = storesWithin(branchId);
        StringBuilder sql = new StringBuilder("SELECT m.id FROM part_movement m WHERE m.deleted_at IS NULL AND m.store_id IN (:stores)");
        Map<String, Object> p = new HashMap<>();
        p.put("stores", stores.isEmpty() ? List.of(new UUID(0, 0)) : stores);
        if (partId != null) {
            sql.append(" AND m.part_id = :part");
            p.put("part", partId);
        }
        if (storeId != null) {
            sql.append(" AND m.store_id = :store");
            p.put("store", storeId);
        }
        if (workOrderId != null) {
            sql.append(" AND m.work_order_id = :wo");
            p.put("wo", workOrderId);
        }
        sql.append(" ORDER BY m.at DESC, m.id");
        PagedResult<UUID> ids = Pagination.nativePage(cs.sql(sql.toString()).params(p), pageable, r -> (UUID) r.get(0));
        Map<UUID, PartMovement> byId = new HashMap<>();
        if (!ids.pageResult().isEmpty()) {
            PartMovement.query(cs.getEm()).whereIn(PartMovement._id, ids.pageResult()).list().forEach(m -> byId.put(m.getId(), m));
        }
        return Pagination.withContent(ids, movementViews(ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).toList()));
    }

    // ---- for work orders and the dashboards

    /** A store in reach (404 {@code STORE_NOT_FOUND}). */
    Store store(UUID id) {
        Store s = id == null ? null : Store.query(cs.getEm()).where(Store._id, id).andWhereIsNull(Store._deletedAt).execute();
        if (s == null || !reaches(s.getBranchId())) throw new ApiError(HttpStatus.NOT_FOUND, "Store not found", "STORE_NOT_FOUND");
        return s;
    }

    /** A store in reach and open (409 {@code STORE_CLOSED}). */
    Store openStore(UUID id) {
        Store s = store(id);
        if (!s.isActive()) throw new ApiError(HttpStatus.CONFLICT, "This store is closed.", "STORE_CLOSED");
        return s;
    }

    Part partEntity(UUID id) {
        Part p = id == null ? null : Part.query(cs.getEm()).where(Part._id, id).andWhereIsNull(Part._deletedAt).execute();
        if (p == null) throw PartStockLedger.partNotFound();
        return p;
    }

    Part activePart(UUID id) {
        Part p = partEntity(id);
        if (!p.isActive()) throw new ApiError(HttpStatus.CONFLICT, "This part is no longer used.", "PART_INACTIVE");
        return p;
    }

    /** The alert of a store going below its minimum for the part. */
    PartStockLedger.Alert alert(Part part, Store store) {
        return s -> notifications.partBelowMinimum(CurrentUser.organisationId(), store.getBranchId(), part.getPartNumber() + " " + part.getName(),
                store.getName(), s.getQuantity().stripTrailingZeros().toPlainString() + " " + part.getUnit(),
                s.getMinLevel().stripTrailingZeros().toPlainString(), part.getId());
    }

    /** The ids of the stores whose branch the caller reaches. */
    List<UUID> reachableStoreIds() {
        BranchScope scope = access.scope();
        List<UUID> reach = scope.all() ? null : branches.reachableIds(scope);
        return Store.query(cs.getEm()).whereIsNull(Store._deletedAt).list().stream()
                .filter(s -> reach == null || reach.contains(s.getBranchId())).map(Store::getId).toList();
    }

    /** The stores in reach, narrowed to a branch and those below it when given. */
    List<UUID> storesWithin(UUID branchId) {
        if (branchId == null) return reachableStoreIds();
        List<UUID> within = reachWithin(branchId);
        return Store.query(cs.getEm()).whereIsNull(Store._deletedAt).list().stream()
                .filter(s -> within == null || within.contains(s.getBranchId())).map(Store::getId).toList();
    }

    MovementView movementView(PartMovement m) {
        return movementViews(List.of(m)).getFirst();
    }

    // ---- helpers

    /** The branches in reach within {@code branchId}'s subtree (null: no narrowing beyond reach; null list: everything). */
    private List<UUID> reachWithin(UUID branchId) {
        BranchScope scope = access.scope();
        List<UUID> reach = scope.all() ? null : branches.reachableIds(scope);
        if (branchId == null) return reach;
        String path = branches.getReachable(branchId).getPath();
        List<UUID> subtree = cs.sql("SELECT id FROM branch WHERE organisation_id = :org AND path <@ CAST(:path AS ltree)")
                .param("org", CurrentUser.organisationId()).param("path", path).list(r -> (UUID) r.get(0));
        return reach == null ? subtree : subtree.stream().filter(reach::contains).toList();
    }

    private boolean reaches(UUID branchId) {
        try {
            branches.getReachable(branchId);
            return true;
        } catch (ApiError e) {
            return false;
        }
    }

    private Branch reachableBranch(UUID id) {
        try {
            return branches.getReachable(id);
        } catch (ApiError e) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Branch not found", "BRANCH_NOT_FOUND");
        }
    }

    private UUID vendor(UUID id) {
        ThirdPartyService.ThirdPartyView v = thirdParties.get(id);
        if (!v.active()) throw new ApiError(HttpStatus.CONFLICT, "This vendor is closed.", "THIRD_PARTY_CLOSED");
        return v.id();
    }

    /** Locks the row and checks the version read against the one now committed (read after the lock). */
    private void lockAt(Object entity, Long version, java.util.function.LongSupplier current) {
        if (version == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        cs.getEm().refresh(entity, LockModeType.PESSIMISTIC_WRITE);
        if (version != current.getAsLong()) throw versionConflict();
    }

    private String partNumber(String value, UUID self) {
        String n = value == null ? "" : value.strip();
        if (n.isEmpty() || n.length() > 60) throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a part number (at most 60 characters).", "PART_NUMBER_REQUIRED");
        long taken = cs.sql("SELECT count(*) FROM part WHERE organisation_id = :org AND lower(part_number) = lower(:n) AND deleted_at IS NULL"
                        + " AND (CAST(:self AS uuid) IS NULL OR id <> CAST(:self AS uuid))")
                .param("org", CurrentUser.organisationId()).param("n", n).param("self", self == null ? null : self.toString()).scalar(Long.class);
        if (taken > 0) throw new ApiError(HttpStatus.CONFLICT, "Another part has the number " + n + ".", "PART_NUMBER_TAKEN");
        return n;
    }

    private static String name(String value, int max) {
        String n = value == null ? "" : value.strip();
        if (n.isEmpty() || n.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a name (at most " + max + " characters).", "NAME_REQUIRED");
        return n;
    }

    private static String unit(String value) {
        String u = value == null || value.isBlank() ? "each" : value.strip();
        if (u.length() > 20) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 20 characters for the unit.", "UNIT_INVALID");
        return u;
    }

    private static String category(String value) {
        String c = JavaUtils.trimToNull(value);
        if (c != null && c.length() > 80) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 80 characters for the category.", "CATEGORY_INVALID");
        return c;
    }

    /** {"categoryIds": [uuid...], "assetIds": [uuid...]}, each a list of ids (400 {@code COMPATIBLE_INVALID}). */
    static String compatible(JsonNode in) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (in != null && !in.isNull()) {
            if (!in.isObject()) throw compatibleInvalid();
            for (Map.Entry<String, JsonNode> e : in.properties()) {
                if (!Set.of("categoryIds", "assetIds").contains(e.getKey()) || !e.getValue().isArray()) throw compatibleInvalid();
                List<String> ids = new ArrayList<>();
                for (JsonNode id : e.getValue()) {
                    try {
                        ids.add(UUID.fromString(id.asString()).toString());
                    } catch (RuntimeException x) {
                        throw compatibleInvalid();
                    }
                }
                out.put(e.getKey(), ids.stream().distinct().toList());
            }
        }
        return MaintenanceSettingsService.JSON.writeValueAsString(out);
    }

    private static ApiError compatibleInvalid() {
        return new ApiError(HttpStatus.BAD_REQUEST, "Compatible is {\"categoryIds\": [...], \"assetIds\": [...]}.", "COMPATIBLE_INVALID");
    }

    private static BigDecimal cost(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.stripTrailingZeros().scale() > StockRules.COST_SCALE) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a unit cost of 0 or more, with at most 4 decimals.", "COST_INVALID");
        }
        return value;
    }

    private static BigDecimal level(BigDecimal value) {
        if (value == null) return null;
        if (value.signum() < 0 || value.stripTrailingZeros().scale() > StockRules.QTY_SCALE) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A level is 0 or more, with at most 3 decimals.", "LEVEL_INVALID");
        }
        return value;
    }

    private static ApiError versionConflict() {
        return new ApiError(HttpStatus.CONFLICT, "This was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
    }

    private StockView stockView(PartStock s, Store store) {
        return new StockView(store.getId(), store.getName(), store.getBranchId(), s.getQuantity(), s.getAvgCost(),
                StockRules.value(s.getQuantity(), s.getAvgCost()), s.getMinLevel(), s.getReorderLevel(),
                StockRules.belowMinimum(s.getQuantity(), s.getMinLevel()),
                StockRules.reorderSuggestion(s.getQuantity(), s.getMinLevel(), s.getReorderLevel()), s.getVersion());
    }

    private List<StoreView> storeViews(List<Store> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, String> names = new HashMap<>();
        cs.sql("SELECT id, name FROM branch WHERE id IN (:ids)").param("ids", list.stream().map(Store::getBranchId).distinct().toList())
                .list(r -> names.put((UUID) r.get(0), r.getString(1)));
        Map<UUID, Object[]> totals = new HashMap<>();
        cs.sql("""
                        SELECT store_id, count(*) FILTER (WHERE quantity > 0) AS parts,
                               count(*) FILTER (WHERE min_level IS NOT NULL AND quantity < min_level) AS below,
                               COALESCE(sum(quantity * avg_cost), 0) AS value
                        FROM part_stock WHERE store_id IN (:ids) AND deleted_at IS NULL GROUP BY store_id""")
                .param("ids", list.stream().map(Store::getId).toList())
                .list(r -> totals.put((UUID) r.get(0), new Object[]{r.get(1), r.get(2), r.get(3)}));
        return list.stream().map(s -> {
            Object[] t = totals.getOrDefault(s.getId(), new Object[]{0L, 0L, BigDecimal.ZERO});
            return new StoreView(s.getId(), s.getName(), s.getBranchId(), names.get(s.getBranchId()), s.getLocationId(), s.isActive(),
                    ((Number) t[0]).intValue(), ((Number) t[1]).intValue(),
                    ((BigDecimal) t[2]).setScale(StockRules.MONEY_SCALE, java.math.RoundingMode.HALF_UP), s.getVersion());
        }).toList();
    }

    private List<PartView> partViews(List<Part> list, List<UUID> stores) {
        if (list.isEmpty()) return List.of();
        Map<UUID, Object[]> totals = new HashMap<>();
        if (!stores.isEmpty()) {
            cs.sql("""
                            SELECT part_id, COALESCE(sum(quantity), 0) AS on_hand, COALESCE(sum(quantity * avg_cost), 0) AS value,
                                   bool_or(min_level IS NOT NULL AND quantity < min_level) AS below
                            FROM part_stock WHERE part_id IN (:parts) AND store_id IN (:stores) AND deleted_at IS NULL GROUP BY part_id""")
                    .param("parts", list.stream().map(Part::getId).toList()).param("stores", stores)
                    .list(r -> totals.put((UUID) r.get(0), new Object[]{r.get(1), r.get(2), r.get(3)}));
        }
        return list.stream().map(p -> {
            Object[] t = totals.getOrDefault(p.getId(), new Object[]{BigDecimal.ZERO, BigDecimal.ZERO, false});
            return new PartView(p.getId(), p.getPartNumber(), p.getName(), p.getUnit(), p.getCategory(),
                    MaintenanceSettingsService.JSON.readTree(p.getCompatible() == null ? "{}" : p.getCompatible()), p.getPreferredVendorId(),
                    p.isActive(), (BigDecimal) t[0], ((BigDecimal) t[1]).setScale(StockRules.MONEY_SCALE, java.math.RoundingMode.HALF_UP),
                    Boolean.TRUE.equals(t[2]), p.getVersion());
        }).toList();
    }

    private List<MovementView> movementViews(List<PartMovement> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, Part> parts = new HashMap<>();
        Part.query(cs.getEm()).whereIn(Part._id, list.stream().map(PartMovement::getPartId).distinct().toList()).list()
                .forEach(p -> parts.put(p.getId(), p));
        Map<UUID, String> storeNames = new HashMap<>();
        Store.query(cs.getEm()).whereIn(Store._id, list.stream().map(PartMovement::getStoreId).distinct().toList()).list()
                .forEach(s -> storeNames.put(s.getId(), s.getName()));
        Map<UUID, String> by = access.memberNames(list.stream().map(PartMovement::getByMembershipId).filter(Objects::nonNull).distinct().toList());
        return list.stream().map(m -> {
            Part p = parts.get(m.getPartId());
            BigDecimal value = m.getUnitCost() == null ? null : StockRules.value(m.getQuantity(), m.getUnitCost());
            return new MovementView(m.getId(), m.getPartId(), p == null ? null : p.getPartNumber(), p == null ? null : p.getName(),
                    m.getStoreId(), storeNames.get(m.getStoreId()), m.getType(), m.getQuantity(), m.getUnitCost(), value, m.getWorkOrderId(),
                    m.getCounterpartStoreId(), m.getTransferRef(), m.getReference(), m.getReason(), m.getAt(), by.get(m.getByMembershipId()));
        }).toList();
    }
}
