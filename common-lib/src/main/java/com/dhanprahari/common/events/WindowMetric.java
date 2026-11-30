package com.dhanprahari.common.events;

import java.time.Instant;

/**
 * One windowed aggregate, published to {@code analytics.windows} (key = metric + ":" + dimension).
 *
 * @param metric    TPS | BANK_FAILURE | MERCHANT_COUNT | FLAG_RATE
 * @param dimension e.g. "ALL", a bank name, a merchant id
 * @param count     events of interest in the window (failed / flagged / merchant txns); equals total for TPS
 */
public record WindowMetric(
        String metric,
        String dimension,
        Instant windowStart,
        Instant windowEnd,
        long total,
        long count) {

    public double rate() {
        return total == 0 ? 0.0 : (double) count / total;
    }
}
