package com.dhanprahari.copilot;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** Context smoke test: wiring loads with no Groq key and no broker (listeners not started, no LLM call made). */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class AiCopilotApplicationTest {

    @Test
    void contextLoads() {
    }
}
