package com.dhanprahari.limits.config;

import com.dhanprahari.limits.counters.CounterRepository;
import com.dhanprahari.limits.counters.WindowCalculator;
import com.dhanprahari.limits.ml.RiskAssessor;
import com.dhanprahari.limits.rules.RuleCache;
import com.dhanprahari.limits.rules.RuleEvaluator;
import com.dhanprahari.limits.rules.RuleFactory;
import com.dhanprahari.limits.rules.RuleSource;
import com.dhanprahari.limits.rules.SeedFileRuleSource;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LimitEngineProperties.class)
public class LimitEngineConfig {

    /** The single source of "now" for windows and decidedAt; replaceable in tests. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    WindowCalculator windowCalculator(LimitEngineProperties properties) {
        return new WindowCalculator(properties.zone());
    }

    @Bean
    RuleSource ruleSource(LimitEngineProperties properties, JsonMapper jsonMapper) {
        return new SeedFileRuleSource(properties.rules().seedFile(), jsonMapper);
    }

    @Bean
    RuleCache ruleCache(RuleSource ruleSource) {
        return new RuleCache(ruleSource, new RuleFactory());
    }

    @Bean
    RuleEvaluator ruleEvaluator(RuleCache ruleCache, CounterRepository counterRepository, RiskAssessor riskAssessor,
                                Clock clock) {
        return new RuleEvaluator(ruleCache, counterRepository, riskAssessor, clock);
    }
}
