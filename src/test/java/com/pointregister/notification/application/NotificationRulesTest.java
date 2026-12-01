package com.pointregister.notification.application;

import com.pointregister.exception.ApiError;
import com.pointregister.notification.domain.TrackedDate;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationRulesTest {
    private static final List<String> DEFAULTS = List.of("IN_APP", "EMAIL");

    @Test
    void channelsAreTheMembersChoiceElseTheDefaultsAndMandatoryOnesStay() {
        assertThat(NotificationRules.channels(DEFAULTS, false, null, null)).containsExactly("IN_APP", "EMAIL");
        assertThat(NotificationRules.channels(DEFAULTS, false, List.of("IN_APP", "SMS"), null)).containsExactly("IN_APP", "SMS");
        // a security notice cannot lose its email
        assertThat(NotificationRules.channels(DEFAULTS, true, List.of("IN_APP"), null)).containsExactlyInAnyOrder("IN_APP", "EMAIL");
        // a reminder rule adds texts for custodians
        assertThat(NotificationRules.channels(DEFAULTS, false, null, List.of("SMS"))).containsExactly("IN_APP", "EMAIL", "SMS");
        assertThat(NotificationRules.channels(DEFAULTS, false, List.of("FAX"), null)).isEmpty();
        // ... but never over the member's own choice
        assertThat(NotificationRules.channels(DEFAULTS, false, List.of("IN_APP"), List.of("SMS", "EMAIL"))).containsExactly("IN_APP");
    }

    @Test
    void aMandatoryTypeCannotBeSwitchedOff() {
        assertCode(() -> NotificationRules.checkChoice(List.of("IN_APP"), DEFAULTS, true), "TYPE_MANDATORY");
        assertCode(() -> NotificationRules.checkChoice(List.of("PIGEON"), DEFAULTS, false), "CHANNELS_INVALID");
        assertThat(NotificationRules.checkChoice(List.of("EMAIL", "EMAIL"), DEFAULTS, false)).containsExactly("EMAIL");
        assertThat(NotificationRules.checkChoice(null, DEFAULTS, true)).isNull();
    }

    @Test
    void aTextAt2230IsHeldUntil0700AndQuietHoursCanCrossMidnight() {
        LocalTime from = LocalTime.of(21, 0);
        LocalTime to = LocalTime.of(7, 0);
        assertThat(NotificationRules.quiet(LocalTime.of(22, 30), from, to)).isTrue();
        assertThat(NotificationRules.quiet(LocalTime.of(6, 59), from, to)).isTrue();
        assertThat(NotificationRules.quiet(LocalTime.of(7, 0), from, to)).isFalse();
        assertThat(NotificationRules.quiet(LocalTime.of(13, 0), LocalTime.of(12, 0), LocalTime.of(14, 0))).isTrue();
        OffsetDateTime late = OffsetDateTime.of(2026, 12, 1, 22, 30, 0, 0, ZoneOffset.UTC);
        assertThat(NotificationRules.release(late, from, to)).isEqualTo(OffsetDateTime.of(2026, 12, 2, 7, 0, 0, 0, ZoneOffset.UTC));
        OffsetDateTime early = OffsetDateTime.of(2026, 12, 1, 5, 0, 0, 0, ZoneOffset.UTC);
        assertThat(NotificationRules.release(early, from, to)).isEqualTo(OffsetDateTime.of(2026, 12, 1, 7, 0, 0, 0, ZoneOffset.UTC));
        OffsetDateTime noon = OffsetDateTime.of(2026, 12, 1, 12, 0, 0, 0, ZoneOffset.UTC);
        assertThat(NotificationRules.release(noon, from, to)).isEqualTo(noon);
    }

    @Test
    void failuresAreRetriedAfter1_5_30Minutes_2And6HoursThenFailed() {
        OffsetDateTime t = OffsetDateTime.of(2026, 12, 1, 9, 0, 0, 0, ZoneOffset.UTC);
        assertThat(NotificationRules.retryAt(t, 1)).isEqualTo(t.plusMinutes(1));
        assertThat(NotificationRules.retryAt(t, 3)).isEqualTo(t.plusMinutes(30));
        assertThat(NotificationRules.retryAt(t, 5)).isEqualTo(t.plusHours(6));
        assertThat(NotificationRules.retryAt(t, 6)).isNull();
    }

    @Test
    void templatesFillTheirVariablesAndTextsKeepTheirLink() {
        assertThat(NotificationRules.render("Hello {{name}}, {{ title }}{{missing}}.", Map.of("name", "Ama", "title", "Check $1")))
                .isEqualTo("Hello Ama, Check $1.");
        String link = "https://app.example/assets/1";
        String sms = NotificationRules.sms("Insurance of bus GR-1234 ".repeat(10) + link, link);
        assertThat(sms).hasSizeLessThanOrEqualTo(160).endsWith(link);
        assertThat(NotificationRules.sms("Short one", null)).isEqualTo("Short one");
    }

    @Test
    void theAllowanceCountsThisMonthOnly() {
        assertThat(NotificationRules.usedThisMonth(LocalDate.of(2026, 12, 1), 150, LocalDate.of(2026, 12, 20))).isEqualTo(150);
        assertThat(NotificationRules.usedThisMonth(LocalDate.of(2026, 11, 1), 200, LocalDate.of(2026, 12, 1))).isZero();
        assertThat(NotificationRules.usedThisMonth(null, 9, LocalDate.of(2026, 12, 1))).isZero();
    }

    @Test
    void remindersFallOnTheirOffsetsThenEveryWeekWhileOverdue() {
        LocalDate due = LocalDate.of(2027, 1, 31);
        List<Integer> offsets = List.of(60, 30, 7, 0);
        assertThat(NotificationRules.reminderStep(due, due.minusDays(30), offsets, 7)).isEqualTo("before:30");
        assertThat(NotificationRules.reminderStep(due, due, offsets, 7)).isEqualTo("before:0");
        assertThat(NotificationRules.reminderStep(due, due.minusDays(29), offsets, 7)).isNull();
        assertThat(NotificationRules.reminderStep(due, due.plusDays(7), offsets, 7)).isEqualTo("overdue:7");
        assertThat(NotificationRules.reminderStep(due, due.plusDays(8), offsets, 7)).isNull();
        assertThat(NotificationRules.reminderStep(due, due.plusDays(14), offsets, 0)).isNull();
        // across a leap day: 29 Feb 2028 is 7 days before 7 March
        assertThat(NotificationRules.reminderStep(LocalDate.of(2028, 3, 7), LocalDate.of(2028, 2, 29), offsets, 7)).isEqualTo("before:7");
        // escalation: 7 days overdue reaches the first level, 14 the second
        assertThat(NotificationRules.escalationLevel(7, List.of(7, 14))).isEqualTo(1);
        assertThat(NotificationRules.escalationLevel(14, List.of(7, 14))).isEqualTo(2);
        assertThat(NotificationRules.escalationLevel(3, List.of(7, 14))).isZero();
    }

    @Test
    void aReminderIsKeyedSoARunTwiceMakesItOnceAndANewDateAfresh() {
        UUID id = UUID.randomUUID();
        String k = NotificationRules.dedupeKey("REMINDER_DUE", id, "before:7", LocalDate.of(2027, 1, 31));
        assertThat(k).isEqualTo(NotificationRules.dedupeKey("REMINDER_DUE", id, "before:7", LocalDate.of(2027, 1, 31)));
        assertThat(k).isNotEqualTo(NotificationRules.dedupeKey("REMINDER_DUE", id, "before:7", LocalDate.of(2028, 1, 31)));
    }

    @Test
    void theClosestRuleWins() {
        UUID vehicles = UUID.randomUUID();
        UUID buses = UUID.randomUUID();
        TrackedDateService.Rule busRule = rule(1);
        TrackedDateService.Rule vehicleRule = rule(2);
        TrackedDateService.Rule kindRule = rule(3);
        TrackedDateService.Rule anyRule = rule(4);
        List<TrackedDateService.Candidate> rules = List.of(new TrackedDateService.Candidate("insurance", vehicles, vehicleRule),
                new TrackedDateService.Candidate("insurance", null, kindRule), new TrackedDateService.Candidate("*", null, anyRule),
                new TrackedDateService.Candidate("insurance", buses, busRule));
        assertThat(TrackedDateService.pick("insurance", List.of(buses, vehicles), rules)).isSameAs(busRule);
        assertThat(TrackedDateService.pick("insurance", List.of(UUID.randomUUID(), vehicles), rules)).isSameAs(vehicleRule);
        assertThat(TrackedDateService.pick("insurance", List.of(), rules)).isSameAs(kindRule);
        assertThat(TrackedDateService.pick("warranty", List.of(), rules)).isSameAs(anyRule);
        assertThat(TrackedDateService.pick("warranty", List.of(), List.of())).isSameAs(TrackedDateService.DEFAULT);
        assertCode(() -> TrackedDateService.offsets(List.of(400)), "OFFSETS_INVALID");
        assertThat(TrackedDateService.offsets(Arrays.asList(7, 60, 7, null, 30))).containsExactly(60, 30, 7);
    }

    @Test
    void aRemindersTitleSaysHowFarOffItIs() {
        TrackedDate t = new TrackedDate();
        t.setLabel("Insurance: GR-1234 Bus");
        t.setDueDate(LocalDate.of(2027, 1, 31));
        assertThat(TrackedDateService.title(t, LocalDate.of(2027, 1, 1))).isEqualTo("Insurance: GR-1234 Bus: due in 30 days");
        assertThat(TrackedDateService.title(t, LocalDate.of(2027, 1, 31))).endsWith("due today");
        assertThat(TrackedDateService.title(t, LocalDate.of(2027, 2, 7))).endsWith("7 days overdue");
    }

    @Test
    void theDigestGroupsByTypeThenBranch() {
        String body = DigestJob.DigestText.body(List.of(
                new DigestJob.DigestText.Item("REMINDER_DUE", "Accra", "Insurance due", "/a"),
                new DigestJob.DigestText.Item("MAINTENANCE_PART_LOW", null, "Filters low", "/p"),
                new DigestJob.DigestText.Item("REMINDER_DUE", "Accra", "Roadworthy due", "/b")));
        assertThat(body).startsWith("Maintenance part low").contains("Reminder due\n  Accra\n    - Insurance due\n    - Roadworthy due");
    }

    @Test
    void providerReportsMustCarryTheirSignature() throws Exception {
        byte[] body = "{\"providerId\":\"x\",\"status\":\"DELIVERED\"}".getBytes(StandardCharsets.UTF_8);
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec("s3cret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = HexFormat.of().formatHex(mac.doFinal(body));
        assertThat(NotificationCentre.validSignature("s3cret", body, sig)).isTrue();
        assertThat(NotificationCentre.validSignature("s3cret", body, "sha256=" + sig)).isTrue();
        assertThat(NotificationCentre.validSignature("other", body, sig)).isFalse();
        assertThat(NotificationCentre.validSignature("s3cret", body, null)).isFalse();
    }

    private static TrackedDateService.Rule rule(int every) {
        return new TrackedDateService.Rule(List.of(30), every, TrackedDateService.DEFAULT.recipients(), List.of(), List.of("EMAIL"));
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
