package com.dhanprahari.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dhanprahari.common.events.Topics;
import java.time.Duration;
import java.util.ArrayList;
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

/** Full stack: HTTP → schema validation → JPA/Postgres (versions + audit) → compacted Kafka topic. */
@SpringBootTest
@AutoConfigureMockMvc
class RulesApiIT extends RulesTestSupport {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void createUpdateDeleteKeepsVersionsAndAuditAndPublishesEachChange() throws Exception {
        String id = "it-" + UUID.randomUUID().toString().substring(0, 8);
        String v1 = "{\"ruleId\":\"" + id + "\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":100000}";
        String v2 = "{\"ruleId\":\"" + id + "\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":50000}";

        mockMvc.perform(post("/rules").header("X-Actor", "alice").contentType(MediaType.APPLICATION_JSON).content(v1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.definition.limitPaise").value(100000));
        mockMvc.perform(put("/rules/" + id).header("X-Actor", "bob").contentType(MediaType.APPLICATION_JSON).content(v2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
        mockMvc.perform(get("/rules/" + id))
                .andExpect(jsonPath("$.currentVersion").value(2))
                .andExpect(jsonPath("$.versions.length()").value(2))
                .andExpect(jsonPath("$.versions[0].definition.limitPaise").value(50000))
                .andExpect(jsonPath("$.audit[0].action").value("UPDATED"))
                .andExpect(jsonPath("$.audit[0].actor").value("bob"))
                .andExpect(jsonPath("$.audit[1].action").value("CREATED"));
        mockMvc.perform(get("/rules/changes").param("minutes", "5"))
                .andExpect(jsonPath("$[?(@.ruleId == '" + id + "')].action").value(
                        org.hamcrest.Matchers.contains("UPDATED", "CREATED")));
        mockMvc.perform(delete("/rules/" + id).header("X-Actor", "carol")).andExpect(status().isNoContent());
        mockMvc.perform(get("/rules/" + id)).andExpect(jsonPath("$.active").value(false));

        // Three records for this key, in order: v1, v2, tombstone.
        List<ConsumerRecord<String, String>> records = recordsFor(id, 3);
        assertThat(records).extracting(ConsumerRecord::value).containsExactly(v1, v2, null);
    }

    @Test
    void invalidRuleIsRejectedWithProblemDetailAndNothingIsStoredOrPublished() throws Exception {
        String id = "bad-" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/rules").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruleId\":\"" + id + "\",\"type\":\"VELOCITY\",\"maxCount\":5,\"windowMinutes\":999}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid rule"))
                .andExpect(jsonPath("$.errors").isNotEmpty());
        mockMvc.perform(get("/rules/" + id)).andExpect(status().isNotFound());
    }

    @Test
    void duplicateCreateIsAConflict() throws Exception {
        String id = "dup-" + UUID.randomUUID().toString().substring(0, 8);
        String rule = "{\"ruleId\":\"" + id + "\",\"type\":\"VELOCITY\",\"maxCount\":3,\"windowMinutes\":5}";
        mockMvc.perform(post("/rules").contentType(MediaType.APPLICATION_JSON).content(rule)).andExpect(status().isCreated());
        mockMvc.perform(post("/rules").contentType(MediaType.APPLICATION_JSON).content(rule)).andExpect(status().isConflict());
    }

    private List<ConsumerRecord<String, String>> recordsFor(String key, int expected) {
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(Topics.RULES));
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (found.size() < expected && System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> {
                    if (key.equals(r.key())) {
                        found.add(r);
                    }
                });
            }
        }
        return found;
    }
}
