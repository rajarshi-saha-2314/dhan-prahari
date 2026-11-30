package com.dhanprahari.simulator.outcome;

import com.dhanprahari.common.events.OutcomeEvent.Outcome;
import com.dhanprahari.simulator.scenario.Scenario;
import java.util.random.RandomGenerator;

/** Decides what the payment system does with an authorized transaction. */
public class OutcomePolicy {

    public Outcome decide(String bank, Scenario scenario, RandomGenerator random) {
        double r = random.nextDouble();
        double failure = scenario.failureRate(bank);
        if (r < failure) {
            return Outcome.FAILED;
        }
        if (r < failure + Scenario.BASE_REVERSAL_RATE) {
            return Outcome.REVERSED;
        }
        return Outcome.SUCCESS;
    }
}
