package com.dhanprahari.common;

/** Outcome of an authorization. FLAG (allowed but sent for review) is produced from Phase 6. */
public enum Decision {
    ALLOW,
    DENY,
    FLAG
}
