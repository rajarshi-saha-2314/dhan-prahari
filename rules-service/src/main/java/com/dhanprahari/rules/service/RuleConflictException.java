package com.dhanprahari.rules.service;

/** → 409 */
public class RuleConflictException extends RuntimeException {

    public RuleConflictException(String message) {
        super(message);
    }
}
