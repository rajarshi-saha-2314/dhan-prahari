package com.dhanprahari.copilot.api;

import com.dhanprahari.copilot.audit.LlmCallLog;
import com.dhanprahari.copilot.rules.CopilotUnavailableException;
import com.dhanprahari.copilot.rules.DraftNotFoundException;
import com.dhanprahari.copilot.rules.RuleDraftService;
import com.dhanprahari.copilot.rules.RuleDraftService.Draft;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientResponseException;

/**
 * <pre>
 *   POST /copilot/rules/draft                 {"request": "Cap AePS at Rs 5,000 a day"} → draft + backtest
 *   GET  /copilot/rules/drafts/{id}
 *   POST /copilot/rules/drafts/{id}/approve   (X-Actor: the human approver) → published via rules-service
 *   GET  /copilot/llm-calls?limit=50          LLM audit trail
 * </pre>
 * The gateway restricts /copilot/** to the ANALYST role and rate-limits it (Groq quota) in Phase 8.
 */
@RestController
@RequestMapping("/copilot")
public class CopilotController {

    private final RuleDraftService drafts;
    private final LlmCallLog log;

    public CopilotController(RuleDraftService drafts, LlmCallLog log) {
        this.drafts = drafts;
        this.log = log;
    }

    @PostMapping("/rules/draft")
    public Draft draft(@RequestBody DraftRequest body) {
        if (body.request() == null || body.request().isBlank() || body.request().length() > 1_000) {
            throw new IllegalArgumentException("request must be 1..1000 characters");
        }
        return drafts.draft(body.request());
    }

    @GetMapping("/rules/drafts/{draftId}")
    public Draft get(@PathVariable String draftId) {
        return drafts.get(draftId);
    }

    @PostMapping("/rules/drafts/{draftId}/approve")
    public Draft approve(@PathVariable String draftId, @RequestHeader("X-Actor") String actor) {
        return drafts.approve(draftId, actor);
    }

    @GetMapping("/llm-calls")
    public List<LlmCallLog.Entry> llmCalls(@RequestParam(defaultValue = "50") int limit) {
        return log.recent(Math.max(1, Math.min(limit, 200)));
    }

    public record DraftRequest(String request) {
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(DraftNotFoundException.class)
    ProblemDetail notFound(DraftNotFoundException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    ProblemDetail conflict(IllegalStateException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    @ExceptionHandler(CopilotUnavailableException.class)
    ProblemDetail unavailable(CopilotUnavailableException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    /** rules-service rejected the approved rule (e.g. 409 duplicate id): pass its status through. */
    @ExceptionHandler(RestClientResponseException.class)
    ProblemDetail downstream(RestClientResponseException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(e.getStatusCode().value()),
                "rules-service: " + e.getResponseBodyAsString());
    }
}
