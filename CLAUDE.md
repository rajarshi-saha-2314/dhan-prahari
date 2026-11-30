# DhanPrahari — Project Brief for Claude Code

> Put this file at the root of the `dhan-prahari` repository. Claude Code reads it at the start of every session.
> It is the single source of truth for scope, rules, structure and build order.

---

## 0. NON-NEGOTIABLE WORKING RULES (read first, follow always)

### 0.1 Ask before important decisions
STOP and ask me (Rajarshi) — present 2–3 options with trade-offs and your recommendation, then WAIT for my answer — before:
- Choosing or changing any framework, library, image, or version
- Adding any dependency not already listed in this file
- Finalising any schema: Postgres (Flyway), Cassandra tables, Aerospike namespaces/sets/bins, Kafka topics (names, partitions, keys, retention/compaction), event formats
- Finalising any REST API contract
- Any design choice affecting decision correctness: counter/window semantics, atomicity strategy, idempotency/dedupe, compensation, rule evaluation order, ML threshold
- Anything on the authorization hot path that adds latency (new I/O, new libraries, logging in the hot loop)
- Any LLM prompt design, tool list, or guardrail for the AI features
- Deviating from the structure, phase order, or scope in this file
- Deleting or renaming files/modules, or large refactors (> ~5 files)
- Anything touching secrets, public exposure (ngrok, gateway routes), Vercel config
- Moving to the next phase (always stop at the phase checkpoint — see §8)

Small, obviously-local choices (variable names, private helpers, test fixture values) need no approval. When unsure: ask.

### 0.2 Never commit or push without explicit approval
- NEVER run `git commit`, `git push`, `git merge`, `git rebase`, `git reset --hard`, `git tag`, or create/delete branches without my explicit "yes" for that specific action.
- Before asking to commit: (1) run build + relevant tests and report results, (2) show `git status` and a short diff summary, (3) propose a Conventional Commit message. Then wait.
- NEVER force-push or rewrite pushed history.
- NEVER commit `.env`, the Groq API key, ngrok authtoken, or any secret. Only `.env.example` is committed.
- Small, logical commits — not one giant commit per phase.

### 0.3 Benchmark integrity (important — these numbers go on my resume)
- My resume target is **2,000+ TPS with p99 < 15 ms** on `/authorize`, measured with k6.
- Report measured numbers exactly as measured. NEVER round favourably, cherry-pick runs, or tweak the test to make numbers look better.
- Record every benchmark run in `docs/benchmarks.md`: date, hardware, profile, JVM flags, k6 script, TPS, p50/p95/p99, error rate, model on/off.
- If the target isn't met, tell me plainly and propose fixes. If it still isn't met, I'll change my resume — not the data.

### 0.4 AI/LLM safety rules
- NO LLM call ever sits on the authorization path. The only ML on the hot path is the in-process ONNX model.
- LLM tools are READ-ONLY. The LLM never publishes rules or takes actions — a human approves.
- LLM output that becomes a rule must pass JSON-Schema validation; invalid output is rejected, never "fixed silently".
- Tests NEVER call the real Groq API — use a mocked `ChatModel`. Never log the API key.

### 0.5 General engineering rules
- Money is ALWAYS `long` paise. Never `double`/`float`.
- Tests are required for every feature before proposing a commit (JUnit 5 + Mockito unit; Testcontainers integration).
- Each service owns its own storage; no cross-service DB access.
- Clarity over cleverness — I'll explain this code in interviews. Comment the "why" of non-obvious decisions (atomicity, windows, dedupe, partitioning keys).
- After each meaningful step: 3–5 line summary (what was built, how to verify, what's next).
- If a command fails twice, stop and explain.

### 0.6 Decisions carried over from my PaisaMitra project (reuse unless incompatible — tell me if so)
- **Spring Boot 4.1.x** (4.1.3 at time of writing) + matching Spring Cloud 2025.1.x; Java 21. Re-verify latest patch versions in Phase 0.
- **No Lombok.** Java records for DTOs/events; explicit getters/constructors in entities; `LoggerFactory` for logging.
- **Maven Wrapper** (`mvnw` / `mvnw.cmd`) + **Makefile** (I have `make` via Chocolatey). Makefile recipes must be cross-platform: only `docker compose` and the wrapper, no bash-only syntax; detect `mvnw.cmd` on Windows.
- I develop on **Windows** with **Docker Desktop (WSL 2 backend)**.
- Error format: **RFC 7807 `ProblemDetail`** across all services.
- Internal-only routes are never exposed through the gateway.

---

## 1. What DhanPrahari is

A payments bank processes a constant, spiky stream of UPI/wallet/AePS/bill transactions. Before any transaction proceeds, it must answer — within milliseconds — **"is this account allowed to do this right now?"** It also needs live operational visibility and queryable history.

| Real-world problem | Solution |
|---|---|
| Limit check is on the payment's critical path | Synchronous `/authorize` on **Aerospike** with atomic `operate()` (read+check+increment in one round trip) |
| Concurrent txns on one account breach a limit | Atomic check-and-increment (generation check / single operate) — exactly one wins |
| Daily / monthly / rolling "5 in 10 min" limits | **Sliding-window counters**: per-minute buckets in Aerospike map bins with TTL |
| Payment fails after the limit was consumed | **Compensation**: FAILED/REVERSED outcome events via Kafka release the limit |
| Kafka is at-least-once → duplicate events | **Idempotent consumers**: event-ID dedupe records (Aerospike, TTL) + idempotent Cassandra upserts |
| Novel fraud patterns static rules miss | **In-process ONNX** LightGBM risk score → FLAG with reason codes (<1 ms) |
| Salary-day / festival spikes | Kafka buffers bursts; consumers scale by partition; lag monitored |
| "Show my last 6 months" at scale | **Cassandra** partitioned by `(account_id, yyyymm)` |
| Ops needs live health ("is Bank X failing?") | **Kafka Streams** windowed aggregates → **Redis** → live dashboard; **anomaly alerts** |
| Risk team changes rules without redeploys | **rules-service** (JPA/Hibernate + Postgres) → compacted Kafka topic → engine **hot-reloads** |
| Analysts can't write JSON rules; bad rules hurt customers | **Groq + Spring AI** plain-English → validated rule JSON → **backtest** on history → human approves |
| 2am alert triage is slow | **Tool-calling incident copilot** writes a grounded incident summary (read-only tools) |

**Key design principle:** decision path is **synchronous**; everything else (history, analytics, compensation, alerts, AI) is **asynchronous over Kafka**.

### 1.1 Resume claims this project MUST fully back (traceability)
Do not mark the project complete until every row is ✅.

| # | Resume claim | Where / Phase | Proof |
|---|---|---|---|
| D1 | Millisecond authorization path | limit-engine, P1 | k6 results, `docs/benchmarks.md` |
| D2 | NoSQL: **Aerospike atomic sliding-window counters** | limit-engine, P1 | `ConcurrentLimitIT`, `SlidingWindowTest` |
| D3 | **In-process ONNX fraud scoring** (**LightGBM**) | risk-model + limit-engine, P6 | `OnnxScorerLatencyTest`, `FeatureParityTest`, model card |
| D4 | **Async Kafka pipelines** for **idempotent compensation** | limit-engine + simulator, P3 | `CompensationIdempotencyIT` |
| D5 | **Cassandra** history | history-service, P4 | `HistoryIngestIT`, statement API |
| D6 | **k6 at 2,000+ TPS, p99 < 15 ms** (measured honestly — §0.3) | load-tests, P2 & P10 | benchmark table |
| D7 | Real-time analytics with **Kafka Streams** + **Redis** | analytics-streams + dashboard-api, P7 | `TopologyTest`s, live dashboard |
| D8 | **Anomaly alerts** | analytics-streams, P7 | `AnomalyDetectionTest`, BankOutage demo |
| D9 | **Hot-reloadable limit rules** (**JPA/Hibernate**) | rules-service + limit-engine, P5 | `RuleHotReloadIT` |
| D10 | **Spring AI + Groq** plain-English **rule drafting** | ai-copilot-service, P9 | `RuleDraftValidatorTest`, demo |
| D11 | **Backtesting** drafted rules | ai-copilot-service + history-service, P9 | `BacktestServiceIT` |
| D12 | **Tool-calling incident copilot** | ai-copilot-service, P9 | `IncidentDebouncerTest`, `CopilotToolsReadOnlyTest`, demo |
| D13 | **React** dashboard | dashboard, P8 | deployed on Vercel |
| D14 | **Docker** | infra, P0+ | one-command startup |

---

## 2. Tech stack (confirm exact versions with me in Phase 0 — verify Boot 4.1 compatibility of EVERY item)

- **Backend:** Java 21, Spring Boot 4.1.x, Spring Web, Spring Kafka, Kafka Streams, Spring Data JPA (Hibernate), Spring Data Cassandra, Spring Data Redis, Spring Cloud Gateway, Spring AI (OpenAI client pointed at Groq), Flyway, Bean Validation, springdoc-openapi.
- **Aerospike:** prefer the plain **Aerospike Java client** (not Spring Data Aerospike) for full control of `operate()` and to avoid Boot-compat issues — confirm with me.
- **ML:** Python 3.11+ (LightGBM, scikit-learn, pandas, SHAP, onnxmltools/skl2onnx), **ONNX Runtime for Java** in limit-engine. Check whether Python is installed on my machine; ask me how to set it up (venv vs uv).
- **Infra:** Kafka (KRaft, no ZooKeeper), Aerospike Community Edition, Cassandra, Redis, Postgres, Docker Compose.
- **Testing:** JUnit 5, Mockito, AssertJ, Testcontainers (Kafka, Cassandra, Postgres, Redis; GenericContainer for Aerospike), Kafka Streams `TopologyTestDriver`, JaCoCo.
- **Load testing:** k6 (I can install via Chocolatey — ask me).
- **Web:** React + Vite + TypeScript, Recharts, axios, SSE.
- **Observability:** Actuator, Micrometer, Prometheus, Grafana.
- **CI:** GitHub Actions.

**Groq specifics** (verify against current docs before coding):
- Spring AI OpenAI client with `base-url` = Groq's OpenAI-compatible endpoint (check whether your Spring AI version expects `https://api.groq.com/openai` or `.../openai/v1`).
- Model name from `GROQ_MODEL` env var — pick a current model from the Groq console with me.
- On Groq, structured outputs and tool calling can't be combined in one request → rule drafting uses structured output only; copilot uses tool calling only.
- Free tier is rate-limited (429s): retry with backoff honouring `retry-after`, debounce copilot, cache answers.

---

## 3. Deployment target (already decided)

- **dashboard** → **Vercel**; `VITE_API_BASE_URL` = my **ngrok static domain**.
- **Backend** → local **Docker Desktop** via Compose.
- **ngrok** → ONE tunnel exposing ONLY `api-gateway:8080` (free plan = one tunnel; I'll run one project's demo at a time).
- Copilot routes require ANALYST role + strict rate limit (protect Groq quota on the public URL).
- `GROQ_API_KEY` lives ONLY in `.env`, read by ai-copilot-service. Never in the frontend.
- **Load tests run locally against limit-engine directly**, never through ngrok.
- Two compose profiles: **lite** (memory-capped, everyday dev, ~6–8 GB total) and **full** (benchmarks).

---

## 4. Architecture

### 4.1 Services
| Service | Port | Responsibility |
|---|---|---|
| api-gateway | 8080 (public via ngrok) | Routing (incl. SSE), JWT (demo roles VIEWER/ANALYST), Redis rate limiting, CORS; deny internal routes |
| limit-engine | 8081 | `POST /authorize` → ALLOW/DENY/FLAG + reason codes; rule cache; Aerospike counters; ONNX scoring; publishes decisions; consumes outcomes for compensation |
| rules-service | 8082 | Rule CRUD, versions, audit (JPA/Hibernate + Postgres); publishes to compacted `limit.rules` |
| history-service | 8083 | Consumes decisions + outcomes → Cassandra; statement/merchant APIs; backtest data source |
| dashboard-api | 8084 | Serves aggregates from Redis; SSE stream (metrics, alerts, incident summaries); flagged-txn review queue |
| ai-copilot-service | 8085 | Groq/Spring AI: rule drafting + backtest, incident copilot |
| txn-simulator | 8086 | Realistic load + scenarios (Normal, SalaryDaySpike, BankOutage, Fraud patterns); training-data export |
| analytics-streams | — | Kafka Streams app: windowed aggregates + anomaly detection → Redis + `alerts` |

Infra: Kafka 9092, Aerospike 3000, Cassandra 9042, Redis 6379, Postgres 5432, Prometheus 9090, Grafana **3001** (Aerospike uses 3000).

### 4.2 Kafka topics (confirm with me before creating)
| Topic | Key | Partitions | Notes |
|---|---|---|---|
| `txn.decisions` | account_id | 12 | every authorize result |
| `txn.outcomes` | account_id | 12 | SUCCESS / FAILED / REVERSED from simulator ("payment system") |
| `txn.flags` | account_id | 6 | FLAG decisions with score + reasons |
| `limit.rules` | rule_id | 1, **compacted** | latest version of each rule |
| `analytics.windows` | metric key | 6 | aggregates |
| `alerts` | — | 1 | anomalies |
| `incident.summaries` | incident_id | 1 | copilot output |

### 4.3 Storage models (confirm before implementing)
```
Aerospike  namespace=limits
  set acct_counters    key=account_id   bins: day{yyyymmdd→paise}, month{yyyymm→paise}, mins{epochMinute→count} (bucket TTL)
  set processed_events key=event_id     TTL 24h  (dedupe for compensation)

Cassandra  keyspace=dhanprahari
  txns_by_account   PRIMARY KEY ((account_id, yyyymm), ts, txn_id)  CLUSTERING ORDER BY (ts DESC)
  txns_by_merchant  PRIMARY KEY ((merchant_id, yyyymmdd), ts, txn_id)
  daily_summary     counters by (yyyymmdd) → channel, bank

Postgres (rules-service)
  limit_rule, rule_version, rule_audit
```

### 4.4 Authorize hot path (keep it tight)
```
POST /authorize
  → validate request
  → RuleCache (in-memory, hot-reloaded) selects applicable rules
  → ONE Aerospike operate(): read windows + conditional increment  (DENY if a hard limit would be breached)
  → FeatureBuilder (from counters already read) → OnnxRiskScorer → FLAG if score ≥ threshold
  → respond ALLOW/DENY/FLAG + reason codes
  → async (non-blocking) Kafka publish to txn.decisions (+ txn.flags)
```
No synchronous calls to Kafka, Postgres, Cassandra, Redis or any LLM on this path.

### 4.5 Design patterns (document in docs/design-patterns.md)
Strategy (rule types: AmountPerDay, AmountPerMonth, Velocity, MerchantCategory), Factory (rule construction from JSON), Repository (JPA/Cassandra), Observer/pub-sub (Kafka), Template Method (consumer processing: dedupe → handle → mark processed).

---

## 5. Repository structure

```
dhan-prahari/
├── CLAUDE.md  README.md  pom.xml  Makefile  .gitignore  .env.example  mvnw  mvnw.cmd  .mvn/
├── contracts/
│   ├── features.yaml               # ML feature definitions (shared by Python + Java)
│   ├── rule-schema.json            # JSON Schema for rules (rules-service + LLM validator)
│   └── events/                     # event schemas
├── docs/
│   ├── architecture.md  hot-path-vs-async.md  data-modeling.md  design-patterns.md
│   ├── ml-model-card.md  llm-design.md  benchmarks.md
│   └── adr/                        # aerospike-for-counters, sync-authorize, onnx-in-java, groq-via-spring-ai, ...
├── common-lib/.../common/          # events (records), dto, Decision, ReasonCode, Money, Kafka serdes, ProblemDetail helpers
├── api-gateway/.../gateway/        # RouteConfig, CorsConfig, JwtAuthFilter, RateLimiterConfig
├── limit-engine/.../limits/
│   ├── api/                        # AuthorizeController
│   ├── rules/                      # RuleCache, RuleEvaluator, RuleFactory, types/ (Strategy)
│   ├── counters/                   # CounterRepository (Aerospike operate), WindowCalculator
│   ├── ml/                         # FeatureBuilder, OnnxRiskScorer, ModelRegistry, ReasonCodeMapper
│   ├── compensation/               # OutcomeListener (idempotent release)
│   ├── dedupe/                     # ProcessedEventStore
│   ├── kafka/                      # DecisionPublisher, FlagPublisher, RulesListener
│   └── config/                     # AerospikeConfig, KafkaConfig, OnnxConfig
├── rules-service/.../rules/        # entity/, repository/, controller/, validation/, publisher/ + db/migration
├── txn-simulator/.../simulator/
│   ├── generator/                  # ZipfAccountPicker, AmountDistribution, ChannelMix, BankMix
│   ├── scenario/                   # Normal, SalaryDaySpike, BankOutage, fraud/{CardTesting, MuleFanIn, AccountTakeover}
│   ├── outcome/                    # emits txn.outcomes (success/fail/reversal rates)
│   ├── export/                     # TrainingDataExporter (labelled data → risk-model/data)
│   └── control/                    # start/stop/setTps/scenario API
├── history-service/.../history/    # consumer/, model/, repository/, controller/, backtest/ + cql/schema.cql
├── analytics-streams/.../analytics/# topology/ (Tps, FailureRate, TopMerchants, FlagRate), anomaly/, sink/RedisSink
├── dashboard-api/.../dashboard/    # StreamController (SSE), MetricsController, ReviewQueueController, kafka/
├── ai-copilot-service/.../copilot/
│   ├── config/                     # GroqConfig (ChatClient), ResilienceConfig (429 retry/backoff)
│   ├── rules/                      # RuleDraftService (structured output), RuleDraftValidator, BacktestService
│   ├── incident/                   # AlertListener, IncidentDebouncer (Redis), IncidentAgent (tools), SummaryPublisher
│   ├── tools/                      # READ-ONLY: FailureBreakdown, RecentRuleChanges, ConsumerLag, AerospikeLatency, TopMerchants
│   ├── audit/                      # LlmCallLog (prompt, tool calls, latency, tokens) shown in UI
│   └── resources/prompts/          # rule-draft.st, incident.st
├── risk-model/                     # Python
│   ├── pyproject.toml  features.py  train.py  explain.py  threshold.py
│   ├── data/  (gitignored; small sample committed)   models/   notebooks/
├── dashboard/                      # React + Vite + TS → Vercel
│   └── src/ api/ hooks/useSSE.ts pages/{Live, Merchants, Alerts, ReviewQueue, Rules, RuleAssistant, AccountLookup, Simulator}
├── load-tests/
│   ├── k6/authorize.js  k6/authorize-model-off.js
│   └── results/
├── infra/
│   ├── docker-compose.yml  docker-compose.lite.yml  docker-compose.observability.yml
│   ├── aerospike/aerospike.conf  cassandra/init.cql  kafka/create-topics.sh  postgres/
│   ├── prometheus/  grafana/dashboards/  ngrok/ngrok.yml
├── scripts/  seed.sh  tunnel.sh  demo.sh
└── .github/workflows/  ci.yml  model.yml
```

---

## 6. BUILD ORDER (phases)

Priority: the hot path and its benchmark come FIRST (most interview-critical). Each phase ends at a CHECKPOINT (§8).

### Phase 0 — Bootstrap
- Verify/propose versions (all Boot 4.1-compatible); Aerospike client choice; Python setup; k6 install.
- Parent POM + module skeletons, Maven wrapper, Makefile (up / up-lite / down / clean / test / load-test / train-model / tunnel).
- Compose (lite + full): Kafka KRaft, Aerospike CE, Cassandra, Redis, Postgres; topic creation script; health checks.
- CI: `mvnw -B verify`.
- **Done when:** `make up-lite` brings infra healthy; empty build passes; memory usage reported to me.

### Phase 1 — limit-engine core (D1, D2)
- Rules loaded from a seed JSON file for now (rules-service comes in P5) behind a `RuleSource` interface.
- `CounterRepository` with single `operate()` per authorize; sliding windows (per-minute buckets + TTL), daily, monthly.
- Rule types via Strategy; DENY with reason codes.
- **Tests:** `SlidingWindowTest` (boundaries), `RuleEvaluatorTest` (Mockito), `ConcurrentLimitIT` (200 parallel ₹6k against ₹10k → exactly one ALLOW; Testcontainers Aerospike), `AuthorizeApiIT`.

### Phase 2 — First benchmark (D6 baseline)
- k6 script (ramp to target, thresholds p99<15ms, error rate <0.1%), warm-up, run against limit-engine directly.
- Tune: virtual threads, Aerospike client policies, JSON settings. Record runs honestly in `docs/benchmarks.md`.
- **Checkpoint must include real numbers** and whether the resume target is met.

### Phase 3 — Kafka pipelines + compensation + simulator (D4)
- Async non-blocking `DecisionPublisher` (must not hurt p99 — re-run k6 and report).
- txn-simulator: Zipf accounts/merchants, scenarios, emits outcomes with configurable failure/reversal rates.
- `OutcomeListener`: FAILED/REVERSED → release limit; dedupe via `processed_events`.
- **Tests:** `CompensationIdempotencyIT` (same FAILED event ×5 → released once), `DecisionPublishIT`.

### Phase 4 — history-service on Cassandra (D5)
- Consumers for decisions + outcomes → idempotent upserts; statement API with paging state; merchant view.
- **Tests:** `HistoryIngestIT` (Testcontainers Cassandra + Kafka), duplicate-event test, pagination test.

### Phase 5 — rules-service + hot reload (D9)
- JPA/Hibernate entities, Flyway, versions + audit, JSON-Schema validation (`contracts/rule-schema.json`).
- Publish to compacted `limit.rules`; limit-engine `RulesListener` swaps `RuleCache` atomically (no restart).
- **Tests:** `RuleValidationTest`, `RuleHotReloadIT` (change rule → engine behaviour changes within seconds, no restart).

### Phase 6 — ML fraud scoring (D3)
- Simulator fraud scenarios + labelled export.
- `risk-model`: features per `contracts/features.yaml`, LightGBM training, ONNX export, SHAP reason-code mapping, threshold selection; `docs/ml-model-card.md` with precision/recall.
- limit-engine: `FeatureBuilder` + `OnnxRiskScorer` (model loaded at startup) → FLAG + reasons; `txn.flags`.
- **Tests:** `FeatureParityTest` (Java == Python vectors), `OnnxScorerLatencyTest` (p99 < 1 ms), re-run k6 model ON vs OFF and record both.

### Phase 7 — Real-time analytics + anomaly alerts (D7, D8)
- Kafka Streams topologies: TPS, failure rate per bank/channel, top merchants, flag rate (tumbling/hopping windows) → Redis.
- Anomaly: failure rate > baseline × k over consecutive windows → `alerts`.
- dashboard-api: Redis reads, SSE stream, review queue for flagged txns.
- **Tests:** `TopologyTestDriver` tests per topology, `AnomalyDetectionTest`, SSE endpoint test.

### Phase 8 — api-gateway + React dashboard + deployment (D13)
- Gateway routes (dashboard-api incl. SSE, rules, history, simulator, copilot), JWT demo roles, rate limits, CORS, deny internal routes.
- Dashboard pages: Live, Merchants, Alerts, ReviewQueue, Rules, AccountLookup, Simulator (scenario buttons, TPS slider).
- Vercel deploy + ngrok static domain (ask me before touching either).

### Phase 9 — AI features with Groq (D10, D11, D12)
- Confirm with me: Groq model, prompts, tool list, debounce window.
- **Rule assistant:** plain English → structured output → schema validation (1 retry with error fed back) → **backtest** via history-service over last 24h (would-deny counts, accounts affected, hourly distribution) → human approves → rules-service publishes.
- **Incident copilot:** on `alerts` → debounce (1 summary/incident) → tool-calling agent with read-only tools → summary to `incident.summaries` → shown in Alerts page with tool-call trace.
- Resilience: 429 retry/backoff, LLM call audit log.
- Dashboard pages: RuleAssistant, incident summaries in Alerts.
- **Tests (mocked ChatModel):** `RuleDraftValidatorTest`, `BacktestServiceIT`, `IncidentDebouncerTest` (50 alerts → 1 call), `CopilotToolsReadOnlyTest`.

### Phase 10 — Hardening, final benchmarks, presentation
- Prometheus + Grafana dashboards (authorize p99, consumer lag, Aerospike latency, Groq calls/429s).
- Final k6 runs on full profile (model ON); update `docs/benchmarks.md`. If target not met → tell me (§0.3).
- `scripts/seed.sh`, `scripts/demo.sh` (normal → salary spike → bank outage + copilot summary → fraud burst + flags → rule assistant + backtest).
- README: problem, architecture diagram, run steps, benchmark table, screenshots/GIFs, model card summary, resume-claim table (§1.1) linking to tests.
- Final check: every row in §1.1 ✅.

### Phase 11 — Optional extras (only if I ask)
Sharded hot-merchant counters; Aerospike-vs-Redis counter benchmark; plain-English "Ask the dashboard"; retraining from ops labels.

---

## 7. Testing & quality bar
- Unit tests for every service class with logic (Mockito for collaborators).
- Integration tests with Testcontainers for every external system touched.
- CI must stay green; JaCoCo report generated.
- Never mock what you're trying to prove (e.g. `ConcurrentLimitIT` must use a real Aerospike container).

## 8. Phase checkpoint protocol
At the end of every phase, STOP and give me:
1. What was built and which resume claims (D#) are now covered.
2. Exact commands to run and verify it myself.
3. Test results (pass/fail, coverage) — and benchmark numbers if the phase touches the hot path.
4. Deviations from this plan / open decisions.
5. Proposed commit(s) with messages — wait for my approval (§0.2).
6. "Interview talking points": 2–3 design decisions from this phase and why.

Then wait for my go-ahead.
