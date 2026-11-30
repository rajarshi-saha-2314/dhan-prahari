package com.dhanprahari.limits.rules;

import com.dhanprahari.common.Decision;
import com.dhanprahari.common.Reason;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.counters.CounterLimit;
import com.dhanprahari.limits.counters.CounterRepository;
import com.dhanprahari.limits.counters.CounterRepository.CounterResult;
import com.dhanprahari.limits.ml.RiskAssessor;
import com.dhanprahari.limits.ml.RiskAssessor.Risk;
import com.dhanprahari.limits.rules.types.MerchantCategoryRule;
import java.util.Optional;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides one authorization, in this order:
 * <ol>
 *   <li>Merchant-category rules, in memory. A block returns DENY with no counter I/O and nothing consumed.</li>
 *   <li>All applicable counter rules in ONE atomic counter call: consume only if every limit holds.</li>
 *   <li>Reasons are derived from the before-values returned by that same call.</li>
 * </ol>
 */
public class RuleEvaluator {

    private final RuleCache ruleCache;
    private final CounterRepository counters;
    private final RiskAssessor risk;
    private final Clock clock;

    public RuleEvaluator(RuleCache ruleCache, CounterRepository counters, RiskAssessor risk, Clock clock) {
        this.ruleCache = ruleCache;
        this.counters = counters;
        this.risk = risk;
        this.clock = clock;
    }

    public Evaluation evaluate(AuthorizeRequest request) {
        Instant now = clock.instant();
        RuleSet rules = ruleCache.current(); // one snapshot for the whole request, even if a reload happens mid-way

        List<Reason> blocked = new ArrayList<>();
        for (MerchantCategoryRule rule : rules.merchantCategoryRules()) {
            rule.check(request).ifPresent(blocked::add);
        }
        if (!blocked.isEmpty()) {
            return new Evaluation(Decision.DENY, blocked, null, now);
        }

        List<CounterLimit> limits = rules.counterRulesFor(request).stream()
                .map(rule -> rule.toLimit(request))
                .toList();
        // ML features (velocity, daily spend) are read in the SAME atomic call as the limit checks.
        CounterResult result = counters.tryConsume(request.accountId(), request.channel(), request.amountPaise(),
                limits, risk.observedCounters(), now);

        List<Reason> breached = limits.stream()
                .filter(limit -> limit.breachedBy(result.beforeValue(limit.counter())))
                .map(CounterLimit::toReason)
                .toList();

        // The server-side guard and this Java check evaluate the same inequality on the same before-values.
        // If they ever disagree it is a bug; failing loudly beats returning an unexplained decision.
        if (result.applied() != breached.isEmpty()) {
            throw new IllegalStateException("Counter guard (applied=" + result.applied()
                    + ") disagrees with rule evaluation (breached=" + breached + ") for txn " + request.txnId());
        }
        if (!result.applied()) {
            return new Evaluation(Decision.DENY, breached, null, now);
        }
        // Hard limits passed (and were consumed). The model can only escalate ALLOW to FLAG: allowed, but sent to
        // review. It never blocks on its own, so a model error cannot stop legitimate payments.
        Optional<Risk> assessment = risk.assess(request, result, now);
        if (assessment.isPresent() && assessment.get().flag()) {
            return new Evaluation(Decision.FLAG, assessment.get().reasons(), assessment.get().score(), now);
        }
        return new Evaluation(Decision.ALLOW, List.of(), assessment.map(Risk::score).orElse(null), now);
    }

    /** @param riskScore null when the model did not run (DENY, or ML disabled) */
    public record Evaluation(Decision decision, List<Reason> reasons, Double riskScore, Instant decidedAt) {

        public Evaluation {
            reasons = List.copyOf(reasons);
        }
    }
}
