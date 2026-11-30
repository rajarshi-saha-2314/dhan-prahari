package com.dhanprahari.limits;

import static org.assertj.core.api.Assertions.assertThat;

import com.aerospike.client.IAerospikeClient;
import com.aerospike.client.Key;
import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.Reason;
import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.common.dto.AuthorizeRequest;
import com.dhanprahari.limits.counters.CounterStoreBusyException;
import com.dhanprahari.limits.rules.RuleEvaluator;
import com.dhanprahari.limits.rules.RuleEvaluator.Evaluation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * D2 proof: 200 concurrent ₹6,000 authorizations against a ₹10,000 daily limit on ONE account must yield
 * exactly one ALLOW. Uses a real Aerospike (never mock what you are proving) and the real Spring beans.
 * Repeated so a lucky interleaving cannot pass it.
 *
 * <p>Every other request must be a DAILY_LIMIT DENY, or a KEY_BUSY rejection from Aerospike's per-record
 * queue limit (rejected before applying, so never consumed). Whatever the mix, exactly ₹6,000 is counted.
 *
 * <p>This test proves atomicity, not latency, so it uses generous timeouts: 200 writes to one record are
 * serialised by Aerospike's record lock, and the production 100 ms budget is exceeded by the tail of that
 * queue. Latency under load is measured separately with k6 (Phase 2).
 */
@SpringBootTest(properties = {
        "limits.rules.seed-file=classpath:rules/concurrency-rules.json",
        "limits.aerospike.socket-timeout=2s",
        "limits.aerospike.total-timeout=5s"})
class ConcurrentLimitIT extends IntegrationTestSupport {

    private static final int REQUESTS = 200;
    private static final long SIX_THOUSAND_RUPEES = 600_000L;

    @Autowired
    private RuleEvaluator evaluator;
    @Autowired
    private IAerospikeClient client;

    @RepeatedTest(5)
    void exactlyOneOfTwoHundredConcurrentRequestsIsAllowed() throws Exception {
        String account = "CONC-" + UUID.randomUUID();
        CountDownLatch startGun = new CountDownLatch(1);
        List<Future<Evaluation>> results = new ArrayList<>();

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < REQUESTS; i++) {
                AuthorizeRequest request = new AuthorizeRequest(
                        "T-" + i, account, SIX_THOUSAND_RUPEES, Channel.UPI, "M1", "5411");
                results.add(pool.submit(() -> {
                    startGun.await(); // release all 200 at once to maximise contention
                    return evaluator.evaluate(request);
                }));
            }
            startGun.countDown();

            int allowed = 0;
            int denied = 0;
            int busy = 0;
            for (Future<Evaluation> result : results) {
                Evaluation evaluation;
                try {
                    evaluation = result.get();
                } catch (ExecutionException e) {
                    // Aerospike's per-record queue limit (transaction-pending-limit) may reject some requests
                    // before they are applied. That is the only acceptable failure, and it consumes nothing.
                    assertThat(e.getCause()).isInstanceOf(CounterStoreBusyException.class);
                    busy++;
                    continue;
                }
                if (evaluation.decision() == Decision.ALLOW) {
                    allowed++;
                } else {
                    assertThat(evaluation.reasons())
                            .containsExactly(new Reason(ReasonCode.DAILY_LIMIT_EXCEEDED, "daily-total"));
                    denied++;
                }
            }
            assertThat(allowed).isEqualTo(1);
            assertThat(allowed + denied + busy).isEqualTo(REQUESTS);
        }

        // Exactly one ₹6k consumed: total and UPI keys each hold 600,000 paise, one velocity entry.
        Map<String, Object> bins = client.get(null, new Key("limits", "acct_counters", account)).bins;
        List<Object> dayValues = new ArrayList<>(((Map<?, ?>) bins.get("day")).values());
        assertThat(dayValues).containsExactly(SIX_THOUSAND_RUPEES, SIX_THOUSAND_RUPEES);
        assertThat((List<?>) bins.get("mins")).hasSize(1);
    }
}
