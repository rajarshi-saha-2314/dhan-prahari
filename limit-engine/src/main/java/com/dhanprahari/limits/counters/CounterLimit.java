package com.dhanprahari.limits.counters;

import com.dhanprahari.common.Reason;
import com.dhanprahari.common.ReasonCode;

/**
 * One hard limit to enforce atomically: "{@code counter} + {@code increment} must not exceed {@code limit}".
 *
 * <p>The same inequality is evaluated twice: server-side inside the Aerospike operate() (to decide
 * whether to write) and in Java by {@link #breachedBy(long)} (to name the reasons). Both see the same
 * before-value from the same atomic call, so they always agree.
 */
public record CounterLimit(String ruleId, Counter counter, long limit, long increment, ReasonCode reasonCode) {

    public boolean breachedBy(long before) {
        return before + increment > limit;
    }

    public Reason toReason() {
        return new Reason(reasonCode, ruleId);
    }
}
