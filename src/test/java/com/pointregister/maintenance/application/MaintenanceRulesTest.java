package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.maintenance.domain.MaintenancePlan.Basis;
import com.pointregister.maintenance.domain.MaintenancePlan.CalendarUnit;
import com.pointregister.maintenance.domain.MaintenancePlan.Rule;
import com.pointregister.maintenance.domain.WorkOrder.Priority;
import com.pointregister.maintenance.domain.WorkOrder.Status;
import com.pointregister.maintenance.domain.WorkOrder.Type;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Maintenance rules: the lifecycle, due points, blackout dates, targets, meters and costs. No Spring, no database. */
class MaintenanceRulesTest {
    private static final LocalDate MAR_1 = LocalDate.parse("2026-03-01");

    @Test
    void theLifecycleFollowsTheTable() {
        MaintenanceRules.requireMove(Status.OPEN, Status.PENDING_APPROVAL);
        MaintenanceRules.requireMove(Status.PENDING_APPROVAL, Status.ASSIGNED);
        MaintenanceRules.requireMove(Status.ASSIGNED, Status.IN_PROGRESS);
        MaintenanceRules.requireMove(Status.IN_PROGRESS, Status.ON_HOLD);
        MaintenanceRules.requireMove(Status.ON_HOLD, Status.IN_PROGRESS);
        MaintenanceRules.requireMove(Status.IN_PROGRESS, Status.COMPLETED);
        MaintenanceRules.requireMove(Status.COMPLETED, Status.CLOSED);
        MaintenanceRules.requireMove(Status.COMPLETED, Status.IN_PROGRESS);
        assertThat(code(() -> MaintenanceRules.requireMove(Status.OPEN, Status.IN_PROGRESS))).isEqualTo("WORK_ORDER_WRONG_STATUS");
        assertThat(code(() -> MaintenanceRules.requireMove(Status.IN_PROGRESS, Status.CANCELLED))).isEqualTo("WORK_ORDER_WRONG_STATUS");
        assertThat(code(() -> MaintenanceRules.requireMove(Status.ON_HOLD, Status.COMPLETED))).isEqualTo("WORK_ORDER_WRONG_STATUS");
        for (Status s : EnumSet.of(Status.CLOSED, Status.CANCELLED, Status.REJECTED)) {
            assertThat(MaintenanceRules.NEXT.get(s)).as(s.name()).isEmpty();
            assertThat(MaintenanceRules.OPEN).doesNotContain(s);
        }
        assertThat(MaintenanceRules.NEXT.keySet()).containsExactlyInAnyOrder(Status.values());
        assertThat(MaintenanceRules.OPEN).doesNotContain(Status.COMPLETED);
    }

    @Test
    void finishedWorkHasItsOwnEvent() {
        assertThat(MaintenanceRules.finishedEvent(Type.PREVENTIVE)).isEqualTo("SERVICE_COMPLETED");
        assertThat(MaintenanceRules.finishedEvent(Type.CORRECTIVE)).isEqualTo("REPAIR_FINISHED");
        assertThat(MaintenanceRules.finishedEvent(Type.EMERGENCY)).isEqualTo("REPAIR_FINISHED");
        assertThat(MaintenanceRules.finishedEvent(Type.INSPECTION)).isEqualTo("INSPECTION_COMPLETED");
        assertThat(MaintenanceRules.finishedEvent(Type.CALIBRATION)).isEqualTo("CALIBRATED");
        assertThat(MaintenanceRules.number(2026, 1)).isEqualTo("WO-2026-00001");
    }

    @Test
    void aFloatingScheduleCountsFromTheLastService() {
        // never serviced: the interval after joining the plan (or the anchor itself)
        assertThat(MaintenanceRules.nextCalendarDue(Basis.FLOATING, null, MAR_1, null, 3, CalendarUnit.MONTH))
                .isEqualTo(LocalDate.parse("2026-06-01"));
        assertThat(MaintenanceRules.nextCalendarDue(Basis.FLOATING, LocalDate.parse("2026-04-15"), MAR_1, null, 3, CalendarUnit.MONTH))
                .isEqualTo(LocalDate.parse("2026-04-15"));
        // serviced late: the next one moves with it
        assertThat(MaintenanceRules.nextCalendarDue(Basis.FLOATING, null, MAR_1, LocalDate.parse("2026-06-20"), 3, CalendarUnit.MONTH))
                .isEqualTo(LocalDate.parse("2026-09-20"));
        assertThat(MaintenanceRules.nextCalendarDue(Basis.FLOATING, null, MAR_1, MAR_1, 2, CalendarUnit.WEEK))
                .isEqualTo(LocalDate.parse("2026-03-15"));
    }

    @Test
    void aFixedScheduleKeepsTheCalendarsRhythm() {
        LocalDate anchor = LocalDate.parse("2026-03-01");
        // never serviced: the anchor
        assertThat(MaintenanceRules.nextCalendarDue(Basis.FIXED, anchor, MAR_1, null, 1, CalendarUnit.YEAR)).isEqualTo(anchor);
        // serviced late (10 March): still 1 March next year
        assertThat(MaintenanceRules.nextCalendarDue(Basis.FIXED, anchor, MAR_1, LocalDate.parse("2026-03-10"), 1, CalendarUnit.YEAR))
                .isEqualTo(LocalDate.parse("2027-03-01"));
        // serviced early (20 February): the 1 March date still stands
        assertThat(MaintenanceRules.nextCalendarDue(Basis.FIXED, anchor, MAR_1, LocalDate.parse("2026-02-20"), 1, CalendarUnit.YEAR))
                .isEqualTo(anchor);
        assertThat(MaintenanceRules.nextCalendarDue(Basis.FIXED, anchor, MAR_1, LocalDate.parse("2026-08-01"), 3, CalendarUnit.MONTH))
                .isEqualTo(LocalDate.parse("2026-09-01"));
        // work for 1 December done early counts for 1 December (the work order's due date): the next is 1 January
        assertThat(MaintenanceRules.nextCalendarDue(Basis.FIXED, LocalDate.parse("2026-01-01"), MAR_1, LocalDate.parse("2026-12-01"), 1,
                CalendarUnit.MONTH)).isEqualTo(LocalDate.parse("2027-01-01"));
    }

    @Test
    void theMeterAndItsProjection() {
        assertThat(MaintenanceRules.nextMeterDue(new BigDecimal("40000"), new BigDecimal("5000"))).isEqualByComparingTo("45000");
        assertThat(MaintenanceRules.nextMeterDue(null, new BigDecimal("5000"))).isNull();

        List<MaintenanceRules.Reading> readings = List.of(
                new MaintenanceRules.Reading(LocalDate.parse("2026-03-01"), new BigDecimal("40000")),
                new MaintenanceRules.Reading(LocalDate.parse("2026-03-11"), new BigDecimal("41000")));
        BigDecimal perDay = MaintenanceRules.dailyUse(readings);
        assertThat(perDay).isEqualByComparingTo("100");
        // 4,000 km to go at 100 a day: 40 days
        assertThat(MaintenanceRules.projectDate(new BigDecimal("41000"), LocalDate.parse("2026-03-11"), perDay, new BigDecimal("45000")))
                .isEqualTo(LocalDate.parse("2026-04-20"));
        assertThat(MaintenanceRules.projectDate(new BigDecimal("46000"), MAR_1, perDay, new BigDecimal("45000"))).isEqualTo(MAR_1);
        assertThat(MaintenanceRules.dailyUse(readings.subList(0, 1))).isNull();
        // a reset in between: no projection
        assertThat(MaintenanceRules.dailyUse(List.of(readings.get(1),
                new MaintenanceRules.Reading(LocalDate.parse("2026-03-20"), new BigDecimal("10"))))).isNull();
    }

    @Test
    void whicheverComesFirstWithinTheLead() {
        LocalDate today = LocalDate.parse("2026-05-25");
        LocalDate due = LocalDate.parse("2026-06-01");
        // 7 days before the calendar date
        assertThat(MaintenanceRules.dueNow(Rule.CALENDAR, due, null, 7, BigDecimal.ZERO, today, null)).isTrue();
        assertThat(MaintenanceRules.dueNow(Rule.CALENDAR, due, null, 6, BigDecimal.ZERO, today, null)).isFalse();
        // 250 run hours: at 249 with a lead of 5 hours
        assertThat(MaintenanceRules.dueNow(Rule.METER, null, new BigDecimal("250"), 0, new BigDecimal("5"), today, new BigDecimal("249"))).isTrue();
        assertThat(MaintenanceRules.dueNow(Rule.METER, null, new BigDecimal("250"), 0, BigDecimal.ZERO, today, new BigDecimal("249"))).isFalse();
        // first: the meter reached while the calendar is far off
        assertThat(MaintenanceRules.dueNow(Rule.FIRST, LocalDate.parse("2026-12-01"), new BigDecimal("250"), 7, BigDecimal.ZERO, today,
                new BigDecimal("251"))).isTrue();
        assertThat(MaintenanceRules.dueNow(Rule.FIRST, LocalDate.parse("2026-12-01"), new BigDecimal("250"), 7, BigDecimal.ZERO, today,
                new BigDecimal("100"))).isFalse();
        // no reading yet: only the calendar counts
        assertThat(MaintenanceRules.dueNow(Rule.FIRST, due, new BigDecimal("250"), 7, BigDecimal.ZERO, today, null)).isTrue();
        assertThat(MaintenanceRules.earliest(due, null)).isEqualTo(due);
        assertThat(MaintenanceRules.earliest(due, MAR_1)).isEqualTo(MAR_1);
    }

    @Test
    void blackoutDates() {
        var exams = List.of(new MaintenanceRules.Blackout("06-01", "06-30"));
        assertThat(MaintenanceRules.inBlackout(exams, LocalDate.parse("2026-06-15"))).isTrue();
        assertThat(MaintenanceRules.inBlackout(exams, LocalDate.parse("2027-06-01"))).isTrue();
        assertThat(MaintenanceRules.inBlackout(exams, LocalDate.parse("2026-07-01"))).isFalse();
        // a yearly period across the new year
        var holidays = List.of(new MaintenanceRules.Blackout("12-20", "01-05"));
        assertThat(MaintenanceRules.inBlackout(holidays, LocalDate.parse("2026-12-25"))).isTrue();
        assertThat(MaintenanceRules.inBlackout(holidays, LocalDate.parse("2027-01-03"))).isTrue();
        assertThat(MaintenanceRules.inBlackout(holidays, LocalDate.parse("2027-01-06"))).isFalse();
        var once = List.of(new MaintenanceRules.Blackout("2026-08-01", "2026-08-10"));
        assertThat(MaintenanceRules.inBlackout(once, LocalDate.parse("2026-08-10"))).isTrue();
        assertThat(MaintenanceRules.inBlackout(once, LocalDate.parse("2027-08-05"))).isFalse();

        assertThat(code(() -> MaintenanceRules.blackout(List.of(new MaintenanceRules.Blackout("2026-08-10", "2026-08-01")))))
                .isEqualTo("BLACKOUT_INVALID");
        assertThat(code(() -> MaintenanceRules.blackout(List.of(new MaintenanceRules.Blackout("06-01", "2026-06-30")))))
                .isEqualTo("BLACKOUT_INVALID");
        assertThat(code(() -> MaintenanceRules.blackout(List.of(new MaintenanceRules.Blackout("13-01", "13-02")))))
                .isEqualTo("BLACKOUT_INVALID");
        assertThat(MaintenanceRules.blackout(exams)).hasSize(1);
    }

    @Test
    void serviceLevelTargets() {
        var org = Map.of(Priority.HIGH, new MaintenanceRules.Target(4, 48));
        var contract = Map.of(Priority.HIGH, new MaintenanceRules.Target(2, 24));
        assertThat(MaintenanceRules.target(Priority.HIGH, contract, org)).isEqualTo(new MaintenanceRules.Target(2, 24));
        assertThat(MaintenanceRules.target(Priority.HIGH, null, org)).isEqualTo(new MaintenanceRules.Target(4, 48));
        assertThat(MaintenanceRules.target(Priority.LOW, contract, org)).isEqualTo(MaintenanceRules.DEFAULT_TARGETS.get(Priority.LOW));
        assertThat(MaintenanceRules.DEFAULT_TARGETS.keySet()).containsExactlyInAnyOrder(Priority.values());
        assertThat(code(() -> MaintenanceRules.targets(Map.of(Priority.LOW, new MaintenanceRules.Target(10, 5))))).isEqualTo("TARGETS_INVALID");
        assertThat(code(() -> MaintenanceRules.targets(Map.of(Priority.LOW, new MaintenanceRules.Target(0, 5))))).isEqualTo("TARGETS_INVALID");

        OffsetDateTime due = OffsetDateTime.parse("2026-03-01T10:00:00Z");
        assertThat(MaintenanceRules.met(due, due)).isTrue();
        assertThat(MaintenanceRules.met(due, due.plusMinutes(1))).isFalse();
        assertThat(MaintenanceRules.met(null, due)).isNull();
    }

    @Test
    void metersOnlyGoUpUnlessReset() {
        MaintenanceRules.requireReading(new BigDecimal("100"), new BigDecimal("100"), false, null);
        MaintenanceRules.requireReading(null, BigDecimal.ZERO, false, null);
        assertThat(code(() -> MaintenanceRules.requireReading(new BigDecimal("100"), new BigDecimal("99"), false, null)))
                .isEqualTo("METER_BELOW_PREVIOUS");
        MaintenanceRules.requireReading(new BigDecimal("100"), new BigDecimal("3"), true, "New engine");
        assertThat(code(() -> MaintenanceRules.requireReading(new BigDecimal("100"), new BigDecimal("3"), true, " "))).isEqualTo("REASON_REQUIRED");
        assertThat(code(() -> MaintenanceRules.requireReading(null, new BigDecimal("-1"), false, null))).isEqualTo("METER_INVALID");
    }

    @Test
    void extraCostAndDowntime() {
        // 20% over 2,000 is 2,400
        assertThat(MaintenanceRules.needsReapproval(new BigDecimal("2000"), new BigDecimal("2400"), new BigDecimal("20"))).isFalse();
        assertThat(MaintenanceRules.needsReapproval(new BigDecimal("2000"), new BigDecimal("2400.01"), new BigDecimal("20"))).isTrue();
        assertThat(MaintenanceRules.needsReapproval(null, new BigDecimal("5"), new BigDecimal("20"))).isFalse();

        OffsetDateTime start = OffsetDateTime.parse("2026-03-31T22:00:00Z");
        assertThat(MaintenanceRules.hours(start, start.plusHours(3).plusMinutes(30))).isEqualByComparingTo("3.5");
        assertThat(MaintenanceRules.hours(start, start.minusHours(1))).isEqualByComparingTo("0");
        assertThat(code(() -> MaintenanceRules.money(new BigDecimal("-1")))).isEqualTo("AMOUNT_INVALID");
        assertThat(MaintenanceRules.note("  ", 10)).isNull();
    }

    @Test
    void downtimeCauseFollowsTheWork() {
        assertThat(WorkOrderService.cause(Type.PREVENTIVE)).isEqualTo(com.pointregister.maintenance.domain.Downtime.Cause.PREVENTIVE);
        assertThat(WorkOrderService.cause(Type.CORRECTIVE)).isEqualTo(com.pointregister.maintenance.domain.Downtime.Cause.BREAKDOWN);
    }

    private static String code(Runnable r) {
        try {
            r.run();
        } catch (ApiError e) {
            return e.getDetails();
        }
        throw new AssertionError("no ApiError");
    }
}
