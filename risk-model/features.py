"""Feature definitions (contracts/features.yaml). limit-engine's FeatureBuilder must produce identical vectors;
`python features.py` writes contracts/feature-fixtures.json, which limit-engine FeatureParityTest checks."""
import json
import math
import random
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
CONTRACT = yaml.safe_load((ROOT / "contracts" / "features.yaml").read_text())
FEATURE_NAMES = [f["name"] for f in CONTRACT["features"]]
HIGH_RISK_MCCS = set(CONTRACT["high_risk_mccs"])
CHANNELS = ["UPI", "WALLET", "AEPS", "BILL"]


def build(amount_paise: int, velocity_10m: int, daily_spent_paise: int, hour_ist: int, channel: str, mcc: str):
    """Raw transaction context -> feature vector, in contract order. Money arrives as integer paise."""
    amount_rupees = amount_paise / 100.0
    daily_rupees = daily_spent_paise / 100.0
    vector = [
        math.log1p(amount_rupees),
        float(velocity_10m),
        math.log1p(daily_rupees),
        amount_paise / float(daily_spent_paise + amount_paise),
        float(hour_ist),
        1.0 if 0 <= hour_ist <= 5 else 0.0,
        *[1.0 if channel == c else 0.0 for c in CHANNELS],
        1.0 if mcc in HIGH_RISK_MCCS else 0.0,
    ]
    assert len(vector) == len(FEATURE_NAMES)
    return vector


def write_fixtures(n: int = 50, seed: int = 7):
    rng = random.Random(seed)
    cases = []
    for _ in range(n):
        raw = {
            "amountPaise": rng.choice([100, 1_000, 49_999, 300_000, 2_500_000, rng.randint(100, 5_000_000)]),
            "velocity10m": rng.randint(0, 20),
            "dailySpentPaise": rng.choice([0, rng.randint(0, 10_000_000)]),
            "hourIst": rng.randint(0, 23),
            "channel": rng.choice(CHANNELS),
            "mcc": rng.choice(["5411", "4829", "6051", "5812", "5732"]),
        }
        cases.append({"input": raw, "expected": build(raw["amountPaise"], raw["velocity10m"], raw["dailySpentPaise"],
                                                     raw["hourIst"], raw["channel"], raw["mcc"])})
    out = ROOT / "contracts" / "feature-fixtures.json"
    out.write_text(json.dumps({"features": FEATURE_NAMES, "cases": cases}, indent=1))
    print(f"wrote {len(cases)} parity fixtures to {out}")


if __name__ == "__main__":
    write_fixtures()
