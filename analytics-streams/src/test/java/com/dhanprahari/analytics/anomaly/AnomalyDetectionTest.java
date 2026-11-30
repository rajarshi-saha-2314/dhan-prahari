package com.dhanprahari.analytics.anomaly;

import static org.assertj.core.api.Assertions.assertThat;

import com.dhanprahari.common.events.AlertEvent;
import com.dhanprahari.common.events.WindowMetric;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AnomalyDetectionTest {

    private static final Instant T0 = Instant.parse("2026-11-30T09:00:00Z");
    // alert when > 2% x 3 = 6% failures, at least 20 payments, 2 windows in a row
    private final AnomalyDetector detector = new AnomalyDetector(new AnomalyDetector.Config(0.02, 3.0, 20, 2),
            Clock.fixed(T0, ZoneOffset.UTC));

    @Test
    void needsConsecutiveBreachingWindowsBeforeAlerting() {
        assertThat(detector.onClosedWindow(window("HDFC", 0, 100, 60))).isEmpty();      // first bad minute: wait
        Optional<AlertEvent> alert = detector.onClosedWindow(window("HDFC", 1, 100, 55));

        assertThat(alert).isPresent();
        assertThat(alert.get().type()).isEqualTo(AlertEvent.BANK_FAILURE_SPIKE);
        assertThat(alert.get().bank()).isEqualTo("HDFC");
        assertThat(alert.get().failureRate()).isEqualTo(0.55);
        assertThat(alert.get().incidentId()).isEqualTo("HDFC-" + T0.getEpochSecond()); // incident started at window 0
    }

    @Test
    void ongoingIncidentKeepsTheSameIncidentId() {
        detector.onClosedWindow(window("HDFC", 0, 100, 60));
        String first = detector.onClosedWindow(window("HDFC", 1, 100, 60)).orElseThrow().incidentId();
        String later = detector.onClosedWindow(window("HDFC", 2, 100, 60)).orElseThrow().incidentId();

        assertThat(later).isEqualTo(first);
    }

    @Test
    void recoveryResetsTheStreak() {
        detector.onClosedWindow(window("HDFC", 0, 100, 60));
        detector.onClosedWindow(window("HDFC", 1, 100, 1));   // healthy minute
        assertThat(detector.onClosedWindow(window("HDFC", 2, 100, 60))).isEmpty();
    }

    @Test
    void lowVolumeMinutesNeverAlertEvenAtHighFailureRates() {
        detector.onClosedWindow(window("PNB", 0, 5, 5));
        assertThat(detector.onClosedWindow(window("PNB", 1, 5, 5))).isEmpty();
    }

    @Test
    void normalFailureRatesDoNotAlert() {
        detector.onClosedWindow(window("SBI", 0, 1000, 25));
        assertThat(detector.onClosedWindow(window("SBI", 1, 1000, 30))).isEmpty(); // 3% < 6%
    }

    @Test
    void banksAreTrackedIndependently() {
        detector.onClosedWindow(window("HDFC", 0, 100, 60));
        assertThat(detector.onClosedWindow(window("SBI", 1, 100, 60))).isEmpty(); // SBI's first bad window
    }

    private static WindowMetric window(String bank, int minute, long total, long failed) {
        Instant start = T0.plusSeconds(60L * minute);
        return new WindowMetric("BANK_FAILURE", bank, start, start.plusSeconds(60), total, failed);
    }
}
