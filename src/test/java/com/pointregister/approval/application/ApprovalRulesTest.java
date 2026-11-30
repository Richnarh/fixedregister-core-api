package com.pointregister.approval.application;

import com.pointregister.approval.domain.Approval;
import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApprovalRulesTest {
    static final UUID R1 = UUID.randomUUID(), R2 = UUID.randomUUID(), R3 = UUID.randomUUID(), R4 = UUID.randomUUID();

    static ApprovalRules.Rule rule(UUID id, String kind, String min, int level, String role) {
        return new ApprovalRules.Rule(id, kind, new BigDecimal(min), level, role);
    }

    @Test
    void noRuleMeansNoStep() {
        assertThat(ApprovalRules.steps(List.of(), "SOLD", new BigDecimal("100"))).isEmpty();
    }

    @Test
    void aRuleAppliesFromItsMinimumAndToItsKind() {
        List<ApprovalRules.Rule> rules = List.of(rule(R1, null, "1000", 1, null), rule(R2, "SOLD", "0", 2, "FINANCE"));
        assertThat(ApprovalRules.steps(rules, "DONATED", new BigDecimal("999.99"))).isEmpty();
        assertThat(ApprovalRules.steps(rules, "DONATED", new BigDecimal("1000"))).extracting(ApprovalRules.Step::ruleId).containsExactly(R1);
        assertThat(ApprovalRules.steps(rules, "SOLD", new BigDecimal("5000")))
                .extracting(ApprovalRules.Step::ruleId).containsExactly(R1, R2);
        // an unknown value counts as 0
        assertThat(ApprovalRules.steps(rules, "SOLD", null)).extracting(ApprovalRules.Step::ruleId).containsExactly(R2);
    }

    @Test
    void onOneLevelTheMostSpecificRuleDecides() {
        List<ApprovalRules.Rule> rules = List.of(rule(R1, null, "0", 1, "ASSET_MANAGER"), rule(R2, null, "10000", 1, "ADMIN"),
                rule(R3, "SOLD", "0", 1, "FINANCE"), rule(R4, null, "0", 3, null));
        assertThat(ApprovalRules.steps(rules, "SCRAPPED", new BigDecimal("50"))).extracting(ApprovalRules.Step::ruleId)
                .containsExactly(R1, R4);
        // the higher minimum wins
        assertThat(ApprovalRules.steps(rules, "SCRAPPED", new BigDecimal("20000"))).extracting(ApprovalRules.Step::approverRole)
                .containsExactly("ADMIN", null);
        // on equal minimums the kind-specific rule wins
        assertThat(ApprovalRules.steps(rules, "SOLD", new BigDecimal("50"))).extracting(ApprovalRules.Step::approverRole)
                .containsExactly("FINANCE", null);
        // levels come out in order
        assertThat(ApprovalRules.steps(rules, "SOLD", new BigDecimal("50"))).extracting(ApprovalRules.Step::level).containsExactly(1, 3);
    }

    @Test
    void outcome() {
        assertThat(ApprovalRules.outcome(List.of())).isEqualTo(ApprovalRules.Outcome.APPROVED);
        assertThat(ApprovalRules.outcome(List.of(Approval.Status.APPROVED, Approval.Status.APPROVED))).isEqualTo(ApprovalRules.Outcome.APPROVED);
        assertThat(ApprovalRules.outcome(List.of(Approval.Status.APPROVED, Approval.Status.PENDING))).isEqualTo(ApprovalRules.Outcome.PENDING);
        assertThat(ApprovalRules.outcome(List.of(Approval.Status.REJECTED, Approval.Status.CANCELLED))).isEqualTo(ApprovalRules.Outcome.REJECTED);
        assertThat(ApprovalRules.outcome(List.of(Approval.Status.CANCELLED))).isEqualTo(ApprovalRules.Outcome.CANCELLED);
    }

    @Test
    void neverYourOwnRequestAndOnlyTheStepsRole() {
        UUID me = UUID.randomUUID();
        assertThatThrownBy(() -> ApprovalRules.requireApprover(null, me, me, "OWNER"))
                .isInstanceOf(ApiError.class).extracting("details").isEqualTo("SELF_APPROVAL");
        assertThatThrownBy(() -> ApprovalRules.requireApprover("FINANCE", UUID.randomUUID(), me, "ADMIN"))
                .isInstanceOf(ApiError.class).extracting("details").isEqualTo("APPROVER_ROLE_REQUIRED");
        // the role itself, the Owner, or any role when the step names none
        ApprovalRules.requireApprover("FINANCE", UUID.randomUUID(), me, "FINANCE");
        ApprovalRules.requireApprover("FINANCE", UUID.randomUUID(), me, "OWNER");
        ApprovalRules.requireApprover(null, UUID.randomUUID(), me, "ASSET_MANAGER");
        // the only one who can decide may approve their own request; the step's role still holds
        ApprovalRules.requireApprover(null, me, me, "OWNER", true);
        ApprovalRules.requireApprover("FINANCE", me, me, "OWNER", true);
        assertThatThrownBy(() -> ApprovalRules.requireApprover("FINANCE", me, me, "ADMIN", true))
                .isInstanceOf(ApiError.class).extracting("details").isEqualTo("APPROVER_ROLE_REQUIRED");
    }

    @Test
    void ruleFields() {
        assertThat(ApprovalRules.level(null)).isEqualTo(1);
        assertThatThrownBy(() -> ApprovalRules.level(6)).extracting("details").isEqualTo("LEVEL_INVALID");
        assertThatThrownBy(() -> ApprovalRules.level(0)).extracting("details").isEqualTo("LEVEL_INVALID");
        assertThat(ApprovalRules.minValue(null)).isEqualByComparingTo("0");
        assertThat(ApprovalRules.minValue(new BigDecimal("12.5"))).isEqualTo(new BigDecimal("12.50"));
        assertThatThrownBy(() -> ApprovalRules.minValue(new BigDecimal("-1"))).extracting("details").isEqualTo("MIN_VALUE_INVALID");
        assertThatThrownBy(() -> ApprovalRules.minValue(new BigDecimal("1.234"))).extracting("details").isEqualTo("MIN_VALUE_INVALID");
        assertThatThrownBy(() -> ApprovalRules.minValue(new BigDecimal("1E+13"))).extracting("details").isEqualTo("MIN_VALUE_INVALID");
        assertThat(ApprovalRules.kind(" sold ", Set.of("SOLD"))).isEqualTo("SOLD");
        assertThat(ApprovalRules.kind(" ", Set.of("SOLD"))).isNull();
        assertThatThrownBy(() -> ApprovalRules.kind("LEASED", Set.of("SOLD"))).extracting("details").isEqualTo("KIND_INVALID");
        assertThat(ApprovalRules.note("  ")).isNull();
        assertThatThrownBy(() -> ApprovalRules.note("x".repeat(1001))).extracting("details").isEqualTo("NOTE_TOO_LONG");
    }
}
