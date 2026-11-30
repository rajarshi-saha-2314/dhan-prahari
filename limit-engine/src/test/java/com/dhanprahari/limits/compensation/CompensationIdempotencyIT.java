package com.dhanprahari.limits.compensation;

import static org.assertj.core.api.Assertions.assertThat;

import com.aerospike.client.IAerospikeClient;
import com.aerospike.client.Key;
import com.aerospike.client.Record;
import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.common.events.OutcomeEvent;
import com.dhanprahari.common.events.OutcomeEvent.Outcome;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.limits.IntegrationTestSupport;
import com.dhanprahari.limits.rules.RuleEvaluator;
import com.dhanprahari.limits.rules.RuleEvaluator.Evaluation;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * D4 proof: the SAME FAILED outcome delivered 5 times (Kafka at-least-once) releases the limit exactly once.
 * Real Kafka + real Aerospike + the real listener.
 */
@SpringBootTest(properties = "limits.rules.seed-file=classpath:rules/concurrency-rules.json")
class CompensationIdempotencyIT extends IntegrationTestSupport {

    @Autowired
    private RuleEvaluator evaluator;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private JsonMapper mapper;
    @Autowired
    private IAerospikeClient client;

    @Test
    void sameFailedOutcomeFiveTimesReleasesExactlyOnce() throws Exception {
        String account = "COMP-" + UUID.randomUUID();
        Evaluation big = evaluator.evaluate(new AuthorizeRequest("T-big", account, 600_000L, Channel.UPI, "M1", "5411"));
        Evaluation small = evaluator.evaluate(new AuthorizeRequest("T-small", account, 1L, Channel.UPI, "M1", "5411"));
        assertThat(big.decision()).isEqualTo(Decision.ALLOW);
        assertThat(small.decision()).isEqualTo(Decision.ALLOW);
        assertThat(dayTotal(account)).isEqualTo(600_001L);

        OutcomeEvent failedBig = failed(account, "T-big", 600_000L, big.decidedAt());
        for (int i = 0; i < 5; i++) {
            send(failedBig); // same eventId every time
        }
        // A later, distinct event on the SAME key (same partition, so consumed after all 5 duplicates).
        send(failed(account, "T-small", 1L, small.decidedAt()));

        // Released once: 600,001 - 600,000 - 1 = 0. Five releases would have gone deeply negative.
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (dayTotal(account) != 0L && System.nanoTime() < deadline) {
            Thread.sleep(200);
        }
        assertThat(dayTotal(account)).isZero();
        assertThat(dayKeysSum(account, "|UPI")).isZero(); // the per-channel key was released once too
    }

    @Test
    void successOutcomeReleasesNothing() throws Exception {
        String account = "COMP-" + UUID.randomUUID();
        Evaluation txn = evaluator.evaluate(new AuthorizeRequest("T-ok", account, 500L, Channel.UPI, "M1", "5411"));
        OutcomeEvent success = new OutcomeEvent(UUID.randomUUID().toString(), "T-ok", account, 500L, Channel.UPI,
                "M1", "SBI", Outcome.SUCCESS, txn.decidedAt(), Instant.now());
        send(success);
        // Sentinel on the same partition proves the SUCCESS event has been consumed.
        Evaluation sentinel = evaluator.evaluate(new AuthorizeRequest("T-s", account, 1L, Channel.UPI, "M1", "5411"));
        send(failed(account, "T-s", 1L, sentinel.decidedAt()));

        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (dayTotal(account) != 500L && System.nanoTime() < deadline) {
            Thread.sleep(200);
        }
        assertThat(dayTotal(account)).isEqualTo(500L);
    }

    private OutcomeEvent failed(String account, String txnId, long amount, Instant decidedAt) {
        return new OutcomeEvent(UUID.randomUUID().toString(), txnId, account, amount, Channel.UPI, "M1", "HDFC",
                Outcome.FAILED, decidedAt, Instant.now());
    }

    private void send(OutcomeEvent event) throws Exception {
        kafka.send(Topics.OUTCOMES, event.accountId(), mapper.writeValueAsString(event)).get();
    }

    private Map<?, ?> dayMap(String account) {
        Record record = client.get(null, new Key("limits", "acct_counters", account));
        return record.getMap("day");
    }

    /** Sum of the account-wide day keys (those without a "|channel" suffix). */
    private long dayTotal(String account) {
        return dayMap(account).entrySet().stream()
                .filter(e -> !e.getKey().toString().contains("|"))
                .mapToLong(e -> (Long) e.getValue())
                .sum();
    }

    private long dayKeysSum(String account, String suffix) {
        return dayMap(account).entrySet().stream()
                .filter(e -> e.getKey().toString().endsWith(suffix))
                .mapToLong(e -> (Long) e.getValue())
                .sum();
    }
}
