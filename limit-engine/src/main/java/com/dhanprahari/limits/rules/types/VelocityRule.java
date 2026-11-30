package com.dhanprahari.limits.rules.types;

import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.counters.Counter;
import com.dhanprahari.limits.counters.CounterLimit;

/**
 * At most {@code maxCount} allowed transactions in the last {@code windowMinutes} minutes, all channels.
 * Minute granularity: the window is the current minute plus the previous {@code windowMinutes - 1}.
 */
public record VelocityRule(String ruleId, int maxCount, int windowMinutes) implements CounterRule {

    @Override
    public boolean appliesTo(AuthorizeRequest request) {
        return true;
    }

    @Override
    public CounterLimit toLimit(AuthorizeRequest request) {
        return new CounterLimit(ruleId, new Counter.RecentCount(windowMinutes), maxCount, 1,
                ReasonCode.VELOCITY_LIMIT_EXCEEDED);
    }
}
