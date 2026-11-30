package com.dhanprahari.common.events;

import java.time.Instant;

/**
 * Published to {@code alerts} by analytics-streams when a bank's failure rate spikes. Consumed by
 * dashboard-api (live alerts) and ai-copilot-service (incident summaries).
 *
 * @param incidentId stable per bank + incident start window, so repeated alerts for one outage share it
 */
public record AlertEvent(
        String alertId,
        String incidentId,
        String type,
        String bank,
        double failureRate,
        double baselineRate,
        long total,
        long failed,
        Instant windowStart,
        Instant windowEnd,
        Instant detectedAt) {

    public static final String BANK_FAILURE_SPIKE = "BANK_FAILURE_SPIKE";
}
