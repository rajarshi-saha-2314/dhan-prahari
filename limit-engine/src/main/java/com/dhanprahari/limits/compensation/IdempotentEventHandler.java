package com.dhanprahari.limits.compensation;

import com.dhanprahari.limits.dedupe.ProcessedEventStore;

/**
 * Template Method for idempotent Kafka consumers: filter → claim (dedupe) → handle → (on failure) unclaim.
 *
 * <p>Why claim BEFORE handling: Kafka is at-least-once, so the same event can arrive many times. Claiming
 * first means a crash between claim and handle loses that one release (the limit stays consumed: safe for
 * the bank, mildly unfriendly to the customer) instead of releasing twice (money over the limit). A handler
 * that throws un-claims so the redelivery is retried.
 */
public abstract class IdempotentEventHandler<E> {

    private final ProcessedEventStore processedEvents;

    protected IdempotentEventHandler(ProcessedEventStore processedEvents) {
        this.processedEvents = processedEvents;
    }

    /** @return true if the event was handled now; false if filtered out or a duplicate */
    public final boolean process(E event) {
        if (!shouldHandle(event)) {
            return false;
        }
        String id = eventId(event);
        if (!processedEvents.tryClaim(id)) {
            return false; // duplicate delivery
        }
        try {
            handle(event);
            return true;
        } catch (RuntimeException e) {
            processedEvents.unclaim(id);
            throw e;
        }
    }

    protected abstract String eventId(E event);

    protected abstract boolean shouldHandle(E event);

    protected abstract void handle(E event);
}
