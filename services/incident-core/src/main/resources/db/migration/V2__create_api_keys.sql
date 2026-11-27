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

CREATE INDEX idx_api_keys_prefix_active ON api_keys (key_prefix, active);
