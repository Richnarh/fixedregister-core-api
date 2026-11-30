package com.pointregister.movement.application;

import com.pointregister.movement.domain.Movement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The movement list's filter; every part optional, all parts together. Without statuses, completed and cancelled
 * movements are left out unless {@code includeClosed}. {@code branchId} takes the branch and everything below it,
 * as origin or destination, or one of them with {@code direction}. {@code sector} (a sector code) keeps the movements
 * carrying at least one asset of that sector (the sector switcher).
 */
public record MovementFilter(List<Movement.Type> types, List<Movement.Status> statuses, Boolean includeClosed, UUID branchId,
                             Direction direction, UUID thirdPartyId, Boolean overdue, Boolean withExceptions,
                             LocalDate requestedFrom, LocalDate requestedTo, BigDecimal valueMin, BigDecimal valueMax,
                             UUID categoryId, String q, String sector) {

    /** The filter without a sector (every sector in reach). */
    public MovementFilter(List<Movement.Type> types, List<Movement.Status> statuses, Boolean includeClosed, UUID branchId,
                          Direction direction, UUID thirdPartyId, Boolean overdue, Boolean withExceptions,
                          LocalDate requestedFrom, LocalDate requestedTo, BigDecimal valueMin, BigDecimal valueMax,
                          UUID categoryId, String q) {
        this(types, statuses, includeClosed, branchId, direction, thirdPartyId, overdue, withExceptions, requestedFrom, requestedTo,
                valueMin, valueMax, categoryId, q, null);
    }

    /** INCOMING: to the branch (or below it); OUTGOING: from it. */
    public enum Direction { INCOMING, OUTGOING }

    public static MovementFilter none() {
        return new MovementFilter(null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }
}
