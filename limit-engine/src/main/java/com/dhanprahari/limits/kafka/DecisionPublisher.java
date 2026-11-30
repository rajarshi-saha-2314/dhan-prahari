package com.dhanprahari.limits.kafka;

import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.limits.rules.RuleEvaluator.Evaluation;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes every decision to {@code txn.decisions}, keyed by accountId, WITHOUT waiting for the broker:
 * {@code send()} only appends to the producer's in-memory buffer and returns a future. The response to the
 * caller never depends on Kafka. If Kafka is down, {@code max.block.ms} (application.properties) caps how long
 * send() can block before failing; failures are counted, not logged per request (hot path).
 */
public class DecisionPublisher {

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper mapper;
    private final Counter failures;

    public DecisionPublisher(KafkaTemplate<String, String> kafka, JsonMapper mapper, MeterRegistry meters) {
        this.kafka = kafka;
        this.mapper = mapper;
        this.failures = meters.counter("decision.publish.failures");
    }

    public void publish(AuthorizeRequest request, Evaluation evaluation) {
        DecisionEvent event = new DecisionEvent(
                UUID.randomUUID().toString(), request.txnId(), request.accountId(), request.amountPaise(),
                request.channel(), request.merchantId(), request.merchantCategory(), evaluation.decision(),
                evaluation.reasons(), null, evaluation.decidedAt());
        try {
            kafka.send(Topics.DECISIONS, request.accountId(), mapper.writeValueAsString(event))
                    .whenComplete((result, error) -> {
                        if (error != null) {
                            failures.increment();
                        }
                    });
        } catch (RuntimeException e) {
            failures.increment(); // e.g. buffer full or metadata unavailable within max.block.ms
        }
    }
}
