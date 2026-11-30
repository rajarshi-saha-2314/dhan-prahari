package com.dhanprahari.limits.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.Reason;
import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.limits.IntegrationTestSupport;
import com.dhanprahari.limits.rules.RuleEvaluator;
import com.dhanprahari.limits.rules.RuleEvaluator.Evaluation;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * D9 proof: publishing a rule to limit.rules changes the running engine's decisions within seconds, with no
 * restart; a tombstone removes it again. Uses its own rule on the BILL channel because every test context
 * replays the same topic, so changes to shared seed rules would leak into other tests.
 */
@SpringBootTest
class RuleHotReloadIT extends IntegrationTestSupport {

    private static final String RULE_ID = "hot-reload-bill";

    @Autowired
    private RuleEvaluator evaluator;
    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Test
    void publishedRuleTakesEffectWithoutRestartAndATombstoneRemovesIt() throws Exception {
        assertThat(billPayment().decision()).isEqualTo(Decision.ALLOW); // ₹600 BILL: no BILL rule yet

        kafka.send(Topics.RULES, RULE_ID, """
                {"ruleId":"hot-reload-bill","type":"AMOUNT_PER_DAY","channel":"BILL","limitPaise":50000}
                """).get();
        Evaluation denied = awaitEvaluation(e -> e.decision() == Decision.DENY);
        assertThat(denied.reasons()).containsExactly(new Reason(ReasonCode.DAILY_LIMIT_EXCEEDED, RULE_ID));

        kafka.send(Topics.RULES, RULE_ID, null).get(); // tombstone
        assertThat(awaitEvaluation(e -> e.decision() == Decision.ALLOW).decision()).isEqualTo(Decision.ALLOW);
    }

    @Test
    void invalidRuleIsRejectedAndThePreviousRulesStayActive() throws Exception {
        kafka.send(Topics.RULES, "velocity-10m",
                "{\"ruleId\":\"velocity-10m\",\"type\":\"VELOCITY\",\"maxCount\":5,\"windowMinutes\":999}").get();
        Thread.sleep(2_000); // give the listener time to (reject) it

        String account = "HOT-" + UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            evaluator.evaluate(new AuthorizeRequest("T" + i, account, 100L, Channel.UPI, "M1", "5411"));
        }
        // The previous velocity rule (5 per 10 min) still applies to the 6th payment.
        assertThat(evaluator.evaluate(new AuthorizeRequest("T6", account, 100L, Channel.UPI, "M1", "5411")).reasons())
                .contains(new Reason(ReasonCode.VELOCITY_LIMIT_EXCEEDED, "velocity-10m"));
    }

    /** Re-evaluates a fresh ₹600 BILL payment (new account each time, so only the rules change) until it matches. */
    private Evaluation awaitEvaluation(Predicate<Evaluation> condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        Evaluation evaluation = billPayment();
        while (!condition.test(evaluation) && System.nanoTime() < deadline) {
            Thread.sleep(200);
            evaluation = billPayment();
        }
        return evaluation;
    }

    private Evaluation billPayment() {
        return evaluator.evaluate(new AuthorizeRequest("T-" + UUID.randomUUID(), "HOT-" + UUID.randomUUID(),
                60_000L, Channel.BILL, "M1", "5411"));
    }
}
