package com.pointregister.movement.domain;

import com.pointregister.exception.ApiError;
import com.pointregister.movement.domain.Movement.Status;
import com.pointregister.movement.domain.Movement.Type;
import com.pointregister.movement.domain.MovementRules.Action;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MovementRulesTest {

    @Test
    void theHappyPathOfEachType() {
        for (Type type : java.util.EnumSet.complementOf(java.util.EnumSet.of(Type.ORG_TRANSFER))) {
            assertThat(MovementRules.allowed(Action.APPROVE, type, Status.REQUESTED)).isTrue();
            assertThat(MovementRules.allowed(Action.DISPATCH, type, Status.APPROVED)).isTrue();
            assertThat(MovementRules.allowed(Action.CANCEL, type, Status.REQUESTED)).isTrue();
            assertThat(MovementRules.allowed(Action.CANCEL, type, Status.APPROVED)).isTrue();
        }
        assertThat(MovementRules.dispatched(Type.THIRD_PARTY)).isEqualTo(Status.WITH_THIRD_PARTY);
        assertThat(MovementRules.dispatched(Type.BRANCH_TO_BRANCH)).isEqualTo(Status.IN_TRANSIT);
        assertThat(MovementRules.dispatched(Type.WITHIN_BRANCH)).isEqualTo(Status.IN_TRANSIT);
        assertThat(MovementRules.dispatched(Type.DISPOSAL)).isEqualTo(Status.IN_TRANSIT);
        assertThat(MovementRules.allowed(Action.RECEIVE, Type.BRANCH_TO_BRANCH, Status.IN_TRANSIT)).isTrue();
        assertThat(MovementRules.allowed(Action.RECEIVE, Type.THIRD_PARTY, Status.WITH_THIRD_PARTY)).isTrue();
    }

    @Test
    void nothingIsReceivedBackFromADisposalWhichCompletesInstead() {
        assertThat(MovementRules.allowed(Action.RECEIVE, Type.DISPOSAL, Status.IN_TRANSIT)).isFalse();
        assertThat(MovementRules.allowed(Action.REPORT_DIFFERENCE, Type.DISPOSAL, Status.IN_TRANSIT)).isFalse();
        assertThat(MovementRules.allowed(Action.COMPLETE, Type.DISPOSAL, Status.IN_TRANSIT)).isTrue();
        // a move in transit completes by being received, not by a button
        assertThat(MovementRules.allowed(Action.COMPLETE, Type.BRANCH_TO_BRANCH, Status.IN_TRANSIT)).isFalse();
        assertThat(MovementRules.allowed(Action.COMPLETE, Type.BRANCH_TO_BRANCH, Status.RECEIVED)).isTrue();
    }

    @Test
    void onceOnItsWayAMovementCannotBeCancelledOrApprovedAgain() {
        for (Status s : List.of(Status.IN_TRANSIT, Status.WITH_THIRD_PARTY, Status.RECEIVED, Status.COMPLETED, Status.CANCELLED)) {
            assertThat(MovementRules.allowed(Action.CANCEL, Type.BRANCH_TO_BRANCH, s)).isFalse();
            assertThat(MovementRules.allowed(Action.APPROVE, Type.BRANCH_TO_BRANCH, s)).isFalse();
            assertThat(MovementRules.allowed(Action.DISPATCH, Type.BRANCH_TO_BRANCH, s)).isFalse();
        }
        assertThat(MovementRules.allowed(Action.DISPATCH, Type.BRANCH_TO_BRANCH, Status.REQUESTED)).isFalse();
        assertThatThrownBy(() -> MovementRules.check(Action.CANCEL, Type.THIRD_PARTY, Status.WITH_THIRD_PARTY))
                .isInstanceOf(ApiError.class)
                .hasMessageContaining("with third party")
                .extracting(e -> ((ApiError) e).getDetails()).isEqualTo("MOVEMENT_STATUS");
    }

    @Test
    void onlyAThirdPartyIsRecalled() {
        assertThat(MovementRules.allowed(Action.RECALL, Type.THIRD_PARTY, Status.WITH_THIRD_PARTY)).isTrue();
        assertThat(MovementRules.allowed(Action.RECALL, Type.BRANCH_TO_BRANCH, Status.IN_TRANSIT)).isFalse();
        assertThat(MovementRules.allowed(Action.EXTEND, Type.THIRD_PARTY, Status.WITH_THIRD_PARTY)).isTrue();
        assertThat(MovementRules.allowed(Action.EXTEND, Type.BRANCH_TO_BRANCH, Status.COMPLETED)).isFalse();
    }

    @Test
    void receiptCompletesOnlyWhenNothingIsOnTheWayAndNothingIsUnresolved() {
        MovementItem received = item(MovementItem.Status.RECEIVED, null, null);
        MovementItem onTheWay = item(MovementItem.Status.DISPATCHED, null, null);
        MovementItem short_ = item(MovementItem.Status.SHORT, MovementItem.Difference.SHORT, null);
        MovementItem found = item(MovementItem.Status.SHORT, MovementItem.Difference.SHORT, MovementItem.Resolution.FOUND);
        MovementItem damaged = item(MovementItem.Status.RECEIVED, MovementItem.Difference.DAMAGED, null);

        assertThat(MovementRules.afterReceipt(Status.IN_TRANSIT, List.of(received, onTheWay))).isEqualTo(Status.IN_TRANSIT);
        assertThat(MovementRules.afterReceipt(Status.IN_TRANSIT, List.of(received))).isEqualTo(Status.COMPLETED);
        assertThat(MovementRules.afterReceipt(Status.IN_TRANSIT, List.of(received, short_))).isEqualTo(Status.RECEIVED);
        assertThat(MovementRules.afterReceipt(Status.WITH_THIRD_PARTY, List.of(damaged))).isEqualTo(Status.RECEIVED);
        assertThat(MovementRules.afterReceipt(Status.RECEIVED, List.of(received, found))).isEqualTo(Status.COMPLETED);
    }

    @Test
    void overdueIsPastTheExpectedDateWhileAway() {
        LocalDate today = LocalDate.of(2026, 11, 30);
        assertThat(MovementRules.overdue(Status.IN_TRANSIT, today.minusDays(1), today)).isTrue();
        assertThat(MovementRules.overdue(Status.WITH_THIRD_PARTY, today.minusDays(1), today)).isTrue();
        // due today is not yet overdue
        assertThat(MovementRules.overdue(Status.IN_TRANSIT, today, today)).isFalse();
        assertThat(MovementRules.overdue(Status.IN_TRANSIT, null, today)).isFalse();
        assertThat(MovementRules.overdue(Status.APPROVED, today.minusDays(5), today)).isFalse();
        assertThat(MovementRules.overdue(Status.RECEIVED, today.minusDays(5), today)).isFalse();
    }

    @Test
    void ageBandsAndDaysAway() {
        assertThat(MovementRules.ageBand(0)).isEqualTo("0-2");
        assertThat(MovementRules.ageBand(2)).isEqualTo("0-2");
        assertThat(MovementRules.ageBand(3)).isEqualTo("3-7");
        assertThat(MovementRules.ageBand(7)).isEqualTo("3-7");
        assertThat(MovementRules.ageBand(8)).isEqualTo("8-30");
        assertThat(MovementRules.ageBand(30)).isEqualTo("8-30");
        assertThat(MovementRules.ageBand(31)).isEqualTo("31+");
        OffsetDateTime out = OffsetDateTime.of(2026, 11, 1, 23, 0, 0, 0, ZoneOffset.UTC);
        assertThat(MovementRules.daysAway(out, out.plusHours(2))).isEqualTo(1);
        assertThat(MovementRules.daysAway(out, out)).isZero();
        assertThat(MovementRules.daysAway(null, out)).isZero();
    }

    @Test
    void numbersAreYearAndFiveDigitCounter() {
        assertThat(MovementRules.number(2026, 42)).isEqualTo("MV-2026-00042");
        assertThat(MovementRules.number(2026, 123456)).isEqualTo("MV-2026-123456");
        assertThat(MovementRules.counterName(2027)).isEqualTo("movement-2027");
        assertThatThrownBy(() -> MovementRules.number(2026, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theExpectedDateComesFromTheRouteUnlessGiven() {
        LocalDate out = LocalDate.of(2026, 11, 30);
        assertThat(MovementRules.expectedOn(null, out, 3)).isEqualTo(LocalDate.of(2026, 12, 3));
        assertThat(MovementRules.expectedOn(LocalDate.of(2026, 12, 20), out, 3)).isEqualTo(LocalDate.of(2026, 12, 20));
    }

    @Test
    void anExtensionMovesTheDateLaterAndNotIntoThePast() {
        LocalDate today = LocalDate.of(2026, 11, 30);
        MovementRules.checkExtension(today.minusDays(2), today, today);
        MovementRules.checkExtension(null, today.plusDays(1), today);
        assertCode(() -> MovementRules.checkExtension(today.plusDays(5), today.plusDays(5), today), "DATE_INVALID");
        assertCode(() -> MovementRules.checkExtension(today.minusDays(5), today.minusDays(1), today), "DATE_INVALID");
        assertCode(() -> MovementRules.checkExtension(today, null, today), "DATE_REQUIRED");
    }

    @Test
    void resolutionsFitTheirDifference() {
        MovementRules.checkResolution(MovementItem.Difference.SHORT, MovementItem.Resolution.FOUND);
        MovementRules.checkResolution(MovementItem.Difference.SHORT, MovementItem.Resolution.WRITTEN_OFF);
        MovementRules.checkResolution(MovementItem.Difference.DAMAGED, MovementItem.Resolution.REPAIRED);
        MovementRules.checkResolution(MovementItem.Difference.DAMAGED, MovementItem.Resolution.CLAIMED);
        assertCode(() -> MovementRules.checkResolution(MovementItem.Difference.SHORT, MovementItem.Resolution.REPAIRED), "RESOLUTION_INVALID");
        assertCode(() -> MovementRules.checkResolution(MovementItem.Difference.DAMAGED, MovementItem.Resolution.FOUND), "RESOLUTION_INVALID");
        assertCode(() -> MovementRules.checkResolution(MovementItem.Difference.DAMAGED, null), "RESOLUTION_REQUIRED");
    }

    private static MovementItem item(MovementItem.Status status, MovementItem.Difference difference, MovementItem.Resolution resolution) {
        MovementItem i = new MovementItem();
        i.setStatus(status);
        i.setDifference(difference);
        i.setResolution(resolution);
        return i;
    }

    @Test
    void aTransfersHandOverIsDrivenByTheTransfer() {
        // the transfer opens it dispatched and settles it: on the movement itself only the date changes
        for (Action action : Action.values()) {
            for (Status status : Status.values()) {
                assertThat(MovementRules.allowed(action, Type.ORG_TRANSFER, status))
                        .as(action + " in " + status)
                        .isEqualTo(action == Action.EXTEND && (status == Status.APPROVED || status == Status.IN_TRANSIT
                                || status == Status.WITH_THIRD_PARTY));
            }
        }
        assertCode(() -> MovementRules.check(Action.RECEIVE, Type.ORG_TRANSFER, Status.IN_TRANSIT), "MOVEMENT_STATUS");
        assertThat(MovementRules.returnsHome(Type.ORG_TRANSFER)).isTrue();
        assertThat(MovementRules.returnsHome(Type.THIRD_PARTY)).isTrue();
        assertThat(MovementRules.returnsHome(Type.BRANCH_TO_BRANCH)).isFalse();
        assertThat(MovementRules.dispatched(Type.ORG_TRANSFER)).isEqualTo(Status.IN_TRANSIT);
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class)
                .extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
