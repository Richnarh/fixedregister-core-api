package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.*;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UptimeRulesTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ZoneId ACCRA = ZoneId.of("Africa/Accra");
    private final UptimeRules.Schedule school = UptimeRules.parse(JSON.readTree("""
            {"MON":[["07:00","18:00"]],"TUE":[["07:00","18:00"]],"WED":[["07:00","18:00"]],"THU":[["07:00","18:00"]],"FRI":[["07:00","18:00"]]}"""));

    private static OffsetDateTime at(int month, int day, int hour) {
        return OffsetDateTime.of(2026, month, day, hour, 0, 0, 0, ZoneOffset.UTC);
    }

    @Test
    void anEmptyScheduleIsAlwaysOpen() {
        assertThat(UptimeRules.parse(JSON.readTree("{}")).always()).isTrue();
        assertThat(UptimeRules.parse(null).always()).isTrue();
        // a 30-day month of 24/7
        assertThat(UptimeRules.scheduledMinutes(UptimeRules.Schedule.ALWAYS, LocalDateTime.of(2026, 11, 1, 0, 0),
                LocalDateTime.of(2026, 12, 1, 0, 0))).isEqualTo(30L * 24 * 60);
    }

    @Test
    void weekdayHoursCountOnlyInsideTheirWindows() {
        // Mon 30 Nov 2026 to Mon 7 Dec: five days of 11 hours
        assertThat(UptimeRules.scheduledMinutes(school, LocalDateTime.of(2026, 11, 30, 0, 0), LocalDateTime.of(2026, 12, 7, 0, 0)))
                .isEqualTo(5L * 11 * 60);
    }

    @Test
    void aBreakdownOvernightCostsASchoolOnlyItsOpenHours() {
        // down Mon 18:00 to Tue 10:00: only Tue 07:00-10:00 was scheduled
        UptimeRules.Uptime u = UptimeRules.uptime(school, List.of(new UptimeRules.Down(at(11, 30, 18), at(12, 1, 10))),
                at(11, 30, 0), at(12, 7, 0), ACCRA);
        assertThat(u.scheduledHours()).isEqualTo(55.0);
        assertThat(u.downHours()).isEqualTo(3.0);
        assertThat(u.percent()).isEqualTo(94.55);
        // a hospital's machine loses the whole night
        UptimeRules.Uptime h = UptimeRules.uptime(UptimeRules.Schedule.ALWAYS,
                List.of(new UptimeRules.Down(at(11, 30, 18), at(12, 1, 10))), at(11, 30, 0), at(12, 7, 0), ACCRA);
        assertThat(h.downHours()).isEqualTo(16.0);
    }

    @Test
    void downtimeIsClippedToThePeriodAcrossMonthEndAndOpenOnesRunToItsEnd() {
        // down from 30 Nov 12:00, still open: November's report counts the 12 hours to the end of the month
        UptimeRules.Uptime nov = UptimeRules.uptime(UptimeRules.Schedule.ALWAYS, List.of(new UptimeRules.Down(at(11, 30, 12), null)),
                at(11, 1, 0), at(12, 1, 0), ACCRA);
        assertThat(nov.downHours()).isEqualTo(12.0);
        assertThat(nov.scheduledHours()).isEqualTo(720.0);
        // overlapping entries count once
        UptimeRules.Uptime both = UptimeRules.uptime(UptimeRules.Schedule.ALWAYS, List.of(
                new UptimeRules.Down(at(11, 2, 0), at(11, 2, 10)), new UptimeRules.Down(at(11, 2, 5), at(11, 2, 12))),
                at(11, 1, 0), at(12, 1, 0), ACCRA);
        assertThat(both.downHours()).isEqualTo(12.0);
    }

    @Test
    void nothingScheduledMeansNoUptimeFigure() {
        // a weekend for the school
        UptimeRules.Uptime weekend = UptimeRules.uptime(school, List.of(), at(12, 5, 0), at(12, 7, 0), ACCRA);
        assertThat(weekend.scheduledHours()).isZero();
        assertThat(weekend.percent()).isNull();
    }

    @Test
    void aScheduleIsChecked() {
        for (String bad : List.of("{\"MONDAY\":[]}", "{\"MON\":[[\"18:00\",\"07:00\"]]}", "{\"MON\":[[\"7:00\",\"18:00\"]]}",
                "{\"MON\":[[\"07:00\",\"12:00\"],[\"11:00\",\"14:00\"]]}", "[]")) {
            assertThatThrownBy(() -> UptimeRules.parse(JSON.readTree(bad))).as(bad)
                    .isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo("SCHEDULE_INVALID");
        }
        UptimeRules.Schedule night = UptimeRules.parse(JSON.readTree("{\"SAT\":[[\"00:00\",\"06:00\"],[\"22:00\",\"24:00\"]]}"));
        assertThat(night.on(DayOfWeek.SATURDAY)).hasSize(2);
        assertThat(night.on(DayOfWeek.SUNDAY)).isEmpty();
    }

    @Test
    void aClosedDowntimesHoursAreWallClock() {
        assertThat(UptimeRules.hours(at(11, 30, 18), at(12, 1, 10))).isEqualTo(16.0);
        assertThat(UptimeRules.hours(at(12, 1, 10), at(11, 30, 18))).isZero();
    }
}
