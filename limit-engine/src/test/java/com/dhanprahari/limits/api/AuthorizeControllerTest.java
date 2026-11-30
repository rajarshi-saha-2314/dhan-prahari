package com.dhanprahari.limits.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dhanprahari.limits.counters.CounterStoreBusyException;
import com.dhanprahari.limits.counters.CounterStoreUnavailableException;
import com.dhanprahari.limits.counters.WindowCalculator;
import com.dhanprahari.limits.kafka.DecisionPublisher;
import com.dhanprahari.limits.rules.RuleEvaluator;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Web slice only: the fail-closed 503 mapping, without needing an Aerospike outage. */
@WebMvcTest(AuthorizeController.class)
@Import(AuthorizeControllerTest.Config.class)
class AuthorizeControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private RuleEvaluator evaluator;
    @MockitoBean
    private DecisionPublisher decisionPublisher;

    @Test
    void counterStoreOutageFailsClosedWith503ProblemDetail() throws Exception {
        when(evaluator.evaluate(any())).thenThrow(new CounterStoreUnavailableException("timeout", null));

        mockMvc.perform(post("/authorize").contentType(MediaType.APPLICATION_JSON).content("""
                        {"txnId": "T1", "accountId": "A1", "amountPaise": 100, "channel": "UPI",
                         "merchantId": "M1", "merchantCategory": "5411"}
                        """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Counter store unavailable"))
                .andExpect(jsonPath("$.decision").doesNotExist());
    }

    @Test
    void hotAccountIsA503BusyProblemDetail() throws Exception {
        when(evaluator.evaluate(any())).thenThrow(new CounterStoreBusyException("KEY_BUSY", null));

        mockMvc.perform(post("/authorize").contentType(MediaType.APPLICATION_JSON).content("""
                        {"txnId": "T1", "accountId": "A1", "amountPaise": 100, "channel": "UPI",
                         "merchantId": "M1", "merchantCategory": "5411"}
                        """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Counter store busy"));
    }

    @TestConfiguration
    static class Config {
        @Bean
        WindowCalculator windowCalculator() {
            return new WindowCalculator(ZoneId.of("Asia/Kolkata"));
        }
    }
}
