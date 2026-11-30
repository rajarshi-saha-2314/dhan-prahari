package com.dhanprahari.simulator.generator;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.simulator.scenario.Scenario;
import java.util.UUID;
import java.util.random.RandomGenerator;

/** Builds realistic-looking transactions. Money in long paise. */
public class TransactionFactory {

    static final String[] BANKS = {"SBI", "HDFC", "ICICI", "AXIS", "KOTAK", "PNB"};
    private static final double[] BANK_WEIGHTS = {0.30, 0.22, 0.18, 0.12, 0.10, 0.08};
    private static final Channel[] CHANNELS = {Channel.UPI, Channel.WALLET, Channel.AEPS, Channel.BILL};
    private static final double[] CHANNEL_WEIGHTS = {0.70, 0.15, 0.10, 0.05};
    private static final String[] MCCS = {"5411", "5812", "4111", "5999", "4900", "5732"};

    private final ZipfAccountPicker accounts;
    private final ZipfAccountPicker merchants;

    public TransactionFactory(ZipfAccountPicker accounts, ZipfAccountPicker merchants) {
        this.accounts = accounts;
        this.merchants = merchants;
    }

    public SimulatedTxn next(Scenario scenario, RandomGenerator random) {
        // Log-normal-ish amounts: median ≈ ₹300, long tail of larger payments, capped at ₹50,000.
        double rupees = Math.exp(5.7 + 1.1 * random.nextGaussian()) * scenario.amountMultiplier();
        long paise = Math.max(100L, Math.min(5_000_000L, Math.round(rupees * 100)));
        AuthorizeRequest request = new AuthorizeRequest(
                "SIM-" + UUID.randomUUID(),
                "ACC" + accounts.pick(random),
                paise,
                weighted(CHANNELS, CHANNEL_WEIGHTS, random),
                "M" + merchants.pick(random),
                MCCS[random.nextInt(MCCS.length)]);
        return new SimulatedTxn(request, weighted(BANKS, BANK_WEIGHTS, random));
    }

    private static <T> T weighted(T[] values, double[] weights, RandomGenerator random) {
        double r = random.nextDouble();
        for (int i = 0; i < values.length; i++) {
            r -= weights[i];
            if (r < 0) {
                return values[i];
            }
        }
        return values[values.length - 1];
    }

    /** A transaction plus the bank it settles through (the bank only matters to the payment outcome). */
    public record SimulatedTxn(AuthorizeRequest request, String bank) {
    }
}
