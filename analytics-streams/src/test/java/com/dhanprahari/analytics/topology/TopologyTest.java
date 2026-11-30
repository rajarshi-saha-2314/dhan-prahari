package com.dhanprahari.analytics.topology;

import static org.assertj.core.api.Assertions.assertThat;

import com.dhanprahari.analytics.anomaly.AnomalyDetector;
import com.dhanprahari.analytics.sink.MetricsSink;
import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.events.AlertEvent;
import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.common.events.OutcomeEvent;
import com.dhanprahari.common.events.OutcomeEvent.Outcome;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.common.events.WindowMetric;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** D7/D8 proof: the real topology driven with TopologyTestDriver (no broker), event time controlled per record. */
class TopologyTest {

    private static final Instant T0 = Instant.parse("2026-11-30T09:00:00Z");

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final List<WindowMetric> sink = new ArrayList<>();
    private TopologyTestDriver driver;
    private TestInputTopic<String, String> decisions;
    private TestInputTopic<String, String> outcomes;
    private TestOutputTopic<String, String> alerts;

    @BeforeEach
    void setUp() {
        StreamsBuilder builder = new StreamsBuilder();
        AnomalyDetector detector = new AnomalyDetector(new AnomalyDetector.Config(0.02, 3.0, 20, 2),
                Clock.fixed(T0, ZoneOffset.UTC));
        AnalyticsTopology.define(builder, mapper, (MetricsSink) sink::add, detector);
        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "topology-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        props.put(StreamsConfig.STATESTORE_CACHE_MAX_BYTES_CONFIG, 0); // emit every update immediately
        driver = new TopologyTestDriver(builder.build(), props);
        decisions = driver.createInputTopic(Topics.DECISIONS, Serdes.String().serializer(), Serdes.String().serializer());
        outcomes = driver.createInputTopic(Topics.OUTCOMES, Serdes.String().serializer(), Serdes.String().serializer());
        alerts = driver.createOutputTopic(Topics.ALERTS, Serdes.String().deserializer(), Serdes.String().deserializer());
    }

    @AfterEach
    void tearDown() {
        driver.close();
    }

    @Test
    void tpsIsCountedPerTenSecondWindowInTotalAndPerDecision() {
        decision(Decision.ALLOW, "M1", T0);
        decision(Decision.ALLOW, "M1", T0.plusSeconds(1));
        decision(Decision.FLAG, "M2", T0.plusSeconds(2));
        decision(Decision.DENY, "M1", T0.plusSeconds(3));
        decision(Decision.ALLOW, "M1", T0.plusSeconds(11)); // next 10 s window

        assertThat(latest("TPS", "ALL", T0).count()).isEqualTo(4);
        assertThat(latest("TPS", "ALLOW", T0).count()).isEqualTo(2);
        assertThat(latest("TPS", "FLAG", T0).count()).isEqualTo(1);
        assertThat(latest("TPS", "ALL", T0.plusSeconds(10)).count()).isEqualTo(1);
    }

    @Test
    void flagRateAndMerchantCountsPerMinute() {
        decision(Decision.ALLOW, "M1", T0);
        decision(Decision.FLAG, "M1", T0.plusSeconds(5));
        decision(Decision.ALLOW, "M2", T0.plusSeconds(10));
        decision(Decision.FLAG, "M1", T0.plusSeconds(20));

        WindowMetric flagRate = latest("FLAG_RATE", "ALL", T0);
        assertThat(flagRate.total()).isEqualTo(4);
        assertThat(flagRate.count()).isEqualTo(2);
        assertThat(flagRate.rate()).isEqualTo(0.5);
        assertThat(latest("MERCHANT_COUNT", "M1", T0).count()).isEqualTo(3);
        assertThat(latest("MERCHANT_COUNT", "M2", T0).count()).isEqualTo(1);
    }

    @Test
    void bankOutageRaisesAnAlertOnlyForTheFailingBank() {
        for (int minute = 0; minute < 3; minute++) {
            for (int i = 0; i < 30; i++) {
                Instant at = T0.plusSeconds(60L * minute + i);
                outcome("HDFC", i < 18 ? Outcome.FAILED : Outcome.SUCCESS, at);  // 60% failing
                outcome("SBI", i == 0 ? Outcome.FAILED : Outcome.SUCCESS, at);   // ~3%: normal
            }
        }
        outcome("SBI", Outcome.SUCCESS, T0.plusSeconds(4 * 60)); // advance stream time: closes minutes 0-2

        List<AlertEvent> raised = alerts.readValuesToList().stream()
                .map(json -> mapper.readValue(json, AlertEvent.class)).toList();
        assertThat(raised).isNotEmpty();
        assertThat(raised).extracting(AlertEvent::bank).containsOnly("HDFC");
        assertThat(raised.getFirst().failureRate()).isEqualTo(0.6);
        assertThat(raised.getFirst().total()).isEqualTo(30);
        assertThat(raised).extracting(AlertEvent::incidentId).containsOnly("HDFC-" + T0.getEpochSecond());

        WindowMetric hdfcLive = latest("BANK_FAILURE", "HDFC", T0);
        assertThat(hdfcLive.rate()).isEqualTo(0.6);
    }

    @Test
    void noAlertWhileWindowsAreStillOpen() {
        for (int i = 0; i < 30; i++) {
            outcome("HDFC", Outcome.FAILED, T0.plusSeconds(i));
        }
        assertThat(alerts.isEmpty()).isTrue(); // final results only after the window (plus grace) closes
    }

    private WindowMetric latest(String metric, String dimension, Instant windowStart) {
        WindowMetric found = null;
        for (WindowMetric m : sink) {
            if (m.metric().equals(metric) && m.dimension().equals(dimension) && m.windowStart().equals(windowStart)) {
                found = m;
            }
        }
        assertThat(found).as(metric + "/" + dimension + "@" + windowStart).isNotNull();
        return found;
    }

    private void decision(Decision decision, String merchant, Instant at) {
        DecisionEvent e = new DecisionEvent(UUID.randomUUID().toString(), "T", "A1", 100L, Channel.UPI, merchant,
                "5411", decision, List.of(), null, at);
        decisions.pipeInput("A1", mapper.writeValueAsString(e), at);
    }

    private void outcome(String bank, Outcome outcome, Instant at) {
        OutcomeEvent e = new OutcomeEvent(UUID.randomUUID().toString(), "T", "A1", 100L, Channel.UPI, "M1", bank,
                outcome, at, at);
        outcomes.pipeInput("A1", mapper.writeValueAsString(e), at);
    }
}
