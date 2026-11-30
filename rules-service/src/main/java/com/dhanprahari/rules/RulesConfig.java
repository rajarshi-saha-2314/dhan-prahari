package com.dhanprahari.rules;

import com.dhanprahari.rules.publisher.RulePublisher;
import com.dhanprahari.rules.repository.LimitRuleRepository;
import com.dhanprahari.rules.repository.RuleAuditRepository;
import com.dhanprahari.rules.repository.RuleVersionRepository;
import com.dhanprahari.rules.service.RuleService;
import com.dhanprahari.rules.validation.RuleSchemaValidator;
import java.time.Clock;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
public class RulesConfig {

    @Bean
    RuleSchemaValidator ruleSchemaValidator() {
        return new RuleSchemaValidator();
    }

    @Bean
    RuleService ruleService(LimitRuleRepository rules, RuleVersionRepository versions, RuleAuditRepository audit,
                            RuleSchemaValidator validator, ApplicationEventPublisher events, JsonMapper mapper) {
        return new RuleService(rules, versions, audit, validator, events, mapper, Clock.systemUTC());
    }

    @Bean
    RulePublisher rulePublisher(KafkaTemplate<String, String> kafka) {
        return new RulePublisher(kafka);
    }
}
