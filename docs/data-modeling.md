# Data modeling

Each service owns its storage. This file grows phase by phase (Cassandra in Phase 4, Postgres in Phase 5).

## Aerospike (limit-engine)

Namespace `limits`: served from RAM, with a file copy so counters survive restarts
(`infra/aerospike/aerospike.conf`). `nsup-period 120` expires TTL'd records.

### Set `acct_counters`, key = `accountId`

| Bin | Type | Contents | Trimmed to |
|---|---|---|---|
| `day` | key-ordered map | `"yyyyMMdd"` → paise (all channels), `"yyyyMMdd\|UPI"` → paise (per channel) | today + yesterday |
| `month` | key-ordered map | `"yyyyMM"` → paise, `"yyyyMM\|UPI"` → paise | this month + last month |
| `mins` | ordered list | epoch minute of each allowed transaction | last 60 minutes |
| `_ok` | bool (transient) | decision scratch bin, created and deleted within one `operate()` | never persists |

Example after a ₹600 UPI and a ₹50 AePS payment on 30 Nov 2026:

```
day   = {"20261130": 65000, "20261130|AEPS": 5000, "20261130|UPI": 60000}
month = {"202611":   65000, "202611|AEPS":   5000, "202611|UPI":   60000}
mins  = [29933612, 29933613]
```

- **Windows:** daily/monthly are IST calendar windows (reset at 00:00 Asia/Kolkata, server clock).
  Velocity counts list entries in `[now - N + 1, now]` epoch minutes (minute granularity).
- **Why string keys:** total and per-channel keys share one map, and lexicographic order equals date
  order, so one `removeByKeyRange(null, prevDayKey)` trims old days including their channel keys.
- **Why keep yesterday / last month:** a compensation event arriving just after midnight (Phase 3)
  can still release what it consumed.
- **Every** allowed transaction increments total + channel keys for day and month and appends a minute
  entry, whether or not a rule uses them today, so a rule added by hot reload sees complete history.
- **Record TTL:** 62 days, refreshed on every write, so inactive accounts age out on their own.
- **Atomicity:** see [ADR 0002](adr/0002-atomic-counters-single-operate.md).

### Set `processed_events` (Phase 3)
Event-id dedupe records with a 24h TTL for idempotent compensation. Designed in Phase 3.
