package com.pointregister.transfer.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HandoverRulesTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    record Line(UUID itemId, String code) {
    }

    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final Map<UUID, List<String>> codes = new LinkedHashMap<>(Map.of(a, List.of("PC-001", "TAG-9"), b, List.of("PC-002")));

    @Test
    void theCodesOnAnAssetAreTheSendersCodeAndTag() {
        JsonNode snapshot = JSON.readTree("{\"name\":\"Laptop\",\"externalCode\":\"pc-001 \",\"externalTagCode\":\"Tag-9\"}");
        assertThat(HandoverRules.codes(snapshot)).containsExactly("PC-001", "TAG-9");
        assertThat(HandoverRules.codes(JSON.readTree("{\"externalCode\":null,\"externalTagCode\":\" \"}"))).isEmpty();
        assertThat(HandoverRules.codes(null)).isEmpty();
    }

    @Test
    void aScanNamesItsItemByIdOrByAPrintedCode() {
        Map<UUID, Line> matched = HandoverRules.match(codes, List.of(new Line(null, " tag-9"), new Line(b, null)), Line::itemId, Line::code);
        assertThat(matched.keySet()).containsExactly(a, b);
    }

    @Test
    void anUnknownScanIsRefusedWithWhatWasScanned() {
        UUID stranger = UUID.randomUUID();
        assertThatThrownBy(() -> HandoverRules.match(codes, List.of(new Line(stranger, null), new Line(null, "PC-999")), Line::itemId,
                Line::code))
                .isInstanceOf(ApiError.class)
                .satisfies(e -> {
                    assertThat(((ApiError) e).getDetails()).isEqualTo("ITEM_UNKNOWN");
                    assertThat(((ApiError) e).getData().toString()).contains(stranger.toString()).contains("PC-999");
                });
    }

    @Test
    void anItemScannedTwiceOrALineNamingNothingIsRefused() {
        assertCode(() -> HandoverRules.match(codes, List.of(new Line(a, null), new Line(null, "PC-001")), Line::itemId, Line::code),
                "ITEMS_INVALID");
        assertCode(() -> HandoverRules.match(codes, List.of(new Line(null, " ")), Line::itemId, Line::code), "ITEMS_INVALID");
        assertCode(() -> HandoverRules.match(codes, Arrays.asList((Line) null), Line::itemId, Line::code), "ITEMS_INVALID");
        assertThat(HandoverRules.match(codes, null, Line::itemId, Line::code)).isEmpty();
    }

    @Test
    void aCodeOnTwoAssetsOfTheTransferMustBeChosenFromTheList() {
        UUID c = UUID.randomUUID();
        Map<UUID, List<String>> clash = new LinkedHashMap<>(codes);
        clash.put(c, List.of("PC-002"));
        assertCode(() -> HandoverRules.match(clash, List.of(new Line(null, "pc-002")), Line::itemId, Line::code), "CODE_AMBIGUOUS");
        // by its item, or by a code of its own, it is still found
        assertThat(HandoverRules.match(clash, List.of(new Line(c, null), new Line(null, "TAG-9")), Line::itemId, Line::code).keySet())
                .containsExactly(c, a);
    }

    @Test
    void aShortAssetHasNoConditionAndARefusedOneSaysWhy() {
        assertCode(() -> HandoverRules.checkLine(HandoverRules.Outcome.SHORT, true, null), "CONDITION_NOT_ALLOWED");
        assertCode(() -> HandoverRules.checkLine(HandoverRules.Outcome.REFUSED, false, "  "), "NOTE_REQUIRED");
        assertThat(HandoverRules.checkLine(HandoverRules.Outcome.REFUSED, true, " screen cracked ")).isEqualTo("screen cracked");
        assertThat(HandoverRules.checkLine(HandoverRules.Outcome.RECEIVED, true, null)).isNull();
        assertCode(() -> HandoverRules.checkLine(HandoverRules.Outcome.RECEIVED, false, "x".repeat(1001)), "NOTE_TOO_LONG");
    }

    @Test
    void theReceiversLineageFollowsTheSenders() {
        UUID chain = UUID.randomUUID();
        assertThat(new HandoverRules.Lineage(chain, 2).next()).isEqualTo(new HandoverRules.Lineage(chain, 3));
    }

    @Test
    void thePublicCodeIsRandomAndFitsTheColumn() {
        SecureRandom random = new SecureRandom();
        String one = HandoverRules.publicCode(random);
        assertThat(one).matches("^[A-Za-z0-9_-]{24}$");
        assertThat(HandoverRules.publicCode(random)).isNotEqualTo(one);
    }

    @Test
    void aPhonesPositionIsBothOrNeither() {
        HandoverRules.checkPlace(null, null);
        HandoverRules.checkPlace(5.6, -0.2);
        assertCode(() -> HandoverRules.checkPlace(5.6, null), "GPS_INVALID");
        assertCode(() -> HandoverRules.checkPlace(91.0, 0.0), "GPS_INVALID");
    }

    @Test
    void theSharedIdentityAndSpecificationsBecomeTheReceiversAttributes() {
        JsonNode snapshot = JSON.readTree("{\"identity\":{\"serial_number\":\"SN1\"},\"specifications\":{\"ram_gb\":16},\"cost\":{\"acquisitionCost\":5}}");
        JsonNode attributes = TransferCompletion.attributes(snapshot);
        assertThat(attributes.get("serial_number").asString()).isEqualTo("SN1");
        assertThat(attributes.get("ram_gb").asInt()).isEqualTo(16);
        assertThat(attributes.has("acquisitionCost")).isFalse();
        assertThat(TransferCompletion.attributes(null).isEmpty()).isTrue();
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
