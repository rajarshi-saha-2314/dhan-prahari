package com.dhanprahari.limits.ml;

import static org.assertj.core.api.Assertions.assertThat;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Reason;
import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.counters.CounterRepository.CounterResult;
import com.dhanprahari.limits.ml.RiskAssessor.Risk;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The real model + reason mapping on three reference transactions (same scores as Python: see train.py). */
class OnnxRiskAssessorTest {

    private static OnnxRiskAssessor assessor;

    @BeforeAll
    static void load() throws Exception {
        assessor = ModelFixture.assessor();
    }

    @Test
    void everydayGroceryPaymentIsNotFlagged() {
        Risk risk = assess(30_000L, Channel.UPI, "5411", 0, 100_000L, "2026-11-30T08:30:00Z"); // ₹300, 14:00 IST

        assertThat(risk.flag()).isFalse();
        assertThat(risk.score()).isLessThan(0.05);
        assertThat(risk.reasons()).isEmpty();
    }

    @Test
    void cardTestingBurstIsFlaggedForVelocityAndHour() {
        Risk risk = assess(2_000L, Channel.UPI, "5411", 10, 30_000L, "2026-11-29T21:30:00Z"); // ₹20, 10 in 10 min, 03:00

        assertThat(risk.flag()).isTrue();
        assertThat(risk.score()).isGreaterThan(0.9);
        assertThat(risk.reasons()).extracting(Reason::code)
                .containsExactly(ReasonCode.RISK_HIGH_VELOCITY, ReasonCode.RISK_ODD_HOUR);
        assertThat(risk.reasons()).extracting(Reason::ruleId).containsOnly("risk-model-v1");
    }

    @Test
    void accountTakeoverPatternIsFlaggedForAmountMerchantAndHour() {
        Risk risk = assess(8_000_000L, Channel.WALLET, "6051", 0, 0L, "2026-11-29T20:30:00Z"); // ₹80k, quasi-cash, 02:00

        assertThat(risk.flag()).isTrue();
        assertThat(risk.reasons()).extracting(Reason::code).containsExactly(
                ReasonCode.RISK_UNUSUAL_AMOUNT, ReasonCode.RISK_HIGH_RISK_MERCHANT, ReasonCode.RISK_ODD_HOUR);
    }

    private static Risk assess(long paise, Channel channel, String mcc, long velocity, long dailySpent, String at) {
        AuthorizeRequest request = new AuthorizeRequest("T1", "A1", paise, channel, "M1", mcc);
        CounterResult counters = new CounterResult(true, Map.of(
                OnnxRiskAssessor.VELOCITY_10M, velocity, OnnxRiskAssessor.DAILY_SPENT, dailySpent));
        return assessor.assess(request, counters, Instant.parse(at)).orElseThrow();
    }
}
