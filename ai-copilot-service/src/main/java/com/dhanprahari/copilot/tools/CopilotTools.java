package com.dhanprahari.copilot.tools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * The incident copilot's tools. ALL read-only: they can only GET from dashboard-api / rules-service or read
 * Kafka offsets. A new instance is created per incident so its {@link #trace()} lists exactly the calls the
 * model made for that incident (shown in the UI next to the summary).
 * Tool errors are returned as text, so the model reports "tool X failed" instead of inventing data.
 */
public class CopilotTools {

    private static final int MAX_CHARS = 4_000;

    private final ReadOnlyHttp dashboard;
    private final ReadOnlyHttp rules;
    private final ConsumerLagReader lag;
    private final List<String> trace = Collections.synchronizedList(new ArrayList<>());

    public CopilotTools(ReadOnlyHttp dashboard, ReadOnlyHttp rules, ConsumerLagReader lag) {
        this.dashboard = dashboard;
        this.rules = rules;
        this.lag = lag;
    }

    @Tool(description = "Live operational metrics: TPS, decision counts, flag rate, failure rate per bank for the "
            + "latest 1-minute window (worst bank first) and top merchants. Use first.")
    public String liveMetrics() {
        return call("liveMetrics()", () -> dashboard.get("/metrics/live"));
    }

    @Tool(description = "Most recent anomaly alerts, newest first.")
    public String recentAlerts(@ToolParam(description = "How many alerts, 1 to 20") int limit) {
        int n = Math.max(1, Math.min(limit, 20));
        return call("recentAlerts(" + n + ")", () -> dashboard.get("/alerts/recent?limit=" + n));
    }

    @Tool(description = "Limit-rule changes (created/updated/deleted) in the last N minutes, newest first. "
            + "A recent change can explain a sudden behaviour change.")
    public String recentRuleChanges(@ToolParam(description = "Look-back window in minutes, 1 to 1440") int minutes) {
        int m = Math.max(1, Math.min(minutes, 1440));
        return call("recentRuleChanges(" + m + ")", () -> rules.get("/rules/changes?minutes=" + m));
    }

    @Tool(description = "Kafka consumer lag (unprocessed messages) per consumer group. High lag means a "
            + "downstream service is slow or down.")
    public String consumerLag() {
        return call("consumerLag()", () -> lag.lagByGroup().toString());
    }

    public List<String> trace() {
        return List.copyOf(trace);
    }

    private String call(String name, Supplier<String> body) {
        trace.add(name);
        try {
            String result = body.get();
            return result.length() <= MAX_CHARS ? result : result.substring(0, MAX_CHARS) + "...(truncated)";
        } catch (RuntimeException e) {
            return "tool error: " + e.getMessage();
        }
    }
}
