package com.dhanprahari.copilot.incident;

import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * One LLM summary per incident: an outage fires an alert every minute, but only the first one for an incidentId
 * gets summarised. Redis {@code SET key NX EX} is atomic, so even concurrent alerts (or several copilot
 * instances) produce exactly one winner. Protects the Groq free-tier quota.
 */
public class IncidentDebouncer {

    private final StringRedisTemplate redis;
    private final Duration window;

    public IncidentDebouncer(StringRedisTemplate redis, Duration window) {
        this.redis = redis;
        this.window = window;
    }

    /** @return true for exactly one caller per incident per window */
    public boolean tryAcquire(String incidentId) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key(incidentId), "1", window));
    }

    /** Summary failed (e.g. LLM down): let the next alert of this incident try again. */
    public void release(String incidentId) {
        redis.delete(key(incidentId));
    }

    private static String key(String incidentId) {
        return "copilot:incident:" + incidentId;
    }
}
