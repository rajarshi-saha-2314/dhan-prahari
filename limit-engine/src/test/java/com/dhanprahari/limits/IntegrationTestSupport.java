package com.dhanprahari.limits;

import com.dhanprahari.common.events.Topics;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Full-context ITs: real Aerospike (from {@link AerospikeTestSupport}) plus a real Kafka broker, both started
 * once per JVM. Same Kafka image tag as infra/docker-compose.yml.
 *
 * <p>Topics are created up front, exactly like infra/kafka/create-topics.sh. Relying on broker auto-create
 * made the first send race topic creation, and the producer's production {@code max.block.ms=100} (which
 * protects /authorize latency) gave up first on a slow CI runner.
 */
@TestPropertySource(properties = "limits.ml.enabled=false") // ML has its own tests; subclasses may override
public abstract class IntegrationTestSupport extends AerospikeTestSupport {

    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.2.2");

    static {
        KAFKA.start();
        createTopics();
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    private static void createTopics() {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(
                    new NewTopic(Topics.DECISIONS, 12, (short) 1),
                    new NewTopic(Topics.OUTCOMES, 12, (short) 1),
                    new NewTopic(Topics.FLAGS, 6, (short) 1),
                    new NewTopic(Topics.RULES, 1, (short) 1).configs(Map.of("cleanup.policy", "compact")),
                    new NewTopic(Topics.ANALYTICS_WINDOWS, 6, (short) 1),
                    new NewTopic(Topics.ALERTS, 1, (short) 1),
                    new NewTopic(Topics.INCIDENT_SUMMARIES, 1, (short) 1))).all().get();
        } catch (Exception e) {
            throw new IllegalStateException("Could not create test topics", e);
        }
    }
}
