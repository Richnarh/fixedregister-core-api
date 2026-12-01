package com.pointregister.maintenance.application;

import com.pointregister.maintenance.domain.WorkOrder;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.pointregister.maintenance.application.MaintenanceNotifications.Audience.*;
import static org.assertj.core.api.Assertions.assertThat;

class MaintenanceAlertsTest {
    private static final OffsetDateTime T0 = OffsetDateTime.of(2026, 12, 1, 8, 0, 0, 0, ZoneOffset.UTC);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    private static List<String> due(WorkOrder.Status status, WorkOrder.Type type, OffsetDateTime response, OffsetDateTime completion,
                                    LocalDate dueDate, OffsetDateTime now, Set<String> sent) {
        return MaintenanceAlertJob.due(status, type, T0, response, completion, dueDate, now, TODAY, sent);
    }

    @Test
    void responseIsWatchedUntilTheWorkStarts() {
        OffsetDateTime response = T0.plusHours(4);
        // the first three hours are quiet, the last quarter warns, past the target it is missed
        assertThat(due(WorkOrder.Status.ASSIGNED, WorkOrder.Type.CORRECTIVE, response, null, null, T0.plusHours(2), Set.of())).isEmpty();
        assertThat(due(WorkOrder.Status.ASSIGNED, WorkOrder.Type.CORRECTIVE, response, null, null, T0.plusHours(3), Set.of()))
                .containsExactly("RESPONSE_SOON");
        assertThat(due(WorkOrder.Status.ASSIGNED, WorkOrder.Type.CORRECTIVE, response, null, null, T0.plusHours(5), Set.of()))
                .containsExactly("RESPONSE_BREACHED");
        // started: the response clock is over
        assertThat(due(WorkOrder.Status.IN_PROGRESS, WorkOrder.Type.CORRECTIVE, response, null, null, T0.plusHours(5), Set.of())).isEmpty();
    }

    @Test
    void eachAlertGoesOnceAndABreachMakesItsWarningPointless() {
        OffsetDateTime completion = T0.plusHours(24);
        assertThat(due(WorkOrder.Status.IN_PROGRESS, WorkOrder.Type.CORRECTIVE, null, completion, null, T0.plusHours(20),
                Set.of("COMPLETION_SOON"))).isEmpty();
        assertThat(due(WorkOrder.Status.ON_HOLD, WorkOrder.Type.CORRECTIVE, null, completion, null, T0.plusHours(25),
                Set.of("COMPLETION_SOON"))).containsExactly("COMPLETION_BREACHED");
        assertThat(due(WorkOrder.Status.ON_HOLD, WorkOrder.Type.CORRECTIVE, null, completion, null, T0.plusHours(25),
                Set.of("COMPLETION_BREACHED"))).isEmpty();
        // completed work is not watched
        assertThat(due(WorkOrder.Status.COMPLETED, WorkOrder.Type.CORRECTIVE, null, completion, null, T0.plusHours(25), Set.of())).isEmpty();
    }

    @Test
    void preventiveWorkPastItsDueDateIsOverdue() {
        assertThat(due(WorkOrder.Status.OPEN, WorkOrder.Type.PREVENTIVE, null, null, TODAY.minusDays(1), T0, Set.of()))
                .containsExactly("PREVENTIVE_OVERDUE");
        assertThat(due(WorkOrder.Status.OPEN, WorkOrder.Type.PREVENTIVE, null, null, TODAY, T0, Set.of())).isEmpty();
        assertThat(due(WorkOrder.Status.CLOSED, WorkOrder.Type.PREVENTIVE, null, null, TODAY.minusDays(9), T0, Set.of())).isEmpty();
    }

    @Test
    void anAlertIsKeyedByItsTargetSoANewTargetIsAlertedAfresh() {
        assertThat(MaintenanceAlertJob.target("RESPONSE_SOON", T0, null, null)).isEqualTo(String.valueOf(T0.toEpochSecond()));
        assertThat(MaintenanceAlertJob.target("PREVENTIVE_OVERDUE", null, null, TODAY)).isEqualTo("2026-12-01");
        // a window with no assignment time falls back to four hours
        assertThat(MaintenanceAlertJob.window("RESPONSE", null, T0.plusHours(4), T0.plusHours(3))).isEqualTo("RESPONSE_SOON");
        assertThat(MaintenanceAlertJob.window("RESPONSE", null, T0.plusHours(4), T0.plusHours(2))).isNull();
    }

    private static final MaintenanceNotifications.Work WORK = new MaintenanceNotifications.Work(UUID.randomUUID(), UUID.randomUUID(),
            "WO-2026-00012", "Generator service", WorkOrder.Type.CORRECTIVE, UUID.randomUUID(), "EDU", UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), null, T0.plusHours(4), T0.plusHours(24));

    private static List<MaintenanceNotifications.Audience> audiences(String step) {
        return MaintenanceNotifications.forStep(step, WORK, Map.of()).stream().map(MaintenanceNotifications.Notice::audience).toList();
    }

    @Test
    void eachStepTellsThePeopleTheSpecNames() {
        assertThat(audiences("ASSIGNED")).containsExactly(ASSIGNEE);
        assertThat(audiences("FROM_PLAN")).containsExactly(ASSIGNEE);
        assertThat(audiences("SUBMITTED_FOR_APPROVAL")).containsExactly(APPROVERS);
        assertThat(audiences("APPROVAL_STEP")).containsExactly(APPROVERS);
        assertThat(audiences("EXTRA_COST_APPROVAL")).containsExactly(APPROVERS);
        assertThat(audiences("COMPLETED")).containsExactly(REQUESTER);
        for (String quiet : List.of("CREATED", "STARTED", "ON_HOLD", "RESUMED", "CLOSED", "CANCELLED", "UPDATED", "FAULT_MERGED")) {
            assertThat(audiences(quiet)).as(quiet).isEmpty();
        }
        // a plan's work with no assignee goes to the asset managers
        var unassigned = new MaintenanceNotifications.Work(WORK.id(), WORK.organisationId(), WORK.number(), WORK.title(), WorkOrder.Type.PREVENTIVE,
                WORK.branchId(), WORK.sectorCode(), WORK.assetId(), null, null, null, null, null);
        assertThat(MaintenanceNotifications.forStep("FROM_PLAN", unassigned, Map.of())).extracting(MaintenanceNotifications.Notice::audience)
                .containsExactly(ASSET_MANAGERS);
        assertThat(MaintenanceNotifications.forStep("ASSIGNED", unassigned, Map.of())).isEmpty();
    }

    @Test
    void serviceLevelAlertsGoToTheAssigneeAndTheAssetManagers() {
        assertThat(MaintenanceNotifications.forAlert("RESPONSE_BREACHED", WORK)).extracting(MaintenanceNotifications.Notice::audience)
                .containsExactly(ASSIGNEE, ASSET_MANAGERS);
        assertThat(MaintenanceNotifications.forAlert("PREVENTIVE_OVERDUE", WORK)).extracting(MaintenanceNotifications.Notice::audience)
                .containsExactly(ASSET_MANAGERS);
        // the time shown is Accra's (UTC+0) and says when
        assertThat(MaintenanceNotifications.forAlert("COMPLETION_SOON", WORK).getFirst().text())
                .contains("must be completed by 2 Dec 2026, 08:00");
    }

    @Test
    void aWorkOrdersTitleIsTheReportsFirstLine() {
        assertThat(FaultRequestService.titleOf("Projector will not turn on\nTried two cables")).isEqualTo("Projector will not turn on");
        assertThat(FaultRequestService.titleOf("x".repeat(200))).hasSize(120).endsWith("...");
        assertThat(FaultRequestService.titleOf("  ")).isEqualTo("Fault");
    }
}
