package com.dhanprahari.common.events;

/** Kafka topic names (created by infra/kafka/create-topics.sh; broker auto-create is off). */
public final class Topics {

    /** Every authorize result. Key: accountId. */
    public static final String DECISIONS = "txn.decisions";
    /** SUCCESS / FAILED / REVERSED from the payment system (simulator). Key: accountId. */
    public static final String OUTCOMES = "txn.outcomes";
    /** FLAG decisions with score + reasons. Key: accountId. */
    public static final String FLAGS = "txn.flags";
    /** Latest version of every rule (compacted). Key: ruleId. */
    public static final String RULES = "limit.rules";
    public static final String ANALYTICS_WINDOWS = "analytics.windows";
    public static final String ALERTS = "alerts";
    public static final String INCIDENT_SUMMARIES = "incident.summaries";

    private Topics() {
    }
}
