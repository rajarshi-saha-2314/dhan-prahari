package com.dhanprahari.limits;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Full-context ITs: real Aerospike (from {@link AerospikeTestSupport}) plus a real Kafka broker, both started
 * once per JVM. Same Kafka image tag as infra/docker-compose.yml.
 */
public abstract class IntegrationTestSupport extends AerospikeTestSupport {

    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.2.2");

    static {
        KAFKA.start();
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }
}
