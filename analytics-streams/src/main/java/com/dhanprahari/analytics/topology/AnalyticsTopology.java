package com.dhanprahari.analytics.topology;

import com.dhanprahari.analytics.anomaly.AnomalyDetector;
import com.dhanprahari.analytics.sink.MetricsSink;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.events.AlertEvent;
import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.common.events.OutcomeEvent;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.common.events.WindowMetric;
import java.time.Duration;
import java.util.List;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.KTable;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.kstream.Suppressed;
import org.apache.kafka.streams.kstream.TimeWindows;
import org.apache.kafka.streams.kstream.Windowed;
import tools.jackson.databind.json.JsonMapper;

/**
 * Four windowed aggregates (event time = the record's Kafka timestamp) and one anomaly rule.
 * <ul>
 *   <li>TPS: decisions counted per 10 s tumbling window, total and per decision.</li>
 *   <li>Flag rate: flagged / total decisions per 1 min window.</li>
 *   <li>Top merchants: decisions per merchant per 1 min window.</li>
 *   <li>Bank failure rate: FAILED / all outcomes per bank per 1 min window; the FINAL value of each window
 *       (suppressed until the window closes, 5 s grace for late records) feeds the anomaly detector.</li>
 * </ul>
 * Live metrics go to the {@link MetricsSink} (Redis) and to {@code analytics.windows}; alerts go to {@code alerts}.
 */
public final class AnalyticsTopology {

    static final Duration TPS_WINDOW = Duration.ofSeconds(10);
    static final Duration MINUTE = Duration.ofMinutes(1);
    static final Duration GRACE = Duration.ofSeconds(5);

    private AnalyticsTopology() {
    }

    public static void define(StreamsBuilder builder, JsonMapper mapper, MetricsSink sink, AnomalyDetector detector) {
        JsonSerde<Counts> countsSerde = new JsonSerde<>(mapper, Counts.class);
        JsonSerde<WindowMetric> metricSerde = new JsonSerde<>(mapper, WindowMetric.class);
        JsonSerde<AlertEvent> alertSerde = new JsonSerde<>(mapper, AlertEvent.class);
        Produced<String, WindowMetric> toMetrics = Produced.with(Serdes.String(), metricSerde);

        KStream<String, DecisionEvent> decisions = builder
                .stream(Topics.DECISIONS, Consumed.with(Serdes.String(), Serdes.String()))
                .mapValues(json -> mapper.readValue(json, DecisionEvent.class));

        // TPS: every decision counts towards "ALL" and towards its own decision type.
        decisions.flatMap((k, d) -> List.of(KeyValue.pair("ALL", ""), KeyValue.pair(d.decision().name(), "")))
                .groupByKey(Grouped.with(Serdes.String(), Serdes.String()))
                .windowedBy(TimeWindows.ofSizeWithNoGrace(TPS_WINDOW))
                .count(Materialized.as("tps-counts"))
                .toStream()
                .map((window, count) -> metric("TPS", window, count, count))
                .peek((k, m) -> sink.write(m))
                .to(Topics.ANALYTICS_WINDOWS, toMetrics);

        // Flag rate (one global key per minute).
        decisions.groupBy((k, d) -> "ALL", Grouped.with(Serdes.String(), new JsonSerde<>(mapper, DecisionEvent.class)))
                .windowedBy(TimeWindows.ofSizeAndGrace(MINUTE, GRACE))
                .aggregate(Counts::zero, (k, d, c) -> c.add(d.decision() == Decision.FLAG),
                        Materialized.with(Serdes.String(), countsSerde))
                .toStream()
                .map((window, c) -> metric("FLAG_RATE", window, c.total(), c.hits()))
                .peek((k, m) -> sink.write(m))
                .to(Topics.ANALYTICS_WINDOWS, toMetrics);

        // Top merchants: count per merchant per minute (the dashboard sorts them via a Redis sorted set).
        decisions.groupBy((k, d) -> d.merchantId(), Grouped.with(Serdes.String(),
                        new JsonSerde<>(mapper, DecisionEvent.class)))
                .windowedBy(TimeWindows.ofSizeAndGrace(MINUTE, GRACE))
                .count(Materialized.as("merchant-counts"))
                .toStream()
                .map((window, count) -> metric("MERCHANT_COUNT", window, count, count))
                .peek((k, m) -> sink.write(m))
                .to(Topics.ANALYTICS_WINDOWS, toMetrics);

        // Bank failure rate from payment outcomes.
        KTable<Windowed<String>, Counts> bankCounts = builder
                .stream(Topics.OUTCOMES, Consumed.with(Serdes.String(), Serdes.String()))
                .mapValues(json -> mapper.readValue(json, OutcomeEvent.class))
                .groupBy((k, o) -> o.bank(), Grouped.with(Serdes.String(), new JsonSerde<>(mapper, OutcomeEvent.class)))
                .windowedBy(TimeWindows.ofSizeAndGrace(MINUTE, GRACE))
                .aggregate(Counts::zero, (bank, o, c) -> c.add(o.outcome() == OutcomeEvent.Outcome.FAILED),
                        Materialized.with(Serdes.String(), countsSerde));

        bankCounts.toStream()   // live, updated as payments arrive
                .map((window, c) -> metric("BANK_FAILURE", window, c.total(), c.hits()))
                .peek((k, m) -> sink.write(m))
                .to(Topics.ANALYTICS_WINDOWS, toMetrics);

        bankCounts.suppress(Suppressed.untilWindowCloses(Suppressed.BufferConfig.unbounded()))
                .toStream()     // exactly one FINAL result per bank-minute
                .flatMapValues((window, c) -> detector
                        .onClosedWindow(metric("BANK_FAILURE", window, c.total(), c.hits()).value)
                        .stream().toList())
                .selectKey((window, alert) -> alert.bank())
                .to(Topics.ALERTS, Produced.with(Serdes.String(), alertSerde));
    }

    private static KeyValue<String, WindowMetric> metric(String metric, Windowed<String> window, long total, long count) {
        WindowMetric m = new WindowMetric(metric, window.key(), window.window().startTime(), window.window().endTime(),
                total, count);
        return KeyValue.pair(metric + ":" + window.key(), m);
    }

    /** Running totals for a rate: all events and the ones of interest (failed / flagged). */
    public record Counts(long total, long hits) {

        static Counts zero() {
            return new Counts(0, 0);
        }

        Counts add(boolean hit) {
            return new Counts(total + 1, hits + (hit ? 1 : 0));
        }
    }
}
