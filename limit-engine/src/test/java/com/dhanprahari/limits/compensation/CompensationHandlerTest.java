package com.dhanprahari.limits.compensation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.events.OutcomeEvent;
import com.dhanprahari.common.events.OutcomeEvent.Outcome;
import com.dhanprahari.limits.counters.CounterRepository;
import com.dhanprahari.limits.dedupe.ProcessedEventStore;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CompensationHandlerTest {

    private static final Instant DECIDED = Instant.parse("2026-11-30T05:00:00Z");

    @Mock
    private ProcessedEventStore processedEvents;
    @Mock
    private CounterRepository counters;
    @InjectMocks
    private CompensationHandler handler;

    @Test
    void failedOutcomeIsReleasedOnce() {
        when(processedEvents.tryClaim("E1")).thenReturn(true);

        assertThat(handler.process(event("E1", Outcome.FAILED))).isTrue();
        verify(counters).release("A1", Channel.UPI, 500L, DECIDED);
    }

    @Test
    void duplicateIsSkipped() {
        when(processedEvents.tryClaim("E1")).thenReturn(false);

        assertThat(handler.process(event("E1", Outcome.REVERSED))).isFalse();
        verifyNoInteractions(counters);
    }

    @Test
    void successIsIgnoredWithoutEvenClaiming() {
        assertThat(handler.process(event("E1", Outcome.SUCCESS))).isFalse();
        verifyNoInteractions(processedEvents, counters);
    }

    @Test
    void failedReleaseUnclaimsSoTheRedeliveryRetries() {
        when(processedEvents.tryClaim("E1")).thenReturn(true);
        doThrow(new IllegalStateException("store down")).when(counters).release(any(), any(), any(Long.class), any());

        assertThatThrownBy(() -> handler.process(event("E1", Outcome.FAILED))).isInstanceOf(IllegalStateException.class);
        verify(processedEvents).unclaim("E1");
    }

    @Test
    void successfulReleaseKeepsTheClaim() {
        when(processedEvents.tryClaim("E1")).thenReturn(true);

        handler.process(event("E1", Outcome.FAILED));
        verify(processedEvents, never()).unclaim(any());
    }

    private static OutcomeEvent event(String id, Outcome outcome) {
        return new OutcomeEvent(id, "T1", "A1", 500L, Channel.UPI, "M1", "SBI", outcome, DECIDED, DECIDED);
    }
}
