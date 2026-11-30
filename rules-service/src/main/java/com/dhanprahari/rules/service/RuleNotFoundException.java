package com.dhanprahari.rules.service;

/** → 404 */
public class RuleNotFoundException extends RuntimeException {

    public RuleNotFoundException(String ruleId) {
        super("Rule '" + ruleId + "' not found");
    }
}
