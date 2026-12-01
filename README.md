# DhanPrahari

**Real-time transaction limit and risk authorization for a payments bank.** Before a UPI / wallet / AePS / bill
payment proceeds, `POST /authorize` answers *"is this account allowed to do this right now?"* in milliseconds,
atomically, under concurrency. Everything else — history, analytics, compensation, alerts, AI — runs
asynchronously over Kafka.

> **Decision path is synchronous; everything else is asynchronous.** No database other than Aerospike, no
> Kafka round trip and no LLM ever sits on the authorization path.

## Architecture

```
                        SYNCHRONOUS (critical path)
  payment system ──POST /authorize──► limit-engine ──ONE atomic operate()──► Aerospike
  (txn-simulator)         ▲            │  rules (hot-reloaded)                (sliding-window counters)
        │                 │            │  in-process ONNX fraud model (FLAG)
        │       ALLOW/DENY/FLAG ◄──────┘
        │                              │ fire-and-forget
        │                              ▼
        │                       Kafka: txn.decisions, txn.flags
        └──► Kafka: txn.outcomes ──────┤      ASYNCHRONOUS
                                       ├──► limit-engine compensation (FAILED/REVERSED → release limit, once)
                                       ├──► history-service ──► Cassandra (statements, merchant views)
                                       ├──► analytics-streams (Kafka Streams) ──► Redis + alerts
                                       │                                           │
   rules-service (JPA/Postgres) ──► limit.rules (compacted) ──► every limit-engine (hot reload)
                                       │                                           ▼
   ai-copilot-service (Groq) ◄── alerts ── read-only tools ──► incident.summaries ──► dashboard-api (SSE)
                                                                                       ▲
   React dashboard ──► api-gateway (JWT roles, rate limit, CORS; /authorize never exposed) ─┘
```

| Service | Port | Responsibility |
|---|---|---|
| limit-engine | 8081 (internal) | `POST /authorize`: rules + one atomic Aerospike operate + ONNX scoring; publishes decisions; idempotent compensation |
| rules-service | 8082 | Rule CRUD, immutable versions, audit (JPA/Hibernate + Postgres, Flyway); JSON-Schema validation; compacted `limit.rules` |
| history-service | 8083 | Kafka → Cassandra (idempotent upserts); paged statement + merchant APIs |
| dashboard-api | 8084 | Live metrics from Redis, SSE stream, alerts/incidents, ML review queue |
| ai-copilot-service | 8085 | Groq via Spring AI: plain-English rule drafting + backtest; tool-calling incident copilot |
| txn-simulator | 8086 | Zipf traffic, scenarios (NORMAL / SALARY_DAY_SPIKE / BANK_OUTAGE), payment outcomes incl. duplicates |
| analytics-streams | – | Kafka Streams: TPS, flag rate, top merchants, bank failure rates → Redis; anomaly alerts |
| api-gateway | 8080 (public) | The only public entry point (ngrok): routing incl. SSE, JWT demo roles, Redis rate limit, CORS |

Infra: Kafka 4.2.2 (KRaft), Aerospike CE 8.1, Cassandra 5.0, Redis 8.10, Postgres 18 — all Docker.

## Key design decisions (the interview version)

1. **One Aerospike `operate()` per authorization** — read every counter, decide once into a scratch bin, guarded
   writes, delete the scratch bin — all under the record lock, one network round trip. 200 concurrent ₹6k
   requests against a ₹10k limit → exactly 1 allowed, every time. ([ADR 0002](docs/adr/0002-atomic-counters-single-operate.md))
2. **Sliding windows as data layout**: IST calendar day/month maps with total + per-channel keys
   (`"20261130"`, `"20261130|UPI"`; lexicographic order lets one range-delete trim old days), velocity as an ordered
   list of epoch minutes (a range COUNT = "transactions in the last N minutes"). ([data model](docs/data-modeling.md))
3. **Fail closed, and know which failures are retry-safe**: Aerospike timeout (may be in doubt) and hot-key
   `KEY_BUSY` (never applied) both → 503 with nothing counted; the client never retries the non-idempotent write.
4. **Idempotent compensation**: FAILED/REVERSED outcomes claim their event id with an Aerospike CREATE_ONLY write
   (TTL 24 h) *before* releasing, so Kafka redelivery releases exactly once; releases only touch windows that still exist.
5. **Idempotency by data model in Cassandra**: every write is a primary-key upsert; decision and outcome fill
   different columns, so duplicates and out-of-order arrival are harmless. Partitions are bounded
   (`(account_id, yyyymm)`, `(merchant_id, yyyymmdd)`).
6. **Hot-reloadable rules**: rules-service publishes after commit to a **compacted** topic; each engine replays
   it with its own consumer group and swaps the whole rule set atomically. Invalid rules are rejected; the old set stays.
7. **In-process ML**: LightGBM → ONNX inside limit-engine (p99 0.164 ms/score). Features come from the counters the
   same operate already read; Java/Python feature parity is tested. The model only escalates ALLOW → FLAG.
   ([model card](docs/ml-model-card.md))
8. **Streaming analytics with final-window alerts**: Kafka Streams windows; alerts only on *closed* windows
   (suppress + grace) with minimum volume and N consecutive breaches, and a stable incident id.
9. **AI with guardrails**: LLM output must pass the same JSON Schema as the API (one retry with the errors fed back,
   else rejected); backtest on the last 24 h before a **human** approves; copilot tools are GET-only; one LLM call
   per incident (Redis `SET NX`). No LLM on the hot path. ([LLM design](docs/llm-design.md))

## Run it

Prerequisites: Java 21, Docker Desktop (≥ 7.5 GB for the VM), GNU make, Node 24 (dashboard), uv (model training only).

```sh
cp .env.example .env          # optional: GROQ_API_KEY=... for the AI features (never committed)
make up-all                   # builds every service, starts infra + all 8 services (~2-3 min, ~4.7 GiB)
cd dashboard && npm ci && npm run dev    # http://localhost:5173  (log in as ANALYST / analyst-demo)
make down                     # stop (data kept); make clean wipes volumes
```

Other targets: `make test` (all unit + Testcontainers ITs + JaCoCo), `make up-lite` (infra only),
`make train-model` (retrain + export ONNX), `make bench-up` + `make load-test RUN=x` (k6 benchmark).

### Public demo: Vercel + ngrok
The dashboard is a static build on **Vercel**; the backend stays on the laptop and **only api-gateway** is exposed
through **one ngrok tunnel** (free static domain). Live only while the laptop runs `make up-all` + `make tunnel`.

1. `.env`: `NGROK_AUTHTOKEN`, `NGROK_DOMAIN`, and — because this repo is public — your own `GATEWAY_JWT_SECRET`
   (32+ chars) and `DEMO_ANALYST_PASSWORD`; add the Vercel URL to `GATEWAY_CORS_ORIGINS`.
2. `make up-all && make tunnel` → `https://$NGROK_DOMAIN/actuator/health` returns `UP` (inspector: http://localhost:4040).
3. Vercel → *Add New Project* → import this repo → **Root Directory `dashboard`** (Vite is auto-detected) →
   env var `VITE_API_BASE_URL=https://<NGROK_DOMAIN>` → Deploy. Pushes to `main` redeploy automatically.

The dashboard sends `ngrok-skip-browser-warning` on every request (ngrok's free plan otherwise serves an HTML
interstitial) and reads SSE with `fetch` + a stream reader, because `EventSource` cannot send that header or the JWT.

### Demo script (≈ 5 minutes, all from the dashboard)
1. **Simulator → NORMAL** at 50 TPS. *Live* shows TPS, decisions, bank health, top merchants (SSE, every 2 s).
2. **Simulator → BANK_OUTAGE.** HDFC's failure rate jumps to ~60%; after two closed 1-minute windows an
   **anomaly alert** appears on *Alerts* (and, with a Groq key, an **AI incident summary** with the tools it called).
3. **Review queue**: transactions the ONNX model FLAGGED, with reasons; label them FRAUD / LEGIT.
4. **Rules & AI**: type *"Limit AePS withdrawals to Rs 5,000 per day"* → validated rule JSON + 24 h backtest →
   **Approve** → the rule is live in every engine within seconds (no restart).
5. **Account lookup**: `ACC1` statement from Cassandra, newest first, paged.

## Resume claims → evidence

| # | Claim | Status | Proof |
|---|---|---|---|
| D1 | Millisecond authorization path | ✅ p50 2.6–3.3 ms at ~2,000 req/s (k6, laptop) | `AuthorizeApiIT`, [benchmarks](docs/benchmarks.md) |
| D2 | Aerospike atomic sliding-window counters | ✅ | `ConcurrentLimitIT`, `SlidingWindowTest`, `AerospikeCounterRepositoryIT` |
| D3 | In-process ONNX fraud scoring (LightGBM) | ✅ p99 0.164 ms per score | `OnnxScorerLatencyTest`, `FeatureParityTest`, `OnnxRiskAssessorTest`, [model card](docs/ml-model-card.md) |
| D4 | Async Kafka pipelines, idempotent compensation | ✅ | `CompensationIdempotencyIT`, `DecisionPublishIT` |
| D5 | Cassandra history | ✅ | `HistoryIngestIT` (duplicates, out-of-order, paging) |
| D6 | k6 2,000+ TPS, p99 < 15 ms | ⚠️ **partial**: ~1,995 req/s at ≤ 0.01% errors, but **p99 58–63 ms** on a laptop — latency target **not met** | [`docs/benchmarks.md`](docs/benchmarks.md) |
| D7 | Kafka Streams + Redis real-time analytics | ✅ | `TopologyTest`, `DashboardApiIT`, `SseStreamTest` |
| D8 | Anomaly alerts | ✅ | `AnomalyDetectionTest`, `TopologyTest` (bank outage) |
| D9 | Hot-reloadable rules (JPA/Hibernate) | ✅ | `RuleHotReloadIT`, `RulesApiIT`, `RuleValidationTest` |
| D10 | Spring AI + Groq rule drafting | ✅ (mocked-LLM tests; live needs `GROQ_API_KEY`) | `RuleDraftValidatorTest`, `RuleDraftServiceTest` |
| D11 | Backtesting drafted rules | ✅ | `BacktestServiceTest`, `BacktestServiceIT` |
| D12 | Tool-calling incident copilot | ✅ (mocked-LLM tests) | `IncidentDebouncerTest` (50 alerts → 1 call), `CopilotToolsReadOnlyTest` |
| D13 | React dashboard | ✅ deployed on Vercel (backend via ngrok, live while the laptop runs the stack) | `dashboard/`, CI `dashboard` job, `ApiGatewayApplicationTest` |
| D14 | Docker, one-command startup | ✅ | `make up-all` (13 containers) |

## Honest limitations
- **p99 latency target not met** on the dev laptop (see benchmarks: host contention, Docker Desktop port proxy);
  the benchmark predates the Kafka publisher and ML model, so model ON/OFF numbers are still to be recorded.
- ML metrics are on **synthetic** data. Anomaly baseline is a fixed 2%, detector streak state is in memory.
- Rule publishing is a dual write (DB then Kafka); the production fix is a transactional outbox.
- Demo auth (gateway-issued JWTs) stands in for a real identity provider.

## Repository map
`limit-engine/` hot path · `rules-service/` · `history-service/` · `analytics-streams/` · `dashboard-api/` ·
`ai-copilot-service/` · `txn-simulator/` · `api-gateway/` · `common-lib/` events & DTOs · `risk-model/` Python
training · `dashboard/` React · `contracts/` rule schema + ML features · `infra/` compose, Aerospike, topics ·
`load-tests/` k6 · `docs/` ADRs, data model, benchmarks, model card, LLM design.
