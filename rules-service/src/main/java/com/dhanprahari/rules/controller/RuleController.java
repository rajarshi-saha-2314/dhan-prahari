package com.dhanprahari.rules.controller;

import com.dhanprahari.rules.service.RuleService;
import com.dhanprahari.rules.service.RuleService.RuleDetails;
import com.dhanprahari.rules.service.RuleService.RuleView;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Rule CRUD. The body is the rule JSON itself (contracts/rule-schema.json). {@code X-Actor} names who made the
 * change for the audit trail (the gateway will set it from the JWT in Phase 8).
 */
@RestController
@RequestMapping("/rules")
public class RuleController {

    private final RuleService service;

    public RuleController(RuleService service) {
        this.service = service;
    }

    @GetMapping
    public List<RuleView> list() {
        return service.listActive();
    }

    /** {@code GET /rules/changes?minutes=60}: recent rule changes across all rules, newest first. */
    @GetMapping("/changes")
    public List<RuleService.AuditView> changes(@RequestParam(defaultValue = "60") int minutes) {
        return service.recentChanges(Math.max(1, Math.min(minutes, 7 * 24 * 60)));
    }

    @GetMapping("/{ruleId}")
    public RuleDetails get(@PathVariable String ruleId) {
        return service.get(ruleId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RuleView create(@RequestBody JsonNode definition,
                           @RequestHeader(name = "X-Actor", defaultValue = "anonymous") String actor) {
        return service.create(definition, actor);
    }

    @PutMapping("/{ruleId}")
    public RuleView update(@PathVariable String ruleId, @RequestBody JsonNode definition,
                           @RequestHeader(name = "X-Actor", defaultValue = "anonymous") String actor) {
        return service.update(ruleId, definition, actor);
    }

    @DeleteMapping("/{ruleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String ruleId,
                       @RequestHeader(name = "X-Actor", defaultValue = "anonymous") String actor) {
        service.delete(ruleId, actor);
    }
}
