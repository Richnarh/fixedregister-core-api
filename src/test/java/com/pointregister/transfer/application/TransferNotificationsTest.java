package com.pointregister.transfer.application;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.pointregister.transfer.application.TransferNotifications.Audience.*;
import static org.assertj.core.api.Assertions.assertThat;

class TransferNotificationsTest {
    private final TransferNotifications.Facts facts = new TransferNotifications.Facts(UUID.randomUUID(), "TR-2026-00003",
            UUID.randomUUID(), UUID.randomUUID(), "Achimota School", "Mfantsipim School", UUID.randomUUID(), null,
            UUID.randomUUID(), UUID.randomUUID(), OffsetDateTime.of(2026, 12, 14, 9, 0, 0, 0, ZoneOffset.UTC));

    private List<TransferNotifications.Audience> audiences(String type, Map<String, ?> data) {
        return TransferNotifications.notices(type, facts, data).stream().map(TransferNotifications.Notice::audience).toList();
    }

    @Test
    void eachStepTellsThePeopleTheSpecNames() {
        assertThat(audiences("SUBMITTED", Map.of())).containsExactly(SENDER_APPROVERS);
        assertThat(audiences("SENT", Map.of())).containsExactly(RECEIVER_ACCEPTERS);
        assertThat(audiences("CHANGES_REQUESTED", Map.of("note", "x"))).containsExactly(SENDER_APPROVERS_AND_CREATOR);
        assertThat(audiences("REJECTED", Map.of("note", "x"))).containsExactly(SENDER_APPROVERS_AND_CREATOR);
        assertThat(audiences("ACCEPTED", Map.of())).containsExactly(SENDER_APPROVERS_AND_CREATOR);
        assertThat(audiences("EXPIRING", Map.of())).containsExactly(RECEIVER_ACCEPTERS);
        for (String both : List.of("DISPATCHED", "COMPLETED", "FILES_COPIED", "FILES_FAILED")) {
            assertThat(audiences(both, Map.of())).as(both).containsExactly(SENDER_CONTACT, RECEIVER_CONTACT);
        }
        // the steps no one is told of
        for (String quiet : List.of("CREATED", "APPROVED", "DECLINED", "CANCELLED", "EXPIRED", "HANDOVER_EVIDENCE", "MOVEMENT_OPENED")) {
            assertThat(audiences(quiet, Map.of())).as(quiet).isEmpty();
        }
    }

    @Test
    void aReceiptIsAnnouncedOnlyWhenSomethingDiffers() {
        assertThat(audiences("RECEIPT_RECORDED", Map.of("received", 3, "short", 0, "refused", 0))).isEmpty();
        List<TransferNotifications.Notice> n = TransferNotifications.notices("RECEIPT_RECORDED", facts,
                Map.of("received", 18, "short", 1, "refused", 2));
        assertThat(n).extracting(TransferNotifications.Notice::audience).containsExactly(SENDER_CONTACT, RECEIVER_CONTACT);
        assertThat(n.getFirst().text()).contains("1 asset was reported short and 2 assets were refused");
    }

    @Test
    void theMessagesSayWhatHappenedAndWhatToDo() {
        TransferNotifications.Notice sent = TransferNotifications.notices("SENT", facts, Map.of()).getFirst();
        assertThat(sent.subject()).isEqualTo("Incoming transfer TR-2026-00003 from Achimota School");
        assertThat(sent.text()).contains("by 14 Dec 2026");
        TransferNotifications.Notice rejected = TransferNotifications.notices("REJECTED", facts, Map.of("note", "Wrong school")).getFirst();
        assertThat(rejected.text()).contains("Mfantsipim School rejected transfer TR-2026-00003: \"Wrong school\".");
        assertThat(TransferNotifications.notices("COMPLETED", facts, Map.of("received", 19)).getFirst().text())
                .contains("19 assets changed hands");
    }
}
