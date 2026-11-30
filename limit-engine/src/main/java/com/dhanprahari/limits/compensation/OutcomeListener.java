package com.dhanprahari.limits.compensation;

import com.dhanprahari.common.events.OutcomeEvent;
import com.dhanprahari.common.events.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes {@code txn.outcomes}. Partitioned by accountId, so one consumer handles a given account's outcomes
 * in order. Errors are retried by Spring Kafka's default error handler (the claim is undone on failure).
 */
public class OutcomeListener {

    private final CompensationHandler handler;
    private final JsonMapper mapper;

    public OutcomeListener(CompensationHandler handler, JsonMapper mapper) {
        this.handler = handler;
        this.mapper = mapper;
    }

    @KafkaListener(topics = Topics.OUTCOMES, groupId = "limit-engine-compensation")
    public void onOutcome(String json) {
        handler.process(mapper.readValue(json, OutcomeEvent.class));
    }
}
