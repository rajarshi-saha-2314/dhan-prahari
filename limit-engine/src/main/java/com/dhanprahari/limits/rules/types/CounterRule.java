package com.dhanprahari.limits.rules.types;

import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.counters.CounterLimit;

/** A rule enforced as "counter + increment must not exceed limit" inside the atomic counter update. */
public sealed interface CounterRule extends LimitRule permits AmountPerDayRule, AmountPerMonthRule, VelocityRule {

    CounterLimit toLimit(AuthorizeRequest request);
}
