package com.dhanprahari.simulator.scenario;

/**
 * Traffic patterns for demos and analytics.
 *
 * @param tpsMultiplier     applied to the requested TPS (salary day = 3x traffic)
 * @param amountMultiplier  applied to generated amounts (salary day = bigger payments)
 * @param failingBank       bank whose payments mostly fail (outage), or null
 * @param failingBankRate   failure probability for that bank
 */
public enum Scenario {
    NORMAL(1.0, 1.0, null, 0.0),
    SALARY_DAY_SPIKE(3.0, 3.0, null, 0.0),
    BANK_OUTAGE(1.0, 1.0, "HDFC", 0.6);

    public static final double BASE_FAILURE_RATE = 0.02;
    public static final double BASE_REVERSAL_RATE = 0.005;

    private final double tpsMultiplier;
    private final double amountMultiplier;
    private final String failingBank;
    private final double failingBankRate;

    Scenario(double tpsMultiplier, double amountMultiplier, String failingBank, double failingBankRate) {
        this.tpsMultiplier = tpsMultiplier;
        this.amountMultiplier = amountMultiplier;
        this.failingBank = failingBank;
        this.failingBankRate = failingBankRate;
    }

    public double tpsMultiplier() {
        return tpsMultiplier;
    }

    public double amountMultiplier() {
        return amountMultiplier;
    }

    /** Probability that a payment through {@code bank} fails under this scenario. */
    public double failureRate(String bank) {
        return bank.equals(failingBank) ? failingBankRate : BASE_FAILURE_RATE;
    }
}
