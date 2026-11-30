package com.dhanprahari.limits.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.Reason;
import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.counters.Counter;
import com.dhanprahari.limits.counters.CounterLimit;
import com.dhanprahari.limits.counters.CounterRepository;
import com.dhanprahari.limits.counters.CounterRepository.CounterResult;
import com.dhanprahari.limits.ml.RiskAssessor;
import com.dhanprahari.limits.ml.RiskAssessor.Risk;
import java.util.Optional;
import com.dhanprahari.limits.rules.types.AmountPerDayRule;
import com.dhanprahari.limits.rules.types.AmountPerMonthRule;
import com.dhanprahari.limits.rules.types.LimitRule;
import com.dhanprahari.limits.rules.types.MerchantCategoryRule;
import com.dhanprahari.limits.rules.types.VelocityRule;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RuleEvaluatorTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:15:00Z");
    private static final Counter DAY_TOTAL = new Counter.DailyAmount(null);
    private static final Counter DAY_UPI = new Counter.DailyAmount(Channel.UPI);
    private static final Counter MONTH_TOTAL = new Counter.MonthlyAmount(null);
    private static final Counter VELOCITY = new Counter.RecentCount(10);

    @Mock
    private RuleCache ruleCache;
    @Mock
    private CounterRepository counters;
    @Captor
    private ArgumentCaptor<List<CounterLimit>> limitsCaptor;

    private RuleEvaluator evaluator;

    @BeforeEach
    void setUp() {
        evaluator = new RuleEvaluator(ruleCache, counters, RiskAssessor.disabled(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void allowsWhenCountersWereConsumed() {
        givenRules(new AmountPerDayRule("daily-total", null, 1_000_000L));
        givenCounterResult(true, Map.of(DAY_TOTAL, 0L));

        RuleEvaluator.Evaluation result = evaluator.evaluate(request(600_000L, Channel.UPI, "5411"));

        assertThat(result.decision()).isEqualTo(Decision.ALLOW);
        assertThat(result.reasons()).isEmpty();
        assertThat(result.decidedAt()).isEqualTo(NOW);
    }

    @Test
    void deniesWithTheBreachedRuleNamed() {
        givenRules(new AmountPerDayRule("daily-total", null, 1_000_000L));
        givenCounterResult(false, Map.of(DAY_TOTAL, 600_000L));

        RuleEvaluator.Evaluation result = evaluator.evaluate(request(600_000L, Channel.UPI, "5411"));

        assertThat(result.decision()).isEqualTo(Decision.DENY);
        assertThat(result.reasons()).containsExactly(new Reason(ReasonCode.DAILY_LIMIT_EXCEEDED, "daily-total"));
    }

    @Test
    void reportsEveryBreachedRuleNotJustTheFirst() {
        givenRules(new AmountPerDayRule("daily-total", null, 1_000_000L),
                new AmountPerMonthRule("monthly-total", null, 5_000_000L),
                new VelocityRule("velocity-10m", 5, 10));
        givenCounterResult(false, Map.of(DAY_TOTAL, 900_000L, MONTH_TOTAL, 4_900_000L, VELOCITY, 5L));

        RuleEvaluator.Evaluation result = evaluator.evaluate(request(200_000L, Channel.UPI, "5411"));

        assertThat(result.reasons()).containsExactly(
                new Reason(ReasonCode.DAILY_LIMIT_EXCEEDED, "daily-total"),
                new Reason(ReasonCode.MONTHLY_LIMIT_EXCEEDED, "monthly-total"),
                new Reason(ReasonCode.VELOCITY_LIMIT_EXCEEDED, "velocity-10m"));
    }

    @Test
    void limitExactlyReachedIsAllowedOnePaiseOverIsNot() {
        CounterLimit limit = new AmountPerDayRule("daily-total", null, 1_000_000L)
                .toLimit(request(400_000L, Channel.UPI, "5411"));

        assertThat(limit.breachedBy(600_000L)).isFalse();  // 600k + 400k == 1,000k: allowed
        assertThat(limit.breachedBy(600_001L)).isTrue();
    }

    @Test
    void channelRuleIsOnlySentToTheCounterStoreForItsChannel() {
        givenRules(new AmountPerDayRule("daily-total", null, 20_000_000L),
                new AmountPerDayRule("daily-upi", Channel.UPI, 10_000_000L));
        givenCounterResult(true, Map.of(DAY_TOTAL, 0L));

        evaluator.evaluate(request(100L, Channel.AEPS, "5411"));

        verify(counters).tryConsume(eq("ACC1"), eq(Channel.AEPS), eq(100L), limitsCaptor.capture(), eq(List.of()), eq(NOW));
        assertThat(limitsCaptor.getValue()).extracting(CounterLimit::ruleId).containsExactly("daily-total");
    }

    @Test
    void upiRequestChecksBothTotalAndUpiCounters() {
        givenRules(new AmountPerDayRule("daily-total", null, 20_000_000L),
                new AmountPerDayRule("daily-upi", Channel.UPI, 10_000_000L));
        givenCounterResult(false, Map.of(DAY_TOTAL, 9_999_000L, DAY_UPI, 9_999_000L));

        RuleEvaluator.Evaluation result = evaluator.evaluate(request(2_000L, Channel.UPI, "5411"));

        assertThat(result.reasons()).containsExactly(new Reason(ReasonCode.DAILY_LIMIT_EXCEEDED, "daily-upi"));
    }

    @Test
    void blockedMerchantCategoryDeniesWithoutTouchingCounters() {
        givenRules(new MerchantCategoryRule("block-gambling", Set.of("7995")),
                new AmountPerDayRule("daily-total", null, 1_000_000L));

        RuleEvaluator.Evaluation result = evaluator.evaluate(request(100L, Channel.UPI, "7995"));

        assertThat(result.decision()).isEqualTo(Decision.DENY);
        assertThat(result.reasons()).containsExactly(new Reason(ReasonCode.MERCHANT_CATEGORY_BLOCKED, "block-gambling"));
        verifyNoInteractions(counters);
    }

    @Test
    void noRulesStillCountsTheTransaction() {
        givenRules();
        givenCounterResult(true, Map.of());

        assertThat(evaluator.evaluate(request(100L, Channel.UPI, "5411")).decision()).isEqualTo(Decision.ALLOW);
        verify(counters).tryConsume(eq("ACC1"), eq(Channel.UPI), eq(100L), eq(List.of()), eq(List.of()), eq(NOW));
    }

    @Test
    void disagreementBetweenStoreAndRulesFailsLoudly() {
        givenRules(new AmountPerDayRule("daily-total", null, 1_000_000L));
        givenCounterResult(false, Map.of(DAY_TOTAL, 0L)); // store says denied, but nothing is breached

        assertThatThrownBy(() -> evaluator.evaluate(request(100L, Channel.UPI, "5411")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("disagrees");
    }

    @Test
    void modelEscalatesAnAllowedPaymentToFlagButNeverOverridesADeny() {
        RiskAssessor risky = org.mockito.Mockito.mock(RiskAssessor.class);
        when(risky.observedCounters()).thenReturn(List.of(VELOCITY));
        Reason why = new Reason(ReasonCode.RISK_HIGH_VELOCITY, "risk-model-v1");
        when(risky.assess(any(), any(), any())).thenReturn(Optional.of(new Risk(0.97, true, List.of(why))));
        RuleEvaluator withModel = new RuleEvaluator(ruleCache, counters, risky, Clock.fixed(NOW, ZoneOffset.UTC));
        givenRules(new AmountPerDayRule("daily-total", null, 1_000_000L));

        givenCounterResult(true, Map.of(DAY_TOTAL, 0L, VELOCITY, 9L));
        RuleEvaluator.Evaluation flagged = withModel.evaluate(request(100L, Channel.UPI, "5411"));
        assertThat(flagged.decision()).isEqualTo(Decision.FLAG);
        assertThat(flagged.reasons()).containsExactly(why);
        assertThat(flagged.riskScore()).isEqualTo(0.97);

        givenCounterResult(false, Map.of(DAY_TOTAL, 999_999L, VELOCITY, 9L));
        RuleEvaluator.Evaluation denied = withModel.evaluate(request(100L, Channel.UPI, "5411"));
        assertThat(denied.decision()).isEqualTo(Decision.DENY);
        assertThat(denied.riskScore()).isNull();
    }

    private void givenRules(LimitRule... rules) {
        when(ruleCache.current()).thenReturn(RuleSet.of(List.of(rules)));
    }

    private void givenCounterResult(boolean applied, Map<Counter, Long> before) {
        when(counters.tryConsume(anyString(), any(), anyLong(), any(), any(), any()))
                .thenReturn(new CounterResult(applied, before));
    }

    private static AuthorizeRequest request(long amountPaise, Channel channel, String mcc) {
        return new AuthorizeRequest("T1", "ACC1", amountPaise, channel, "M1", mcc);
    }
}
