package com.dhanprahari.dashboard.kafka;

import com.dhanprahari.common.events.Topics;
import com.dhanprahari.dashboard.stream.SseHub;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Bridges Kafka to the dashboard: alerts and incident summaries are pushed live over SSE and kept in short
 * Redis lists for page loads; flagged transactions feed the review queue.
 */
public class DashboardListeners {

    static final String ALERTS = "alerts:recent";
    static final String INCIDENTS = "incidents:recent";
    public static final String REVIEW_QUEUE = "review:queue";

    private final StringRedisTemplate redis;
    private final SseHub hub;
    private final JsonMapper mapper;

    public DashboardListeners(StringRedisTemplate redis, SseHub hub, JsonMapper mapper) {
        this.redis = redis;
        this.hub = hub;
        this.mapper = mapper;
    }

    @KafkaListener(topics = Topics.ALERTS, groupId = "dashboard-api")
    public void onAlert(String json) {
        pushAndTrim(ALERTS, json, 100);
        hub.broadcast("alert", mapper.readTree(json));
    }

    @KafkaListener(topics = Topics.INCIDENT_SUMMARIES, groupId = "dashboard-api")
    public void onIncidentSummary(String json) {
        pushAndTrim(INCIDENTS, json, 50);
        hub.broadcast("incident", mapper.readTree(json));
    }

    @KafkaListener(topics = Topics.FLAGS, groupId = "dashboard-api")
    public void onFlag(String json) {
        pushAndTrim(REVIEW_QUEUE, json, 500);
    }

    private void pushAndTrim(String key, String json, int keep) {
        redis.opsForList().leftPush(key, json);
        redis.opsForList().trim(key, 0, keep - 1);
    }
}
