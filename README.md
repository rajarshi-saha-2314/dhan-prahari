# DhanPrahari

Real-time transaction **limit and risk authorization** for a payments bank. Before a UPI / wallet / AePS /
bill payment proceeds, `POST /authorize` answers *"is this account allowed to do this right now?"* in
milliseconds. Everything else (history, analytics, compensation, alerts, AI) runs asynchronously over Kafka.

> Work in progress: see the [status table](#resume-claims--evidence) for what is built and proven.

## Architecture

```
                    sync (critical path)                         async (Kafka)
 payment ──► limit-engine ──► Aerospike: ONE atomic operate()   ──► txn.decisions ──► history / analytics
 system       POST /authorize   (read windows + check + increment)
   ▲                │
   │                └── decision in ms (ALLOW / DENY + reasons)
   │
   └── txn-simulator ──► txn.outcomes (SUCCESS/FAILED/REVERSED) ──► limit-engine compensation
                                                                   (idempotent: releases limit once)
```

**Key design decisions** (details in [`docs/`](docs/)):
- **One Aerospike `operate()` per authorize**: read all counters, decide once into a scratch bin, guarded
  writes, under the record lock. 200 concurrent ₹6k requests against ₹10k → exactly 1 allowed.
  [ADR 0002](docs/adr/0002-atomic-counters-single-operate.md), [data model](docs/data-modeling.md).
- **Sliding windows**: IST calendar day/month maps (total + per-channel keys) and velocity as an ordered list
  of epoch minutes, trimmed in the same call.
- **Fail closed**: Aerospike timeout or hot-key rejection → 503, nothing counted. No client retries on the
  counter write (not idempotent).
- **Async never blocks sync**: decisions are published fire-and-forget; Kafka being down cannot fail an
  authorization (bounded by `max.block.ms`).
- **Idempotent compensation**: FAILED / REVERSED outcomes release the limit exactly once (event-id claim with
  Aerospike CREATE_ONLY + 24 h TTL), even when Kafka redelivers.
- **In-process ML**: a LightGBM model exported to ONNX runs inside limit-engine (p99 0.16 ms per score). Its
  features come from the counters the same atomic `operate()` already read — zero extra I/O. It can only
  escalate ALLOW → FLAG (review), never block on its own. [Model card](docs/ml-model-card.md).
- **Real-time analytics**: a Kafka Streams app computes windowed TPS, flag rate, top merchants and per-bank failure
  rates into Redis; dashboard-api serves them and pushes them over SSE. A bank whose closed 1-minute windows
  exceed baseline × 3 (with minimum volume) for 2 windows in a row raises an alert with a stable incident id.
- **AI with guardrails** (Groq via Spring AI): plain English → schema-validated rule JSON (one retry with the errors
  fed back, otherwise rejected) → 24 h backtest → **human approval** publishes it. An incident copilot with
  read-only tools writes one grounded summary per incident. No LLM ever sits on the authorization path.
- **One public door**: api-gateway (Spring Cloud Gateway, reactive so SSE streams through) with JWT demo roles
  (VIEWER / ANALYST), per-user Redis rate limit on the AI routes, CORS, `X-Actor` set from the token (audit
  can't be spoofed) and deny-by-default — limit-engine's `/authorize` is never routed.
- **Hot-reloadable rules**: rules-service (JPA/Hibernate + Postgres, versions + audit, JSON-Schema validated)
  publishes to a **compacted** `limit.rules` topic; every engine replays it with its own consumer group and
  swaps its whole rule set atomically — no restart.

## Run it

Prerequisites: Java 21, Docker Desktop, GNU make (k6 for benchmarks).

```sh
make up-lite      # Kafka (KRaft), Aerospike, Cassandra, Redis, Postgres — waits until healthy
make test         # unit + Testcontainers integration tests + JaCoCo
java -jar limit-engine/target/limit-engine-0.1.0-SNAPSHOT.jar        # :8081
java -jar txn-simulator/target/txn-simulator-0.1.0-SNAPSHOT.jar      # :8086
curl -X POST localhost:8086/simulator/start -H 'Content-Type: application/json' -d '{"tps":50,"scenario":"BANK_OUTAGE"}'
```

## Resume claims → evidence

| # | Claim | Status | Proof |
|---|---|---|---|
| D1 | Millisecond authorization path | ✅ built; latency see D6 | `AuthorizeApiIT` |
| D2 | Aerospike atomic sliding-window counters | ✅ | `ConcurrentLimitIT`, `SlidingWindowTest`, `AerospikeCounterRepositoryIT` |
| D3 | In-process ONNX fraud scoring (LightGBM) | ✅ p99 0.164 ms per score | `OnnxScorerLatencyTest`, `FeatureParityTest`, `OnnxRiskAssessorTest`, [model card](docs/ml-model-card.md) |
| D4 | Async Kafka pipelines, idempotent compensation | ✅ | `CompensationIdempotencyIT`, `DecisionPublishIT` |
| D5 | Cassandra history | ✅ | `HistoryIngestIT` (duplicates, out-of-order, paging), statement API |
| D6 | k6 2,000+ TPS, p99 < 15 ms | ⚠️ partial: ~1,995 req/s sustained at ≤0.01% errors, p50 ~3 ms, but **p99 58–63 ms** (target not met on this laptop) | [`docs/benchmarks.md`](docs/benchmarks.md) |
| D7 | Kafka Streams + Redis real-time analytics | ✅ | `TopologyTest` (TopologyTestDriver), `DashboardApiIT`, `SseStreamTest` |
| D8 | Anomaly alerts | ✅ | `AnomalyDetectionTest`, `TopologyTest.bankOutageRaisesAnAlertOnlyForTheFailingBank` |
| D9 | Hot-reloadable rules (JPA/Hibernate) | ✅ | `RuleHotReloadIT`, `RulesApiIT`, `RuleValidationTest` |
| D10 | Spring AI + Groq rule drafting | ✅ (mocked-LLM tests; live run needs `GROQ_API_KEY`) | `RuleDraftValidatorTest`, `RuleDraftServiceTest`, [LLM design](docs/llm-design.md) |
| D11 | Backtesting drafted rules | ✅ | `BacktestServiceTest`, `BacktestServiceIT` |
| D12 | Tool-calling incident copilot | ✅ (mocked-LLM tests) | `IncidentDebouncerTest` (50 alerts → 1 call), `CopilotToolsReadOnlyTest` |
| D13 | React dashboard | ✅ built (React 19 + Vite + Recharts, SSE live view); Vercel deploy pending | `dashboard/`, CI `dashboard` job; gateway security: `ApiGatewayApplicationTest` |
| D14 | Docker | ✅ partial | `infra/`, `limit-engine/Dockerfile` |
