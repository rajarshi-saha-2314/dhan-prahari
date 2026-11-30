package com.dhanprahari.copilot.incident;

import com.dhanprahari.common.events.AlertEvent;
import com.dhanprahari.copilot.audit.LlmCallLog;
import com.dhanprahari.copilot.tools.CopilotTools;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;

/**
 * Tool-calling agent: given an alert, the model decides which read-only tools to call (Spring AI runs the
 * tool loop), then writes a grounded summary. Tool calling only, no structured output (Groq cannot combine them).
 */
public class IncidentAgent {

    private final ChatClient chat;
    private final Supplier<CopilotTools> tools;
    private final LlmCallLog log;
    private final String systemPrompt;
    private final String model;
    private final Clock clock;

    public IncidentAgent(ChatClient chat, Supplier<CopilotTools> tools, LlmCallLog log, String systemPrompt,
                         String model, Clock clock) {
        this.chat = chat;
        this.tools = tools;
        this.log = log;
        this.systemPrompt = systemPrompt;
        this.model = model;
        this.clock = clock;
    }

    public IncidentSummary summarize(AlertEvent alert) {
        CopilotTools toolbox = tools.get();
        String user = "Alert %s for bank %s: failure rate %.1f%% (baseline %.1f%%), %d of %d payments failed in the "
                .formatted(alert.type(), alert.bank(), alert.failureRate() * 100, alert.baselineRate() * 100,
                        alert.failed(), alert.total())
                + "window %s to %s. Incident %s.".formatted(alert.windowStart(), alert.windowEnd(), alert.incidentId());
        long start = System.nanoTime();
        try {
            ChatResponse response = chat.prompt().system(systemPrompt).user(user).tools(toolbox).call().chatResponse();
            String summary = response.getResult().getOutput().getText();
            long latency = (System.nanoTime() - start) / 1_000_000;
            log.record(new LlmCallLog.Entry(clock.instant(), "INCIDENT_SUMMARY", model, user, toolbox.trace(), "OK",
                    latency, tokens(response), null));
            return new IncidentSummary(alert.incidentId(), alert.bank(), summary, toolbox.trace(), model, latency,
                    clock.instant());
        } catch (RuntimeException e) {
            log.record(new LlmCallLog.Entry(clock.instant(), "INCIDENT_SUMMARY", model, user, toolbox.trace(), "ERROR",
                    (System.nanoTime() - start) / 1_000_000, null, e.getClass().getSimpleName()));
            throw e;
        }
    }

    private static Integer tokens(ChatResponse response) {
        try {
            return response.getMetadata().getUsage().getTotalTokens();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Published to incident.summaries; dashboard-api pushes it to the Alerts page with the tool-call trace. */
    public record IncidentSummary(String incidentId, String bank, String summary, List<String> toolCalls,
                                  String model, long latencyMs, Instant createdAt) {
    }
}
