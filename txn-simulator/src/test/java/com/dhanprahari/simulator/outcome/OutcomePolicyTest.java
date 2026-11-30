package com.dhanprahari.simulator.outcome;

import static org.assertj.core.api.Assertions.assertThat;

import com.dhanprahari.common.events.OutcomeEvent.Outcome;
import com.dhanprahari.simulator.scenario.Scenario;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class OutcomePolicyTest {

    private final OutcomePolicy policy = new OutcomePolicy();

    @Test
    void bankOutageFailsMostPaymentsOfTheFailingBankOnly() {
        assertThat(failureShare("HDFC", Scenario.BANK_OUTAGE)).isBetween(0.55, 0.65);
        assertThat(failureShare("SBI", Scenario.BANK_OUTAGE)).isBetween(0.01, 0.03);
    }

    @Test
    void normalTrafficFailsAboutTwoPercentEverywhere() {
        assertThat(failureShare("HDFC", Scenario.NORMAL)).isBetween(0.01, 0.03);
    }

    private double failureShare(String bank, Scenario scenario) {
        SplittableRandom random = new SplittableRandom(7);
        int failed = 0;
        int n = 50_000;
        for (int i = 0; i < n; i++) {
            if (policy.decide(bank, scenario, random) == Outcome.FAILED) {
                failed++;
            }
        }
        return (double) failed / n;
    }
}
