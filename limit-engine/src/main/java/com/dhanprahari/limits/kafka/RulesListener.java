package com.dhanprahari.limits.kafka;

import com.dhanprahari.common.events.Topics;
import com.dhanprahari.limits.rules.InvalidRuleException;
import com.dhanprahari.limits.rules.RuleCache;
import com.dhanprahari.limits.rules.RuleDefinition;
import com.dhanprahari.limits.rules.RuleFactory;
import com.dhanprahari.limits.rules.RuleSet;
import com.dhanprahari.limits.rules.RuleSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Hot reload: consumes the compacted {@code limit.rules} topic and atomically swaps the whole {@link RuleCache}.
 *
 * <ul>
 *   <li>Every engine instance must see EVERY rule, so each uses its own consumer group (random suffix) and
 *       reads from the earliest offset: on startup it replays the compacted topic = the latest version of
 *       every rule. This is broadcast, not load-balanced, consumption.</li>
 *   <li>The seed file provides the starting rules; topic records override them by ruleId; a tombstone
 *       (null value) removes a rule.</li>
 *   <li>A rule that fails validation is rejected and the previous rule set stays active.</li>
 * </ul>
 */
public class RulesListener {

    private static final Logger log = LoggerFactory.getLogger(RulesListener.class);

    private final Map<String, RuleDefinition> active = new LinkedHashMap<>();
    private final RuleFactory factory;
    private final RuleCache cache;
    private final JsonMapper mapper;

    public RulesListener(RuleSource seed, RuleFactory factory, RuleCache cache, JsonMapper mapper) {
        this.factory = factory;
        this.cache = cache;
        this.mapper = mapper;
        seed.load().forEach(d -> active.put(d.ruleId(), d));
    }

    @KafkaListener(topics = Topics.RULES,
            groupId = "limit-engine-rules-#{T(java.util.UUID).randomUUID()}",
            properties = "auto.offset.reset=earliest")
    public synchronized void onRule(ConsumerRecord<String, String> record) {
        String ruleId = record.key();
        RuleDefinition previous = record.value() == null
                ? active.remove(ruleId)
                : active.put(ruleId, mapper.readValue(record.value(), RuleDefinition.class));
        try {
            cache.replace(RuleSet.of(factory.createAll(new ArrayList<>(active.values()))));
            log.info("Rule '{}' {}; {} rules active", ruleId, record.value() == null ? "removed" : "applied",
                    active.size());
        } catch (InvalidRuleException e) {
            if (previous == null) {
                active.remove(ruleId);
            } else {
                active.put(ruleId, previous);
            }
            log.error("Rejected rule '{}', keeping the previous rule set: {}", ruleId, e.getMessage());
        }
    }
}
