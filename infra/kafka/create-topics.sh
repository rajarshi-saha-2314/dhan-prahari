#!/usr/bin/env bash
# Creates DhanPrahari topics (approved 2026-11-30, CLAUDE.md section 4.2). Runs as the one-shot `kafka-init`
# compose service. Idempotent via --if-not-exists; NOTE: it does not alter topics that already exist,
# so changing partitions/config later needs an explicit kafka-configs/kafka-topics --alter.
set -euo pipefail

BOOTSTRAP="${BOOTSTRAP:-kafka:19092}"
TOPICS=/opt/kafka/bin/kafka-topics.sh
DAY_MS=86400000

create() {
  local name=$1 partitions=$2
  shift 2
  "$TOPICS" --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
    --topic "$name" --partitions "$partitions" --replication-factor 1 "$@"
}

# Keyed by account_id: all of an account's events land on one partition, so they stay ordered
# within each topic and exactly one consumer instance handles a given account at a time
# (consumers scale out by partition without racing on the same account's counters).
create txn.decisions      12 --config retention.ms=$((7 * DAY_MS))
create txn.outcomes       12 --config retention.ms=$((7 * DAY_MS))
create txn.flags           6 --config retention.ms=$((7 * DAY_MS))

# Keyed by rule_id and compacted: the topic converges to the latest version of every rule,
# so a restarting limit-engine rebuilds its full RuleCache by replaying from the beginning.
create limit.rules         1 --config cleanup.policy=compact

create analytics.windows   6 --config retention.ms=$((1 * DAY_MS))
create alerts              1 --config retention.ms=$((7 * DAY_MS))
create incident.summaries  1 --config retention.ms=$((30 * DAY_MS))

echo "Topics now present:"
"$TOPICS" --bootstrap-server "$BOOTSTRAP" --list
