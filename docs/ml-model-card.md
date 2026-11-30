# Model card: `risk-model-v1`

| | |
|---|---|
| **Purpose** | Score each **allowed** authorization for fraud risk; score ≥ threshold → `FLAG` (allowed, sent to review). The model never blocks a payment by itself. |
| **Algorithm** | LightGBM gradient-boosted trees (200 trees, 31 leaves, lr 0.05), exported to ONNX (`onnxmltools`, opset 15) |
| **Serving** | In-process in limit-engine via ONNX Runtime for Java — no network hop. Loaded once at startup. |
| **Latency** | `OnnxScorerLatencyTest`, 50,000 single-row calls after warm-up: **p50 0.018 ms, p99 0.164 ms, p99.9 0.426 ms** (dev laptop) |
| **Training code** | [`risk-model/train.py`](../risk-model/train.py), features in [`risk-model/features.py`](../risk-model/features.py) |
| **Artefacts** | `limit-engine/src/main/resources/ml/risk-model.onnx` + `model-meta.json` (threshold, feature order, reason rules, metrics) |

## Data — synthetic (read this first)

200,000 generated transactions (seed 42), mirroring the simulator's traffic (amounts, channels, hours, velocity)
plus three injected fraud patterns: **card testing** (many tiny payments in minutes), **account takeover** (one
large payment, often at night, risky merchant, no prior activity) and **mule fan-out** (repeated medium transfers,
money-transfer MCC). ~3% fraud. **1% label noise** is added so classes are not trivially separable.
Metrics below describe this synthetic distribution only — they are **not** a claim about real-world fraud
detection performance.

## Features (`contracts/features.yaml`)

`log_amount, velocity_10m, log_daily_spent, amount_to_daily_ratio, hour_ist, night, channel_{upi,wallet,aeps,bill},
high_risk_mcc` — all computable from the request plus counters limit-engine already reads in its single Aerospike
`operate()`. Java/Python parity is enforced by `FeatureParityTest` on 50 Python-generated fixtures.

## Held-out metrics (20% stratified split, 40,000 rows, 3.98% positive)

| Metric | Value |
|---|---|
| ROC AUC | 0.8743 |
| PR AUC | 0.7726 |
| Threshold | 0.0482 |
| Precision @ threshold | **0.90** |
| Recall @ threshold | **0.747** |
| Flag rate | 3.3% of transactions |
| ONNX vs LightGBM max |Δp| | 1.0e-7 |

**Threshold choice:** the lowest score with ≥ 90% precision on held-out data (maximum recall at that precision).
FLAG costs analyst time, so precision bounds wasted reviews; recall is what remains. The threshold is low (0.048)
because positives are rare (~4%) and noisy.

## Explanations (reason codes)

TreeSHAP values from LightGBM (`pred_contrib`) rank features by global importance. A flagged transaction gets up
to 3 reasons: each ranked feature whose value exceeds the 95th percentile of legitimate traffic maps to
`RISK_HIGH_VELOCITY`, `RISK_UNUSUAL_AMOUNT`, `RISK_ODD_HOUR` or `RISK_HIGH_RISK_MERCHANT` (fallback
`RISK_MODEL_SCORE`). Cutoffs ship in `model-meta.json`, so serving needs only a few comparisons, no SHAP at
request time. `amount_to_daily_ratio`'s cutoff is 1.0 (its maximum), so it never fires on its own.

## Limitations
- Synthetic data; patterns are simplified. Retraining on labelled review outcomes is the obvious next step.
- No drift monitoring yet (flag-rate tracking arrives with the analytics pipeline).
- k6 model ON vs OFF comparison not yet run (benchmarks deferred to Phase 10; `limits.ml.enabled=false` exists for it).

## Reproduce
```powershell
cd risk-model
$env:UV_PROJECT_ENVIRONMENT="$env:LOCALAPPDATA\dhanprahari\risk-model-venv"   # keep the venv OUT of OneDrive
uv sync; uv run python train.py      # ~20 s; copies artefacts into limit-engine and rewrites parity fixtures
```
