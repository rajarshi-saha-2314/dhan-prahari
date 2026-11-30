package com.dhanprahari.limits.counters;

import static org.assertj.core.api.Assertions.assertThat;

import com.dhanprahari.limits.counters.WindowCalculator.Windows;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

/** Window boundaries: IST calendar day/month and minute-granular velocity windows. */
class SlidingWindowTest {

    private final WindowCalculator calculator = new WindowCalculator(ZoneId.of("Asia/Kolkata"));

    @Test
    void dayRollsOverAtIstMidnightNotUtcMidnight() {
        // IST = UTC+05:30, so IST midnight is 18:30 UTC of the previous UTC day.
        Windows lastSecond = calculator.windowsAt(Instant.parse("2026-11-30T18:29:59Z"));
        Windows firstSecond = calculator.windowsAt(Instant.parse("2026-11-30T18:30:00Z"));

        assertThat(lastSecond.dayKey()).isEqualTo("20261130");
        assertThat(firstSecond.dayKey()).isEqualTo("20261201");
        assertThat(firstSecond.prevDayKey()).isEqualTo("20261130");
    }

    @Test
    void utcMidnightIsMidDayInIst() {
        Windows w = calculator.windowsAt(Instant.parse("2026-12-01T00:00:00Z"));
        assertThat(w.dayKey()).isEqualTo("20261201");
    }

    @Test
    void monthAndPreviousKeysRollOverTogetherAtIstMonthStart() {
        Windows w = calculator.windowsAt(Instant.parse("2026-11-30T18:30:00Z")); // 1 Dec 00:00 IST

        assertThat(w.monthKey()).isEqualTo("202612");
        assertThat(w.prevMonthKey()).isEqualTo("202611");
        assertThat(w.prevDayKey()).isEqualTo("20261130");
    }

    @Test
    void yearBoundary() {
        Windows w = calculator.windowsAt(Instant.parse("2026-12-31T18:30:00Z")); // 1 Jan 2027 00:00 IST

        assertThat(w.dayKey()).isEqualTo("20270101");
        assertThat(w.prevDayKey()).isEqualTo("20261231");
        assertThat(w.monthKey()).isEqualTo("202701");
        assertThat(w.prevMonthKey()).isEqualTo("202612");
    }

    @Test
    void leapDay() {
        Windows w = calculator.windowsAt(Instant.parse("2028-02-29T18:30:00Z")); // 1 Mar 2028 00:00 IST

        assertThat(w.dayKey()).isEqualTo("20280301");
        assertThat(w.prevDayKey()).isEqualTo("20280229");
    }

    @Test
    void epochMinuteIsZoneIndependentAndFloored() {
        Instant start = Instant.parse("2026-11-30T10:15:00Z");
        long minute = start.getEpochSecond() / 60;

        assertThat(calculator.windowsAt(start).epochMinute()).isEqualTo(minute);
        assertThat(calculator.windowsAt(start.plusSeconds(59)).epochMinute()).isEqualTo(minute);
        assertThat(calculator.windowsAt(start.plusSeconds(60)).epochMinute()).isEqualTo(minute + 1);
        assertThat(new WindowCalculator(ZoneId.of("UTC")).windowsAt(start).epochMinute()).isEqualTo(minute);
    }

    @Test
    void velocityWindowIncludesCurrentMinuteAndPreviousNMinusOne() {
        Windows w = calculator.windowsAt(Instant.parse("2026-11-30T10:15:30Z"));
        long now = w.epochMinute();

        assertThat(w.velocityWindowStart(10)).isEqualTo(now - 9);
        assertThat(w.velocityWindowStart(1)).isEqualTo(now);
    }

    @Test
    void trimCutoffKeepsExactlyTheLargestPossibleWindow() {
        Windows w = calculator.windowsAt(Instant.parse("2026-11-30T10:15:30Z"));

        assertThat(w.minuteTrimCutoff()).isEqualTo(w.velocityWindowStart(WindowCalculator.MAX_VELOCITY_WINDOW_MINUTES));
        assertThat(w.minuteTrimCutoff()).isEqualTo(w.epochMinute() - 59);
    }

    @Test
    void channelKeysSortBetweenTheirDayAndTheNextSoTrimmingByRangeIsCorrect() {
        String olderChannelKey = Windows.channelKey("20261128", "UPI");
        String cutoff = "20261129";
        String keptChannelKey = Windows.channelKey("20261129", "UPI");

        assertThat(olderChannelKey).isLessThan(cutoff);
        assertThat(keptChannelKey).isGreaterThan(cutoff);
        assertThat(Windows.channelKey("202610", "AEPS")).isLessThan("202611");
    }
}
