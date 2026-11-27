CREATE TABLE alerts (
    id                UUID PRIMARY KEY,
    event_id          VARCHAR(128) NOT NULL UNIQUE,
    occurred_at       TIMESTAMPTZ  NOT NULL,
    received_at       TIMESTAMPTZ  NOT NULL,
    source            VARCHAR(100) NOT NULL,
    alert_name        VARCHAR(200) NOT NULL,
    severity          VARCHAR(20)  NOT NULL,
    alert_fingerprint VARCHAR(64)  NOT NULL,
    labels            JSONB        NOT NULL DEFAULT '{}'::jsonb,
    payload           JSONB,
    raw_envelope      JSONB        NOT NULL,
    incident_id       UUID,
    CONSTRAINT chk_alerts_severity CHECK (severity IN ('CRITICAL', 'HIGH', 'WARNING', 'INFO'))
);

CREATE TABLE api_keys (
    id          UUID PRIMARY KEY,
    name        VARCHAR(100) NOT NULL UNIQUE,
    key_prefix  VARCHAR(16)  NOT NULL UNIQUE,
    key_salt    VARCHAR(64)  NOT NULL,
    key_hash    VARCHAR(64)  NOT NULL,
    roles       VARCHAR(100) NOT NULL,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by  VARCHAR(128) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    revoked_at  TIMESTAMPTZ
);

CREATE INDEX idx_alerts_fingerprint ON alerts (alert_fingerprint);
CREATE INDEX idx_api_keys_prefix_active ON api_keys (key_prefix, active);
