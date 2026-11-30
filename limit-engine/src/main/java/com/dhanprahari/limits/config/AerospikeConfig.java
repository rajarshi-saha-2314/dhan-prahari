package com.dhanprahari.limits.config;

import com.aerospike.client.AerospikeClient;
import com.aerospike.client.Host;
import com.aerospike.client.IAerospikeClient;
import com.aerospike.client.policy.ClientPolicy;
import com.aerospike.client.policy.WritePolicy;
import com.dhanprahari.limits.counters.AerospikeCounterRepository;
import com.dhanprahari.limits.counters.CounterRepository;
import com.dhanprahari.limits.counters.WindowCalculator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AerospikeConfig {

    /** Connects eagerly: the service refuses to start without its counter store rather than failing every request. */
    @Bean(destroyMethod = "close")
    IAerospikeClient aerospikeClient(LimitEngineProperties properties) {
        LimitEngineProperties.Aerospike cfg = properties.aerospike();
        ClientPolicy policy = new ClientPolicy();
        policy.maxConnsPerNode = cfg.maxConnsPerNode();
        policy.timeout = (int) cfg.connectTimeout().toMillis();
        return new AerospikeClient(policy, new Host(cfg.host(), cfg.port()));
    }

    @Bean
    CounterRepository counterRepository(IAerospikeClient client, LimitEngineProperties properties,
                                        WindowCalculator windowCalculator) {
        LimitEngineProperties.Aerospike cfg = properties.aerospike();
        WritePolicy policy = new WritePolicy(client.getWritePolicyDefault());
        // Never retry: the counter operate() is not idempotent (a retried timeout could double-consume).
        policy.maxRetries = 0;
        policy.socketTimeout = (int) cfg.socketTimeout().toMillis();
        policy.totalTimeout = (int) cfg.totalTimeout().toMillis();
        policy.expiration = (int) cfg.counterTtl().toSeconds();
        return new AerospikeCounterRepository(client, cfg.namespace(), cfg.countersSet(), windowCalculator, policy);
    }
}
