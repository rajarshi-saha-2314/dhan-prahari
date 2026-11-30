package com.dhanprahari.dashboard;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dhanprahari.dashboard.kafka.DashboardListeners;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;

/** dashboard-api against a real Redis, seeded in the exact key layout analytics-streams writes. */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
@AutoConfigureMockMvc
class DashboardApiIT {

    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.10.3-alpine").withExposedPorts(6379);

    static {
        REDIS.start();
    }

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private DashboardListeners listeners;

    @BeforeEach
    void clean() {
        redis.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    void liveMetricsComeFromTheAnalyticsKeys() throws Exception {
        redis.opsForHash().putAll("metrics:tps", Map.of("windowStart", "2026-11-30T09:00:00Z",
                "ALL", "500", "ALLOW", "470", "DENY", "20", "FLAG", "10"));
        redis.opsForHash().putAll("metrics:flagrate", Map.of("rate", "0.02"));
        redis.opsForSet().add("metrics:banks", "HDFC", "SBI");
        redis.opsForHash().putAll("metrics:bank:HDFC", Map.of("total", "100", "failed", "60", "rate", "0.6"));
        redis.opsForHash().putAll("metrics:bank:SBI", Map.of("total", "300", "failed", "6", "rate", "0.02"));
        redis.opsForZSet().add("metrics:merchants:202611300900", "M1", 40);
        redis.opsForZSet().add("metrics:merchants:202611300900", "M2", 90);
        redis.opsForValue().set("metrics:merchants:latest", "metrics:merchants:202611300900");

        mockMvc.perform(get("/metrics/live"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tps").value(50.0))                // 500 decisions / 10 s
                .andExpect(jsonPath("$.flagged").value(10))
                .andExpect(jsonPath("$.flagRate").value(0.02))
                .andExpect(jsonPath("$.banks[0].bank").value("HDFC"))    // worst bank first
                .andExpect(jsonPath("$.banks[0].failureRate").value(0.6))
                .andExpect(jsonPath("$.topMerchants[0].merchantId").value("M2"));
    }

    @Test
    void emptyRedisGivesZerosNotErrors() throws Exception {
        mockMvc.perform(get("/metrics/live"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tps").value(0.0))
                .andExpect(jsonPath("$.banks").isEmpty());
    }

    @Test
    void flaggedTransactionsQueueForReviewAndCanBeLabelled() throws Exception {
        listeners.onFlag("{\"txnId\":\"T1\",\"decision\":\"FLAG\",\"riskScore\":0.97}");
        listeners.onFlag("{\"txnId\":\"T2\",\"decision\":\"FLAG\",\"riskScore\":0.61}");

        mockMvc.perform(post("/review-queue/T1/label").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"FRAUD\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/review-queue"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].flag.txnId").value("T2"))      // newest first
                .andExpect(jsonPath("$[0].label").doesNotExist())
                .andExpect(jsonPath("$[1].label").value("FRAUD"));
        mockMvc.perform(post("/review-queue/T2/label").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"MAYBE\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void alertsAreKeptNewestFirst() throws Exception {
        listeners.onAlert("{\"alertId\":\"a1\",\"bank\":\"HDFC\"}");
        listeners.onAlert("{\"alertId\":\"a2\",\"bank\":\"AXIS\"}");

        mockMvc.perform(get("/alerts/recent"))
                .andExpect(jsonPath("$[0].alertId").value("a2"))
                .andExpect(jsonPath("$[1].bank").value("HDFC"));
    }
}
