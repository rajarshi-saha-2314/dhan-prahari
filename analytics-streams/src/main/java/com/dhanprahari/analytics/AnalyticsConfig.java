package com.dhanprahari.analytics;

import com.dhanprahari.analytics.anomaly.AnomalyDetector;
import com.dhanprahari.analytics.sink.MetricsSink;
import com.dhanprahari.analytics.sink.RedisSink;
import com.dhanprahari.analytics.topology.AnalyticsTopology;
import java.time.Clock;
import org.apache.kafka.streams.StreamsBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableKafkaStreams
public class AnalyticsConfig {

    @Bean
    MetricsSink metricsSink(StringRedisTemplate redis) {
        return new RedisSink(redis);
    }

    @Bean
    AnomalyDetector anomalyDetector(@Value("${analytics.anomaly.baseline-failure-rate}") double baseline,
                                    @Value("${analytics.anomaly.multiplier}") double multiplier,
                                    @Value("${analytics.anomaly.min-volume}") long minVolume,
                                    @Value("${analytics.anomaly.consecutive-windows}") int consecutive) {
        return new AnomalyDetector(new AnomalyDetector.Config(baseline, multiplier, minVolume, consecutive),
                Clock.systemUTC());
    }

    /** Registers the topology on Spring Kafka's StreamsBuilder; Spring starts/stops the KafkaStreams instance. */
    @Bean
    Boolean analyticsTopology(StreamsBuilder builder, JsonMapper mapper, MetricsSink sink, AnomalyDetector detector) {
        AnalyticsTopology.define(builder, mapper, sink, detector);
        return Boolean.TRUE;
    }
}
