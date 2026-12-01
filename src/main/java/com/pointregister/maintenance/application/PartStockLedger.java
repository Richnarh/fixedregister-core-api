package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.maintenance.domain.PartMovement;
import com.pointregister.maintenance.domain.PartStock;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import com.pointregister.utils.RequestContext;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The one writer of spare-part stock: each change is a part_movement row (append-only) and the store's part_stock row,
 * changed together in the caller's transaction with that row locked (SELECT ... FOR UPDATE), so two issues at once
 * can never take the stock below zero, and the moving average stays right ({@link StockRules}).
 */
@Component
class PartStockLedger {
    private final CrudService cs;

    PartStockLedger(CrudService cs) {
        this.cs = cs;
    }

    /** One movement: what moved, at what unit cost, and what it is worth (signed: negative when stock left). */
    record Moved(PartMovement movement, BigDecimal unitCost, BigDecimal value, StockRules.Level after) {
    }

    /** What else a movement records. */
    record Context(UUID workOrderId, UUID counterpartStoreId, UUID transferRef, String reference, String reason) {
        static final Context NONE = new Context(null, null, null, null, null);
    }

    /** The store's stock of the part, its row locked for this transaction (made empty when there is none yet). */
    @Transactional(propagation = Propagation.MANDATORY)
    PartStock lock(UUID partId, UUID storeId) {
        cs.sql("""
                        INSERT INTO part_stock (id, organisation_id, part_id, store_id, quantity, avg_cost, created_at, created_by)
                        VALUES (:id, :org, :part, :store, 0, 0, now(), :by)
                        ON CONFLICT (organisation_id, part_id, store_id) DO NOTHING""")
                .param("id", JavaUtils.genId()).param("org", CurrentUser.organisationId()).param("part", partId).param("store", storeId)
                .param("by", com.pointregister.config.Auditor.current())
                .update();
        UUID id = cs.sql("SELECT id FROM part_stock WHERE organisation_id = :org AND part_id = :part AND store_id = :store FOR UPDATE")
                .param("org", CurrentUser.organisationId()).param("part", partId).param("store", storeId).scalar(UUID.class);
        PartStock s = cs.getEm().find(PartStock.class, id);
        cs.getEm().refresh(s, LockModeType.PESSIMISTIC_WRITE);
        return s;
    }

    /** Stock arrives: a receipt, a return or a transfer in, at {@code unitCost}; the average moves. */
    @Transactional(propagation = Propagation.MANDATORY)
    Moved in(UUID partId, UUID storeId, PartMovement.Type type, BigDecimal quantity, BigDecimal unitCost, Context ctx) {
        PartStock s = lock(partId, storeId);
        StockRules.Level after = StockRules.receive(level(s), quantity, unitCost);
        save(s, after);
        PartMovement m = movement(partId, storeId, type, quantity, unitCost, ctx);
        return new Moved(m, unitCost, StockRules.value(quantity, unitCost), after);
    }

    /**
     * Stock leaves: an issue, an adjustment down or a transfer out, at the average cost (409
     * {@code STOCK_INSUFFICIENT} when the store does not hold that much). A store going below its minimum alerts its
     * managers.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Moved out(UUID partId, UUID storeId, PartMovement.Type type, BigDecimal quantity, Context ctx, Alert alert) {
        PartStock s = lock(partId, storeId);
        StockRules.Level before = level(s);
        StockRules.Level after = StockRules.take(before, quantity);
        save(s, after);
        PartMovement m = movement(partId, storeId, type, quantity.negate(), before.avgCost(), ctx);
        boolean crossed = !StockRules.belowMinimum(before.quantity(), s.getMinLevel()) && StockRules.belowMinimum(after.quantity(), s.getMinLevel());
        if (crossed && alert != null) alert.below(s);
        return new Moved(m, before.avgCost(), StockRules.value(quantity, before.avgCost()).negate(), after);
    }

    /** Told when a store's stock of a part falls below its minimum. */
    interface Alert {
        void below(PartStock stock);
    }

    private static StockRules.Level level(PartStock s) {
        return new StockRules.Level(s.getQuantity(), s.getAvgCost());
    }

    private void save(PartStock s, StockRules.Level after) {
        s.setQuantity(after.quantity());
        s.setAvgCost(after.avgCost());
        cs.save(s);
    }

    private PartMovement movement(UUID partId, UUID storeId, PartMovement.Type type, BigDecimal signed, BigDecimal unitCost, Context ctx) {
        PartMovement m = new PartMovement();
        m.setId(JavaUtils.genId());
        m.setOrganisationId(CurrentUser.organisationId());
        m.setPartId(partId);
        m.setStoreId(storeId);
        m.setType(type);
        m.setQuantity(signed);
        m.setUnitCost(unitCost);
        m.setWorkOrderId(ctx.workOrderId());
        m.setCounterpartStoreId(ctx.counterpartStoreId());
        m.setTransferRef(ctx.transferRef());
        m.setReference(ctx.reference());
        m.setReason(ctx.reason());
        m.setAt(AppTime.now());
        m.setByMembershipId(RequestContext.find().map(RequestContext::membershipId).orElse(null));
        cs.save(m);
        cs.flush();
        return m;
    }

    static ApiError partNotFound() {
        return new ApiError(org.springframework.http.HttpStatus.NOT_FOUND, "Part not found", "PART_NOT_FOUND");
    }
}
