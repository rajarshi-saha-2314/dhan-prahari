package com.dhanprahari.copilot.rules;

import com.dhanprahari.copilot.audit.LlmCallLog;
import com.dhanprahari.copilot.rules.BacktestService.BacktestResult;
import com.dhanprahari.copilot.rules.RuleDraftValidator.Result;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import tools.jackson.databind.JsonNode;

/**
 * Plain English → validated rule JSON → backtest → (human) approval.
 *
 * <ul>
 *   <li>Structured output only, no tools: on Groq the two cannot be combined in one request.</li>
 *   <li>Output must pass contracts/rule-schema.json. One retry feeds the exact validation errors back to the
 *       model; if that also fails, the draft is REJECTED with the reasons — never repaired silently.</li>
 *   <li>The LLM never publishes: {@link #approve} is called by a human through the API.</li>
 * </ul>
 */
public class RuleDraftService {

    private final ChatClient chat;
    private final RuleDraftValidator validator;
    private final BacktestService backtest;
    private final DecisionHistory history;
    private final RulesClient rules;
    private final LlmCallLog log;
    private final String systemPrompt;
    private final String model;
    private final Duration backtestWindow;
    private final Clock clock;
    private final Map<String, Draft> drafts = new ConcurrentHashMap<>();

    public RuleDraftService(ChatClient chat, RuleDraftValidator validator, BacktestService backtest,
                            DecisionHistory history, RulesClient rules, LlmCallLog log, String systemPrompt,
                            String model, Duration backtestWindow, Clock clock) {
        this.chat = chat;
        this.validator = validator;
        this.backtest = backtest;
        this.history = history;
        this.rules = rules;
        this.log = log;
        this.systemPrompt = systemPrompt;
        this.model = model;
        this.backtestWindow = backtestWindow;
        this.clock = clock;
    }

    public Draft draft(String request) {
        String output = ask(request);
        Result result = validator.validate(output);
        int attempts = 1;
        if (!result.valid()) {
            attempts = 2;
            String retry = request + "\n\nYour previous output was:\n" + output
                    + "\n\nIt was rejected by the rule schema because:\n- " + String.join("\n- ", result.errors())
                    + "\n\nReturn a corrected single JSON object only.";
            result = validator.validate(ask(retry));
        }
        String id = UUID.randomUUID().toString();
        if (!result.valid()) {
            Draft rejected = new Draft(id, request, result.rule(), result.errors(), attempts, null, Status.REJECTED);
            drafts.put(id, rejected);
            return rejected;
        }
        BacktestResult impact = backtest.run(result.rule(), history.since(clock.instant().minus(backtestWindow)));
        Draft pending = new Draft(id, request, result.rule(), List.of(), attempts, impact, Status.PENDING_APPROVAL);
        drafts.put(id, pending);
        return pending;
    }

    /** A human approves: only now does the rule go to rules-service (validated again there, then hot-reloaded). */
    public Draft approve(String draftId, String actor) {
        Draft draft = get(draftId);
        if (draft.status() != Status.PENDING_APPROVAL) {
            throw new IllegalStateException("Draft " + draftId + " is " + draft.status() + ", not PENDING_APPROVAL");
        }
        rules.create(draft.rule(), actor);
        Draft approved = draft.withStatus(Status.APPROVED);
        drafts.put(draftId, approved);
        return approved;
    }

    public Draft get(String draftId) {
        Draft draft = drafts.get(draftId);
        if (draft == null) {
            throw new DraftNotFoundException(draftId);
        }
        return draft;
    }

    private String ask(String userMessage) {
        long start = System.nanoTime();
        try {
            ChatResponse response = chat.prompt().system(systemPrompt).user(userMessage).call().chatResponse();
            String text = response.getResult().getOutput().getText();
            log.record(new LlmCallLog.Entry(clock.instant(), "RULE_DRAFT", model, summarize(userMessage), List.of(),
                    validator.validate(text).valid() ? "OK" : "INVALID_OUTPUT", elapsedMs(start),
                    totalTokens(response), null));
            return text;
        } catch (RuntimeException e) {
            log.record(new LlmCallLog.Entry(clock.instant(), "RULE_DRAFT", model, summarize(userMessage), List.of(),
                    "ERROR", elapsedMs(start), null, e.getClass().getSimpleName()));
            throw new CopilotUnavailableException("LLM call failed: " + e.getClass().getSimpleName(), e);
        }
    }

    static Integer totalTokens(ChatResponse response) {
        try {
            return response.getMetadata().getUsage().getTotalTokens();
        } catch (RuntimeException e) {
            return null; // providers/mocks without usage metadata
        }
    }

    static String summarize(String text) {
        String oneLine = text.replaceAll("\\s+", " ").strip();
        return oneLine.length() <= 160 ? oneLine : oneLine.substring(0, 157) + "...";
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    public enum Status { PENDING_APPROVAL, APPROVED, REJECTED }

    /** @param validationErrors why the LLM output was rejected (empty when valid) */
    public record Draft(String draftId, String request, JsonNode rule, List<String> validationErrors, int attempts,
                        BacktestResult backtest, Status status) {

        Draft withStatus(Status newStatus) {
            return new Draft(draftId, request, rule, validationErrors, attempts, backtest, newStatus);
        }
    }
}
