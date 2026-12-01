package com.pointregister.transfer.application;

import com.pointregister.report.application.ReportDocument;
import com.pointregister.transfer.domain.OrgTransfer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class TransferCertificateServiceTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static OrgTransfer transfer() {
        OrgTransfer t = new OrgTransfer();
        t.setNumber("TR-2026-00007");
        t.setSenderOrgName("Achimota School");
        t.setSenderOrgCode("ORG-AAA111");
        t.setReceiverOrgName("Mfantsipim School");
        t.setReceiverOrgCode("ORG-BBB222");
        t.setReason(OrgTransfer.Reason.DONATION);
        t.setHandoverMode(OrgTransfer.HandoverMode.SCAN);
        t.setCurrency("GHS");
        t.setCompletedAt(OffsetDateTime.of(2026, 11, 30, 15, 0, 0, 0, ZoneOffset.UTC));
        return t;
    }

    private static Map<String, String> byLabel(List<ReportDocument.Fact> facts) {
        return facts.stream().collect(Collectors.toMap(ReportDocument.Fact::label, ReportDocument.Fact::value));
    }

    @Test
    void theCertificateNamesBothSidesTheDateTheApproversAndTheAccepter() {
        var completed = JSON.readTree("""
                {"approvedBy":[{"name":"Ama Mensah","at":"2026-11-20T10:00:00Z"},{"name":"Kofi Boateng","at":"2026-11-21T09:00:00Z"}],
                 "acceptedBy":{"name":"Esi Owusu","at":"2026-11-25T12:00:00Z"}}""");
        Map<String, String> f = byLabel(TransferCertificateService.facts(transfer(), completed, 19));
        assertThat(f).containsEntry("Transfer", "TR-2026-00007")
                .containsEntry("Date", "30 Nov 2026")
                .containsEntry("From", "Achimota School (ORG-AAA111)")
                .containsEntry("To", "Mfantsipim School (ORG-BBB222)")
                .containsEntry("Reason", "Donation")
                .containsEntry("Hand-over", "Scanned out and in")
                .containsEntry("Assets", "19")
                .containsEntry("Approved by", "Ama Mensah, 20 Nov 2026; Kofi Boateng, 21 Nov 2026")
                .containsEntry("Accepted by", "Esi Owusu, 25 Nov 2026");
        // a donation shows no price
        assertThat(f).doesNotContainKey("Price");
    }

    @Test
    void aSaleShowsItsPriceAndAReasonItsNote() {
        OrgTransfer t = transfer();
        t.setReason(OrgTransfer.Reason.OTHER);
        t.setReasonNote("End of the joint project");
        t.setPrice(new BigDecimal("20000.50"));
        t.setHandoverMode(OrgTransfer.HandoverMode.IMMEDIATE);
        Map<String, String> f = byLabel(TransferCertificateService.facts(t, null, 1));
        assertThat(f).containsEntry("Price", "GHS 20,000.50")
                .containsEntry("Reason", "Other: End of the joint project")
                .containsEntry("Hand-over", "On acceptance")
                .doesNotContainKey("Approved by")
                .doesNotContainKey("Accepted by");
    }

    @Test
    void theLogosAreDrawnSideBySideAtOneHeight() throws Exception {
        BufferedImage wide = new BufferedImage(300, 100, BufferedImage.TYPE_INT_RGB);
        BufferedImage square = new BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB);
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(TransferCertificateService.sideBySide(List.of(wide, square), 120)));
        // 360 + a gap of 40 + 120
        assertThat(out.getHeight()).isEqualTo(120);
        assertThat(out.getWidth()).isEqualTo(520);
    }

    @Test
    void conditionsReadAsWords() {
        assertThat(TransferCertificateService.label("FAIR")).isEqualTo("Fair");
        assertThat(TransferCertificateService.label(null)).isEmpty();
    }
}
