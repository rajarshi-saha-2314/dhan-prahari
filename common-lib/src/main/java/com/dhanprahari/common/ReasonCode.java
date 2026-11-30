package com.dhanprahari.common;

/** Machine-readable reasons attached to a decision. */
public enum ReasonCode {
    // Hard limits (DENY)
    DAILY_LIMIT_EXCEEDED,
    MONTHLY_LIMIT_EXCEEDED,
    VELOCITY_LIMIT_EXCEEDED,
    MERCHANT_CATEGORY_BLOCKED,
    // ML risk explanations (FLAG); ruleId carries the model version
    RISK_HIGH_VELOCITY,
    RISK_UNUSUAL_AMOUNT,
    RISK_ODD_HOUR,
    RISK_HIGH_RISK_MERCHANT,
    RISK_MODEL_SCORE
}
