package com.dhanprahari.rules.publisher;

import com.dhanprahari.common.events.Topics;
import com.dhanprahari.rules.service.RuleService.RuleChanged;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Publishes committed rule changes to the compacted {@code limit.rules} topic, keyed by ruleId.
 * Compaction keeps only the latest value per key, so the topic is a complete, replayable rule snapshot;
 * a null value (tombstone) deletes the rule.
 *
 * <p>Known gap (dual write): if Kafka is down after the DB commit, the change is saved but not broadcast.
 * The production fix is a transactional outbox table polled by a relay; out of scope here.
 */
public class RulePublisher {

    private static final Logger log = LoggerFactory.getLogger(RulePublisher.class);

    private final KafkaTemplate<String, String> kafka;

    public RulePublisher(KafkaTemplate<String, String> kafka) {
        this.kafka = kafka;
    }

    @TransactionalEventListener // default phase: AFTER_COMMIT
    public void onRuleChanged(RuleChanged change) throws Exception {
        kafka.send(Topics.RULES, change.ruleId(), change.definitionJson()).get(5, TimeUnit.SECONDS);
        log.info("Published rule '{}' to {} ({})", change.ruleId(), Topics.RULES,
                change.definitionJson() == null ? "tombstone" : "upsert");
    }
}
