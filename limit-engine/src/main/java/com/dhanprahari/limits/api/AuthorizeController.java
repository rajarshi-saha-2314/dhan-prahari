package com.dhanprahari.limits.api;

import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.common.dto.AuthorizeResponse;
import com.dhanprahari.limits.counters.WindowCalculator;
import com.dhanprahari.limits.kafka.DecisionPublisher;
import com.dhanprahari.limits.rules.RuleEvaluator;
import com.dhanprahari.limits.rules.RuleEvaluator.Evaluation;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code POST /authorize}: the synchronous decision path. No logging here on purpose: it is the hot loop. */
@RestController
public class AuthorizeController {

    private final RuleEvaluator evaluator;
    private final WindowCalculator windowCalculator;
    private final DecisionPublisher decisionPublisher;

    public AuthorizeController(RuleEvaluator evaluator, WindowCalculator windowCalculator,
                               DecisionPublisher decisionPublisher) {
        this.evaluator = evaluator;
        this.windowCalculator = windowCalculator;
        this.decisionPublisher = decisionPublisher;
    }

    @PostMapping(path = "/authorize", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public AuthorizeResponse authorize(@Valid @RequestBody AuthorizeRequest request) {
        Evaluation evaluation = evaluator.evaluate(request);
        decisionPublisher.publish(request, evaluation); // fire-and-forget; never blocks on the broker
        return new AuthorizeResponse(
                request.txnId(),
                evaluation.decision(),
                evaluation.reasons(),
                null, // riskScore: Phase 6
                OffsetDateTime.ofInstant(evaluation.decidedAt(), windowCalculator.zone()));
    }
}
