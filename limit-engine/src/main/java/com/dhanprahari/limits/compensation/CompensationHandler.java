package com.dhanprahari.limits.compensation;

import com.dhanprahari.common.events.OutcomeEvent;
import com.dhanprahari.limits.counters.CounterRepository;
import com.dhanprahari.limits.dedupe.ProcessedEventStore;

/** FAILED / REVERSED outcome → give the consumed amount back, exactly once per outcome event. */
public class CompensationHandler extends IdempotentEventHandler<OutcomeEvent> {

    private final CounterRepository counters;

    public CompensationHandler(ProcessedEventStore processedEvents, CounterRepository counters) {
        super(processedEvents);
        this.counters = counters;
    }

    @Override
    protected String eventId(OutcomeEvent event) {
        return event.eventId();
    }

    @Override
    protected boolean shouldHandle(OutcomeEvent event) {
        return event.outcome().releasesLimit();
    }

    @Override
    protected void handle(OutcomeEvent event) {
        counters.release(event.accountId(), event.channel(), event.amountPaise(), event.decidedAt());
    }
}
