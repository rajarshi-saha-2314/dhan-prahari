package com.dhanprahari.common.events;

import com.dhanprahari.common.Channel;
import java.time.Instant;

/**
 * Published to {@code txn.outcomes} by the payment system (simulator) for an allowed transaction
 * (JSON, key = accountId). FAILED / REVERSED outcomes release the limit the transaction consumed.
 *
 * @param eventId   unique per outcome; Kafka is at-least-once, so consumers de-duplicate on it
 * @param decidedAt copied from the decision, so the release hits the same day/month windows
 */
public record OutcomeEvent(
        String eventId,
        String txnId,
        String accountId,
        long amountPaise,
        Channel channel,
        String merchantId,
        String bank,
        Outcome outcome,
        Instant decidedAt,
        Instant occurredAt) {

    public enum Outcome {
        SUCCESS,
        FAILED,
        REVERSED;

        /** Money did not move (or moved back), so the consumed limit must be given back. */
        public boolean releasesLimit() {
            return this != SUCCESS;
        }
    }
}
