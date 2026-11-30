package com.pointregister.label.application;

import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.application.AssetService.LabelInfo;
import com.pointregister.audit.application.AuditService;
import com.pointregister.exception.ApiError;
import com.pointregister.organisation.api.OrganisationDTO;
import com.pointregister.organisation.application.OrganisationService;
import com.pointregister.utils.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Printing and scanning rules. Mockito only: no Spring, no database. */
class LabelServiceTest {
    AssetService assets = mock(AssetService.class);
    OrganisationService organisations = mock(OrganisationService.class);
    AuditService audit = mock(AuditService.class);
    LabelService service = new LabelService(assets, organisations, audit, mock(PlatformTransactionManager.class),
            "https://app.example.com/");
    UUID orgId = UUID.randomUUID();
    UUID me = UUID.randomUUID();

    @BeforeEach
    void signIn() {
        var auth = new UsernamePasswordAuthenticationToken(me.toString(), null, List.of());
        auth.setDetails(new RequestContext(me, orgId, UUID.randomUUID(), "ASSET_MANAGER", List.of("pwd"), Instant.now(), false,
                Instant.now(), null));
        SecurityContextHolder.getContext().setAuthentication(auth);
        OrganisationDTO dto = new OrganisationDTO();
        dto.setName("Hill School");
        dto.setCode("ORG-ABC123");
        when(organisations.current()).thenReturn(dto);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private static LabelInfo info(UUID id, String code, String tag) {
        return new LabelInfo(id, code, tag, "Desk", "EDUCATION", "Furniture", "Head office");
    }

    @Test
    void printsAPdfAndAuditsIt() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(assets.labelInfo(List.of(a, b))).thenReturn(List.of(info(a, "DESK-00001", null), info(b, null, "TAG-9")));
        LabelService.Pdf pdf = service.print(List.of(a, b), null, null, 0);
        assertThat(new String(pdf.content(), 0, 5)).isEqualTo("%PDF-");
        assertThat(pdf.labels()).isEqualTo(2);
        assertThat(pdf.pages()).isEqualTo(1);
        @SuppressWarnings({"unchecked", "rawtypes"})
        org.mockito.ArgumentCaptor<Map<String, Object>> details = (org.mockito.ArgumentCaptor) org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(audit).record(eq(orgId), eq(me), eq("LABELS_PRINTED"), eq("organisation"), eq(orgId), details.capture());
        assertThat(details.getValue()).containsEntry("count", 2).containsEntry("layout", "A4_3X8").containsEntry("symbol", "QR");
    }

    @Test
    void anAssetWithoutACodeStopsThePrint() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(assets.labelInfo(List.of(a, b))).thenReturn(List.of(info(a, "DESK-00001", null), info(b, " ", null)));
        assertThatThrownBy(() -> service.print(List.of(a, b), LabelSheet.Layout.A4_2X7, LabelSheet.Symbol.CODE128, 0))
                .isInstanceOf(ApiError.class).hasFieldOrPropertyWithValue("details", "ASSET_CODE_MISSING")
                .hasFieldOrPropertyWithValue("data", List.of(b));
        assertThatThrownBy(() -> service.print(List.of(), null, null, 0)).hasFieldOrPropertyWithValue("details", "ASSETS_REQUIRED");
        verifyNoInteractions(audit);
    }

    @Test
    void theSkipMustFitTheSheet() {
        UUID a = UUID.randomUUID();
        when(assets.labelInfo(List.of(a))).thenReturn(List.of(info(a, "DESK-00001", null)));
        assertThatThrownBy(() -> service.print(List.of(a), LabelSheet.Layout.A4_2X7, null, 14))
                .hasFieldOrPropertyWithValue("details", "SKIP_OUT_OF_RANGE");
        assertThat(service.print(List.of(a), LabelSheet.Layout.A4_2X7, null, 13).pages()).isEqualTo(1);
        // a thermal roll has no sheet: any skip is ignored
        assertThat(service.print(List.of(a), LabelSheet.Layout.THERMAL_50X25, null, 20).pages()).isEqualTo(1);
    }

    @Test
    void barcodesRefuseCodesTheyCannotHoldOrPrintTooThin() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(assets.labelInfo(List.of(a, b))).thenReturn(List.of(info(a, "DESK-00001", null), info(b, "\u0186DO-1", null)));
        assertThatThrownBy(() -> service.print(List.of(a, b), null, LabelSheet.Symbol.CODE128, 0))
                .hasFieldOrPropertyWithValue("details", "CODE_NOT_BARCODABLE").hasFieldOrPropertyWithValue("data", List.of(b));
        // the same codes are fine in a QR code (its URL is percent-encoded)
        assertThat(service.print(List.of(a, b), null, LabelSheet.Symbol.QR, 0).labels()).isEqualTo(2);

        UUID c = UUID.randomUUID();
        String longCode = "STUDENT_FURNITURE-" + "X".repeat(30);
        when(assets.labelInfo(List.of(c))).thenReturn(List.of(info(c, longCode, null)));
        assertThatThrownBy(() -> service.print(List.of(c), LabelSheet.Layout.THERMAL_50X25, LabelSheet.Symbol.CODE128, 0))
                .hasFieldOrPropertyWithValue("details", "BARCODE_TOO_DENSE");
        assertThat(service.print(List.of(c), LabelSheet.Layout.THERMAL_50X25, LabelSheet.Symbol.QR, 0).labels()).isEqualTo(1);
    }

    @Test
    void outOfReachAssetsAreRefusedByTheAssetRegister() {
        UUID a = UUID.randomUUID();
        when(assets.labelInfo(List.of(a))).thenThrow(new ApiError(org.springframework.http.HttpStatus.NOT_FOUND, "Asset not found", "ASSET_NOT_FOUND"));
        assertThatThrownBy(() -> service.print(List.of(a), null, null, 0)).hasFieldOrPropertyWithValue("details", "ASSET_NOT_FOUND");
        verifyNoInteractions(audit);
    }

    @Test
    void scanningTakesACodeOrALabelUrl() {
        AssetService.AssetView desk = mock(AssetService.AssetView.class);
        when(assets.scan("DESK-00001")).thenReturn(List.of(desk));
        assertThat(service.scan("DESK-00001")).containsExactly(desk);
        assertThat(service.scan("https://app.example.com/scan/DESK-00001?o=ORG-ABC123")).containsExactly(desk);
        when(assets.scan("NOPE")).thenReturn(List.of());
        assertThatThrownBy(() -> service.scan("NOPE")).hasFieldOrPropertyWithValue("details", "SCAN_NOT_FOUND");
        assertThatThrownBy(() -> service.scan("  ")).hasFieldOrPropertyWithValue("details", "CODE_REQUIRED");
    }

    @Test
    void theQrCodeOpensTheScanPageWithTheOrganisation() {
        assertThat(service.scanUrl("DESK-00001", "ORG-ABC123")).isEqualTo("https://app.example.com/scan/DESK-00001?o=ORG-ABC123");
        assertThat(service.scanUrl("LAB/2 A", null)).isEqualTo("https://app.example.com/scan/LAB%2F2%20A");
        assertThat(LabelRules.codeFromScan(service.scanUrl("LAB/2 A", "ORG-ABC123"))).isEqualTo("LAB/2 A");
    }
}
