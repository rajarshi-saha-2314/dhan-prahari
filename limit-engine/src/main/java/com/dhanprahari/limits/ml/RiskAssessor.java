package com.dhanprahari.limits.ml;

import com.dhanprahari.common.Reason;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.counters.Counter;
import com.dhanprahari.limits.counters.CounterRepository.CounterResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Scores an allowed transaction. {@link #disabled()} turns ML off (e.g. the model-off benchmark). */
public interface RiskAssessor {

    /** Counters the features need; read in the SAME Aerospike operate() as the limit checks. */
    List<Counter> observedCounters();

    Optional<Risk> assess(AuthorizeRequest request, CounterResult counters, Instant now);

    /**
     * @param flag    score >= the model's threshold: allow, but send to review
     * @param reasons explanation codes, only when flagged
     */
    record Risk(double score, boolean flag, List<Reason> reasons) {
    }

    static RiskAssessor disabled() {
        return new RiskAssessor() {
            @Override
            public List<Counter> observedCounters() {
                return List.of();
            }

            @Override
            public Optional<Risk> assess(AuthorizeRequest request, CounterResult counters, Instant now) {
                return Optional.empty();
            }
        };
    }
}
