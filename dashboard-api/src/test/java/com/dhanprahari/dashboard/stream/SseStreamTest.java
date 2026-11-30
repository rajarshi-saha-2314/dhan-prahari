package com.dhanprahari.dashboard.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

import com.dhanprahari.dashboard.api.DashboardController;
import com.dhanprahari.dashboard.metrics.MetricsReader;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * GET /stream opens an SSE connection and receives broadcast events. DashboardConfig (a WebMvcConfigurer, so part
 * of the web slice) supplies the SseHub.
 */
@WebMvcTest(DashboardController.class)
class SseStreamTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private SseHub hub;
    @MockitoBean
    private MetricsReader metrics;
    @MockitoBean
    private StringRedisTemplate redis;

    @Test
    void connectedClientReceivesBroadcastAlerts() throws Exception {
        MvcResult result = mockMvc.perform(get("/stream")).andExpect(request().asyncStarted()).andReturn();
        assertThat(hub.subscribers()).isEqualTo(1);

        hub.broadcast("alert", Map.of("bank", "HDFC", "failureRate", 0.6));

        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getContentType()).startsWith("text/event-stream");
        assertThat(body).contains("event:alert").contains("\"bank\":\"HDFC\"");
    }
}
