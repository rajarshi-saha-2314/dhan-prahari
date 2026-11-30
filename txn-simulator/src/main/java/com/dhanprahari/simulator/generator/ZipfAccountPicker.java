package com.dhanprahari.simulator.generator;

import java.util.Arrays;
import java.util.random.RandomGenerator;

/**
 * Picks account ranks 1..n with Zipf probability ∝ 1/rank^s: rank 1 is the busiest account, the tail is long.
 * Precomputes the cumulative distribution once; each pick is a binary search (O(log n)).
 */
public class ZipfAccountPicker {

    private final double[] cumulative;

    public ZipfAccountPicker(int n, double exponent) {
        if (n < 1) {
            throw new IllegalArgumentException("n must be >= 1");
        }
        cumulative = new double[n];
        double sum = 0;
        for (int rank = 1; rank <= n; rank++) {
            sum += 1.0 / Math.pow(rank, exponent);
            cumulative[rank - 1] = sum;
        }
        for (int i = 0; i < n; i++) {
            cumulative[i] /= sum;
        }
    }

    /** @return a rank in [1, n] */
    public int pick(RandomGenerator random) {
        int index = Arrays.binarySearch(cumulative, random.nextDouble());
        return (index >= 0 ? index : -index - 1) + 1;
    }
}
