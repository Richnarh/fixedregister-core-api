package com.pointregister.biological.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.SectorScope;
import com.pointregister.biological.domain.BioCount;
import com.pointregister.biological.domain.BioGroup;
import com.pointregister.biological.domain.BioMovement;
import com.pointregister.biological.domain.BioValuation;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Biological assets, IAS 41 (Phase 9 shared block): groups (a flock, a herd, a pond, a crop or tree block) counted in
 * units, their movements (births, purchases, deaths, sales, culls, harvests, transfers between groups), counts against
 * the quantity held, and valuations at fair value less costs to sell. A valuation's change, less what came in at a price
 * and plus what left at a value, is the gain or loss of the period; it is handed to every {@link BiologicalValueListener}
 * (the books) in the same transaction.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class BiologicalService {
    static final ZoneId ZONE = ZoneId.of("Africa/Accra");

    private final com.pointregister.catalogue.application.SectorFeatures features;
    private final CrudService cs;
    private final AccessService access;
    private final BranchService branches;
    private final List<BiologicalValueListener> listeners;

    public BiologicalService(CrudService cs, AccessService access, BranchService branches, List<BiologicalValueListener> listeners,
            com.pointregister.catalogue.application.SectorFeatures features) {
        this.features = features;
        this.cs = cs;
        this.access = access;
        this.branches = branches;
        this.listeners = listeners;
    }

    /** A new group; {@code openingQuantity} (and what it is worth, {@code openingValue}) as it stands on {@code startedOn}. */
    public record GroupIn(Long version, String code, String name, BioGroup.Kind kind, String species, String unit, UUID branchId, UUID locationId,
                          String sectorCode, LocalDate startedOn, BigDecimal openingQuantity, BigDecimal openingValue, String note,
                          BioGroup.Status status, Boolean clearLocation) {
    }

    public record GroupView(UUID id, String code, String name, BioGroup.Kind kind, String species, String unit, UUID branchId, UUID locationId,
                            String sectorCode, BigDecimal quantity, BigDecimal pricePerUnit, BigDecimal costToSellPercent, BigDecimal fairValue,
                            LocalDate valuedOn, LocalDate startedOn, BioGroup.Status status, String note, long version) {
    }

    /** A movement; TRANSFER_OUT names the group it goes to ({@code toGroupId}). */
    public record MoveIn(BioMovement.Kind kind, BigDecimal quantity, LocalDate movedOn, BigDecimal unitPrice, BigDecimal amount, String counterparty,
                         String reason, UUID toGroupId) {
    }

    public record MovementView(UUID id, UUID groupId, BioMovement.Kind kind, BigDecimal quantity, LocalDate movedOn, BigDecimal unitPrice,
                               BigDecimal amount, String counterparty, String reason, UUID counterpartGroupId, BigDecimal quantityAfter,
                               UUID byMembershipId, OffsetDateTime createdAt) {
    }

    public record CountIn(LocalDate countedOn, BigDecimal counted, String note) {
    }

    public record CountView(UUID id, UUID groupId, LocalDate countedOn, BigDecimal expected, BigDecimal counted, BigDecimal difference,
                            UUID movementId, String note, UUID byMembershipId) {
    }

    public record ValueIn(LocalDate valuedOn, BigDecimal pricePerUnit, BigDecimal costToSellPercent, String source, String note) {
    }

    public record ValuationView(UUID id, UUID groupId, LocalDate valuedOn, BigDecimal quantity, BigDecimal pricePerUnit, BigDecimal costToSellPercent,
                                BigDecimal fairValue, BigDecimal previousValue, BigDecimal gainLoss, String source, String note, UUID byMembershipId) {
    }

    /** A group's period: its quantity reconciled by movement kind, and its value and gain or loss. */
    public record Summary(UUID groupId, String code, String name, String unit, BigDecimal openingQuantity, Map<BioMovement.Kind, BigDecimal> moved,
                          BigDecimal closingQuantity, BigDecimal openingValue, BigDecimal closingValue, BigDecimal gainLoss) {
    }

    // ---- groups

    /** {@code GET /biological-groups}: in reach, by code; by kind and status, the active branch (subtree) and sector. */
    public List<GroupView> groups(BioGroup.Kind kind, BioGroup.Status status, UUID branchId, String sector) {
        requireFeature();
        Map<String, Object> p = new HashMap<>();
        StringBuilder sql = new StringBuilder("SELECT g.id FROM bio_group g WHERE g.deleted_at IS NULL AND ").append(scope(branchId, sector, p));
        if (kind != null) {
            sql.append(" AND g.kind = :kind");
            p.put("kind", kind.name());
        }
        if (status != null) {
            sql.append(" AND g.status = :status");
            p.put("status", status.name());
        }
        sql.append(" ORDER BY g.code LIMIT 2000");
        List<UUID> ids = cs.sql(sql.toString()).params(p).list(r -> (UUID) r.get(0));
        if (ids.isEmpty()) return List.of();
        Map<UUID, BioGroup> byId = new HashMap<>();
        BioGroup.query(cs.getEm()).whereIn(BioGroup._id, ids).list().forEach(g -> byId.put(g.getId(), g));
        return ids.stream().map(byId::get).filter(Objects::nonNull).map(BiologicalService::view).toList();
    }

    public GroupView group(UUID id) {
        return view(groupEntity(id));
    }

    /**
     * {@code POST /biological-groups}. 400 {@code CODE_REQUIRED}, {@code NAME_REQUIRED}, {@code KIND_REQUIRED},
     * {@code BRANCH_REQUIRED}, {@code QUANTITY_INVALID}, {@code AMOUNT_INVALID}, {@code DATE_IN_FUTURE},
     * {@code TEXT_TOO_LONG}; 404 {@code BRANCH_NOT_FOUND}, {@code LOCATION_NOT_FOUND}, {@code SECTOR_NOT_FOUND}; 409
     * {@code CODE_TAKEN}.
     */
    @Transactional
    public GroupView createGroup(GroupIn in) {
        requireFeature();
        if (in == null || in.kind() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say what the group is.", "KIND_REQUIRED");
        if (in.branchId() == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the branch that keeps the group.", "BRANCH_REQUIRED");
        BioGroup g = new BioGroup();
        g.setId(JavaUtils.genId());
        g.setOrganisationId(CurrentUser.organisationId());
        g.setKind(in.kind());
        if (in.code() == null || in.code().isBlank()) throw new ApiError(HttpStatus.BAD_REQUEST, "Give the group a code.", "CODE_REQUIRED");
        if (in.name() == null || in.name().isBlank()) throw new ApiError(HttpStatus.BAD_REQUEST, "Name the group.", "NAME_REQUIRED");
        apply(g, in);
        LocalDate started = in.startedOn() == null ? today() : notFuture(in.startedOn());
        g.setStartedOn(started);
        g.setStatus(BioGroup.Status.ACTIVE);
        BigDecimal opening = in.openingQuantity() == null || in.openingQuantity().signum() == 0 ? null : BiologicalRules.quantity(in.openingQuantity());
        BigDecimal openingValue = BiologicalRules.money(in.openingValue());
        // the first valuation is measured against it: an opening quantity comes with what it is worth
        if (opening != null && openingValue == null || opening == null && openingValue != null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Give the opening quantity and its value together.", "OPENING_VALUE_REQUIRED");
        }
        if (opening != null) {
            g.setQuantity(opening);
            g.setFairValue(openingValue);
            g.setValuedOn(started);
            g.setPricePerUnit(BiologicalRules.price(openingValue.divide(opening, 2, java.math.RoundingMode.HALF_UP)));
            g.setCostToSellPercent(BigDecimal.ZERO.setScale(2));
        }
        cs.save(g);
        cs.flush();
        if (opening != null) {
            movement(g, BioMovement.Kind.OPENING, opening, started, null, openingValue, null, "Opening quantity", null);
            BioValuation v = new BioValuation();
            v.setId(JavaUtils.genId());
            v.setOrganisationId(g.getOrganisationId());
            v.setGroupId(g.getId());
            v.setValuedOn(started);
            v.setQuantity(opening);
            v.setPricePerUnit(g.getPricePerUnit());
            v.setCostToSellPercent(g.getCostToSellPercent());
            v.setFairValue(openingValue);
            v.setPreviousValue(BigDecimal.ZERO.setScale(2));
            v.setGainLoss(BigDecimal.ZERO.setScale(2));
            v.setSource("Opening value");
            v.setByMembershipId(CurrentUser.membershipId());
            cs.save(v);
            cs.flush();
        }
        return view(g);
    }

    /** {@code PATCH /biological-groups/{id}}: details; {@code status} CLOSED once its quantity is 0 (409 {@code GROUP_NOT_EMPTY}). */
    @Transactional
    public GroupView updateGroup(UUID id, GroupIn in) {
        BioGroup g = locked(id);
        requireVersion(in == null ? null : in.version(), g.getVersion());
        apply(g, in);
        if (in.status() != null && in.status() != g.getStatus()) {
            if (in.status() == BioGroup.Status.CLOSED && g.getQuantity().signum() != 0) {
                throw new ApiError(HttpStatus.CONFLICT, "The group still holds " + plain(g.getQuantity()) + " " + g.getUnit() + ".", "GROUP_NOT_EMPTY");
            }
            g.setStatus(in.status());
        }
        cs.save(g);
        cs.flush();
        return view(g);
    }

    private void apply(BioGroup g, GroupIn in) {
        if (in.code() != null) {
            String code = text(in.code(), 40);
            if (code == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Give the group a code.", "CODE_REQUIRED");
            Long taken = cs.sql("SELECT count(*) FROM bio_group WHERE upper(code) = upper(:code) AND id <> :id AND deleted_at IS NULL")
                    .param("code", code).param("id", g.getId()).scalar(Long.class);
            if (taken != null && taken > 0) throw new ApiError(HttpStatus.CONFLICT, "Another group has the code " + code + ".", "CODE_TAKEN");
            g.setCode(code);
        }
        if (in.name() != null) {
            String name = text(in.name(), 160);
            if (name == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Name the group.", "NAME_REQUIRED");
            g.setName(name);
        }
        if (in.species() != null) g.setSpecies(text(in.species(), 80));
        if (in.unit() != null) {
            String unit = text(in.unit(), 20);
            if (unit != null) g.setUnit(unit);
        }
        if (in.note() != null) g.setNote(text(in.note(), 1000));
        if (in.branchId() != null) {
            UUID branch = branches.getReachable(in.branchId()).getId();
            if (!branch.equals(g.getBranchId()) && in.locationId() == null) g.setLocationId(null);
            g.setBranchId(branch);
        }
        if (Boolean.TRUE.equals(in.clearLocation())) {
            g.setLocationId(null);
        } else if (in.locationId() != null) {
            UUID branch = cs.sql("SELECT branch_id FROM location WHERE id = :id AND deleted_at IS NULL").param("id", in.locationId()).scalar(UUID.class);
            if (branch == null || !branch.equals(g.getBranchId())) throw new ApiError(HttpStatus.NOT_FOUND, "Location not found", "LOCATION_NOT_FOUND");
            g.setLocationId(in.locationId());
        }
        if (in.sectorCode() != null) {
            String code = in.sectorCode().isBlank() ? null : in.sectorCode().strip().toUpperCase(Locale.ROOT);
            if (code != null) access.requireSector(code);
            g.setSectorCode(code);
        }
    }

    // ---- movements

    /**
     * {@code POST /biological-groups/{id}/movements}: a birth, purchase, death, sale, cull, harvest or transfer out to
     * another group (which receives it as a transfer in, at the source's value per unit). 400 {@code KIND_INVALID},
     * {@code QUANTITY_INVALID}, {@code AMOUNT_INVALID}, {@code DATE_IN_FUTURE}, {@code TRANSFER_TARGET_REQUIRED},
     * {@code UNITS_DIFFER}, {@code TEXT_TOO_LONG}; 404 {@code GROUP_NOT_FOUND}; 409 {@code GROUP_CLOSED},
     * {@code QUANTITY_INSUFFICIENT}.
     */
    @Transactional
    public List<MovementView> move(UUID groupId, MoveIn in) {
        requireFeature();
        BioGroup g = groupEntity(groupId);
        if (in == null || in.kind() == null || !BiologicalRules.RECORDABLE.contains(in.kind())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Record a birth, purchase, death, sale, cull, harvest or transfer out.", "KIND_INVALID");
        }
        BigDecimal quantity = BiologicalRules.quantity(in.quantity());
        LocalDate on = in.movedOn() == null ? today() : notFuture(in.movedOn());
        BigDecimal unitPrice = BiologicalRules.price(in.unitPrice());
        BigDecimal amount = BiologicalRules.money(in.amount());
        if (amount == null && unitPrice != null) amount = BiologicalRules.money(unitPrice.multiply(quantity).setScale(2, java.math.RoundingMode.HALF_UP));
        if (amount == null && BiologicalRules.PRICED.contains(in.kind())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Give the unit price or the amount of a purchase, sale or harvest.", "AMOUNT_REQUIRED");
        }
        String counterparty = text(in.counterparty(), 160);
        String reason = text(in.reason(), 500);
        BioGroup target = null;
        if (in.kind() == BioMovement.Kind.TRANSFER_OUT) {
            if (in.toGroupId() == null || in.toGroupId().equals(g.getId())) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the group it goes to.", "TRANSFER_TARGET_REQUIRED");
            }
            target = groupEntity(in.toGroupId());
        }
        // both groups locked, in a stable order
        List<BioGroup> lock = new ArrayList<>(List.of(g));
        if (target != null) lock.add(target);
        lock.sort(Comparator.comparing(BioGroup::getId));
        for (BioGroup x : lock) {
            cs.getEm().refresh(x, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
            if (x.getStatus() != BioGroup.Status.ACTIVE) throw new ApiError(HttpStatus.CONFLICT, x.getCode() + " is closed.", "GROUP_CLOSED");
        }
        if (target != null && !target.getUnit().equalsIgnoreCase(g.getUnit())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The groups are counted in different units.", "UNITS_DIFFER");
        }
        for (BioGroup x : lock) requireOpenPeriod(x, on);
        if (BiologicalRules.IN.contains(in.kind()) && target == null) BiologicalRules.requireFits(g.getQuantity().add(quantity));
        if (target != null) BiologicalRules.requireFits(target.getQuantity().add(quantity));
        if (BiologicalRules.OUT.contains(in.kind()) && g.getQuantity().compareTo(quantity) < 0) {
            throw new ApiError(HttpStatus.CONFLICT, g.getCode() + " holds only " + plain(g.getQuantity()) + " " + g.getUnit() + ".", "QUANTITY_INSUFFICIENT");
        }
        List<MovementView> out = new ArrayList<>();
        if (target != null) {
            BigDecimal perUnit = BiologicalRules.unitValue(g.getPricePerUnit(), g.getCostToSellPercent());
            if (perUnit == null && g.getQuantity().signum() > 0 && g.getFairValue().signum() > 0) {
                perUnit = g.getFairValue().divide(g.getQuantity(), 2, java.math.RoundingMode.HALF_UP);
            }
            BigDecimal value = perUnit == null ? null : BiologicalRules.money(perUnit.multiply(quantity).setScale(2, java.math.RoundingMode.HALF_UP));
            out.add(movement(g, BioMovement.Kind.TRANSFER_OUT, quantity, on, perUnit, value, target.getCode(), reason, target.getId()));
            out.add(movement(target, BioMovement.Kind.TRANSFER_IN, quantity, on, perUnit, value, g.getCode(), reason, g.getId()));
        } else {
            out.add(movement(g, in.kind(), quantity, on, unitPrice, amount, counterparty, reason, null));
        }
        return out;
    }

    /** {@code GET /biological-groups/{id}/movements}: newest first, within the dates given. */
    public List<MovementView> movements(UUID groupId, LocalDate from, LocalDate to) {
        BioGroup g = groupEntity(groupId);
        return BioMovement.query(cs.getEm()).where(BioMovement._groupId, g.getId()).andWhereIsNull(BioMovement._deletedAt).orderByDesc(BioMovement._movedOn)
                .list().stream().filter(m -> (from == null || !m.getMovedOn().isBefore(from)) && (to == null || !m.getMovedOn().isAfter(to)))
                .sorted(Comparator.comparing(BioMovement::getMovedOn).thenComparing(BioMovement::getCreatedAt).reversed()).map(BiologicalService::view)
                .toList();
    }

    private MovementView movement(BioGroup g, BioMovement.Kind kind, BigDecimal quantity, LocalDate on, BigDecimal unitPrice, BigDecimal amount,
                                  String counterparty, String reason, UUID counterpart) {
        BigDecimal signed = BiologicalRules.signed(kind, quantity);
        if (kind != BioMovement.Kind.OPENING) g.setQuantity(g.getQuantity().add(signed));
        BioMovement m = new BioMovement();
        m.setId(JavaUtils.genId());
        m.setOrganisationId(g.getOrganisationId());
        m.setGroupId(g.getId());
        m.setKind(kind);
        m.setQuantity(signed);
        m.setMovedOn(on);
        m.setUnitPrice(unitPrice);
        m.setAmount(amount);
        m.setCounterparty(counterparty);
        m.setReason(reason);
        m.setCounterpartGroupId(counterpart);
        m.setQuantityAfter(g.getQuantity());
        m.setByMembershipId(CurrentUser.membershipId());
        cs.save(m);
        cs.save(g);
        cs.flush();
        // what was bought or sold goes to the books (transfers stay inside, openings are opening balances)
        if (amount != null && amount.signum() > 0 && EnumSet.of(BioMovement.Kind.PURCHASE, BioMovement.Kind.SALE, BioMovement.Kind.CULL,
                BioMovement.Kind.HARVEST).contains(kind)) {
            BiologicalValueListener.Moved event = new BiologicalValueListener.Moved(g.getOrganisationId(), g.getId(), g.getCode(), g.getBranchId(),
                    m.getId(), kind.name(), on, amount, BiologicalRules.IN.contains(kind));
            for (BiologicalValueListener l : listeners) l.moved(event);
        }
        return view(m);
    }

    // ---- counts

    /**
     * {@code POST /biological-groups/{id}/counts}: a count against the quantity held; a difference is a COUNT_ADJUST
     * movement. 400 {@code QUANTITY_INVALID}, {@code DATE_IN_FUTURE}, {@code TEXT_TOO_LONG}; 409 {@code GROUP_CLOSED}.
     */
    @Transactional
    public CountView count(UUID groupId, CountIn in) {
        requireFeature();
        BioGroup g = locked(groupId);
        if (g.getStatus() != BioGroup.Status.ACTIVE) throw new ApiError(HttpStatus.CONFLICT, g.getCode() + " is closed.", "GROUP_CLOSED");
        BigDecimal counted = BiologicalRules.counted(in == null ? null : in.counted());
        LocalDate on = in.countedOn() == null ? today() : notFuture(in.countedOn());
        LocalDate lastMove = lastMovement(g);
        if (lastMove != null && on.isBefore(lastMove)) {
            throw new ApiError(HttpStatus.CONFLICT, "The group moved on " + lastMove + ": count it on that day or later.", "MOVEMENTS_AFTER_DATE");
        }
        requireOpenPeriod(g, on);
        String note = text(in.note(), 1000);
        BioCount c = new BioCount();
        c.setId(JavaUtils.genId());
        c.setOrganisationId(g.getOrganisationId());
        c.setGroupId(g.getId());
        c.setCountedOn(on);
        c.setExpected(g.getQuantity());
        c.setCounted(counted);
        c.setNote(note);
        c.setByMembershipId(CurrentUser.membershipId());
        BigDecimal diff = counted.subtract(g.getQuantity());
        if (diff.signum() != 0) {
            MovementView m = movement(g, BioMovement.Kind.COUNT_ADJUST, diff, on, null, null, null, note == null ? "Count" : "Count: " + note, null);
            c.setMovementId(m.id());
        }
        cs.save(c);
        cs.flush();
        return view(c);
    }

    public List<CountView> counts(UUID groupId) {
        BioGroup g = groupEntity(groupId);
        return BioCount.query(cs.getEm()).where(BioCount._groupId, g.getId()).andWhereIsNull(BioCount._deletedAt).orderByDesc(BioCount._countedOn).list()
                .stream().map(BiologicalService::view).toList();
    }

    // ---- valuations

    /**
     * {@code POST /biological-groups/{id}/valuations}: the group at fair value less costs to sell on a date (not before
     * the last valuation); the gain or loss since then goes to the books. 400 {@code AMOUNT_INVALID},
     * {@code PERCENT_INVALID}, {@code DATE_IN_FUTURE}, {@code TEXT_TOO_LONG}; 409 {@code VALUATION_BEFORE_LAST}.
     */
    @Transactional
    public ValuationView value(UUID groupId, ValueIn in) {
        requireFeature();
        BioGroup g = locked(groupId);
        BigDecimal price = BiologicalRules.price(in == null ? null : in.pricePerUnit());
        if (price == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Give the price per " + g.getUnit() + ".", "AMOUNT_INVALID");
        BigDecimal pct = BiologicalRules.percent(in.costToSellPercent());
        LocalDate on = in.valuedOn() == null ? today() : notFuture(in.valuedOn());
        if (g.getValuedOn() != null && on.isBefore(g.getValuedOn())) {
            throw new ApiError(HttpStatus.CONFLICT, "The group was last valued on " + g.getValuedOn() + ".", "VALUATION_BEFORE_LAST");
        }
        LocalDate lastMove = lastMovement(g);
        if (lastMove != null && on.isBefore(lastMove)) {
            throw new ApiError(HttpStatus.CONFLICT, "The group moved on " + lastMove + ": value it on that day or later.", "MOVEMENTS_AFTER_DATE");
        }
        String source = text(in.source(), 160);
        String note = text(in.note(), 1000);
        // what came in at a price, and what left at a value, since the last valuation: dated after it, or on its day but
        // recorded after it
        LocalDate since = g.getValuedOn();
        OffsetDateTime mark = lastValuationMark(g);
        BigDecimal cameIn = BigDecimal.ZERO;
        BigDecimal wentOut = BigDecimal.ZERO;
        for (BioMovement m : BioMovement.query(cs.getEm()).where(BioMovement._groupId, g.getId()).andWhereIsNull(BioMovement._deletedAt).list()) {
            if (m.getAmount() == null || m.getKind() == BioMovement.Kind.OPENING) continue;
            boolean after = since == null || m.getMovedOn().isAfter(since)
                    || m.getMovedOn().equals(since) && mark != null && m.getCreatedAt() != null && m.getCreatedAt().isAfter(mark);
            if (!after || m.getMovedOn().isAfter(on)) continue;
            if (BiologicalRules.IN.contains(m.getKind())) cameIn = cameIn.add(m.getAmount());
            else if (BiologicalRules.OUT.contains(m.getKind())) wentOut = wentOut.add(m.getAmount());
        }
        BigDecimal fair = BiologicalRules.fairValue(g.getQuantity(), price, pct);
        BigDecimal previous = g.getFairValue();
        BigDecimal gain = BiologicalRules.gainLoss(fair, previous, cameIn, wentOut);
        BioValuation v = new BioValuation();
        v.setId(JavaUtils.genId());
        v.setOrganisationId(g.getOrganisationId());
        v.setGroupId(g.getId());
        v.setValuedOn(on);
        v.setQuantity(g.getQuantity());
        v.setPricePerUnit(price);
        v.setCostToSellPercent(pct);
        v.setFairValue(fair);
        v.setPreviousValue(previous);
        v.setGainLoss(gain);
        v.setSource(source);
        v.setNote(note);
        v.setByMembershipId(CurrentUser.membershipId());
        cs.save(v);
        g.setPricePerUnit(price);
        g.setCostToSellPercent(pct);
        g.setFairValue(fair);
        g.setValuedOn(on);
        cs.save(g);
        cs.flush();
        BiologicalValueListener.Valued event = new BiologicalValueListener.Valued(g.getOrganisationId(), g.getId(), g.getCode(), g.getBranchId(), v.getId(),
                on, fair, previous, gain);
        for (BiologicalValueListener l : listeners) l.valued(event);
        return view(v);
    }

    public List<ValuationView> valuations(UUID groupId) {
        BioGroup g = groupEntity(groupId);
        return BioValuation.query(cs.getEm()).where(BioValuation._groupId, g.getId()).andWhereIsNull(BioValuation._deletedAt)
                .orderByDesc(BioValuation._valuedOn).list().stream().map(BiologicalService::view).toList();
    }

    // ---- the period

    /**
     * {@code GET /biological-groups/summary?from=&to=}: for each group in reach, the quantity at the start, what each
     * kind of movement did in the period, the quantity at the end; the value at the start and the end (the last
     * valuations on or before), and the gain or loss of the valuations in the period. 400 {@code PERIOD_INVALID}.
     */
    public List<Summary> summary(LocalDate from, LocalDate to, UUID branchId, String sector) {
        requireFeature();
        LocalDate end = to == null ? today() : to;
        LocalDate start = from == null ? end.withDayOfYear(1) : from;
        if (start.isAfter(end)) throw new ApiError(HttpStatus.BAD_REQUEST, "The period starts after it ends.", "PERIOD_INVALID");
        List<Summary> out = new ArrayList<>();
        for (GroupView g : groups(null, null, branchId, sector)) {
            List<BioMovement> moves = BioMovement.query(cs.getEm()).where(BioMovement._groupId, g.id()).andWhereIsNull(BioMovement._deletedAt).list();
            BigDecimal opening = BigDecimal.ZERO;
            BigDecimal closing = BigDecimal.ZERO;
            Map<BioMovement.Kind, BigDecimal> moved = new EnumMap<>(BioMovement.Kind.class);
            for (BioMovement m : moves) {
                if (m.getMovedOn().isBefore(start)) opening = opening.add(m.getQuantity());
                if (!m.getMovedOn().isAfter(end)) closing = closing.add(m.getQuantity());
                if (!m.getMovedOn().isBefore(start) && !m.getMovedOn().isAfter(end)) moved.merge(m.getKind(), m.getQuantity(), BigDecimal::add);
            }
            List<BioValuation> vals = BioValuation.query(cs.getEm()).where(BioValuation._groupId, g.id()).andWhereIsNull(BioValuation._deletedAt).list();
            BigDecimal openingValue = lastValue(vals, start.minusDays(1));
            BigDecimal closingValue = lastValue(vals, end);
            BigDecimal gain = vals.stream().filter(v -> !v.getValuedOn().isBefore(start) && !v.getValuedOn().isAfter(end)).map(BioValuation::getGainLoss)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            out.add(new Summary(g.id(), g.code(), g.name(), g.unit(), opening, moved, closing, openingValue, closingValue, gain));
        }
        return out;
    }

    /** 409 {@code PERIOD_VALUED} for a date before the group's last valuation, {@code DATE_BEFORE_START} before it began. */
    private static void requireOpenPeriod(BioGroup g, LocalDate on) {
        if (on.isBefore(g.getStartedOn())) {
            throw new ApiError(HttpStatus.CONFLICT, g.getCode() + " began on " + g.getStartedOn() + ".", "DATE_BEFORE_START");
        }
        if (g.getValuedOn() != null && on.isBefore(g.getValuedOn())) {
            throw new ApiError(HttpStatus.CONFLICT, g.getCode() + " was valued on " + g.getValuedOn() + ": record what happened on that day or later.",
                    "PERIOD_VALUED");
        }
    }

    private LocalDate lastMovement(BioGroup g) {
        return BioMovement.query(cs.getEm()).where(BioMovement._groupId, g.getId()).andWhereIsNull(BioMovement._deletedAt).list().stream()
                .map(BioMovement::getMovedOn).max(Comparator.naturalOrder()).orElse(null);
    }

    /** When the last valuation was recorded: movements on its day recorded after it belong to the next one. */
    private OffsetDateTime lastValuationMark(BioGroup g) {
        return BioValuation.query(cs.getEm()).where(BioValuation._groupId, g.getId()).andWhereIsNull(BioValuation._deletedAt).list().stream()
                .map(BioValuation::getCreatedAt).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(g.getCreatedAt());
    }

    private static BigDecimal lastValue(List<BioValuation> vals, LocalDate on) {
        return vals.stream().filter(v -> !v.getValuedOn().isAfter(on))
                .max(Comparator.comparing(BioValuation::getValuedOn).thenComparing(BioValuation::getCreatedAt)).map(BioValuation::getFairValue).orElse(null);
    }

    /** 404 {@code FEATURE_NOT_ENABLED} unless the organisation's sectors include BIOLOGICAL_ASSETS (rows already made stay readable). */
    private void requireFeature() {
        if (!features.enabled("BIOLOGICAL_ASSETS")) {
            throw new ApiError(HttpStatus.NOT_FOUND, "This is not part of this organisation's sectors (Biological assets).", "FEATURE_NOT_ENABLED");
        }
    }

    // ---- helpers

    private BioGroup groupEntity(UUID id) {
        BioGroup g = id == null ? null : BioGroup.query(cs.getEm()).where(BioGroup._id, id).andWhereIsNull(BioGroup._deletedAt).execute();
        if (g == null || !inReach(g)) throw new ApiError(HttpStatus.NOT_FOUND, "Group not found", "GROUP_NOT_FOUND");
        return g;
    }

    private BioGroup locked(UUID id) {
        BioGroup g = groupEntity(id);
        cs.getEm().refresh(g, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        return g;
    }

    private boolean inReach(BioGroup g) {
        BranchScope b = access.scope();
        if (!b.all() && !branches.reachableIds(b).contains(g.getBranchId())) return false;
        return g.getSectorCode() == null || access.sectorScope().reaches(g.getSectorCode());
    }

    private String scope(UUID branchId, String sectorIn, Map<String, Object> p) {
        List<String> w = new ArrayList<>();
        BranchScope reach = access.scope();
        if (!reach.all()) {
            List<UUID> ids = branches.reachableIds(reach);
            p.put("reach", ids.isEmpty() ? List.of(new UUID(0, 0)) : ids);
            w.add("g.branch_id IN (:reach)");
        }
        if (branchId != null) {
            p.put("branchPath", branches.getReachable(branchId).getPath());
            p.put("scopeOrg", CurrentUser.organisationId());
            w.add("g.branch_id IN (SELECT x.id FROM branch x WHERE x.organisation_id = :scopeOrg AND x.path <@ CAST(:branchPath AS ltree))");
        }
        String sector = sectorIn == null || sectorIn.isBlank() ? null : sectorIn.strip().toUpperCase(Locale.ROOT);
        SectorScope sectors = access.sectorScope();
        if (sector != null) {
            access.requireSector(sector);
            p.put("sector", sector);
            w.add("(g.sector_code IS NULL OR g.sector_code = :sector)");
        } else if (!sectors.all()) {
            List<String> codes = sectors.filter(sectors.codes());
            p.put("sectors", codes.isEmpty() ? List.of("") : codes);
            w.add("(g.sector_code IS NULL OR g.sector_code IN (:sectors))");
        }
        return w.isEmpty() ? "true" : String.join(" AND ", w);
    }

    private static LocalDate today() {
        return AppTime.now().atZoneSameInstant(ZONE).toLocalDate();
    }

    private static LocalDate notFuture(LocalDate d) {
        if (d.isAfter(today())) throw new ApiError(HttpStatus.BAD_REQUEST, "The date cannot be in the future.", "DATE_IN_FUTURE");
        return d;
    }

    private static void requireVersion(Long given, long current) {
        if (given == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Send the version you read.", "VERSION_REQUIRED");
        if (given != current) throw new ApiError(HttpStatus.CONFLICT, "This was changed by someone else. Reload it and try again.", "VERSION_CONFLICT");
    }

    private static String text(String s, int max) {
        String t = JavaUtils.trimToNull(s);
        if (t != null && t.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", "TEXT_TOO_LONG");
        return t;
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    private static GroupView view(BioGroup g) {
        return new GroupView(g.getId(), g.getCode(), g.getName(), g.getKind(), g.getSpecies(), g.getUnit(), g.getBranchId(), g.getLocationId(),
                g.getSectorCode(), g.getQuantity(), g.getPricePerUnit(), g.getCostToSellPercent(), g.getFairValue(), g.getValuedOn(), g.getStartedOn(),
                g.getStatus(), g.getNote(), g.getVersion());
    }

    private static MovementView view(BioMovement m) {
        return new MovementView(m.getId(), m.getGroupId(), m.getKind(), m.getQuantity(), m.getMovedOn(), m.getUnitPrice(), m.getAmount(),
                m.getCounterparty(), m.getReason(), m.getCounterpartGroupId(), m.getQuantityAfter(), m.getByMembershipId(), m.getCreatedAt());
    }

    private static CountView view(BioCount c) {
        return new CountView(c.getId(), c.getGroupId(), c.getCountedOn(), c.getExpected(), c.getCounted(), c.getCounted().subtract(c.getExpected()),
                c.getMovementId(), c.getNote(), c.getByMembershipId());
    }

    private static ValuationView view(BioValuation v) {
        return new ValuationView(v.getId(), v.getGroupId(), v.getValuedOn(), v.getQuantity(), v.getPricePerUnit(), v.getCostToSellPercent(),
                v.getFairValue(), v.getPreviousValue(), v.getGainLoss(), v.getSource(), v.getNote(), v.getByMembershipId());
    }
}
