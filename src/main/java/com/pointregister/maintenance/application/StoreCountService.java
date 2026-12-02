package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Pagination;
import com.pointregister.maintenance.domain.*;
import com.pointregister.organisation.application.OrgCounters;
import com.pointregister.records.PagedResult;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Counting a store's spare parts: the stock-take screen in parts mode (Phase 6).
 * <ol>
 *   <li>DRAFT: a count of one store in reach, open.</li>
 *   <li>COUNTING (start): one line per part the store holds, with what it holds now. Parts are counted (scanned or
 *       typed, again as often as needed); each count keeps what the store held at that moment, so issues, receipts and
 *       transfers during the count are never counted twice. A part the store was not known to hold can be counted too.
 *       One count is under way per store.</li>
 *   <li>RECONCILING (finish): the differences are reviewed.</li>
 *   <li>CLOSED (close): each difference is posted as an ADJUST movement at the store's average cost (more found: in;
 *       fewer: out), or left as it is with a note. Parts not counted are left alone.</li>
 * </ol>
 * A count can be cancelled until it is closed; nothing is posted then.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class StoreCountService {
    static final String COUNTER = "store_count_number";
    private static final Set<StoreCount.Status> OPEN = EnumSet.of(StoreCount.Status.DRAFT, StoreCount.Status.COUNTING, StoreCount.Status.RECONCILING);

    private final CrudService cs;
    private final PartsService parts;
    private final PartStockLedger ledger;
    private final OrgCounters counters;

    public StoreCountService(CrudService cs, PartsService parts, PartStockLedger ledger, OrgCounters counters) {
        this.cs = cs;
        this.parts = parts;
        this.ledger = ledger;
        this.counters = counters;
    }

    public record NewCount(UUID storeId, String name, String note) {
    }

    public record Version(Long version) {
    }

    public record Count(UUID partId, BigDecimal counted) {
    }

    public record Counts(List<Count> lines) {
    }

    /** A difference left as it is: the part, and why. */
    public record Ignore(UUID partId, String note) {
    }

    /** The unit cost of more found of a part the store holds at no cost yet (it never held it). */
    public record UnitCost(UUID partId, BigDecimal unitCost) {
    }

    public record Close(Long version, String note, List<Ignore> ignore, List<UnitCost> costs) {
    }

    public record Cancel(String note) {
    }

    public record LineView(UUID partId, String partNumber, String partName, String unit, BigDecimal expected, BigDecimal counted,
                           BigDecimal difference, BigDecimal differenceValue, OffsetDateTime countedAt, StoreCountLine.Resolution resolution,
                           String resolutionNote, UUID movementId) {
    }

    public record CountView(UUID id, String number, String name, UUID storeId, String storeName, UUID branchId, StoreCount.Status status,
                            String note, OffsetDateTime startedAt, UUID startedByMembershipId, OffsetDateTime countedAt, OffsetDateTime closedAt,
                            UUID closedByMembershipId, int lineCount, int countedLines, int differences, BigDecimal differenceValue,
                            List<LineView> lines, OffsetDateTime createdAt, String createdBy, long version) {
    }

    // ---- the lifecycle

    /** {@code POST /store-counts}: a DRAFT count of an open store in reach. 404 {@code STORE_NOT_FOUND}; 409 {@code STORE_CLOSED}. */
    @Transactional
    public CountView create(NewCount in) {
        Store store = parts.openStore(in == null ? null : in.storeId());
        StoreCount c = new StoreCount();
        c.setId(JavaUtils.genId());
        c.setOrganisationId(CurrentUser.organisationId());
        int year = AppTime.today().getYear();
        c.setNumber(StoreCountRules.number(year, counters.next(CurrentUser.organisationId(), COUNTER + "-" + year)));
        c.setName(StoreCountRules.name(in.name(), store.getName(), AppTime.today()));
        c.setStoreId(store.getId());
        c.setNote(MaintenanceRules.note(in.note(), 1000));
        c.setStatus(StoreCount.Status.DRAFT);
        cs.save(c);
        cs.flush();
        return view(c);
    }

    /**
     * {@code POST /store-counts/{id}/start}: COUNTING, with a line for each part the store holds. 409
     * {@code COUNT_WRONG_STATUS}, {@code COUNT_OPEN} (the store has a count under way), {@code STORE_CLOSED},
     * {@code VERSION_CONFLICT}.
     */
    @Transactional
    public CountView start(UUID id, Version in) {
        StoreCount c = locked(id, in == null ? null : in.version());
        StoreCountRules.requireStatus(c.getStatus(), EnumSet.of(StoreCount.Status.DRAFT));
        parts.openStore(c.getStoreId());
        // the store's row locked: two counts of one store started at once wait for each other, then see COUNT_OPEN
        cs.sql("SELECT id FROM store WHERE id = :store FOR UPDATE").param("store", c.getStoreId()).list(r -> r.get(0));
        Long open = cs.sql("""
                        SELECT count(*) FROM store_count WHERE store_id = :store AND id <> :id AND deleted_at IS NULL
                          AND status IN ('COUNTING', 'RECONCILING')""")
                .param("store", c.getStoreId()).param("id", c.getId()).scalar(Long.class);
        if (open != null && open > 0) throw new ApiError(HttpStatus.CONFLICT, "This store has a count under way.", "COUNT_OPEN");
        List<PartStock> held = PartStock.query(cs.getEm()).where(PartStock._storeId, c.getStoreId()).andWhereIsNull(PartStock._deletedAt).list();
        Set<UUID> active = new HashSet<>();
        if (!held.isEmpty()) {
            Part.query(cs.getEm()).whereIn(Part._id, held.stream().map(PartStock::getPartId).toList()).andWhereIsNull(Part._deletedAt).list()
                    .forEach(p -> {
                        if (p.isActive()) active.add(p.getId());
                    });
        }
        for (PartStock s : held) {
            // the parts it holds, and the active ones it is meant to stock
            if (s.getQuantity().signum() == 0 && !active.contains(s.getPartId())) continue;
            StoreCountLine l = new StoreCountLine();
            l.setId(JavaUtils.genId());
            l.setOrganisationId(c.getOrganisationId());
            l.setCountId(c.getId());
            l.setPartId(s.getPartId());
            l.setExpected(s.getQuantity());
            cs.save(l);
        }
        c.setStatus(StoreCount.Status.COUNTING);
        c.setStartedAt(AppTime.now());
        c.setStartedByMembershipId(CurrentUser.membershipId());
        cs.save(c);
        cs.flush();
        return view(c);
    }

    /**
     * {@code POST /store-counts/{id}/counts}: parts counted (a part counted again: the latest count stands). Each line
     * keeps what the store holds now. 400 {@code LINES_REQUIRED}, {@code QUANTITY_INVALID}; 404 {@code PART_NOT_FOUND};
     * 409 {@code COUNT_WRONG_STATUS}.
     */
    @Transactional
    public CountView record(UUID id, Counts in) {
        StoreCount c = lockedAnyVersion(id);
        StoreCountRules.requireStatus(c.getStatus(), EnumSet.of(StoreCount.Status.COUNTING));
        parts.openStore(c.getStoreId());
        List<Count> lines = in == null || in.lines() == null ? List.of() : in.lines().stream().filter(Objects::nonNull).toList();
        if (lines.isEmpty() || lines.size() > 1000) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Send between 1 and 1000 counted parts.", "LINES_REQUIRED");
        }
        // checked before anything is written
        for (Count l : lines) {
            parts.partEntity(l.partId());
            StoreCountRules.counted(l.counted());
        }
        Map<UUID, StoreCountLine> byPart = lines(c);
        OffsetDateTime now = AppTime.now();
        for (Count l : lines) {
            StoreCountLine line = byPart.get(l.partId());
            if (line == null) {
                line = new StoreCountLine();
                line.setId(JavaUtils.genId());
                line.setOrganisationId(c.getOrganisationId());
                line.setCountId(c.getId());
                line.setPartId(l.partId());
                byPart.put(l.partId(), line);
            }
            line.setExpected(onHand(c.getStoreId(), l.partId()));
            line.setCounted(l.counted());
            line.setCountedAt(now);
            line.setCountedByMembershipId(CurrentUser.membershipId());
            cs.save(line);
        }
        cs.flush();
        return view(c);
    }

    /** {@code POST /store-counts/{id}/finish}: RECONCILING, the differences to review. 409 {@code COUNT_WRONG_STATUS}, {@code NOTHING_COUNTED}. */
    @Transactional
    public CountView finish(UUID id, Version in) {
        StoreCount c = locked(id, in == null ? null : in.version());
        StoreCountRules.requireStatus(c.getStatus(), EnumSet.of(StoreCount.Status.COUNTING));
        if (lines(c).values().stream().noneMatch(l -> l.getCounted() != null)) {
            throw new ApiError(HttpStatus.CONFLICT, "Count at least one part first.", "NOTHING_COUNTED");
        }
        c.setStatus(StoreCount.Status.RECONCILING);
        c.setCountedAt(AppTime.now());
        cs.save(c);
        cs.flush();
        return view(c);
    }

    /**
     * {@code POST /store-counts/{id}/close}: each difference posted as an ADJUST movement (reason: the count), unless
     * listed in {@code ignore} with a note. 400 {@code NOTE_REQUIRED} (an ignored difference says why); 409
     * {@code COUNT_WRONG_STATUS}, {@code STOCK_INSUFFICIENT} (the store no longer holds what a shortfall takes),
     * {@code VERSION_CONFLICT}.
     */
    @Transactional
    public CountView close(UUID id, Close in) {
        StoreCount c = locked(id, in == null ? null : in.version());
        StoreCountRules.requireStatus(c.getStatus(), EnumSet.of(StoreCount.Status.RECONCILING));
        Store store = parts.openStore(c.getStoreId());
        Map<UUID, BigDecimal> given = new HashMap<>();
        if (in.costs() != null) {
            for (UnitCost u : in.costs()) {
                if (u == null || u.partId() == null) continue;
                if (u.unitCost() == null || u.unitCost().signum() < 0 || u.unitCost().stripTrailingZeros().scale() > 4) {
                    throw new ApiError(HttpStatus.BAD_REQUEST, "A unit cost is 0 or more, with at most 4 decimals.", "COST_INVALID");
                }
                given.put(u.partId(), u.unitCost());
            }
        }
        Map<UUID, String> ignore = new HashMap<>();
        if (in.ignore() != null) {
            for (Ignore i : in.ignore()) {
                if (i == null || i.partId() == null) continue;
                String note = MaintenanceRules.note(i.note(), 500);
                if (note == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say why the difference is left as it is.", "NOTE_REQUIRED");
                ignore.put(i.partId(), note);
            }
        }
        String note = MaintenanceRules.note(in.note(), 1000);
        String reason = "Store count " + c.getNumber() + (note == null ? "" : ": " + note);
        if (reason.length() > 500) reason = reason.substring(0, 500);
        // the stock rows locked in a stable order
        List<StoreCountLine> lines = new ArrayList<>(lines(c).values());
        lines.sort(Comparator.comparing(StoreCountLine::getPartId));
        for (StoreCountLine l : lines) {
            BigDecimal diff = StoreCountRules.difference(l.getExpected(), l.getCounted());
            if (diff == null || diff.signum() == 0) continue;
            if (ignore.containsKey(l.getPartId())) {
                l.setResolution(StoreCountLine.Resolution.IGNORE);
                l.setResolutionNote(ignore.get(l.getPartId()));
            } else {
                Part part = parts.partEntity(l.getPartId());
                PartStockLedger.Context ctx = new PartStockLedger.Context(null, null, null, c.getNumber(), reason);
                PartStockLedger.Moved m;
                if (diff.signum() > 0) {
                    // more found: at the store's average; a part it holds at no cost yet needs the cost given
                    BigDecimal avg = ledger.lock(part.getId(), store.getId()).getAvgCost();
                    BigDecimal at = given.containsKey(part.getId()) ? given.get(part.getId()) : avg;
                    if (at.signum() == 0 && !given.containsKey(part.getId())) {
                        throw new ApiError(HttpStatus.BAD_REQUEST, "Give the unit cost of " + part.getPartNumber() + " " + part.getName()
                                + ": the store holds it at no cost yet.", "COST_REQUIRED", Map.of("partId", part.getId()));
                    }
                    m = ledger.in(part.getId(), store.getId(), PartMovement.Type.ADJUST, diff, at, ctx);
                } else {
                    try {
                        m = ledger.out(part.getId(), store.getId(), PartMovement.Type.ADJUST, diff.negate(), ctx, parts.alert(part, store));
                    } catch (ApiError e) {
                        if (!"STOCK_INSUFFICIENT".equals(e.getDetails())) throw e;
                        throw new ApiError(HttpStatus.CONFLICT, "The store no longer holds the " + diff.negate().stripTrailingZeros().toPlainString()
                                + " of " + part.getPartNumber() + " " + part.getName() + " the count found short: recount it or leave it as it is.",
                                "STOCK_INSUFFICIENT", Map.of("partId", part.getId()));
                    }
                }
                l.setResolution(StoreCountLine.Resolution.ADJUST);
                l.setMovementId(m.movement().getId());
            }
            cs.save(l);
        }
        c.setStatus(StoreCount.Status.CLOSED);
        c.setClosedAt(AppTime.now());
        c.setClosedByMembershipId(CurrentUser.membershipId());
        if (note != null) c.setNote(c.getNote() == null ? note : cut(c.getNote() + " | Closed: " + note, 1000));
        cs.save(c);
        cs.flush();
        return view(c);
    }

    /** {@code POST /store-counts/{id}/cancel}: nothing is posted. 409 {@code COUNT_WRONG_STATUS}. */
    @Transactional
    public CountView cancel(UUID id, Cancel in) {
        StoreCount c = lockedAnyVersion(id);
        StoreCountRules.requireStatus(c.getStatus(), OPEN);
        c.setStatus(StoreCount.Status.CANCELLED);
        String note = MaintenanceRules.note(in == null ? null : in.note(), 1000);
        if (note != null) c.setNote(c.getNote() == null ? note : cut(c.getNote() + " | Cancelled: " + note, 1000));
        cs.save(c);
        cs.flush();
        return view(c);
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    // ---- reading

    /** One count with its lines. 404 {@code COUNT_NOT_FOUND} (also when its store is out of reach). */
    public CountView get(UUID id) {
        return view(count(id));
    }

    /** {@code GET /store-counts}: counts of the stores in reach (a branch: it and those below it), newest first; by store and status. */
    public PagedResult<CountView> list(Pageable pageable, UUID storeId, StoreCount.Status status, UUID branchId) {
        List<UUID> stores = parts.storesWithin(branchId);
        StringBuilder sql = new StringBuilder("SELECT c.id FROM store_count c WHERE c.deleted_at IS NULL AND c.store_id IN (:stores)");
        Map<String, Object> p = new HashMap<>();
        p.put("stores", stores.isEmpty() ? List.of(new UUID(0, 0)) : stores);
        if (storeId != null) {
            sql.append(" AND c.store_id = :store");
            p.put("store", storeId);
        }
        if (status != null) {
            sql.append(" AND c.status = :status");
            p.put("status", status.name());
        }
        sql.append(" ORDER BY c.created_at DESC, c.id");
        PagedResult<UUID> ids = Pagination.nativePage(cs.sql(sql.toString()).params(p), pageable, r -> (UUID) r.get(0));
        Map<UUID, StoreCount> byId = new HashMap<>();
        if (!ids.pageResult().isEmpty()) StoreCount.query(cs.getEm()).whereIn(StoreCount._id, ids.pageResult()).list().forEach(x -> byId.put(x.getId(), x));
        return Pagination.withContent(ids, ids.pageResult().stream().map(byId::get).filter(Objects::nonNull).map(x -> view(x, false)).toList());
    }

    // ---- helpers

    private StoreCount count(UUID id) {
        StoreCount c = id == null ? null : StoreCount.query(cs.getEm()).where(StoreCount._id, id).andWhereIsNull(StoreCount._deletedAt).execute();
        if (c == null || !parts.reachableStoreIds().contains(c.getStoreId())) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Count not found", "COUNT_NOT_FOUND");
        }
        return c;
    }

    private StoreCount lockedAnyVersion(UUID id) {
        StoreCount c = count(id);
        cs.getEm().refresh(c, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        return c;
    }

    private StoreCount locked(UUID id, Long version) {
        StoreCount c = lockedAnyVersion(id);
        if (version == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        if (version != c.getVersion()) {
            throw new ApiError(HttpStatus.CONFLICT, "This count was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
        }
        return c;
    }

    private Map<UUID, StoreCountLine> lines(StoreCount c) {
        Map<UUID, StoreCountLine> out = new LinkedHashMap<>();
        StoreCountLine.query(cs.getEm()).where(StoreCountLine._countId, c.getId()).andWhereIsNull(StoreCountLine._deletedAt)
                .orderByAsc(StoreCountLine._createdAt).list().forEach(l -> out.put(l.getPartId(), l));
        return out;
    }

    private BigDecimal onHand(UUID storeId, UUID partId) {
        BigDecimal q = cs.sql("SELECT quantity FROM part_stock WHERE store_id = :store AND part_id = :part AND deleted_at IS NULL")
                .param("store", storeId).param("part", partId).scalar(BigDecimal.class);
        return q == null ? BigDecimal.ZERO : q;
    }

    private CountView view(StoreCount c) {
        return view(c, true);
    }

    private CountView view(StoreCount c, boolean withLines) {
        Store store = cs.findById(Store.class, c.getStoreId()).orElse(null);
        Map<UUID, StoreCountLine> lines = lines(c);
        Map<UUID, Part> partsById = new HashMap<>();
        Map<UUID, BigDecimal> avg = new HashMap<>();
        Map<UUID, BigDecimal> posted = new HashMap<>();
        List<UUID> movements = lines.values().stream().map(StoreCountLine::getMovementId).filter(Objects::nonNull).toList();
        if (!movements.isEmpty()) {
            PartMovement.query(cs.getEm()).whereIn(PartMovement._id, movements).list().forEach(m -> posted.put(m.getId(),
                    m.getQuantity().multiply(m.getUnitCost() == null ? BigDecimal.ZERO : m.getUnitCost()).setScale(2, RoundingMode.HALF_UP)));
        }
        if (!lines.isEmpty()) {
            List<UUID> ids = new ArrayList<>(lines.keySet());
            Part.query(cs.getEm()).whereIn(Part._id, ids).list().forEach(p -> partsById.put(p.getId(), p));
            PartStock.query(cs.getEm()).where(PartStock._storeId, c.getStoreId()).andWhereIn(PartStock._partId, ids).list()
                    .forEach(s -> avg.put(s.getPartId(), s.getAvgCost()));
        }
        List<LineView> out = new ArrayList<>();
        int counted = 0;
        int differences = 0;
        BigDecimal value = BigDecimal.ZERO;
        for (StoreCountLine l : lines.values()) {
            BigDecimal diff = StoreCountRules.difference(l.getExpected(), l.getCounted());
            // posted: what the movement was worth; otherwise at today's average
            BigDecimal v = diff == null ? null : l.getMovementId() != null && posted.containsKey(l.getMovementId()) ? posted.get(l.getMovementId())
                    : diff.multiply(avg.getOrDefault(l.getPartId(), BigDecimal.ZERO)).setScale(2, RoundingMode.HALF_UP);
            if (l.getCounted() != null) counted++;
            if (diff != null && diff.signum() != 0) {
                differences++;
                if (l.getResolution() != StoreCountLine.Resolution.IGNORE) value = value.add(v);
            }
            if (withLines) {
                Part p = partsById.get(l.getPartId());
                out.add(new LineView(l.getPartId(), p == null ? null : p.getPartNumber(), p == null ? null : p.getName(), p == null ? null : p.getUnit(),
                        l.getExpected(), l.getCounted(), diff, v, l.getCountedAt(), l.getResolution(), l.getResolutionNote(), l.getMovementId()));
            }
        }
        if (withLines) out.sort(Comparator.comparing(x -> Objects.toString(x.partNumber(), "")));
        return new CountView(c.getId(), c.getNumber(), c.getName(), c.getStoreId(), store == null ? null : store.getName(),
                store == null ? null : store.getBranchId(), c.getStatus(), c.getNote(), c.getStartedAt(), c.getStartedByMembershipId(), c.getCountedAt(),
                c.getClosedAt(), c.getClosedByMembershipId(), lines.size(), counted, differences, value, withLines ? out : List.of(), c.getCreatedAt(),
                c.getCreatedBy(), c.getVersion());
    }
}
