package com.dhanprahari.limits.counters;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Maps an instant to the counter keys of every window it falls into.
 *
 * <p>Daily and monthly windows are calendar windows in the configured zone (Asia/Kolkata): limits
 * reset at IST midnight regardless of the server's own time zone. Velocity uses epoch minutes, which
 * are zone-independent. Always fed the server clock, never a client-supplied timestamp.
 */
public class WindowCalculator {

    /** Largest velocity window a rule may use; minute entries older than this are trimmed. */
    public static final int MAX_VELOCITY_WINDOW_MINUTES = 60;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final ZoneId zone;

    public WindowCalculator(ZoneId zone) {
        this.zone = zone;
    }

    public ZoneId zone() {
        return zone;
    }

    public Windows windowsAt(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, zone);
        return new Windows(
                today.format(DAY),
                today.minusDays(1).format(DAY),
                today.format(MONTH),
                today.minusMonths(1).format(MONTH),
                Math.floorDiv(now.getEpochSecond(), 60));
    }

    /**
     * Counter keys for one instant.
     *
     * <p>Keys are strings so the per-channel variant can share the same map ({@code "20261130"} and
     * {@code "20261130|UPI"}). Lexicographic order matches date order, so "remove keys below
     * {@code prevDayKey}" deletes exactly the days older than yesterday, channel keys included
     * ({@code "20261128|UPI" < "20261129" < "20261129|UPI"}).
     *
     * <p>Yesterday's day and last month's month keys are kept (not trimmed) so a compensation event
     * arriving just after midnight can still release the amount it consumed (Phase 3).
     */
    public record Windows(String dayKey, String prevDayKey, String monthKey, String prevMonthKey, long epochMinute) {

        public static String channelKey(String windowKey, String channel) {
            return windowKey + "|" + channel;
        }

        /** First epoch minute inside a velocity window of {@code windowMinutes} ending at (and including) now. */
        public long velocityWindowStart(int windowMinutes) {
            return epochMinute - windowMinutes + 1;
        }

        /** Minute entries strictly below this value are outside every possible window and get trimmed. */
        public long minuteTrimCutoff() {
            return velocityWindowStart(MAX_VELOCITY_WINDOW_MINUTES);
        }
    }
}
