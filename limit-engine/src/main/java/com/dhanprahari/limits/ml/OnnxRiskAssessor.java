package com.dhanprahari.limits.ml;

import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.counters.Counter;
import com.dhanprahari.limits.counters.CounterRepository.CounterResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** FeatureBuilder → OnnxRiskScorer → threshold → ReasonCodeMapper. Sub-millisecond, no I/O. */
public class OnnxRiskAssessor implements RiskAssessor {

    static final Counter VELOCITY_10M = new Counter.RecentCount(10);
    static final Counter DAILY_SPENT = new Counter.DailyAmount(null);

    private final FeatureBuilder features;
    private final OnnxRiskScorer scorer;
    private final ReasonCodeMapper reasons;
    private final double threshold;

    public OnnxRiskAssessor(FeatureBuilder features, OnnxRiskScorer scorer, ReasonCodeMapper reasons, double threshold) {
        this.features = features;
        this.scorer = scorer;
        this.reasons = reasons;
        this.threshold = threshold;
    }

    @Override
    public List<Counter> observedCounters() {
        return List.of(VELOCITY_10M, DAILY_SPENT);
    }

    @Override
    public Optional<Risk> assess(AuthorizeRequest request, CounterResult counters, Instant now) {
        double[] vector = features.build(request, counters.beforeValue(VELOCITY_10M),
                counters.beforeValue(DAILY_SPENT), now);
        double score = scorer.score(vector);
        boolean flag = score >= threshold;
        return Optional.of(new Risk(score, flag, flag ? reasons.reasonsFor(vector) : List.of()));
    }
}
