// k6 benchmark for limit-engine POST /authorize (Phase 2; methodology in docs/benchmarks.md).
//
// Open model: requests arrive at a fixed rate regardless of response time, so a slow server shows up as
// latency instead of silently lowering the request rate (no coordinated omission).
//   warmup : ramp 0 -> RATE over 60s, hold 60s   (JIT/connection warm-up, excluded from thresholds)
//   steady : RATE for STEADY (default 5m)         (the measured window)
//
// Env: BASE_URL (default http://localhost:8081), RATE (2000), ACCOUNTS (1000000), STEADY (5m)
import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8081';
const RATE = Number(__ENV.RATE || 2000);
const ACCOUNTS = Number(__ENV.ACCOUNTS || 1000000);
const STEADY = __ENV.STEADY || '5m';
// Each warm-up stage (ramp, then hold). Benchmarks use the default; shorter values are for diagnostics only.
const WARMUP_STAGE_S = Number(__ENV.WARMUP_STAGE_S || 60);
const RUN_ID = Date.now().toString(36); // keeps txnIds unique across runs

const decisions = {
  ALLOW: new Counter('decision_allow'),
  DENY: new Counter('decision_deny'),
  FLAG: new Counter('decision_flag'),
};

export const options = {
  discardResponseBodies: false, // bodies are parsed to count the decision mix
  scenarios: {
    warmup: {
      executor: 'ramping-arrival-rate',
      startRate: 0,
      timeUnit: '1s',
      stages: [
        { target: RATE, duration: `${WARMUP_STAGE_S}s` },
        { target: RATE, duration: `${WARMUP_STAGE_S}s` },
      ],
      preAllocatedVUs: 100,
      maxVUs: 1000,
    },
    steady: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: STEADY,
      startTime: `${2 * WARMUP_STAGE_S}s`,
      preAllocatedVUs: 100,
      maxVUs: 1000,
    },
  },
  // Only the steady window counts. dropped_iterations > 0 means k6 could not sustain the target rate,
  // in which case the run did not actually achieve RATE and must not be reported as if it had.
  thresholds: {
    'http_req_duration{scenario:steady}': ['p(99)<15'],
    'http_req_failed{scenario:steady}': ['rate<0.001'],
    'dropped_iterations{scenario:steady}': ['count<1'],
    'checks{scenario:steady}': ['rate>0.999'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'p(99.9)', 'max'],
};

const CHANNELS = [['UPI', 0.70], ['WALLET', 0.15], ['AEPS', 0.10], ['BILL', 0.05]];
const SAFE_MCCS = ['5411', '5812', '4111', '5999', '4900'];

function pickChannel() {
  let r = Math.random();
  for (const [channel, weight] of CHANNELS) {
    if ((r -= weight) < 0) return channel;
  }
  return 'UPI';
}

export default function () {
  const body = JSON.stringify({
    txnId: `K6-${RUN_ID}-${exec.vu.idInTest}-${exec.vu.iterationInScenario}-${exec.scenario.name}`,
    accountId: `ACC${Math.floor(Math.random() * ACCOUNTS)}`,
    amountPaise: 1000 + Math.floor(Math.random() * 499001), // ₹10 .. ₹5,000
    channel: pickChannel(),
    merchantId: `M${Math.floor(Math.random() * 50000)}`,
    merchantCategory: Math.random() < 0.01 ? '7995' : SAFE_MCCS[Math.floor(Math.random() * SAFE_MCCS.length)],
  });

  const res = http.post(`${BASE_URL}/authorize`, body, { headers: { 'Content-Type': 'application/json' } });

  const ok = check(res, {
    'status is 200': (r) => r.status === 200,
    'has decision': (r) => r.status === 200 && r.json('decision') !== undefined,
  });
  if (ok && exec.scenario.name === 'steady') {
    const counter = decisions[res.json('decision')];
    if (counter) counter.add(1);
  }
}
