package com.dhanprahari.copilot.incident;

import com.dhanprahari.common.events.AlertEvent;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.copilot.incident.IncidentAgent.IncidentSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/** alerts → debounce (1 per incident) → tool-calling agent → incident.summaries. */
public class AlertListener {

    private static final Logger log = LoggerFactory.getLogger(AlertListener.class);

    private final IncidentDebouncer debouncer;
    private final IncidentAgent agent;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper mapper;

    public AlertListener(IncidentDebouncer debouncer, IncidentAgent agent, KafkaTemplate<String, String> kafka,
                         JsonMapper mapper) {
        this.debouncer = debouncer;
        this.agent = agent;
        this.kafka = kafka;
        this.mapper = mapper;
    }

    @KafkaListener(topics = Topics.ALERTS, groupId = "ai-copilot")
    public void onAlert(String json) {
        handle(mapper.readValue(json, AlertEvent.class));
    }

    void handle(AlertEvent alert) {
        if (!debouncer.tryAcquire(alert.incidentId())) {
            return; // already summarised (or being summarised) for this incident
        }
        try {
            IncidentSummary summary = agent.summarize(alert);
            kafka.send(Topics.INCIDENT_SUMMARIES, summary.incidentId(), mapper.writeValueAsString(summary));
        } catch (RuntimeException e) {
            debouncer.release(alert.incidentId()); // next alert of this incident may retry
            log.warn("Incident summary failed for {}: {}", alert.incidentId(), e.getClass().getSimpleName());
        }
    }
}
