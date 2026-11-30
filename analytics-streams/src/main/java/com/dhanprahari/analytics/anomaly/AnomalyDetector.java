package com.dhanprahari.analytics.anomaly;

import com.dhanprahari.common.events.AlertEvent;
import com.dhanprahari.common.events.WindowMetric;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Bank failure spike rule, applied to FINAL (closed) 1-minute windows:
 * a window breaches when it has at least {@code minVolume} payments and a failure rate above
 * {@code baseline × multiplier}; an alert fires once a bank breaches {@code consecutive} windows in a row,
 * and again for every further breaching window (same incidentId, so consumers can de-duplicate).
 * Requiring volume and consecutive windows stops one unlucky low-traffic minute from paging anyone.
 *
 * <p>State (breach streaks) is in memory: fine for a single analytics instance; a scaled-out deployment would
 * keep it in a Kafka Streams state store keyed by bank.
 */
public class AnomalyDetector {

    private final Config config;
    private final Clock clock;
    private final Map<String, Streak> streaks = new HashMap<>();

    public AnomalyDetector(Config config, Clock clock) {
        this.config = config;
        this.clock = clock;
    }

    public synchronized Optional<AlertEvent> onClosedWindow(WindowMetric bank) {
        double threshold = config.baselineFailureRate() * config.multiplier();
        boolean breach = bank.total() >= config.minVolume() && bank.rate() > threshold;
        if (!breach) {
            streaks.remove(bank.dimension());
            return Optional.empty();
        }
        Streak streak = streaks.merge(bank.dimension(), new Streak(1, bank.windowStart().getEpochSecond()),
                (old, ignored) -> new Streak(old.windows() + 1, old.startEpochSecond()));
        if (streak.windows() < config.consecutiveWindows()) {
            return Optional.empty();
        }
        return Optional.of(new AlertEvent(UUID.randomUUID().toString(),
                bank.dimension() + "-" + streak.startEpochSecond(), AlertEvent.BANK_FAILURE_SPIKE, bank.dimension(),
                bank.rate(), config.baselineFailureRate(), bank.total(), bank.count(), bank.windowStart(),
                bank.windowEnd(), clock.instant()));
    }

    public record Config(double baselineFailureRate, double multiplier, long minVolume, int consecutiveWindows) {
    }

    private record Streak(int windows, long startEpochSecond) {
    }
}
