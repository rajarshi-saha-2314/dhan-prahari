package com.dhanprahari.copilot.tools;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.ListOffsetsResult.ListOffsetsResultInfo;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;

/** Read-only Kafka admin queries: committed vs latest offsets → lag per consumer group. */
public class ConsumerLagReader {

    static final List<String> GROUPS = List.of("history-service", "limit-engine-compensation", "dashboard-api");

    private final String bootstrapServers;

    public ConsumerLagReader(String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    public Map<String, Long> lagByGroup() {
        Map<String, Long> lag = new LinkedHashMap<>();
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 5_000))) {
            for (String group : GROUPS) {
                Map<TopicPartition, OffsetAndMetadata> committed = admin.listConsumerGroupOffsets(group)
                        .partitionsToOffsetAndMetadata().get(5, TimeUnit.SECONDS);
                Map<TopicPartition, OffsetSpec> latestQuery = new HashMap<>();
                committed.keySet().forEach(tp -> latestQuery.put(tp, OffsetSpec.latest()));
                Map<TopicPartition, ListOffsetsResultInfo> latest = admin.listOffsets(latestQuery).all()
                        .get(5, TimeUnit.SECONDS);
                long total = 0;
                for (Map.Entry<TopicPartition, OffsetAndMetadata> e : committed.entrySet()) {
                    if (e.getValue() != null) {
                        total += Math.max(0, latest.get(e.getKey()).offset() - e.getValue().offset());
                    }
                }
                lag.put(group, total);
            }
        } catch (Exception e) {
            throw new IllegalStateException("consumer lag unavailable: " + e.getMessage(), e);
        }
        return lag;
    }
}
