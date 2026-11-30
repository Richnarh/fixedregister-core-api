package com.pointregister.movement.application;

import com.pointregister.movement.domain.Movement;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The printed documents and the overview's pure parts. */
class MovementDocumentsTest {

    @Test
    void aGatePassPrintsTheAssetsAndAQrCodeAcrossPages() throws Exception {
        List<String[]> rows = new ArrayList<>();
        for (int i = 1; i <= 80; i++) rows.add(new String[]{String.valueOf(i), "DESK-" + i, "Desk " + i + " ☃", "Furniture", "GOOD"});
        byte[] pdf = MovementPdf.render(new MovementPdf.Document("Gate pass", "Accra Academy", "MV-2026-00042",
                List.of(new String[]{"FROM", "Head Office"}, new String[]{"TO", "Tema Depot"}, new String[]{"CARRIER", "Kofi"}),
                new String[]{"#", "Code", "Asset", "Category", "Condition"}, new float[]{4, 14, 40, 26, 14}, rows,
                "https://app.pointregister.com/movements/x/gate?o=ORG-ABC123", List.of("Released by", "Security"), "Footer"));
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Gate pass").contains("MV-2026-00042").contains("DESK-80").contains("80 assets")
                    .contains("(continued)").contains("Security");
            // characters the standard fonts cannot draw become '?', not an error
            assertThat(text).contains("Desk 1 ?");
        }
    }

    @Test
    void aTransferNoteWithOneAssetHasNoQrAndSignatureLines() throws Exception {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"1", "GEN-1", "Generator", "GHS 12,000.00", "GOOD", "", "dispatched"});
        byte[] pdf = MovementPdf.render(new MovementPdf.Document("Hand-over note", "Org", "MV-2026-00001", List.of(),
                new String[]{"#", "Code", "Asset", "Value", "Out", "In", "Status"}, new float[]{4, 14, 32, 14, 10, 10, 16}, rows,
                null, List.of("Handed over by", "Received by (third party)", "Returned to"), "Footer"));
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            assertThat(new PDFTextStripper().getText(doc)).contains("1 asset").contains("Received by (third party)");
        }
    }

    @Test
    void overdueEmailsSayWhereTheAssetsAre() {
        UUID from = UUID.randomUUID(), to = UUID.randomUUID(), party = UUID.randomUUID();
        Movement m = new Movement();
        m.setType(Movement.Type.BRANCH_TO_BRANCH);
        m.setFromBranchId(from);
        m.setToBranchId(to);
        m.setExpectedOn(LocalDate.of(2026, 12, 2));
        Map<UUID, String> branches = Map.of(from, "Accra Head Office", to, "Tema Depot");
        assertThat(MovementOverdueJob.describe(m, 3, branches, Map.of()))
                .isEqualTo("3 assets in transit from Accra Head Office to Tema Depot, expected on 2 Dec 2026");
        Movement t = new Movement();
        t.setType(Movement.Type.THIRD_PARTY);
        t.setFromBranchId(from);
        t.setThirdPartyId(party);
        t.setExpectedOn(LocalDate.of(2026, 12, 2));
        assertThat(MovementOverdueJob.describe(t, 1, branches, Map.of(party, "Kofi Repairs")))
                .isEqualTo("1 asset with Kofi Repairs, due back at Accra Head Office on 2 Dec 2026");
    }

    @Test
    void theOverviewCountsWithinReachAndUnderTheBranch() {
        UUID org = UUID.randomUUID(), b = UUID.randomUUID();
        OffsetDateTime end = OffsetDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        MovementOverview.Scope s = MovementOverview.scope(org, List.of(b), List.of("EDUCATION"), "b1.b3", end);
        assertThat(s.from()).contains("m.organisation_id = :org").contains("(m.from_branch_id IN (:reach) OR m.to_branch_id IN (:reach))")
                .contains("sa.sector_code IN (:sectors)").contains("sb.path <@ CAST(:branchPath AS ltree)");
        assertThat(s.params()).containsEntry("end", end).containsEntry("branchPath", "b1.b3");
        // away: dispatched and not yet received, resolved or completed at the moment counted
        assertThat(s.away()).contains("i.dispatched_at < :end").contains("i.received_at >= :end").contains("m.completed_at >= :end");
        MovementOverview.Scope everything = MovementOverview.scope(org, null, null, null, end);
        assertThat(everything.from()).doesNotContain(":reach").doesNotContain(":sectors").doesNotContain(":branchPath");
        assertThat(MovementOverview.endOf(LocalDate.of(2026, 11, 30))).isEqualTo(end);
        assertThat(MovementOverview.inSubtree("b1.b3.b7", "b1.b3")).isTrue();
        assertThat(MovementOverview.inSubtree("b1.b30", "b1.b3")).isFalse();
    }
}
