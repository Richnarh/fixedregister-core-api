package com.pointregister.inspection.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InspectionRulesTest {
    private static final InspectionRules.Item TIDY = item("tidy", InspectionRules.Type.CHECK, true, false, null, null, null, null);
    private static final InspectionRules.Item SMOKE = item("smoke_alarm", InspectionRules.Type.PASS_FAIL, true, true, null, null, null, null);
    private static final InspectionRules.Item PRESSURE = item("extinguisher_bar", InspectionRules.Type.NUMBER, true, false, null, null,
            new BigDecimal("12"), new BigDecimal("15"));
    private static final InspectionRules.Item BEDDING = item("bedding", InspectionRules.Type.CHOICE, false, false, List.of("Clean", "Stained", "Torn"),
            List.of("Torn"), null, null);
    private static final InspectionRules.Item ROOM = item("room_photo", InspectionRules.Type.PHOTO, true, false, null, null, null, null);

    private static InspectionRules.Item item(String key, InspectionRules.Type type, boolean required, boolean photo, List<String> options,
                                             List<String> fail, BigDecimal min, BigDecimal max) {
        return new InspectionRules.Item(key, key.replace('_', ' '), type, required, photo, options == null ? List.of() : options,
                fail == null ? List.of() : fail, null, min, max, false);
    }

    @Test
    void eachTypeOfItemPassesOrFailsInItsOwnWay() {
        assertThat(InspectionRules.evaluate(TIDY, "true")).isTrue();
        assertThat(InspectionRules.evaluate(TIDY, "no")).isFalse();
        assertThat(InspectionRules.evaluate(SMOKE, "fail")).isFalse();
        assertThat(InspectionRules.evaluate(SMOKE, "NA")).isNull();
        assertThat(InspectionRules.evaluate(PRESSURE, "13.5")).isTrue();
        assertThat(InspectionRules.evaluate(PRESSURE, "9")).isFalse();
        assertThat(InspectionRules.evaluate(BEDDING, "Stained")).isTrue();
        assertThat(InspectionRules.evaluate(BEDDING, "Torn")).isFalse();
        assertThat(InspectionRules.evaluate(BEDDING, " ")).isNull();
        assertCode(() -> InspectionRules.evaluate(BEDDING, "Missing"), "ANSWER_INVALID");
        assertCode(() -> InspectionRules.evaluate(PRESSURE, "high"), "ANSWER_INVALID");
        assertCode(() -> InspectionRules.evaluate(TIDY, "maybe"), "ANSWER_INVALID");
    }

    @Test
    void completingNeedsEveryRequiredAnswerAndPhoto() {
        List<InspectionRules.Item> items = List.of(TIDY, SMOKE, PRESSURE, BEDDING, ROOM);
        Map<String, InspectionRules.Answer> answers = new HashMap<>();
        answers.put("tidy", new InspectionRules.Answer("tidy", "true", true, 0));
        answers.put("smoke_alarm", new InspectionRules.Answer("smoke_alarm", "PASS", true, 0));
        assertThat(InspectionRules.missing(items, answers)).containsExactly("smoke_alarm", "extinguisher_bar", "room_photo");
        answers.put("smoke_alarm", new InspectionRules.Answer("smoke_alarm", "PASS", true, 1));
        answers.put("extinguisher_bar", new InspectionRules.Answer("extinguisher_bar", "10", false, 0));
        answers.put("room_photo", new InspectionRules.Answer("room_photo", null, null, 2));
        assertThat(InspectionRules.missing(items, answers)).isEmpty();
        InspectionRules.Outcome o = InspectionRules.outcome(answers);
        assertThat(o.passed()).isEqualTo(2);
        assertThat(o.failed()).isEqualTo(1);
        assertThat(o.pass()).isFalse();
    }

    @Test
    void checklistsAreChecked() {
        List<InspectionRules.Item> ok = InspectionRules.items(List.of(TIDY, BEDDING,
                new InspectionRules.Item("photo", "Photo", InspectionRules.Type.PHOTO, true, false, null, null, " ", null, null, false)));
        assertThat(ok.get(2).photoRequired()).isTrue();
        assertThat(ok.get(2).unit()).isNull();
        assertCode(() -> InspectionRules.items(List.of()), "ITEMS_INVALID");
        assertCode(() -> InspectionRules.items(List.of(TIDY, TIDY)), "ITEMS_INVALID");
        assertCode(() -> InspectionRules.items(List.of(item("Bad Key", InspectionRules.Type.CHECK, false, false, null, null, null, null))), "ITEMS_INVALID");
        assertCode(() -> InspectionRules.items(List.of(item("choice", InspectionRules.Type.CHOICE, false, false, null, null, null, null))), "ITEMS_INVALID");
        assertCode(() -> InspectionRules.items(List.of(item("odd", InspectionRules.Type.CHOICE, false, false, List.of("A"), List.of("B"), null, null))),
                "ITEMS_INVALID");
        assertCode(() -> InspectionRules.items(List.of(item("range", InspectionRules.Type.NUMBER, false, false, null, null, BigDecimal.TEN, BigDecimal.ONE))),
                "ITEMS_INVALID");
    }

    @Test
    void photosAttachToTheInspectionAndValuesStayWithinTheColumn() {
        assertThat(com.pointregister.media.application.MediaRules.TARGET_TYPES).contains(InspectionService.MEDIA_TARGET);
        assertCode(() -> InspectionRules.evaluate(ROOM, "x".repeat(2001)), "ANSWER_INVALID");
        assertCode(() -> InspectionRules.items(List.of(item("big", InspectionRules.Type.CHOICE, false, false, List.of("x".repeat(101)), null, null, null))),
                "ITEMS_INVALID");
    }

    @Test
    void itemsSurviveTheirJson() {
        List<InspectionRules.Item> items = InspectionRules.items(List.of(TIDY, PRESSURE, BEDDING));
        assertThat(InspectionRules.fromJson(InspectionRules.toJson(items))).isEqualTo(items);
        assertThat(InspectionRules.number(2026, 3)).isEqualTo("INS-2026-00003");
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
