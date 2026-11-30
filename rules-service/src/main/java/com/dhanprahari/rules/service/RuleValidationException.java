package com.dhanprahari.rules.service;

import java.util.List;

/** The rule does not satisfy contracts/rule-schema.json. Rejected, never silently fixed. → 400 */
public class RuleValidationException extends RuntimeException {

    private final List<String> errors;

    public RuleValidationException(List<String> errors) {
        super("Rule failed schema validation: " + errors);
        this.errors = List.copyOf(errors);
    }

    public List<String> errors() {
        return errors;
    }
}
