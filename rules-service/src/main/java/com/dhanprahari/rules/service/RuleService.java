package com.dhanprahari.rules.service;

import com.dhanprahari.rules.entity.LimitRuleEntity;
import com.dhanprahari.rules.entity.RuleAuditEntity;
import com.dhanprahari.rules.entity.RuleAuditEntity.Action;
import com.dhanprahari.rules.entity.RuleVersionEntity;
import com.dhanprahari.rules.repository.LimitRuleRepository;
import com.dhanprahari.rules.repository.RuleAuditRepository;
import com.dhanprahari.rules.repository.RuleVersionRepository;
import com.dhanprahari.rules.validation.RuleSchemaValidator;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rule lifecycle: validate → persist a new immutable version + audit row → (after commit) publish to Kafka.
 * Publishing happens only after the DB transaction commits ({@link RuleChanged} + @TransactionalEventListener),
 * so a rolled-back change is never broadcast.
 */
public class RuleService {

    private final LimitRuleRepository rules;
    private final RuleVersionRepository versions;
    private final RuleAuditRepository audit;
    private final RuleSchemaValidator validator;
    private final ApplicationEventPublisher events;
    private final JsonMapper mapper;
    private final Clock clock;

    public RuleService(LimitRuleRepository rules, RuleVersionRepository versions, RuleAuditRepository audit,
                       RuleSchemaValidator validator, ApplicationEventPublisher events, JsonMapper mapper, Clock clock) {
        this.rules = rules;
        this.versions = versions;
        this.audit = audit;
        this.validator = validator;
        this.events = events;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional
    public RuleView create(JsonNode definition, String actor) {
        validate(definition);
        String ruleId = definition.get("ruleId").asString();
        if (rules.existsById(ruleId)) {
            throw new RuleConflictException("Rule '" + ruleId + "' already exists; use PUT to change it");
        }
        Instant now = clock.instant();
        rules.save(new LimitRuleEntity(ruleId, 1, true, now));
        return saveVersion(ruleId, 1, definition, actor, now, Action.CREATED);
    }

    @Transactional
    public RuleView update(String ruleId, JsonNode definition, String actor) {
        validate(definition);
        if (!ruleId.equals(definition.get("ruleId").asString())) {
            throw new RuleValidationException(List.of("$.ruleId: must equal the rule id in the URL (" + ruleId + ")"));
        }
        LimitRuleEntity rule = rules.findById(ruleId).orElseThrow(() -> new RuleNotFoundException(ruleId));
        Instant now = clock.instant();
        int next = rule.getCurrentVersion() + 1;
        rule.newVersion(next, now);
        return saveVersion(ruleId, next, definition, actor, now, Action.UPDATED);
    }

    @Transactional
    public void delete(String ruleId, String actor) {
        LimitRuleEntity rule = rules.findById(ruleId)
                .filter(LimitRuleEntity::isActive)
                .orElseThrow(() -> new RuleNotFoundException(ruleId));
        Instant now = clock.instant();
        rule.deactivate(now);
        audit.save(new RuleAuditEntity(ruleId, rule.getCurrentVersion(), Action.DELETED, actor, now));
        events.publishEvent(new RuleChanged(ruleId, null)); // tombstone: compaction removes the rule
    }

    @Transactional(readOnly = true)
    public List<RuleView> listActive() {
        return rules.findByActiveTrueOrderByRuleId().stream().map(this::currentView).toList();
    }

    /** Audit entries across all rules in the last {@code minutes} (read-only; used by the incident copilot). */
    @Transactional(readOnly = true)
    public List<AuditView> recentChanges(int minutes) {
        return audit.findByAtAfterOrderByAtDesc(clock.instant().minusSeconds(60L * minutes)).stream()
                .map(a -> new AuditView(a.getRuleId(), a.getVersion(), a.getAction(), a.getActor(), a.getAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public RuleDetails get(String ruleId) {
        LimitRuleEntity rule = rules.findById(ruleId).orElseThrow(() -> new RuleNotFoundException(ruleId));
        List<RuleView> history = versions.findByRuleIdOrderByVersionDesc(ruleId).stream()
                .map(v -> view(v, rule.isActive() && v.getVersion() == rule.getCurrentVersion())).toList();
        List<AuditView> trail = audit.findByRuleIdOrderByAtDesc(ruleId).stream()
                .map(a -> new AuditView(a.getRuleId(), a.getVersion(), a.getAction(), a.getActor(), a.getAt()))
                .toList();
        return new RuleDetails(ruleId, rule.isActive(), rule.getCurrentVersion(), history, trail);
    }

    private RuleView saveVersion(String ruleId, int version, JsonNode definition, String actor, Instant now,
                                 Action action) {
        String json = mapper.writeValueAsString(definition);
        RuleVersionEntity saved = versions.save(new RuleVersionEntity(ruleId, version, json, actor, now));
        audit.save(new RuleAuditEntity(ruleId, version, action, actor, now));
        events.publishEvent(new RuleChanged(ruleId, json));
        return view(saved, true);
    }

    private void validate(JsonNode definition) {
        List<String> errors = validator.validate(definition);
        if (!errors.isEmpty()) {
            throw new RuleValidationException(errors);
        }
    }

    private RuleView currentView(LimitRuleEntity rule) {
        RuleVersionEntity v = versions.findByRuleIdAndVersion(rule.getRuleId(), rule.getCurrentVersion()).orElseThrow();
        return view(v, true);
    }

    private RuleView view(RuleVersionEntity v, boolean current) {
        return new RuleView(v.getRuleId(), v.getVersion(), current, mapper.readTree(v.getDefinition()),
                v.getCreatedBy(), v.getCreatedAt());
    }

    /** A committed change to publish. {@code definitionJson == null} means the rule was deleted (tombstone). */
    public record RuleChanged(String ruleId, String definitionJson) {
    }

    public record RuleView(String ruleId, int version, boolean current, JsonNode definition, String createdBy,
                           Instant createdAt) {
    }

    public record AuditView(String ruleId, int version, String action, String actor, Instant at) {
    }

    public record RuleDetails(String ruleId, boolean active, int currentVersion, List<RuleView> versions,
                              List<AuditView> audit) {
    }
}
