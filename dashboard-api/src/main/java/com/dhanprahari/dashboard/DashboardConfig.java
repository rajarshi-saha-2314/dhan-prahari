package com.dhanprahari.dashboard;

import com.dhanprahari.dashboard.kafka.DashboardListeners;
import com.dhanprahari.dashboard.metrics.MetricsReader;
import com.dhanprahari.dashboard.stream.SseHub;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class DashboardConfig implements WebMvcConfigurer {

    private final String[] allowedOrigins;

    public DashboardConfig(@Value("${dashboard.cors.allowed-origins}") String[] allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    @Bean
    SseHub sseHub() {
        return new SseHub();
    }

    @Bean
    MetricsReader metricsReader(StringRedisTemplate redis) {
        return new MetricsReader(redis);
    }

    @Bean
    DashboardListeners dashboardListeners(StringRedisTemplate redis, SseHub hub, JsonMapper mapper) {
        return new DashboardListeners(redis, hub, mapper);
    }

    @Bean
    MetricsPusher metricsPusher(MetricsReader reader, SseHub hub) {
        return new MetricsPusher(reader, hub);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**").allowedOrigins(allowedOrigins).allowedMethods("GET", "POST");
    }

    /** Pushes a metrics snapshot to all SSE subscribers every 2 s (skips the Redis read if nobody listens). */
    public static class MetricsPusher {
        private final MetricsReader reader;
        private final SseHub hub;

        MetricsPusher(MetricsReader reader, SseHub hub) {
            this.reader = reader;
            this.hub = hub;
        }

        @Scheduled(fixedRate = 2000)
        public void push() {
            if (hub.subscribers() > 0) {
                hub.broadcast("metrics", reader.live());
            }
        }
    }
}
