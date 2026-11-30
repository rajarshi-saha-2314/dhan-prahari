package com.dhanprahari.copilot.config;

import com.dhanprahari.copilot.audit.LlmCallLog;
import com.dhanprahari.copilot.incident.AlertListener;
import com.dhanprahari.copilot.incident.IncidentAgent;
import com.dhanprahari.copilot.incident.IncidentDebouncer;
import com.dhanprahari.copilot.rules.BacktestService;
import com.dhanprahari.copilot.rules.DecisionHistory;
import com.dhanprahari.copilot.rules.RuleDraftService;
import com.dhanprahari.copilot.rules.RuleDraftValidator;
import com.dhanprahari.copilot.rules.RulesClient;
import com.dhanprahari.copilot.tools.ConsumerLagReader;
import com.dhanprahari.copilot.tools.CopilotTools;
import com.dhanprahari.copilot.tools.ReadOnlyHttp;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wiring. The ChatModel is Spring AI's OpenAI-compatible model configured for Groq (application.properties);
 * the key comes only from the GROQ_API_KEY environment variable and is never logged.
 */
@Configuration(proxyBeanMethods = false)
public class CopilotConfig {

    @Bean
    ChatClient chatClient(ChatModel chatModel) {
        return ChatClient.create(chatModel);
    }

    @Bean
    LlmCallLog llmCallLog() {
        return new LlmCallLog();
    }

    @Bean
    RuleDraftService ruleDraftService(ChatClient chat, JsonMapper mapper, LlmCallLog log,
                                      @Value("${spring.kafka.bootstrap-servers}") String bootstrap,
                                      @Value("${copilot.rules-service-url}") String rulesUrl,
                                      @Value("${spring.ai.openai.chat.options.model}") String model,
                                      @Value("${copilot.backtest-hours}") int backtestHours) throws IOException {
        return new RuleDraftService(chat, new RuleDraftValidator(mapper), new BacktestService(ZoneId.of("Asia/Kolkata")),
                new DecisionHistory(bootstrap, mapper), new RulesClient(RestClient.create(rulesUrl)), log,
                prompt("prompts/rule-draft.st"), model, Duration.ofHours(backtestHours), Clock.systemUTC());
    }

    @Bean
    IncidentAgent incidentAgent(ChatClient chat, LlmCallLog log,
                                @Value("${spring.kafka.bootstrap-servers}") String bootstrap,
                                @Value("${copilot.dashboard-api-url}") String dashboardUrl,
                                @Value("${copilot.rules-service-url}") String rulesUrl,
                                @Value("${spring.ai.openai.chat.options.model}") String model) throws IOException {
        ReadOnlyHttp dashboard = ReadOnlyHttp.of(RestClient.create(dashboardUrl));
        ReadOnlyHttp rules = ReadOnlyHttp.of(RestClient.create(rulesUrl));
        ConsumerLagReader lag = new ConsumerLagReader(bootstrap);
        return new IncidentAgent(chat, () -> new CopilotTools(dashboard, rules, lag), log,
                prompt("prompts/incident.st"), model, Clock.systemUTC());
    }

    @Bean
    IncidentDebouncer incidentDebouncer(StringRedisTemplate redis, @Value("${copilot.incident-debounce}") Duration window) {
        return new IncidentDebouncer(redis, window);
    }

    @Bean
    AlertListener alertListener(IncidentDebouncer debouncer, IncidentAgent agent, KafkaTemplate<String, String> kafka,
                                JsonMapper mapper) {
        return new AlertListener(debouncer, agent, kafka, mapper);
    }

    private static String prompt(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }
}
