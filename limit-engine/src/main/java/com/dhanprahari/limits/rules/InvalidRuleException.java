package com.dhanprahari.limits.rules;

/** A rule definition failed validation. Startup fails rather than running with a wrong rule set. */
public class InvalidRuleException extends RuntimeException {

    public InvalidRuleException(String message) {
        super(message);
    }

    public InvalidRuleException(String message, Throwable cause) {
        super(message, cause);
    }
}
