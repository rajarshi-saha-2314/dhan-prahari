"""Train the LightGBM fraud model on synthetic labelled data, pick the FLAG threshold, derive reason-code
thresholds from TreeSHAP, export to ONNX, verify ONNX == LightGBM, and copy artefacts into limit-engine.

Synthetic data mirrors the simulator's traffic (amount, channel, hour, velocity) plus three fraud patterns:
card testing, account takeover and mule fan-out. Metrics are on synthetic data only (see docs/ml-model-card.md).
"""
import json
import shutil
from pathlib import Path

import lightgbm as lgb
import numpy as np
import onnxruntime as ort
from onnxmltools import convert_lightgbm
from onnxmltools.convert.common.data_types import FloatTensorType
from sklearn.metrics import average_precision_score, precision_recall_curve, roc_auc_score
from sklearn.model_selection import train_test_split

import features as F

SEED = 42
MODEL_VERSION = "risk-model-v1"
TARGET_PRECISION = 0.90
OUT = Path(__file__).resolve().parent / "models"
ENGINE_RESOURCES = F.ROOT / "limit-engine" / "src" / "main" / "resources" / "ml"

# Feature -> reason code for explanations. Only "risky when high" features get a reason.
REASONS = {
    "velocity_10m": "RISK_HIGH_VELOCITY",
    "log_amount": "RISK_UNUSUAL_AMOUNT",
    "amount_to_daily_ratio": "RISK_UNUSUAL_AMOUNT",
    "night": "RISK_ODD_HOUR",
    "high_risk_mcc": "RISK_HIGH_RISK_MERCHANT",
}


def synthesize(n: int, rng: np.random.Generator):
    rows, labels = [], []
    safe_mccs = ["5411", "5812", "4111", "5999", "4900"]
    risky_mccs = sorted(F.HIGH_RISK_MCCS)
    for _ in range(n):
        kind = rng.choice(["legit", "card_testing", "takeover", "mule"], p=[0.97, 0.012, 0.01, 0.008])
        channel = rng.choice(F.CHANNELS, p=[0.70, 0.15, 0.10, 0.05])
        if kind == "legit":
            amount = int(np.clip(np.exp(rng.normal(5.7, 1.1)) * 100, 100, 5_000_000))
            velocity = int(rng.poisson(0.4))
            daily = int(np.clip(np.exp(rng.normal(7.0, 1.5)) * 100, 0, 15_000_000)) if rng.random() < 0.7 else 0
            hour = int(rng.choice(24, p=_day_hours()))
            mcc = rng.choice(risky_mccs) if rng.random() < 0.06 else rng.choice(safe_mccs)
        elif kind == "card_testing":   # many tiny payments in minutes
            amount = int(rng.integers(100, 5_000))
            velocity = int(rng.integers(3, 16))
            daily = int(rng.integers(0, 200_000))
            hour = int(rng.integers(0, 24))
            mcc = rng.choice(safe_mccs + risky_mccs)
        elif kind == "takeover":       # one big payment, often at night, risky merchant, no prior activity
            amount = int(rng.integers(1_500_000, 10_000_000))
            velocity = int(rng.poisson(0.5))
            daily = int(rng.integers(0, 50_000))
            hour = int(rng.choice(24, p=_night_hours()))
            mcc = rng.choice(risky_mccs) if rng.random() < 0.6 else rng.choice(safe_mccs)
        else:                          # mule: repeated medium transfers out
            amount = int(rng.integers(500_000, 2_500_000))
            velocity = int(rng.integers(2, 8))
            daily = int(rng.integers(1_000_000, 8_000_000))
            hour = int(rng.integers(0, 24))
            mcc = "4829" if rng.random() < 0.7 else rng.choice(safe_mccs)
        label = 0 if kind == "legit" else 1
        if rng.random() < 0.01:        # label noise: real data is never perfectly separable
            label = 1 - label
        rows.append(F.build(amount, velocity, daily, hour, channel, mcc))
        labels.append(label)
    return np.asarray(rows, dtype=np.float32), np.asarray(labels)


def _day_hours():
    w = np.array([1, 0.5, 0.3, 0.3, 0.5, 1, 3, 5, 7, 8, 8, 8, 8, 8, 8, 8, 8, 8, 8, 7, 6, 5, 3, 2], dtype=float)
    return w / w.sum()


def _night_hours():
    w = np.array([6, 6, 6, 6, 5, 4, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 3, 4, 5], dtype=float)
    return w / w.sum()


def main():
    rng = np.random.default_rng(SEED)
    X, y = synthesize(200_000, rng)
    X_train, X_test, y_train, y_test = train_test_split(X, y, test_size=0.2, stratify=y, random_state=SEED)

    model = lgb.LGBMClassifier(n_estimators=200, num_leaves=31, learning_rate=0.05, random_state=SEED, verbose=-1)
    model.fit(X_train, y_train)
    proba = model.predict_proba(X_test)[:, 1]

    # Threshold: the lowest score whose precision on held-out data is >= TARGET_PRECISION (max recall at that
    # precision). FLAG means "allow but send to review", so precision bounds the review team's wasted effort.
    precision, recall, thresholds = precision_recall_curve(y_test, proba)
    ok = np.where(precision[:-1] >= TARGET_PRECISION)[0]
    idx = ok[0] if len(ok) else int(np.argmax(precision[:-1]))
    threshold = float(thresholds[idx])
    flagged = proba >= threshold
    metrics = {
        "roc_auc": round(float(roc_auc_score(y_test, proba)), 4),
        "pr_auc": round(float(average_precision_score(y_test, proba)), 4),
        "threshold": round(threshold, 6),
        "precision_at_threshold": round(float(y_test[flagged].mean()) if flagged.any() else 0.0, 4),
        "recall_at_threshold": round(float(flagged[y_test == 1].mean()), 4),
        "flag_rate": round(float(flagged.mean()), 4),
        "test_rows": int(len(y_test)),
        "test_fraud_rate": round(float(y_test.mean()), 4),
    }

    # Reason codes: TreeSHAP (LightGBM pred_contrib) gives each feature's push towards fraud. Global importance
    # = mean |SHAP|; a feature yields a reason when its value exceeds the 95th percentile seen in legit traffic.
    contrib = model.booster_.predict(X_test, pred_contrib=True)[:, :-1]
    importance = np.abs(contrib).mean(axis=0)
    legit = X_train[y_train == 0]
    reason_rules = []
    for name, code in REASONS.items():
        i = F.FEATURE_NAMES.index(name)
        cutoff = 0.5 if name in ("night", "high_risk_mcc") else float(np.percentile(legit[:, i], 95))
        reason_rules.append({"feature": name, "index": i, "above": round(cutoff, 6), "code": code,
                             "importance": round(float(importance[i]), 6)})
    reason_rules.sort(key=lambda r: -r["importance"])

    # ONNX export (plain probability tensor, no ZipMap) and equivalence check against LightGBM.
    onnx_model = convert_lightgbm(model, initial_types=[("features", FloatTensorType([None, len(F.FEATURE_NAMES)]))],
                                  zipmap=False, target_opset=15)
    OUT.mkdir(exist_ok=True)
    onnx_path = OUT / "risk-model.onnx"
    onnx_path.write_bytes(onnx_model.SerializeToString())
    session = ort.InferenceSession(str(onnx_path))
    onnx_proba = session.run(None, {"features": X_test[:2000]})[1][:, 1]
    max_diff = float(np.abs(onnx_proba - proba[:2000]).max())
    assert max_diff < 1e-4, f"ONNX diverges from LightGBM: {max_diff}"
    metrics["onnx_max_abs_diff"] = max_diff

    meta = {"version": MODEL_VERSION, "features": F.FEATURE_NAMES, "highRiskMccs": sorted(F.HIGH_RISK_MCCS),
            "threshold": threshold, "inputName": "features", "probabilityOutput": 1,
            "reasonRules": reason_rules, "metrics": metrics}
    (OUT / "model-meta.json").write_text(json.dumps(meta, indent=2))
    ENGINE_RESOURCES.mkdir(parents=True, exist_ok=True)
    for f in ("risk-model.onnx", "model-meta.json"):
        shutil.copy(OUT / f, ENGINE_RESOURCES / f)
    F.write_fixtures()
    print(json.dumps(metrics, indent=2))


if __name__ == "__main__":
    main()
