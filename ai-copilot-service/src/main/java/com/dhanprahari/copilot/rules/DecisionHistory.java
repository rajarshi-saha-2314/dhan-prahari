package com.dhanprahari.copilot.rules;

import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.common.events.Topics;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndTimestamp;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Backtest data source: replays the last N hours of {@code txn.decisions} straight from Kafka (7-day retention).
 *
 * <p>Why not history-service? Cassandra is modelled per account-month for statements; "every decision in the
 * last 24 h across all accounts" would be a full-table scan there, which is exactly what that model avoids.
 * Kafka already holds the ordered log: seek each partition to the offset at (now - N h) and read to the end.
 * Read-only: a throwaway consumer group, no commits.
 */
public class DecisionHistory {

    private static final int MAX_EVENTS = 1_000_000;

    private final String bootstrapServers;
    private final JsonMapper mapper;

    public DecisionHistory(String bootstrapServers, JsonMapper mapper) {
        this.bootstrapServers = bootstrapServers;
        this.mapper = mapper;
    }

    public List<DecisionEvent> since(Instant from) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "copilot-backtest-" + UUID.randomUUID(),
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false,
                ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 5_000,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<DecisionEvent> events = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            List<TopicPartition> partitions = consumer.partitionsFor(Topics.DECISIONS).stream()
                    .map(p -> new TopicPartition(p.topic(), p.partition())).toList();
            consumer.assign(partitions);
            Map<TopicPartition, Long> query = new HashMap<>();
            partitions.forEach(tp -> query.put(tp, from.toEpochMilli()));
            Map<TopicPartition, OffsetAndTimestamp> start = consumer.offsetsForTimes(query);
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            Map<TopicPartition, Long> remaining = new HashMap<>();
            for (TopicPartition tp : partitions) {
                OffsetAndTimestamp offset = start.get(tp);
                long startOffset = offset == null ? end.get(tp) : offset.offset(); // null: nothing that recent
                consumer.seek(tp, startOffset);
                if (startOffset < end.get(tp)) {
                    remaining.put(tp, end.get(tp));
                }
            }
            while (!remaining.isEmpty() && events.size() < MAX_EVENTS) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(500))) {
                    TopicPartition tp = new TopicPartition(record.topic(), record.partition());
                    Long stop = remaining.get(tp);
                    if (stop == null || record.offset() >= stop) {
                        continue;
                    }
                    events.add(mapper.readValue(record.value(), DecisionEvent.class));
                    if (record.offset() + 1 >= stop) {
                        remaining.remove(tp);
                    }
                }
            }
        }
        return events;
    }
}
