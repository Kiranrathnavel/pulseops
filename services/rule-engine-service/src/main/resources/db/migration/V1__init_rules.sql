CREATE TABLE rules (
    id                   UUID PRIMARY KEY,
    name                 VARCHAR(150) NOT NULL UNIQUE,
    rank                 INTEGER      NOT NULL,
    scope                VARCHAR(64)  NOT NULL DEFAULT 'default',
    source_pattern       VARCHAR(128),
    severity_pattern     VARCHAR(64),
    label_conditions     JSONB        NOT NULL DEFAULT '{}'::jsonb,
    priority_mapping     VARCHAR(10)  NOT NULL,
    dedup_window_seconds INTEGER      NOT NULL DEFAULT 300,
    escalation_policy_id UUID,
    active               BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by           VARCHAR(128),
    created_at           TIMESTAMPTZ  NOT NULL,
    updated_at           TIMESTAMPTZ  NOT NULL,
    version              BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT chk_rules_priority CHECK (priority_mapping IN ('P1', 'P2', 'P3', 'P4')),
    CONSTRAINT chk_rules_rank CHECK (rank >= 0),
    CONSTRAINT chk_rules_dedup_window CHECK (dedup_window_seconds > 0)
);

CREATE UNIQUE INDEX uq_rules_scope_rank_active ON rules (scope, rank) WHERE active = TRUE;
CREATE INDEX idx_rules_active_rank ON rules (rank ASC, created_at ASC) WHERE active = TRUE;

CREATE TABLE processed_events (
    event_id     VARCHAR(128) PRIMARY KEY,
    topic        VARCHAR(128) NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL
);
