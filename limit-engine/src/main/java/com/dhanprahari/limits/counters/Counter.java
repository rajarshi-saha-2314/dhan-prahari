package com.dhanprahari.limits.counters;

import com.dhanprahari.common.Channel;

/**
 * A quantity a rule needs measured, independent of how it is stored. Rules speak in Counters; only
 * {@link AerospikeCounterRepository} knows they map to map/list bins. A null channel means the
 * account-wide total across all channels.
 */
public sealed interface Counter {

    /** Paise consumed today (IST calendar day). */
    record DailyAmount(Channel channel) implements Counter {
    }

    /** Paise consumed this month (IST calendar month). */
    record MonthlyAmount(Channel channel) implements Counter {
    }

    /** Number of allowed transactions in the last {@code windowMinutes} minutes (minute granularity, all channels). */
    record RecentCount(int windowMinutes) implements Counter {
    }
}
