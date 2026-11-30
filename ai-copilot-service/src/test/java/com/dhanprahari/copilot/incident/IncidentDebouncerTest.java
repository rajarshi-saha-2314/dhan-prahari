package com.dhanprahari.copilot.incident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dhanprahari.common.events.AlertEvent;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.copilot.incident.IncidentAgent.IncidentSummary;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.json.JsonMapper;

/** D12 proof: 50 alerts for one incident → exactly ONE LLM call (real Redis SET NX; agent mocked). */
class IncidentDebouncerTest {

    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.10.3-alpine").withExposedPorts(6379);
    static StringRedisTemplate redis;

    private final IncidentAgent agent = mock(IncidentAgent.class);
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private AlertListener listener;

    @BeforeAll
    static void startRedis() {
        REDIS.start();
        LettuceConnectionFactory factory = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();
    }

    @BeforeEach
    void setUp() {
        listener = new AlertListener(new IncidentDebouncer(redis, Duration.ofHours(1)), agent, kafka,
                JsonMapper.builder().build());
        when(agent.summarize(any())).thenAnswer(inv -> {
            AlertEvent a = inv.getArgument(0);
            return new IncidentSummary(a.incidentId(), a.bank(), "summary", List.of("liveMetrics()"), "m", 5, Instant.now());
        });
    }

    @Test
    void fiftyConcurrentAlertsForOneIncidentTriggerOneSummary() throws Exception {
        String incident = "HDFC-" + UUID.randomUUID();
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 50; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    listener.handle(alert(incident));
                    return null;
                }));
            }
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }
        verify(agent, times(1)).summarize(any());
        verify(kafka, times(1)).send(eq(Topics.INCIDENT_SUMMARIES), eq(incident), anyString());
    }

    @Test
    void differentIncidentsAreSummarisedSeparately() {
        listener.handle(alert("HDFC-" + UUID.randomUUID()));
        listener.handle(alert("AXIS-" + UUID.randomUUID()));
        verify(agent, times(2)).summarize(any());
    }

    @Test
    void failedSummaryReleasesTheIncidentSoTheNextAlertRetries() {
        String incident = "SBI-" + UUID.randomUUID();
        // doThrow/doReturn: re-stubbing with when(...) would invoke the existing answer with a null alert.
        doThrow(new RuntimeException("groq down"))
                .doReturn(new IncidentSummary(incident, "SBI", "ok", List.of(), "m", 1, Instant.now()))
                .when(agent).summarize(any());

        listener.handle(alert(incident));
        listener.handle(alert(incident));

        verify(agent, times(2)).summarize(any());
        verify(kafka, times(1)).send(eq(Topics.INCIDENT_SUMMARIES), eq(incident), anyString());
        assertThat(redis.hasKey("copilot:incident:" + incident)).isTrue();
    }

    private static AlertEvent alert(String incidentId) {
        Instant now = Instant.now();
        return new AlertEvent(UUID.randomUUID().toString(), incidentId, AlertEvent.BANK_FAILURE_SPIKE,
                incidentId.substring(0, incidentId.indexOf('-')), 0.6, 0.02, 100, 60, now.minusSeconds(60), now, now);
    }
}
