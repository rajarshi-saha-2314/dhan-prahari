package com.dhanprahari.limits.rules.types;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.counters.Counter;
import com.dhanprahari.limits.counters.CounterLimit;

/** Total paise per IST calendar day, across all channels ({@code channel == null}) or for one channel. */
public record AmountPerDayRule(String ruleId, Channel channel, long limitPaise) implements CounterRule {

    @Override
    public boolean appliesTo(AuthorizeRequest request) {
        return channel == null || channel == request.channel();
    }

    @Override
    public CounterLimit toLimit(AuthorizeRequest request) {
        return new CounterLimit(ruleId, new Counter.DailyAmount(channel), limitPaise, request.amountPaise(),
                ReasonCode.DAILY_LIMIT_EXCEEDED);
    }
}
