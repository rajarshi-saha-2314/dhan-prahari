package com.dhanprahari.limits.ml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dhanprahari.limits.IntegrationTestSupport;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** End to end with the real ONNX model loaded at startup: the response carries a risk score. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "limits.ml.enabled=true")
class RiskScoringApiIT extends IntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JsonMapper mapper;

    @Test
    void allowedPaymentsCarryARiskScoreAndFlagsCarryModelReasons() throws Exception {
        String account = "ML-" + UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            String body = """
                    {"txnId": "T-%s", "accountId": "%s", "amountPaise": 2000, "channel": "UPI",
                     "merchantId": "M1", "merchantCategory": "5411"}
                    """.formatted(UUID.randomUUID(), account);
            String json = mockMvc.perform(post("/authorize").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            JsonNode response = mapper.readTree(json);

            String decision = response.get("decision").asString();
            assertThat(decision).isIn("ALLOW", "FLAG");
            assertThat(response.get("riskScore").asDouble()).isBetween(0.0, 1.0);
            if (decision.equals("FLAG")) {
                assertThat(response.get("reasons")).isNotEmpty();
                assertThat(response.get("reasons").get(0).get("ruleId").asString()).isEqualTo("risk-model-v1");
            } else {
                assertThat(response.get("reasons")).isEmpty();
            }
        }
    }
}
