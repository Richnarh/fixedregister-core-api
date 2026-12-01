package com.pointregister.asset.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.approval.application.ApprovalService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.AssetExit;
import com.pointregister.factory.CrudService;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.organisation.application.OrgCounters;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.pointregister.asset.application.CustodyConditionRulesTest.code;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ExitRulesTest {
    static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

    @Test
    void whatCanLeave() {
        ExitRules.requireExitable(Asset.Status.IN_USE, AssetExit.Type.SOLD);
        ExitRules.requireExitable(Asset.Status.UNDER_REPAIR, AssetExit.Type.SCRAPPED);
        ExitRules.requireExitable(Asset.Status.MISSING, AssetExit.Type.STOLEN);
        ExitRules.requireExitable(Asset.Status.MISSING, AssetExit.Type.LOST);
        assertThat(code(() -> ExitRules.requireExitable(Asset.Status.MISSING, AssetExit.Type.SOLD))).isEqualTo("EXIT_TYPE_NOT_ALLOWED");
        assertThat(code(() -> ExitRules.requireExitable(Asset.Status.IN_TRANSIT, AssetExit.Type.LOST))).isEqualTo("ASSET_AWAY");
        assertThat(code(() -> ExitRules.requireExitable(Asset.Status.WITH_THIRD_PARTY, AssetExit.Type.SOLD))).isEqualTo("ASSET_AWAY");
        assertThat(code(() -> ExitRules.requireExitable(Asset.Status.DISPOSED, AssetExit.Type.SOLD))).isEqualTo("ASSET_DISPOSED");
    }

    @Test
    void fields() {
        assertThat(ExitRules.exitDate(null, TODAY)).isEqualTo(TODAY);
        assertThat(ExitRules.exitDate(TODAY.minusYears(1), TODAY)).isEqualTo(TODAY.minusYears(1));
        assertThat(ExitRules.exitDate(TODAY.plusDays(30), TODAY)).isEqualTo(TODAY.plusDays(30));
        assertThat(code(() -> ExitRules.exitDate(TODAY.plusDays(31), TODAY))).isEqualTo("DATE_TOO_FAR");
        assertThat(code(() -> ExitRules.reason(" "))).isEqualTo("REASON_REQUIRED");
        assertThat(ExitRules.reason(" Beyond repair ")).isEqualTo("Beyond repair");
        assertThat(ExitRules.proceeds(new BigDecimal("1200.00"), AssetExit.Type.SOLD)).isEqualByComparingTo("1200");
        assertThat(ExitRules.proceeds(new BigDecimal("50"), AssetExit.Type.SCRAPPED)).isEqualByComparingTo("50");
        assertThat(ExitRules.proceeds(BigDecimal.ZERO, AssetExit.Type.DONATED)).isEqualByComparingTo("0");
        assertThat(code(() -> ExitRules.proceeds(new BigDecimal("10"), AssetExit.Type.DONATED))).isEqualTo("PROCEEDS_NOT_ALLOWED");
        assertThat(code(() -> ExitRules.proceeds(new BigDecimal("-1"), AssetExit.Type.SOLD))).isEqualTo("COST_INVALID");
        assertThat(ExitRules.number(2026, 42)).isEqualTo("EX-2026-00042");
    }

    @Test
    void theApprovalRulesKnowEveryExitType() {
        for (AssetExit.Type t : AssetExit.Type.values()) {
            assertThat(ApprovalService.KINDS.get(com.pointregister.approval.domain.ApprovalRule.Subject.EXIT)).contains(t.name());
        }
    }

    @Test
    void aRequestIsCheckedBeforeAnythingIsRead() {
        AssetLedger ledger = mock(AssetLedger.class);
        ExitService service = new ExitService(mock(CrudService.class), mock(AccessService.class), mock(BranchService.class), ledger,
                mock(AssetService.class), mock(ApprovalService.class), mock(OrgCounters.class),
                mock(BranchSubtree.class), List.of());
        UUID asset = UUID.randomUUID();
        assertThat(code(() -> service.request(new ExitService.NewExit(null, 0L, AssetExit.Type.SOLD, "Sold", null, null, null,
                null, null, List.of(UUID.randomUUID()))))).isEqualTo("ASSET_REQUIRED");
        assertThat(code(() -> service.request(new ExitService.NewExit(asset, 0L, null, "Sold", null, null, null,
                null, null, List.of(UUID.randomUUID()))))).isEqualTo("TYPE_REQUIRED");
        assertThat(code(() -> service.request(new ExitService.NewExit(asset, 0L, AssetExit.Type.SOLD, "Sold", null, null, null,
                null, null, List.of())))).isEqualTo("EVIDENCE_REQUIRED");
        assertThat(code(() -> service.decide(UUID.randomUUID(), new ExitService.Decision(null, null)))).isEqualTo("DECISION_REQUIRED");
        verify(ledger, never()).lock(any(), any());
    }
}
