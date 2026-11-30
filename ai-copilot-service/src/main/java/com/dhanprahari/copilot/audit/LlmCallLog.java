package com.dhanprahari.copilot.audit;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Audit trail of every LLM call (purpose, prompt summary, tool calls, outcome, latency, tokens), newest first,
 * kept in memory (last 200) and shown in the UI. The API key is never part of an entry.
 */
public class LlmCallLog {

    private static final int CAPACITY = 200;

    private final Deque<Entry> entries = new ArrayDeque<>();

    public synchronized void record(Entry entry) {
        entries.addFirst(entry);
        while (entries.size() > CAPACITY) {
            entries.removeLast();
        }
    }

    public synchronized List<Entry> recent(int limit) {
        return entries.stream().limit(limit).toList();
    }

    /**
     * @param purpose   RULE_DRAFT | INCIDENT_SUMMARY
     * @param outcome   OK | INVALID_OUTPUT | ERROR
     * @param tokens    total tokens reported by the provider, or null if unavailable
     */
    public record Entry(Instant at, String purpose, String model, String promptSummary, List<String> toolCalls,
                        String outcome, long latencyMs, Integer tokens, String error) {
    }
}
