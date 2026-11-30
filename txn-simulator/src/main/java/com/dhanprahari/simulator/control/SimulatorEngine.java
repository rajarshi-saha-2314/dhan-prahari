package com.dhanprahari.simulator.control;

import com.dhanprahari.common.Decision;
import com.dhanprahari.common.dto.AuthorizeResponse;
import com.dhanprahari.common.events.OutcomeEvent;
import com.dhanprahari.common.events.OutcomeEvent.Outcome;
import com.dhanprahari.common.events.Topics;
import com.dhanprahari.simulator.generator.TransactionFactory;
import com.dhanprahari.simulator.generator.TransactionFactory.SimulatedTxn;
import com.dhanprahari.simulator.outcome.OutcomePolicy;
import com.dhanprahari.simulator.scenario.Scenario;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.random.RandomGenerator;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Drives load: every 100 ms it launches TPS/10 transactions on virtual threads. Each one calls /authorize;
 * allowed transactions then get a payment outcome on {@code txn.outcomes}. With {@code duplicateRate > 0} some
 * outcomes are sent twice with the same eventId, to exercise the consumers' idempotency.
 */
public class SimulatorEngine implements AutoCloseable {

    private final TransactionFactory factory;
    private final OutcomePolicy outcomePolicy;
    private final RestClient limitEngine;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper mapper;
    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final Stats stats = new Stats();

    private volatile Settings settings;
    private ScheduledFuture<?> tick;
    private double carry; // fractional transactions carried between ticks (only touched by the ticker thread)

    public SimulatorEngine(TransactionFactory factory, OutcomePolicy outcomePolicy, RestClient limitEngine,
                           KafkaTemplate<String, String> kafka, JsonMapper mapper) {
        this.factory = factory;
        this.outcomePolicy = outcomePolicy;
        this.limitEngine = limitEngine;
        this.kafka = kafka;
        this.mapper = mapper;
    }

    public synchronized void start(Settings newSettings) {
        stop();
        settings = newSettings;
        double perTick = newSettings.tps() * newSettings.scenario().tpsMultiplier() / 10.0;
        tick = ticker.scheduleAtFixedRate(() -> fire(perTick), 0, 100, TimeUnit.MILLISECONDS);
    }

    public synchronized void stop() {
        if (tick != null) {
            tick.cancel(false);
            tick = null;
        }
        settings = null;
    }

    public Status status() {
        return new Status(settings != null, settings, stats.snapshot());
    }

    private void fire(double perTick) {
        carry += perTick;
        int n = (int) carry;
        carry -= n;
        for (int i = 0; i < n; i++) {
            workers.submit(this::oneTransaction);
        }
    }

    private void oneTransaction() {
        Settings current = settings;
        if (current == null) {
            return;
        }
        RandomGenerator random = ThreadLocalRandom.current();
        SimulatedTxn txn = factory.next(current.scenario(), random);
        AuthorizeResponse response;
        try {
            response = limitEngine.post().uri("/authorize").contentType(MediaType.APPLICATION_JSON)
                    .body(txn.request()).retrieve().body(AuthorizeResponse.class);
        } catch (RestClientException e) {
            stats.errors.increment();
            return;
        }
        stats.record(response.decision());
        if (response.decision() != Decision.DENY) {
            emitOutcome(txn, response, current, random);
        }
    }

    private void emitOutcome(SimulatedTxn txn, AuthorizeResponse response, Settings current, RandomGenerator random) {
        Outcome outcome = outcomePolicy.decide(txn.bank(), current.scenario(), random);
        OutcomeEvent event = new OutcomeEvent(UUID.randomUUID().toString(), txn.request().txnId(),
                txn.request().accountId(), txn.request().amountPaise(), txn.request().channel(),
                txn.request().merchantId(), txn.bank(), outcome, response.decidedAt().toInstant(), Instant.now());
        String json = mapper.writeValueAsString(event);
        kafka.send(Topics.OUTCOMES, event.accountId(), json);
        stats.record(outcome);
        if (random.nextDouble() < current.duplicateRate()) {
            kafka.send(Topics.OUTCOMES, event.accountId(), json); // same eventId: an at-least-once redelivery
            stats.duplicates.increment();
        }
    }

    @Override
    public void close() {
        stop();
        ticker.shutdownNow();
        workers.shutdownNow();
    }

    public record Settings(int tps, Scenario scenario, double duplicateRate) {
    }

    public record Status(boolean running, Settings settings, StatsSnapshot stats) {
    }

    public record StatsSnapshot(long allowed, long denied, long flagged, long errors, long success, long failed,
                                long reversed, long duplicates) {
    }

    private static final class Stats {
        final LongAdder allowed = new LongAdder();
        final LongAdder denied = new LongAdder();
        final LongAdder flagged = new LongAdder();
        final LongAdder errors = new LongAdder();
        final LongAdder success = new LongAdder();
        final LongAdder failed = new LongAdder();
        final LongAdder reversed = new LongAdder();
        final LongAdder duplicates = new LongAdder();

        void record(Decision decision) {
            switch (decision) {
                case ALLOW -> allowed.increment();
                case DENY -> denied.increment();
                case FLAG -> flagged.increment();
            }
        }

        void record(Outcome outcome) {
            switch (outcome) {
                case SUCCESS -> success.increment();
                case FAILED -> failed.increment();
                case REVERSED -> reversed.increment();
            }
        }

        StatsSnapshot snapshot() {
            return new StatsSnapshot(allowed.sum(), denied.sum(), flagged.sum(), errors.sum(), success.sum(),
                    failed.sum(), reversed.sum(), duplicates.sum());
        }
    }
}
