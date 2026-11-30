package com.dhanprahari.limits.ml;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/** D3 proof: in-process ONNX scoring of one transaction stays well under 1 ms at p99 (after JIT warm-up). */
class OnnxScorerLatencyTest {

    @Test
    void p99ScoringLatencyIsUnderOneMillisecond() throws Exception {
        ModelMeta meta = ModelFixture.meta();
        try (OnnxRiskScorer scorer = ModelFixture.scorer(meta)) {
            SplittableRandom random = new SplittableRandom(1);
            for (int i = 0; i < 20_000; i++) {
                scorer.score(randomFeatures(random)); // warm-up: JIT + ONNX Runtime caches
            }
            int n = 50_000;
            long[] nanos = new long[n];
            for (int i = 0; i < n; i++) {
                double[] features = randomFeatures(random);
                long start = System.nanoTime();
                scorer.score(features);
                nanos[i] = System.nanoTime() - start;
            }
            Arrays.sort(nanos);
            double p50 = nanos[n / 2] / 1e6;
            double p99 = nanos[(int) (n * 0.99)] / 1e6;
            double p999 = nanos[(int) (n * 0.999)] / 1e6;
            System.out.printf("ONNX scoring latency over %d calls: p50=%.4f ms p99=%.4f ms p99.9=%.4f ms max=%.4f ms%n",
                    n, p50, p99, p999, nanos[n - 1] / 1e6);
            assertThat(p99).isLessThan(1.0);
        }
    }

    private static double[] randomFeatures(SplittableRandom r) {
        int hour = r.nextInt(24);
        int channel = r.nextInt(4);
        return new double[] {
                r.nextDouble(0, 12), r.nextInt(0, 15), r.nextDouble(0, 12), r.nextDouble(), hour, hour <= 5 ? 1 : 0,
                channel == 0 ? 1 : 0, channel == 1 ? 1 : 0, channel == 2 ? 1 : 0, channel == 3 ? 1 : 0, r.nextInt(2)
        };
    }
}
