-- rules-service schema. One row per rule (current state) + immutable versions + append-only audit.

CREATE TABLE limit_rule (
    rule_id         VARCHAR(64) PRIMARY KEY,
    current_version INT         NOT NULL,
    active          BOOLEAN     NOT NULL,          -- false after DELETE (history is kept)
    updated_at      TIMESTAMPTZ NOT NULL
);

CREATE TABLE rule_version (
    id         BIGSERIAL PRIMARY KEY,
    rule_id    VARCHAR(64) NOT NULL REFERENCES limit_rule (rule_id),
    version    INT         NOT NULL,
    definition JSONB       NOT NULL,               -- validated against contracts/rule-schema.json
    created_by VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (rule_id, version)
);

CREATE TABLE rule_audit (
    id      BIGSERIAL PRIMARY KEY,
    rule_id VARCHAR(64) NOT NULL,
    version INT         NOT NULL,
    action  VARCHAR(16) NOT NULL,                  -- CREATED | UPDATED | DELETED
    actor   VARCHAR(64) NOT NULL,
    at      TIMESTAMPTZ NOT NULL
);

CREATE INDEX rule_audit_rule_id_idx ON rule_audit (rule_id, at DESC);
