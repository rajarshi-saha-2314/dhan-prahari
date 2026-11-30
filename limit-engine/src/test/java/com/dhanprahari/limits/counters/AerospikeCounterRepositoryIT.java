package com.dhanprahari.limits.counters;

import static org.assertj.core.api.Assertions.assertThat;

import com.aerospike.client.AerospikeClient;
import com.aerospike.client.IAerospikeClient;
import com.aerospike.client.Key;
import com.aerospike.client.Record;
import com.aerospike.client.policy.ClientPolicy;
import com.aerospike.client.policy.WritePolicy;
import com.dhanprahari.common.Channel;
import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.limits.AerospikeTestSupport;
import com.dhanprahari.limits.counters.CounterRepository.CounterResult;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The single atomic operate() against a real Aerospike: windows, per-channel keys, trimming, no-consume on DENY. */
class AerospikeCounterRepositoryIT extends AerospikeTestSupport {

    private static final Counter DAY_TOTAL = new Counter.DailyAmount(null);
    private static final Counter DAY_UPI = new Counter.DailyAmount(Channel.UPI);
    private static final Counter VELOCITY_10 = new Counter.RecentCount(10);
    // 10:00 IST on 30 Nov 2026
    private static final Instant T0 = Instant.parse("2026-11-30T04:30:00Z");

    private static IAerospikeClient client;
    private static AerospikeCounterRepository repository;

    @BeforeAll
    static void connect() {
        client = new AerospikeClient(new ClientPolicy(), aerospikeHost(), aerospikePort());
        WritePolicy policy = new WritePolicy(client.getWritePolicyDefault());
        policy.maxRetries = 0;
        policy.expiration = 62 * 24 * 3600;
        repository = new AerospikeCounterRepository(client, "limits", "acct_counters",
                new WindowCalculator(ZoneId.of("Asia/Kolkata")), policy);
    }

    @AfterAll
    static void close() {
        if (client != null) {
            client.close();
        }
    }

    @Test
    void allowedTransactionIsCountedAndDeniedOneConsumesNothing() {
        String account = newAccount();
        List<CounterLimit> limits = List.of(dailyLimit(1_000_000L, 600_000L));

        CounterResult first = repository.tryConsume(account, Channel.UPI, 600_000L, limits, T0);
        CounterResult second = repository.tryConsume(account, Channel.UPI, 600_000L, limits, T0);

        assertThat(first.applied()).isTrue();
        assertThat(first.beforeValue(DAY_TOTAL)).isZero();
        assertThat(second.applied()).isFalse();
        assertThat(second.beforeValue(DAY_TOTAL)).isEqualTo(600_000L);
        assertThat(dayMap(account)).isEqualTo(Map.of("20261130", 600_000L, "20261130|UPI", 600_000L));
        assertThat(stored(account).bins).doesNotContainKey(AerospikeCounterRepository.OK_BIN);
    }

    @Test
    void tracksTotalAndPerChannelAmountsForDayAndMonth() {
        String account = newAccount();

        repository.tryConsume(account, Channel.UPI, 100L, List.of(), T0);
        repository.tryConsume(account, Channel.AEPS, 50L, List.of(), T0);
        CounterResult third = repository.tryConsume(account, Channel.UPI, 1L,
                List.of(dailyLimit(10_000L, 1L), new CounterLimit("daily-upi", DAY_UPI, 10_000L, 1L,
                        ReasonCode.DAILY_LIMIT_EXCEEDED)), T0);

        assertThat(third.beforeValue(DAY_TOTAL)).isEqualTo(150L);
        assertThat(third.beforeValue(DAY_UPI)).isEqualTo(100L);
        assertThat(dayMap(account)).isEqualTo(Map.of("20261130", 151L, "20261130|UPI", 101L, "20261130|AEPS", 50L));
        assertThat(stored(account).getMap(AerospikeCounterRepository.MONTH_BIN))
                .isEqualTo(Map.of("202611", 151L, "202611|UPI", 101L, "202611|AEPS", 50L));
    }

    @Test
    void velocityWindowSlidesMinuteByMinute() {
        String account = newAccount();
        List<CounterLimit> twoPerTenMinutes = List.of(
                new CounterLimit("velocity", VELOCITY_10, 2L, 1L, ReasonCode.VELOCITY_LIMIT_EXCEEDED));

        assertThat(consumeAt(account, twoPerTenMinutes, T0).applied()).isTrue();
        assertThat(consumeAt(account, twoPerTenMinutes, T0.plusSeconds(60)).applied()).isTrue();
        // At T0+9m the window is [T0, T0+9m]: both earlier txns still inside -> denied.
        CounterResult atNine = consumeAt(account, twoPerTenMinutes, T0.plusSeconds(9 * 60));
        assertThat(atNine.applied()).isFalse();
        assertThat(atNine.beforeValue(VELOCITY_10)).isEqualTo(2L);
        // At T0+10m the window is [T0+1m, T0+10m]: the T0 txn has slid out -> allowed.
        CounterResult atTen = consumeAt(account, twoPerTenMinutes, T0.plusSeconds(10 * 60));
        assertThat(atTen.beforeValue(VELOCITY_10)).isEqualTo(1L);
        assertThat(atTen.applied()).isTrue();
    }

    @Test
    void secondsWithinTheSameMinuteShareABucket() {
        String account = newAccount();
        List<CounterLimit> onePerMinute = List.of(
                new CounterLimit("velocity", new Counter.RecentCount(1), 1L, 1L, ReasonCode.VELOCITY_LIMIT_EXCEEDED));

        assertThat(consumeAt(account, onePerMinute, T0.plusSeconds(1)).applied()).isTrue();
        assertThat(consumeAt(account, onePerMinute, T0.plusSeconds(59)).applied()).isFalse();
        assertThat(consumeAt(account, onePerMinute, T0.plusSeconds(60)).applied()).isTrue();
    }

    @Test
    void minuteEntriesOlderThanSixtyMinutesAreTrimmed() {
        String account = newAccount();

        consumeAt(account, List.of(), T0);
        consumeAt(account, List.of(), T0.plusSeconds(59 * 60));
        consumeAt(account, List.of(), T0.plusSeconds(60 * 60));

        long t0Minute = T0.getEpochSecond() / 60;
        assertThat(minuteList(account)).containsExactly(t0Minute + 59, t0Minute + 60);
    }

    @Test
    void dailyLimitResetsAtIstMidnightAndOldDaysAreTrimmed() {
        String account = newAccount();
        List<CounterLimit> limits = List.of(dailyLimit(1_000_000L, 600_000L));
        Instant beforeMidnight = Instant.parse("2026-11-30T18:29:00Z"); // 23:59 IST, 30 Nov
        Instant afterMidnight = Instant.parse("2026-11-30T18:30:00Z");  // 00:00 IST, 1 Dec
        Instant twoDaysLater = Instant.parse("2026-12-02T04:30:00Z");   // 10:00 IST, 2 Dec

        assertThat(consumeAt(account, limits, beforeMidnight).applied()).isTrue();
        assertThat(consumeAt(account, limits, beforeMidnight).applied()).isFalse();
        assertThat(consumeAt(account, limits, afterMidnight).applied()).isTrue();
        // Yesterday is kept (for late compensation in Phase 3)...
        assertThat(dayMap(account)).containsOnlyKeys("20261130", "20261130|UPI", "20261201", "20261201|UPI");

        consumeAt(account, limits, twoDaysLater);
        // ...but anything older than yesterday is trimmed.
        assertThat(dayMap(account)).containsOnlyKeys("20261201", "20261201|UPI", "20261202", "20261202|UPI");
    }

    @Test
    void monthlyCounterResetsAtIstMonthStart() {
        String account = newAccount();
        Counter monthTotal = new Counter.MonthlyAmount(null);
        List<CounterLimit> limits = List.of(
                new CounterLimit("monthly", monthTotal, 1_000L, 600L, ReasonCode.MONTHLY_LIMIT_EXCEEDED));

        assertThat(consumeAt(account, limits, Instant.parse("2026-11-30T18:29:00Z")).applied()).isTrue();
        CounterResult nextMonth = consumeAt(account, limits, Instant.parse("2026-11-30T18:30:00Z"));

        assertThat(nextMonth.beforeValue(monthTotal)).isZero();
        assertThat(nextMonth.applied()).isTrue();
    }

    @Test
    void singleTransactionAboveTheLimitOnANewAccountLeavesNoRecordBehind() {
        String account = newAccount();

        CounterResult result = repository.tryConsume(account, Channel.UPI, 2_000_000L,
                List.of(dailyLimit(1_000_000L, 2_000_000L)), T0);

        assertThat(result.applied()).isFalse();
        assertThat(result.beforeValue(DAY_TOTAL)).isZero();
        assertThat(stored(account)).isNull(); // removing the only (scratch) bin leaves no record
    }

    @Test
    void releaseGivesBackTotalAndChannelAmountsForTheOriginalWindows() {
        String account = newAccount();
        repository.tryConsume(account, Channel.UPI, 600_000L, List.of(), T0);
        repository.tryConsume(account, Channel.UPI, 100_000L, List.of(), T0);

        repository.release(account, Channel.UPI, 600_000L, T0);

        assertThat(dayMap(account)).isEqualTo(Map.of("20261130", 100_000L, "20261130|UPI", 100_000L));
        assertThat(stored(account).getMap(AerospikeCounterRepository.MONTH_BIN))
                .isEqualTo(Map.of("202611", 100_000L, "202611|UPI", 100_000L));
        assertThat(minuteList(account)).hasSize(2); // velocity counts attempts: not released
    }

    @Test
    void releaseForATrimmedDayDoesNotRecreateItWithANegativeValue() {
        String account = newAccount();
        repository.tryConsume(account, Channel.UPI, 500L, List.of(), T0);
        Instant threeDaysLater = T0.plusSeconds(3 * 24 * 3600);
        repository.tryConsume(account, Channel.UPI, 700L, List.of(), threeDaysLater); // trims 30 Nov

        repository.release(account, Channel.UPI, 500L, T0);

        assertThat(dayMap(account)).doesNotContainKey("20261130").containsEntry("20261203", 700L);
    }

    @Test
    void releaseForAnUnknownAccountIsANoOp() {
        String account = newAccount();

        repository.release(account, Channel.UPI, 500L, T0);

        assertThat(stored(account)).isNull();
    }

    private static CounterResult consumeAt(String account, List<CounterLimit> limits, Instant at) {
        return repository.tryConsume(account, Channel.UPI, 600_000L, limits, at);
    }

    private static CounterLimit dailyLimit(long limit, long increment) {
        return new CounterLimit("daily-total", DAY_TOTAL, limit, increment, ReasonCode.DAILY_LIMIT_EXCEEDED);
    }

    private static Record stored(String account) {
        return client.get(null, new Key("limits", "acct_counters", account));
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> dayMap(String account) {
        return (Map<Object, Object>) stored(account).getMap(AerospikeCounterRepository.DAY_BIN);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> minuteList(String account) {
        return (List<Object>) stored(account).getList(AerospikeCounterRepository.MINS_BIN);
    }

    private static String newAccount() {
        return "IT-" + UUID.randomUUID();
    }
}
