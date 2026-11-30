package com.dhanprahari.analytics.sink;

import com.dhanprahari.common.events.WindowMetric;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Writes the latest window of each metric to Redis, where dashboard-api reads it in O(1).
 * <pre>
 *   metrics:tps                 hash  windowStart, ALL, ALLOW, DENY, FLAG   (10 s window)
 *   metrics:bank:{bank}         hash  windowStart, total, failed, rate      (1 min window)
 *   metrics:banks               set   bank names seen
 *   metrics:flagrate            hash  windowStart, total, flagged, rate     (1 min window)
 *   metrics:merchants:{minute}  zset  merchantId -> count, TTL 1 h; metrics:merchants:latest -> key
 * </pre>
 * Values are the window's CURRENT aggregate (set, not increment), so re-emitted updates are idempotent.
 */
public class RedisSink implements MetricsSink {

    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyyMMddHHmm").withZone(ZoneOffset.UTC);

    private final StringRedisTemplate redis;

    public RedisSink(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void write(WindowMetric m) {
        String start = m.windowStart().toString();
        switch (m.metric()) {
            case "TPS" -> redis.opsForHash().putAll("metrics:tps", Map.of("windowStart", start,
                    m.dimension(), Long.toString(m.count())));
            case "BANK_FAILURE" -> {
                redis.opsForHash().putAll("metrics:bank:" + m.dimension(), Map.of("windowStart", start,
                        "total", Long.toString(m.total()), "failed", Long.toString(m.count()),
                        "rate", Double.toString(m.rate())));
                redis.opsForSet().add("metrics:banks", m.dimension());
            }
            case "FLAG_RATE" -> redis.opsForHash().putAll("metrics:flagrate", Map.of("windowStart", start,
                    "total", Long.toString(m.total()), "flagged", Long.toString(m.count()),
                    "rate", Double.toString(m.rate())));
            case "MERCHANT_COUNT" -> {
                String key = "metrics:merchants:" + MINUTE.format(m.windowStart());
                redis.opsForZSet().add(key, m.dimension(), m.count());
                redis.expire(key, Duration.ofHours(1));
                redis.opsForValue().set("metrics:merchants:latest", key);
            }
            default -> throw new IllegalArgumentException("Unknown metric " + m.metric());
        }
    }
}
