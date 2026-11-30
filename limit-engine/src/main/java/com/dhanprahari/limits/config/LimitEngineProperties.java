package com.dhanprahari.limits.config;

import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

/** All {@code limits.*} settings (see application.properties for defaults). */
@ConfigurationProperties("limits")
public record LimitEngineProperties(ZoneId zone, Aerospike aerospike, Rules rules) {

    /**
     * @param maxConnsPerNode upper bound on concurrent Aerospike commands; exceeding it fails fast (503)
     * @param socketTimeout   per-attempt network timeout
     * @param totalTimeout    whole-command budget; with no retries this bounds the /authorize store wait
     * @param counterTtl      record TTL, refreshed on every write, so inactive accounts age out
     */
    public record Aerospike(String host, int port, String namespace, String countersSet, int maxConnsPerNode,
                            Duration connectTimeout, Duration socketTimeout, Duration totalTimeout,
                            Duration counterTtl) {
    }

    public record Rules(Resource seedFile) {
    }
}
