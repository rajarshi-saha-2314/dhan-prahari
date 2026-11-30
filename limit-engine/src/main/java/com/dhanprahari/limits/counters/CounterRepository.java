package com.dhanprahari.limits.counters;

import com.dhanprahari.common.Channel;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Atomic check-and-consume of an account's limit counters. */
public interface CounterRepository {

    /**
     * In ONE atomic step: read the current value of every counter in {@code limits}; if no limit would be
     * breached, add the transaction to all of the account's counters; otherwise change nothing.
     *
     * <p>All counters (total and per-channel, day and month, velocity) are always incremented on success,
     * not just those with a rule today, so a rule added later by hot reload sees complete data.
     *
     * @throws CounterStoreUnavailableException if the store cannot be reached in time (callers fail closed)
     */
    default CounterResult tryConsume(String accountId, Channel channel, long amountPaise, List<CounterLimit> limits,
                                     Instant now) {
        return tryConsume(accountId, channel, amountPaise, limits, List.of(), now);
    }

    /**
     * Same, and also returns the before-values of {@code observed} counters (e.g. ML features) from the same
     * atomic call, without enforcing any limit on them.
     */
    CounterResult tryConsume(String accountId, Channel channel, long amountPaise, List<CounterLimit> limits,
                             List<Counter> observed, Instant now);

    /**
     * Compensation: give back {@code amountPaise} to the day/month windows (total + channel) that the
     * transaction decided at {@code decidedAt} was counted in. Windows already trimmed (older than
     * yesterday / last month) are skipped. Velocity is NOT released: it counts attempts, which still happened.
     * Not idempotent on its own; callers de-duplicate (see compensation.IdempotentEventHandler).
     */
    void release(String accountId, Channel channel, long amountPaise, Instant decidedAt);

    /**
     * @param applied true if the transaction was counted (every limit held)
     * @param before  value of each requested counter immediately before this transaction
     */
    record CounterResult(boolean applied, Map<Counter, Long> before) {

        public CounterResult {
            before = Map.copyOf(before);
        }

        public long beforeValue(Counter counter) {
            Long value = before.get(counter);
            if (value == null) {
                throw new IllegalArgumentException("Counter was not read: " + counter);
            }
            return value;
        }
    }
}
