package com.dhanprahari.dashboard.api;

import com.dhanprahari.dashboard.kafka.DashboardListeners;
import com.dhanprahari.dashboard.metrics.MetricsReader;
import com.dhanprahari.dashboard.metrics.MetricsReader.LiveMetrics;
import com.dhanprahari.dashboard.stream.SseHub;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * <pre>
 *   GET  /metrics/live                       latest aggregates
 *   GET  /stream                             SSE: metrics (2 s), alert, incident
 *   GET  /alerts/recent, /incidents/recent   last N, newest first
 *   GET  /review-queue?limit=50              flagged transactions awaiting review
 *   POST /review-queue/{txnId}/label         {"label":"FRAUD"|"LEGIT"} (future retraining labels)
 * </pre>
 */
@RestController
public class DashboardController {

    private static final Set<String> LABELS = Set.of("FRAUD", "LEGIT");

    private final MetricsReader metrics;
    private final SseHub hub;
    private final StringRedisTemplate redis;
    private final JsonMapper mapper;

    public DashboardController(MetricsReader metrics, SseHub hub, StringRedisTemplate redis, JsonMapper mapper) {
        this.metrics = metrics;
        this.hub = hub;
        this.redis = redis;
        this.mapper = mapper;
    }

    @GetMapping("/metrics/live")
    public LiveMetrics live() {
        return metrics.live();
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return hub.subscribe();
    }

    @GetMapping("/alerts/recent")
    public List<JsonNode> alerts(@RequestParam(defaultValue = "20") int limit) {
        return recent("alerts:recent", limit);
    }

    @GetMapping("/incidents/recent")
    public List<JsonNode> incidents(@RequestParam(defaultValue = "20") int limit) {
        return recent("incidents:recent", limit);
    }

    @GetMapping("/review-queue")
    public List<ReviewItem> reviewQueue(@RequestParam(defaultValue = "50") int limit) {
        Map<Object, Object> labels = redis.opsForHash().entries("review:labels");
        return recent(DashboardListeners.REVIEW_QUEUE, limit).stream()
                .map(flag -> new ReviewItem(flag, (String) labels.get(flag.get("txnId").asString())))
                .toList();
    }

    @PostMapping("/review-queue/{txnId}/label")
    public Map<String, String> label(@PathVariable String txnId, @RequestBody Map<String, String> body) {
        String label = body.get("label");
        if (label == null || !LABELS.contains(label)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "label must be FRAUD or LEGIT");
        }
        redis.opsForHash().put("review:labels", txnId, label);
        return Map.of("txnId", txnId, "label", label);
    }

    private List<JsonNode> recent(String key, int limit) {
        if (limit < 1 || limit > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be 1..500");
        }
        List<String> items = redis.opsForList().range(key, 0, limit - 1);
        return items == null ? List.of() : items.stream().map(mapper::readTree).toList();
    }

    /** A flagged decision event plus the analyst's label, if any. */
    public record ReviewItem(JsonNode flag, String label) {
    }
}
