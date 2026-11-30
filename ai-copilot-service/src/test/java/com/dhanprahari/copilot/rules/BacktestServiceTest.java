package com.dhanprahari.copilot.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.copilot.rules.BacktestService.BacktestResult;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The replay engine mirrors limit-engine semantics on known histories. */
class BacktestServiceTest {

    private static final Instant T0 = Instant.parse("2026-11-30T04:30:00Z"); // 10:00 IST
    private final BacktestService backtest = new BacktestService(ZoneId.of("Asia/Kolkata"));
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void dailyAmountRuleDeniesOnlyThePaymentsThatWouldOverflowAndDeniedOnesConsumeNothing() {
        BacktestResult r = run("{\"ruleId\":\"d\",\"type\":\"AMOUNT_PER_DAY\",\"limitPaise\":1000}", List.of(
                txn("T1", "A", 600, Channel.UPI, 0), txn("T2", "A", 600, Channel.UPI, 60),   // T2 overflows
                txn("T3", "A", 400, Channel.UPI, 120),                                       // still fits (T2 consumed nothing)
                txn("T4", "B", 900, Channel.UPI, 180)));
        assertThat(r.evaluated()).isEqualTo(4);
        assertThat(r.wouldDeny()).isEqualTo(1);
        assertThat(r.sampleTxnIds()).containsExactly("T2");
        assertThat(r.accountsAffected()).isEqualTo(1);
        assertThat(r.wouldDenyByHourIst()).containsEntry(10, 1);
    }

    @Test
    void channelScopedRuleIgnoresOtherChannels() {
        BacktestResult r = run("{\"ruleId\":\"d\",\"type\":\"AMOUNT_PER_DAY\",\"channel\":\"AEPS\",\"limitPaise\":500}",
                List.of(txn("T1", "A", 900, Channel.UPI, 0), txn("T2", "A", 600, Channel.AEPS, 10)));
        assertThat(r.sampleTxnIds()).containsExactly("T2");
    }

    @Test
    void velocityRuleUsesASlidingMinuteWindow() {
        BacktestResult r = run("{\"ruleId\":\"v\",\"type\":\"VELOCITY\",\"maxCount\":2,\"windowMinutes\":10}", List.of(
                txn("T1", "A", 1, Channel.UPI, 0), txn("T2", "A", 1, Channel.UPI, 60),
                txn("T3", "A", 1, Channel.UPI, 120),        // 3rd in 10 min → deny
                txn("T4", "A", 1, Channel.UPI, 600)));      // T1 slid out → allowed
        assertThat(r.sampleTxnIds()).containsExactly("T3");
    }

    @Test
    void merchantCategoryRuleAndAlreadyDeniedPaymentsAreSkipped() {
        DecisionEvent alreadyDenied = new DecisionEvent("e", "T9", "A", 1, Channel.UPI, "M", "7995", Decision.DENY,
                List.of(), null, T0);
        BacktestResult r = run("{\"ruleId\":\"m\",\"type\":\"MERCHANT_CATEGORY\",\"blockedCategories\":[\"6051\"]}",
                List.of(txn("T1", "A", 1, Channel.UPI, 0, "6051"), txn("T2", "A", 1, Channel.UPI, 1, "5411"), alreadyDenied));
        assertThat(r.evaluated()).isEqualTo(2);
        assertThat(r.sampleTxnIds()).containsExactly("T1");
    }

    private BacktestResult run(String rule, List<DecisionEvent> history) {
        return backtest.run(mapper.readTree(rule), history);
    }

    private static DecisionEvent txn(String id, String account, long paise, Channel channel, int offsetSeconds) {
        return txn(id, account, paise, channel, offsetSeconds, "5411");
    }

    private static DecisionEvent txn(String id, String account, long paise, Channel channel, int offsetSeconds,
                                     String mcc) {
        return new DecisionEvent("e-" + id, id, account, paise, channel, "M1", mcc, Decision.ALLOW, List.of(), null,
                T0.plusSeconds(offsetSeconds));
    }
}
