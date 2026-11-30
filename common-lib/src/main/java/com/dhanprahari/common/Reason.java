package com.dhanprahari.common;

/**
 * A reason code plus the rule that produced it. Carrying the ruleId lets callers, history and
 * backtests tell apart rules that share a code (e.g. "daily-upi" vs "daily-total").
 */
public record Reason(ReasonCode code, String ruleId) {
}
