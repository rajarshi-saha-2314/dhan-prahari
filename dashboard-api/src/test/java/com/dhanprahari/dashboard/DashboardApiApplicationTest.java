package com.dhanprahari.dashboard;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** Context smoke test (Kafka listeners not started; Redis connects lazily). */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class DashboardApiApplicationTest {

    @Test
    void contextLoads() {
    }
}
