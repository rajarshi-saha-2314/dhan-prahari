package com.dhanprahari.limits.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.limits.IntegrationTestSupport;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** An authorize call publishes its decision to txn.decisions, keyed by accountId. */
@SpringBootTest
@AutoConfigureMockMvc
class DecisionPublishIT extends IntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JsonMapper mapper;

    @Test
    void authorizePublishesTheDecisionKeyedByAccount() throws Exception {
        String account = "PUB-" + UUID.randomUUID();
        String txnId = "T-" + UUID.randomUUID();
        mockMvc.perform(post("/authorize").contentType(MediaType.APPLICATION_JSON).content("""
                        {"txnId": "%s", "accountId": "%s", "amountPaise": 12345, "channel": "WALLET",
                         "merchantId": "M7", "merchantCategory": "5411"}
                        """.formatted(txnId, account)))
                .andExpect(status().isOk());

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(Topics.DECISIONS));
            ConsumerRecord<String, String> found = null;
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (found == null && System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    if (record.value().contains(txnId)) {
                        found = record;
                    }
                }
            }
            assertThat(found).as("decision event for " + txnId).isNotNull();
            assertThat(found.key()).isEqualTo(account);
            DecisionEvent event = mapper.readValue(found.value(), DecisionEvent.class);
            assertThat(event.decision()).isEqualTo(Decision.ALLOW);
            assertThat(event.amountPaise()).isEqualTo(12345L);
            assertThat(event.channel()).isEqualTo(Channel.WALLET);
            assertThat(event.eventId()).isNotBlank();
            assertThat(event.decidedAt()).isNotNull();
        }
    }
}
