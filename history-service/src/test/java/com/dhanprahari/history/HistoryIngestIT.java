package com.dhanprahari.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dhanprahari.common.Channel;
import com.dhanprahari.common.Decision;
import com.dhanprahari.common.Reason;
import com.dhanprahari.common.ReasonCode;
import com.dhanprahari.common.events.DecisionEvent;
import com.dhanprahari.common.events.OutcomeEvent;
import com.dhanprahari.common.events.OutcomeEvent.Outcome;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.history.repository.TransactionHistoryRepository;
import com.dhanprahari.history.repository.TransactionHistoryRepository.AccountTxn;
import com.dhanprahari.history.repository.TransactionHistoryRepository.Page;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** D5 proof: Kafka → Cassandra ingest is idempotent and order-independent; statement API pages correctly. */
@SpringBootTest
@AutoConfigureMockMvc
class HistoryIngestIT extends HistoryTestSupport {

    private static final Instant DECIDED = Instant.parse("2026-11-15T06:00:00.123456Z"); // 11:30 IST

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private JsonMapper mapper;
    @Autowired
    private TransactionHistoryRepository repository;

    @Test
    void duplicateDecisionsAndOutcomesProduceOneCompleteRow() throws Exception {
        String account = "H-" + UUID.randomUUID();
        DecisionEvent decision = decision(account, "T1", DECIDED, "M-" + account);
        OutcomeEvent outcome = outcome(decision, Outcome.FAILED);
        send(Topics.DECISIONS, account, decision);
        send(Topics.DECISIONS, account, decision); // redelivery
        send(Topics.OUTCOMES, account, outcome);
        send(Topics.OUTCOMES, account, outcome);   // redelivery

        awaitOutcome(account, "FAILED");
        mockMvc.perform(get("/accounts/" + account + "/transactions").param("month", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].txnId").value("T1"))
                .andExpect(jsonPath("$.items[0].amountPaise").value(600000))
                .andExpect(jsonPath("$.items[0].decision").value("DENY"))
                .andExpect(jsonPath("$.items[0].reasons").value(org.hamcrest.Matchers.containsString("daily-upi")))
                .andExpect(jsonPath("$.items[0].outcome").value("FAILED"))
                .andExpect(jsonPath("$.items[0].bank").value("HDFC"))
                .andExpect(jsonPath("$.nextPageToken").doesNotExist());
        mockMvc.perform(get("/merchants/M-" + account + "/transactions").param("date", "2026-11-15"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].accountId").value(account))
                .andExpect(jsonPath("$.items[0].outcome").value("FAILED"));
    }

    @Test
    void outcomeArrivingBeforeItsDecisionStillYieldsACompleteRow() throws Exception {
        String account = "H-" + UUID.randomUUID();
        DecisionEvent decision = decision(account, "T2", DECIDED, "M-" + account);
        send(Topics.OUTCOMES, account, outcome(decision, Outcome.SUCCESS)); // different topic: may overtake
        send(Topics.DECISIONS, account, decision);

        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        AccountTxn row = null;
        while (System.nanoTime() < deadline) {
            List<AccountTxn> items = repository.findByAccount(account, YearMonth.of(2026, 11), 10, null).items();
            if (!items.isEmpty() && items.getFirst().decision() != null && items.getFirst().outcome() != null) {
                row = items.getFirst();
                break;
            }
            Thread.sleep(300);
        }
        assertThat(row).isNotNull();
        assertThat(row.outcome()).isEqualTo("SUCCESS");
        assertThat(row.amountPaise()).isEqualTo(600_000L);
    }

    @Test
    void statementPagesNewestFirstWithoutRepeats() {
        String account = "P-" + UUID.randomUUID();
        for (int i = 0; i < 25; i++) {
            repository.saveDecision(decision(account, "T" + i, DECIDED.plusSeconds(i), "M-" + account));
        }

        List<String> seen = new ArrayList<>();
        List<Integer> pageSizes = new ArrayList<>();
        String token = null;
        do {
            Page<AccountTxn> page = repository.findByAccount(account, YearMonth.of(2026, 11), 10, token);
            pageSizes.add(page.items().size());
            page.items().forEach(t -> seen.add(t.txnId()));
            token = page.nextPageToken();
        } while (token != null);

        assertThat(pageSizes).containsExactly(10, 10, 5);
        assertThat(new HashSet<>(seen)).hasSize(25);
        assertThat(seen.getFirst()).isEqualTo("T24"); // newest first (CLUSTERING ORDER BY ts DESC)
        assertThat(seen.getLast()).isEqualTo("T0");
    }

    private void awaitOutcome(String account, String expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (System.nanoTime() < deadline) {
            List<AccountTxn> items = repository.findByAccount(account, YearMonth.of(2026, 11), 10, null).items();
            if (!items.isEmpty() && expected.equals(items.getFirst().outcome())) {
                return;
            }
            Thread.sleep(300);
        }
    }

    private void send(String topic, String key, Object event) throws Exception {
        kafka.send(topic, key, mapper.writeValueAsString(event)).get();
    }

    /** Each test uses its own merchant so merchant-day partitions do not mix across tests. */
    private static DecisionEvent decision(String account, String txnId, Instant at, String merchant) {
        return new DecisionEvent(UUID.randomUUID().toString(), txnId, account, 600_000L, Channel.UPI, merchant, "5411",
                Decision.DENY, List.of(new Reason(ReasonCode.DAILY_LIMIT_EXCEEDED, "daily-upi")), null, at);
    }

    private static OutcomeEvent outcome(DecisionEvent d, Outcome outcome) {
        return new OutcomeEvent(UUID.randomUUID().toString(), d.txnId(), d.accountId(), d.amountPaise(), d.channel(),
                d.merchantId(), "HDFC", outcome, d.decidedAt(), d.decidedAt().plusSeconds(2));
    }
}
