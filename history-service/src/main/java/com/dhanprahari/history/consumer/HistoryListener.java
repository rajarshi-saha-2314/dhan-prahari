package com.dhanprahari.history.consumer;

import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.common.events.OutcomeEvent;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.history.repository.TransactionHistoryRepository;
import org.springframework.kafka.annotation.KafkaListener;
import tools.jackson.databind.json.JsonMapper;

/** Ingests decisions and outcomes. Safe under redelivery: every write is a primary-key upsert. */
public class HistoryListener {

    private final TransactionHistoryRepository repository;
    private final JsonMapper mapper;

    public HistoryListener(TransactionHistoryRepository repository, JsonMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @KafkaListener(topics = Topics.DECISIONS, groupId = "history-service")
    public void onDecision(String json) {
        repository.saveDecision(mapper.readValue(json, DecisionEvent.class));
    }

    @KafkaListener(topics = Topics.OUTCOMES, groupId = "history-service")
    public void onOutcome(String json) {
        repository.saveOutcome(mapper.readValue(json, OutcomeEvent.class));
    }
}
