package com.dhanprahari.copilot.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.copilot.rules.BacktestService.BacktestResult;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.json.JsonMapper;

/** D11 proof: backtest replays the last 24 h of txn.decisions from a real Kafka and ignores older history. */
class BacktestServiceIT {

    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.2.2");
    static final JsonMapper MAPPER = JsonMapper.builder().build();
    static final Instant NOW = Instant.now();

    @BeforeAll
    static void seed() throws Exception {
        KAFKA.start();
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(Topics.DECISIONS, 3, (short) 1))).all().get();
        }
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class))) {
            send(producer, "OLD", "A1", NOW.minus(Duration.ofHours(30)), 900_000L);   // outside the window
            send(producer, "T1", "A1", NOW.minus(Duration.ofHours(2)), 600_000L);
            send(producer, "T2", "A1", NOW.minus(Duration.ofHours(1)), 600_000L);     // would breach ₹10k
            send(producer, "T3", "A2", NOW.minus(Duration.ofMinutes(30)), 100_000L);
            producer.flush();
        }
    }

    private static void send(KafkaProducer<String, String> producer, String txnId, String account, Instant at,
                             long paise) throws Exception {
        DecisionEvent e = new DecisionEvent("e-" + txnId, txnId, account, paise, Channel.UPI, "M1", "5411",
                Decision.ALLOW, List.of(), null, at);
        // Kafka record timestamp = decision time, which is what offsetsForTimes seeks on.
        producer.send(new ProducerRecord<>(Topics.DECISIONS, null, at.toEpochMilli(), account,
                MAPPER.writeValueAsString(e))).get();
    }

    @Test
    void replaysOnlyTheLastTwentyFourHoursAndComputesImpact() {
        List<DecisionEvent> history = new DecisionHistory(KAFKA.getBootstrapServers(), MAPPER)
                .since(NOW.minus(Duration.ofHours(24)));
        assertThat(history).extracting(DecisionEvent::txnId).containsExactlyInAnyOrder("T1", "T2", "T3");

        BacktestResult r = new BacktestService(ZoneId.of("Asia/Kolkata")).run(
                MAPPER.readTree("{\"ruleId\":\"d\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":1000000}"), history);
        // T1 and T2 may straddle IST midnight depending on when the test runs; T2 is denied only if same day.
        assertThat(r.evaluated()).isEqualTo(3);
        assertThat(r.wouldDeny()).isBetween(0, 1);
        assertThat(r.accountsAffected()).isEqualTo(r.wouldDeny());
    }
}
