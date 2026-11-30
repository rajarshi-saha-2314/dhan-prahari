package com.dhanprahari.simulator.generator;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class ZipfAccountPickerTest {

    @Test
    void ranksStayInRangeAndTheHeadIsMuchBusierThanTheTail() {
        ZipfAccountPicker picker = new ZipfAccountPicker(1_000, 1.0);
        SplittableRandom random = new SplittableRandom(42);
        int[] counts = new int[1_001];
        for (int i = 0; i < 200_000; i++) {
            int rank = picker.pick(random);
            assertThat(rank).isBetween(1, 1_000);
            counts[rank]++;
        }
        // With s=1, P(rank 1) / P(rank 100) = 100. Allow generous sampling noise.
        assertThat(counts[1]).isGreaterThan(50 * Math.max(1, counts[100]));
        assertThat(counts[1]).isGreaterThan(counts[2]);
    }

    @Test
    void singleAccountAlwaysPicksRankOne() {
        ZipfAccountPicker picker = new ZipfAccountPicker(1, 1.0);
        assertThat(picker.pick(new SplittableRandom(1))).isEqualTo(1);
    }
}
