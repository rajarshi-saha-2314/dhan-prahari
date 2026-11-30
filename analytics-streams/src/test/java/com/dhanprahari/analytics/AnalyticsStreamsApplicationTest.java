package com.dhanprahari.analytics;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** Context smoke test: wiring and topology definition load (KafkaStreams not started: no broker here). */
@SpringBootTest(properties = "spring.kafka.streams.auto-startup=false")
class AnalyticsStreamsApplicationTest {

    @Test
    void contextLoadsAndTopologyIsDefined() {
    }
}
