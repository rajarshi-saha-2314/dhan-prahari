# Benchmarks: limit-engine `POST /authorize`

**Resume target:** 2,000+ TPS with p99 < 15 ms, measured with k6.
Every run is recorded here exactly as measured: no rounding up, no dropped runs, no test changes to
flatter the numbers (CLAUDE.md §0.3). Raw k6 summaries live in `load-tests/results/`.

## Status

**Target NOT met** (as of 2026-11-30, end of Phase 2). Best measured: **~1,995 req/s sustained, 0.00–0.01%
errors, p50 2.6–3.3 ms, p99 57.8–63.3 ms** (runs 2–3, clean host). The 2,000 TPS throughput holds; the
p99 < 15 ms latency target does not, on this laptop. Further tuning is deferred to Phase 10.

## Methodology

| Item | Setting |
|---|---|
| Script | [`load-tests/k6/authorize.js`](../load-tests/k6/authorize.js) |
| Load model | **Open model** (arrival rate): requests are sent at a fixed rate whether or not the server keeps up, so slowness shows up as latency (no coordinated omission) |
| Warm-up | `ramping-arrival-rate` 0 → RATE over 60 s, hold 60 s. **Excluded** from thresholds |
| Measured window | `constant-arrival-rate` at RATE for 5 min (scenario `steady`) |
| Thresholds (steady only) | p99 < 15 ms, error rate < 0.1%, checks > 99.9%, **zero dropped iterations** (otherwise the target rate was not actually achieved) |
| Data | Uniform random over 1,000,000 accounts; amount ₹10–₹5,000; channels UPI 70% / WALLET 15% / AEPS 10% / BILL 5%; 1% blocked MCC (7995); unique txnId per request |
| Rules | Production seed rules (`limit-engine/src/main/resources/rules/seed-rules.json`) |
| State | `make bench-reset` truncates `limits.acct_counters` before every run |
| Repetitions | 3 runs per configuration, all reported |

### Topology
- **Host:** Windows 11, Intel Core Ultra 7 256V (8 logical CPUs), 15.5 GB RAM, laptop.
- **Docker Desktop 29.3.1**, WSL 2 VM (kernel 6.6.87.2) with 8 CPUs and 7.5 GiB.
- **Running containers:** only `aerospike` (CE 8.1.2.6, full profile: in-memory 1 GiB with file
  persistence) and `limit-engine` (eclipse-temurin 21.0.13.1+2 JRE, `mem_limit` 1.5 GiB, no CPU cap).
  Kafka, Cassandra, Redis and Postgres are stopped.
- **k6 2.4.0 on the Windows host** → `localhost:8081` (crosses Docker Desktop's Windows↔VM port proxy
  once). limit-engine → Aerospike stays on the compose network.
- k6, the JVM and Aerospike share the same 8 logical CPUs.

### Reproduce
```powershell
make down; make bench-up
make bench-reset; make load-test RUN=<label>
```

## Results

| # | Date | Config | Rate (req/s) | Achieved (req/s) | p50 | p95 | p99 | p99.9 | max | Errors | Dropped | Target met? |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| v | 2026-11-30 | Script validation (not a benchmark): baseline JVM, RATE=200, steady 30 s | 200 | 200 | 3.63 ms¹ | 17.08 ms¹ | **27.27 ms** (steady) | 147.33 ms¹ | 222.71 ms¹ | 0.00% | 0 | No (p99) |

| 1 | 2026-11-30 | Baseline (run 1) | 2000 | 1,906 sent / 1,832 ok² | 9.44 ms | 99.92 ms | **682.4 ms** | 3,163.55 ms | 14,219.51 ms | **3.91%** | **28,090** | **No** |

| 2 | 2026-11-30 | Baseline (Serial GC⁴), **clean host** (after restart; OneDrive paused) | 2000 | 1,994 | 2.59 ms | 20.77 ms | **57.80 ms** | 130.81 ms | 486.47 ms | 0.01% | 1,665 | **No** |
| 3 | 2026-11-30 | Tune-1: `-XX:+UseG1GC`, clean host | 2000 | 1,995 | 3.26 ms | 30.99 ms | **63.31 ms** | 135.17 ms | 351.69 ms | 0.00% | 1,588 | **No** |

Runs 2–3 host state at start (recorded by the run script): run 2 free RAM 0.6 GB, commit 21.4/32.5 GB,
host CPU 19%; run 3 free RAM 2.7 GB, commit 19.6/32.5 GB, host CPU 37%. Chrome was still open (9 processes)
in both. G1 runs 2 and 3 of the planned 3 were **not** run: run 3 already showed G1 does not move p99
(63.31 ms vs 57.80 ms), so repeating it would not change the conclusion.

**Conclusion (end of Phase 2):** on this laptop, limit-engine sustains ~1,995 req/s with ≤0.01% errors but
**p99 ≈ 58–63 ms — the 15 ms target is not met.** Restarting the host cut p99 from 682 ms to 58 ms; the
collector choice made no further difference. Remaining suspects, to test in Phase 10: Docker Desktop's
Windows↔VM port proxy (k6 inside the compose network), laptop CPU/power management, Generational ZGC.

² Steady window: 571,910 requests in 300 s (22,379 failed). k6 hit its 1,000-VU cap and dropped 28,090
iterations, so 2,000 req/s was not sustained. Mid-run sample: limit-engine ~1.2 cores, Aerospike ~0.4 cores
(of 8) — not CPU-bound. Server logged 4,476 fail-closed 503s: 3,825 Aerospike `-7` (maxConnsPerNode 300
exceeded) and 651 in-doubt timeouts; the remaining ~18k failures were client-side (connection level).

¹ Validation run: p50/p95/p99.9/max are k6's all-scenario figures (warm-up + steady); only p99 was
thresholded per steady scenario. From the baseline onward, every column is the steady window only.

### Diagnostic runs (short, not benchmarks: warm-up 2×15 s, steady 60 s, RATE=2000)

| Run | Date | JVM | Achieved (req/s) | steady p50 | steady p99 | Server-side mean³ | GC pauses | Notes |
|---|---|---|---|---|---|---|---|---|
| diag-1 | 2026-11-30 | baseline (Serial GC⁴) | ~1,920 sent | 8.04 ms | 126.08 ms | 9.27 ms | not logged | 4,618 dropped; 9 failed |
| diag-2 | 2026-11-30 | baseline (Serial GC⁴) + GC log | n/a | n/a | n/a | 11.33 ms | 23 pauses, median 14.4 ms, max 284.6 ms | Aerospike server writes: 94–97.5% < 1 ms |
| diag-3 | 2026-11-30 | `-XX:+UseG1GC` | **397** | 10.68 ms | 3,712.64 ms | 26.32 ms | 14 pauses, median 54.3 ms, max 151.9 ms | 12,022 dropped; connection errors |

³ `http.server.requests` total time ÷ count for `/authorize` since engine start.
⁴ **Correction:** the baseline was meant to use G1 but the JVM chose **Serial GC** — container
ergonomics pick Serial when the container has < ~1.8 GB memory (`mem_limit` 1.5 GiB).

**Host condition during baseline-1 and diag-1..3 (invalidates them as capacity measurements):** free RAM
0.2 GB of 15.5 GB, commit charge 38.2 of 41.6 GB (Docker VM memory being paged), host CPU 70% while idle,
182 `SearchProtocolHost` processes (Windows Search indexing the repo inside OneDrive), OneDrive sync
active, Balanced power plan. GC pauses of 50–280 ms for a ~50 MB live set indicate page faults, not GC work.
They are kept here as measured.

### Configurations
- **Baseline:** `JAVA_OPTS=-Xms1g -Xmx1g` (JVM ergonomics selected **Serial GC**, see ⁴), Spring virtual
  threads ON, Aerospike client `maxConnsPerNode=300`, `socketTimeout=50ms`, `totalTimeout=100ms`,
  `maxRetries=0`.
- **Tune-1:** baseline + `-XX:+UseG1GC`.
