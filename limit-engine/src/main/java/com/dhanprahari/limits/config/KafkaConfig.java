package com.dhanprahari.limits.config;

import com.aerospike.client.IAerospikeClient;
import com.dhanprahari.limits.compensation.CompensationHandler;
import com.dhanprahari.limits.compensation.OutcomeListener;
import com.dhanprahari.limits.counters.CounterRepository;
import com.dhanprahari.limits.dedupe.ProcessedEventStore;
import com.dhanprahari.limits.kafka.DecisionPublisher;
import com.dhanprahari.limits.kafka.RulesListener;
import com.dhanprahari.limits.rules.RuleCache;
import com.dhanprahari.limits.rules.RuleFactory;
import com.dhanprahari.limits.rules.RuleSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Async side of limit-engine: decision publishing and idempotent compensation. */
@Configuration(proxyBeanMethods = false)
public class KafkaConfig {

    @Bean
    DecisionPublisher decisionPublisher(KafkaTemplate<String, String> kafka, JsonMapper mapper, MeterRegistry meters) {
        return new DecisionPublisher(kafka, mapper, meters);
    }

    @Bean
    ProcessedEventStore processedEventStore(IAerospikeClient client, LimitEngineProperties properties) {
        return new ProcessedEventStore(client, properties.aerospike().namespace(), "processed_events",
                Duration.ofHours(24));
    }

    @Bean
    CompensationHandler compensationHandler(ProcessedEventStore processedEvents, CounterRepository counters) {
        return new CompensationHandler(processedEvents, counters);
    }

    @Bean
    OutcomeListener outcomeListener(CompensationHandler handler, JsonMapper mapper) {
        return new OutcomeListener(handler, mapper);
    }

    @Bean
    RulesListener rulesListener(RuleSource ruleSource, RuleCache ruleCache, JsonMapper mapper) {
        return new RulesListener(ruleSource, new RuleFactory(), ruleCache, mapper);
    }
}
