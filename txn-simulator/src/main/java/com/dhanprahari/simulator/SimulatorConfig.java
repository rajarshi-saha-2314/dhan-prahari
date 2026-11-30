package com.dhanprahari.simulator;

import com.dhanprahari.simulator.control.SimulatorEngine;
import com.dhanprahari.simulator.generator.TransactionFactory;
import com.dhanprahari.simulator.generator.ZipfAccountPicker;
import com.dhanprahari.simulator.outcome.OutcomePolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
public class SimulatorConfig {

    @Bean
    TransactionFactory transactionFactory(@Value("${simulator.accounts}") int accounts,
                                          @Value("${simulator.zipf-exponent}") double exponent) {
        return new TransactionFactory(new ZipfAccountPicker(accounts, exponent), new ZipfAccountPicker(5_000, 1.1));
    }

    @Bean(destroyMethod = "close")
    SimulatorEngine simulatorEngine(TransactionFactory factory, KafkaTemplate<String, String> kafka, JsonMapper mapper,
                                    @Value("${simulator.limit-engine-url}") String limitEngineUrl) {
        return new SimulatorEngine(factory, new OutcomePolicy(), RestClient.create(limitEngineUrl), kafka, mapper);
    }
}
