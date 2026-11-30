-- history-service schema (applied idempotently at startup by SchemaInitializer; one statement per ';').
-- Query-first modelling: one table per access pattern, data duplicated on purpose.

CREATE KEYSPACE IF NOT EXISTS dhanprahari
  WITH replication = {'class': 'SimpleStrategy', 'replication_factor': 1};

-- "Show my statement for November": partition = one account-month, so a partition stays bounded
-- (an account's lifetime would grow without limit) and a month's statement is ONE partition read.
CREATE TABLE IF NOT EXISTS dhanprahari.txns_by_account (
    account_id        text,
    yyyymm            int,
    ts                timestamp,
    txn_id            text,
    amount_paise      bigint,
    channel           text,
    merchant_id       text,
    merchant_category text,
    decision          text,
    reasons           text,
    outcome           text,
    bank              text,
    outcome_at        timestamp,
    PRIMARY KEY ((account_id, yyyymm), ts, txn_id)
) WITH CLUSTERING ORDER BY (ts DESC, txn_id ASC);

-- "What happened at merchant X today": partition = merchant-day (hot merchants would overflow a month).
CREATE TABLE IF NOT EXISTS dhanprahari.txns_by_merchant (
    merchant_id       text,
    yyyymmdd          int,
    ts                timestamp,
    txn_id            text,
    account_id        text,
    amount_paise      bigint,
    channel           text,
    decision          text,
    outcome           text,
    bank              text,
    PRIMARY KEY ((merchant_id, yyyymmdd), ts, txn_id)
) WITH CLUSTERING ORDER BY (ts DESC, txn_id ASC);
