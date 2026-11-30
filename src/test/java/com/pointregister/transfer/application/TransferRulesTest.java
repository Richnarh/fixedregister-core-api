package com.pointregister.transfer.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.exception.ApiError;
import com.pointregister.transfer.domain.OrgTransfer.Status;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Transfer rules: the lifecycle, approvals, what can be sent and what the receiver sees. No Spring, no database. */
class TransferRulesTest {

    @Test
    void theLifecycleOnlyMovesForward() {
        TransferRules.requireMove(Status.DRAFT, Status.PENDING_SENDER_APPROVAL);
        TransferRules.requireMove(Status.PENDING_SENDER_APPROVAL, Status.DRAFT);
        TransferRules.requireMove(Status.PENDING_RECEIVER, Status.CHANGES_REQUESTED);
        TransferRules.requireMove(Status.ACCEPTED, Status.COMPLETED);
        assertThat(code(() -> TransferRules.requireMove(Status.DRAFT, Status.PENDING_RECEIVER))).isEqualTo("TRANSFER_WRONG_STATUS");
        assertThat(code(() -> TransferRules.requireMove(Status.IN_TRANSIT, Status.CANCELLED))).isEqualTo("TRANSFER_WRONG_STATUS");
        for (Status closed : EnumSet.of(Status.COMPLETED, Status.REJECTED, Status.CANCELLED, Status.EXPIRED)) {
            assertThat(TransferRules.NEXT.get(closed)).as(closed.name()).isEmpty();
            assertThat(TransferRules.OPEN).doesNotContain(closed);
        }
        assertThat(TransferRules.NEXT.keySet()).containsExactlyInAnyOrder(Status.values());
        assertThat(code(() -> TransferRules.requireStatus(Status.PENDING_RECEIVER, TransferRules.EDITABLE)))
                .isEqualTo("TRANSFER_WRONG_STATUS");
    }

    @Test
    void aTransferWaitingPastItsDateHasExpired() {
        OffsetDateTime now = OffsetDateTime.parse("2026-11-30T10:00:00Z");
        assertThat(TransferRules.effective(Status.PENDING_RECEIVER, now.minusSeconds(1), now)).isEqualTo(Status.EXPIRED);
        assertThat(TransferRules.effective(Status.PENDING_RECEIVER, now, now)).isEqualTo(Status.EXPIRED);
        assertThat(TransferRules.effective(Status.PENDING_RECEIVER, now.plusDays(1), now)).isEqualTo(Status.PENDING_RECEIVER);
        assertThat(TransferRules.effective(Status.ACCEPTED, now.minusDays(1), now)).isEqualTo(Status.ACCEPTED);
        assertThat(TransferRules.effective(Status.PENDING_RECEIVER, null, now)).isEqualTo(Status.PENDING_RECEIVER);
    }

    @Test
    void twoApproversAboveTheThresholdOrWhenSet() {
        assertThat(TransferRules.approversNeeded(1, null, new BigDecimal("1000000"))).isEqualTo(1);
        assertThat(TransferRules.approversNeeded(2, null, null)).isEqualTo(2);
        assertThat(TransferRules.approversNeeded(1, new BigDecimal("5000"), new BigDecimal("5000"))).isEqualTo(1);
        assertThat(TransferRules.approversNeeded(1, new BigDecimal("5000"), new BigDecimal("5000.01"))).isEqualTo(2);
        assertThat(TransferRules.approversNeeded(1, new BigDecimal("5000"), null)).isEqualTo(1);
    }

    @Test
    void theCreatorIsNeverTheOnlyApprover() {
        UUID creator = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        assertThat(TransferRules.approvalComplete(Set.of(other), creator, 1)).isTrue();
        assertThat(TransferRules.approvalComplete(Set.of(creator), creator, 1)).isFalse();
        assertThat(TransferRules.approvalComplete(Set.of(other), creator, 2)).isFalse();
        assertThat(TransferRules.approvalComplete(Set.of(creator, other), creator, 2)).isTrue();
        assertThat(TransferRules.approvalComplete(Set.of(other, third), creator, 2)).isTrue();

        assertThat(code(() -> TransferRules.requireApprover(Set.of(), creator, creator, 1))).isEqualTo("SELF_APPROVAL");
        TransferRules.requireApprover(Set.of(), creator, creator, 2);
        assertThat(code(() -> TransferRules.requireApprover(Set.of(other), other, creator, 2))).isEqualTo("ALREADY_DECIDED");
    }

    @Test
    void onlyAssetsOnSiteCanBeSent() {
        for (Asset.Status s : TransferRules.SENDABLE) TransferRules.requireSendable(s, "A-1");
        for (Asset.Status s : EnumSet.complementOf(EnumSet.copyOf(TransferRules.SENDABLE))) {
            assertThat(code(() -> TransferRules.requireSendable(s, "A-1"))).as(s.name()).isEqualTo("ASSET_NOT_TRANSFERABLE");
        }
        assertThat(TransferRules.SENDABLE).doesNotContain(Asset.Status.IN_TRANSIT, Asset.Status.DISPOSED, Asset.Status.TRANSFERRED_OUT);
    }

    @Test
    void theSnapshotKeepsIdentityAndHidesWhatIsNotShared() {
        Map<String, Object> asset = new HashMap<>();
        asset.put("name", "Toyota Hilux");
        asset.put("categoryName", "Vehicles");
        asset.put("code", "TPT-0001");
        asset.put("tagCode", "Q7K2");
        asset.put("currentCondition", "GOOD");
        asset.put("acquisitionCost", new BigDecimal("42000"));
        asset.put("notes", "internal only");
        asset.put("custodian", "Ama");
        Map<String, Object> attributes = Map.of("make", "Toyota", "serial_number", "SN1", "colour", "White", "engine", "2.8");

        Map<String, Object> plain = TransferRules.snapshot(asset, attributes, TransferRules.Share.defaults(), null);
        assertThat(plain).containsEntry("externalCode", "TPT-0001").containsEntry("externalTagCode", "Q7K2")
                .doesNotContainKeys("cost", "maintenance", "notes", "custodian");
        assertThat(plain.get("identity")).isEqualTo(Map.of("make", "Toyota", "serial_number", "SN1"));
        assertThat(plain.get("specifications")).isEqualTo(Map.of("colour", "White", "engine", "2.8"));

        Map<String, Object> hidden = TransferRules.snapshot(asset, attributes,
                new TransferRules.Share(true, Set.of("engine", "make"), true, true), List.of());
        assertThat(hidden.get("specifications")).isEqualTo(Map.of("colour", "White"));
        assertThat(hidden.get("identity")).isEqualTo(Map.of("make", "Toyota", "serial_number", "SN1"));
        @SuppressWarnings("unchecked")
        Map<String, Object> cost = (Map<String, Object>) hidden.get("cost");
        assertThat(cost).containsEntry("acquisitionCost", new BigDecimal("42000"));
        assertThat(hidden).containsEntry("maintenance", List.of());

        Map<String, Object> none = TransferRules.snapshot(asset, attributes, new TransferRules.Share(false, Set.of(), false, false), null);
        assertThat(none).doesNotContainKey("specifications");
        assertThat(none.get("identity")).isEqualTo(Map.of("make", "Toyota", "serial_number", "SN1"));
    }

    @Test
    void invoicesAndVideosStayUnlessChosen() {
        assertThat(TransferRules.sharedByDefault("PHOTO", "front.jpg")).isTrue();
        assertThat(TransferRules.sharedByDefault("DOCUMENT", "manual.pdf")).isTrue();
        assertThat(TransferRules.sharedByDefault("DOCUMENT", "Invoice-2024.pdf")).isFalse();
        assertThat(TransferRules.sharedByDefault("DOCUMENT", "receipt.pdf")).isFalse();
        assertThat(TransferRules.sharedByDefault("VIDEO", "walkround.mp4")).isFalse();
    }

    @Test
    void prices() {
        assertThat(TransferRules.money(null)).isNull();
        assertThat(TransferRules.money(new BigDecimal("10.50"))).isEqualByComparingTo("10.5");
        assertThat(code(() -> TransferRules.money(new BigDecimal("-1")))).isEqualTo("PRICE_INVALID");
        assertThat(code(() -> TransferRules.money(new BigDecimal("1.005")))).isEqualTo("PRICE_INVALID");

        TransferRules.requireShares(new BigDecimal("100"), Arrays.asList(null, null));
        TransferRules.requireShares(new BigDecimal("100"), List.of(new BigDecimal("60"), new BigDecimal("40.00")));
        assertThat(code(() -> TransferRules.requireShares(new BigDecimal("100"), List.of(new BigDecimal("60")))))
                .isEqualTo("PRICE_SHARES_INVALID");
        TransferRules.requireShares(null, List.of(new BigDecimal("60")));
    }

    @Test
    void thePriceIsSplitByCostAndAddsUp() {
        List<BigDecimal> byCost = TransferRules.splitPrice(new BigDecimal("100"), List.of(new BigDecimal("1"), new BigDecimal("2")));
        assertThat(byCost.get(0)).isEqualByComparingTo("33.33");
        assertThat(byCost.get(1)).isEqualByComparingTo("66.67");

        List<BigDecimal> equal = TransferRules.splitPrice(new BigDecimal("100"), Arrays.asList(null, null, null));
        assertThat(equal).extracting(BigDecimal::toPlainString).containsExactly("33.33", "33.33", "33.34");
        assertThat(equal.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("100");

        // rounding never pushes the last share below zero
        List<BigDecimal> tiny = TransferRules.splitPrice(new BigDecimal("0.05"), List.of(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE));
        assertThat(tiny).allMatch(s -> s.signum() >= 0);
        assertThat(tiny.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("0.05");

        assertThat(TransferRules.splitPrice(null, List.of(BigDecimal.ONE))).containsExactly((BigDecimal) null);
        assertThat(TransferRules.splitPrice(new BigDecimal("5"), List.of())).isEmpty();
    }

    @Test
    void notesAndNumbers() {
        assertThat(TransferRules.note("  ", 10)).isNull();
        assertThat(TransferRules.note(" ok ", 10)).isEqualTo("ok");
        assertThat(code(() -> TransferRules.note("x".repeat(11), 10))).isEqualTo("NOTE_TOO_LONG");
        assertThat(TransferRules.number(2026, 7)).isEqualTo("TR-2026-00007");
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
