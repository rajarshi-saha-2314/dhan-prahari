# ADR 0002 - Atomic limit counters in one Aerospike operate()

- **Status:** Accepted (2026-11-30)
- **Context:** `/authorize` must check several limits (daily, monthly, per-channel, velocity) and consume
  them only if all hold. Concurrent requests on one account must never overshoot a limit: of 200 parallel
  ₹6,000 requests against ₹10,000, exactly one may pass. The check is on the payment's critical path.

## Options considered

| Option | Round trips | DENY writes counters? | Notes |
|---|---|---|---|
| Read, decide in Java, write with generation check (optimistic) | 2+ | no | Retry storms on hot accounts hurt p99 |
| One `operate()` gated by `filterExp` | ALLOW 1, DENY 2 | no | DENY returns no data; the second read for reason codes is not atomic with the decision |
| **One `operate()`, decision in a scratch bin, guarded writes** | **1** | **no** | Chosen |

## Decision

A single `operate()` on `limits.acct_counters[accountId]`, executed by Aerospike under the record lock:

1. **Read** the before-value of every counter the applicable rules need (expression reads).
2. **Decide once:** write `_ok = AND(counter + increment <= limit ...)`, evaluated on the before-state.
3. **Guarded writes** for `day`, `month`, `mins`: `cond(_ok, newValue, unknown)` with `EVAL_NO_FAIL`,
   so each write is skipped when `_ok` is false. New values include trimming of expired keys.
4. **Read** `_ok` as the decision, then **delete** `_ok`.

The Java side derives reason codes from the before-values returned by the same call, using the same
inequality, and fails loudly if the two ever disagree.

### Why the scratch bin
Operations inside one `operate()` run in sequence. Re-evaluating the limit check inside each write would
make the second write see the first write's result and fail. Evaluating once into `_ok` fixes the
decision against the before-state for every write. Verified against a real server before adoption.

### Why velocity is an ordered list, not a `{minute -> count}` map
Expressions can count list elements in a value range but cannot sum map values. An ordered list of
epoch minutes (one entry per allowed transaction) answers "transactions in the last N minutes" with a
single `getByValueRange(COUNT)`, at the same minute granularity.

## Consequences
- **One network round trip** for both ALLOW and DENY.
- A DENY never changes a counter, but it does touch the record (sets and removes `_ok`, bumping the
  generation and refreshing the TTL).
- A brand-new account whose first transaction is denied ends the operate with no bins; the server reports
  `KEY_NOT_FOUND`, which the repository maps to "denied, all before-values 0".
- **No client retries** (`maxRetries = 0`): the operate is not idempotent, so a retried timeout whose first
  attempt was applied would consume twice. A timeout can still be *in doubt* (applied on the server while
  the caller gets 503). Releasing in-doubt consumption is part of the Phase 3 compensation design.
- Hot keys: writes to one record are serialised. 200 simultaneous requests on one account exceed a
  100 ms budget at the tail of the queue (observed in `ConcurrentLimitIT`); timeouts are tuned in Phase 2.
- Beyond 20 queued transactions on one record (`transaction-pending-limit`, server default) Aerospike
  rejects with `KEY_BUSY` **before applying**, so nothing is consumed. `/authorize` fails closed with
  503 "Counter store busy"; unlike a timeout, it is never in doubt and the caller may safely retry.
