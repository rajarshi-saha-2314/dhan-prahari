package com.dhanprahari.dashboard.metrics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations.TypedTuple;

/** Reads the aggregates analytics-streams keeps in Redis (see analytics RedisSink for the key layout). */
public class MetricsReader {

    private static final double TPS_WINDOW_SECONDS = 10.0;

    private final StringRedisTemplate redis;

    public MetricsReader(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public LiveMetrics live() {
        Map<Object, Object> tps = redis.opsForHash().entries("metrics:tps");
        Map<Object, Object> flags = redis.opsForHash().entries("metrics:flagrate");
        return new LiveMetrics(
                (String) tps.get("windowStart"),
                num(tps, "ALL") / TPS_WINDOW_SECONDS,
                (long) num(tps, "ALLOW"), (long) num(tps, "DENY"), (long) num(tps, "FLAG"),
                num(flags, "rate"),
                banks(),
                topMerchants(10));
    }

    private List<BankHealth> banks() {
        Set<String> names = redis.opsForSet().members("metrics:banks");
        List<BankHealth> banks = new ArrayList<>();
        if (names != null) {
            for (String bank : names) {
                Map<Object, Object> h = redis.opsForHash().entries("metrics:bank:" + bank);
                banks.add(new BankHealth(bank, (String) h.get("windowStart"), (long) num(h, "total"),
                        (long) num(h, "failed"), num(h, "rate")));
            }
        }
        banks.sort(Comparator.comparingDouble(BankHealth::failureRate).reversed());
        return banks;
    }

    private List<MerchantCount> topMerchants(int n) {
        String key = redis.opsForValue().get("metrics:merchants:latest");
        if (key == null) {
            return List.of();
        }
        Set<TypedTuple<String>> top = redis.opsForZSet().reverseRangeWithScores(key, 0, n - 1);
        List<MerchantCount> result = new ArrayList<>();
        if (top != null) {
            top.forEach(t -> result.add(new MerchantCount(t.getValue(), t.getScore() == null ? 0 : t.getScore().longValue())));
        }
        return result;
    }

    private static double num(Map<Object, Object> hash, String field) {
        Object v = hash.get(field);
        return v == null ? 0.0 : Double.parseDouble(v.toString());
    }

    /** {@code tps} is the latest 10 s window's decisions per second. */
    public record LiveMetrics(String tpsWindowStart, double tps, long allowed, long denied, long flagged,
                              double flagRate, List<BankHealth> banks, List<MerchantCount> topMerchants) {
    }

    public record BankHealth(String bank, String windowStart, long total, long failed, double failureRate) {
    }

    public record MerchantCount(String merchantId, long count) {
    }
}
