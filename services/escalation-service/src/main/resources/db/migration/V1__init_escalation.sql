CREATE TABLE oncall_users (
    id                UUID PRIMARY KEY,
    username          VARCHAR(128) NOT NULL UNIQUE,
    email             VARCHAR(255) NOT NULL,
    display_name      VARCHAR(150) NOT NULL,
    slack_webhook_url VARCHAR(512),
    active            BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL
);

CREATE TABLE teams (
    id          UUID PRIMARY KEY,
    name        VARCHAR(128) NOT NULL UNIQUE,
    description VARCHAR(500),
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL
);

CREATE TABLE team_members (
    team_id    UUID    NOT NULL REFERENCES teams(id) ON DELETE CASCADE,
    user_id    UUID    NOT NULL REFERENCES oncall_users(id) ON DELETE CASCADE,
    tier_order INTEGER NOT NULL DEFAULT 1,
    PRIMARY KEY (team_id, user_id),
    CONSTRAINT chk_team_member_tier CHECK (tier_order >= 1)
);

CREATE TABLE escalation_policies (
    id                 UUID PRIMARY KEY,
    name               VARCHAR(150) NOT NULL UNIQUE,
    team_id            UUID REFERENCES teams(id),
    tier1_wait_seconds INTEGER      NOT NULL DEFAULT 300,
    tier2_wait_seconds INTEGER      NOT NULL DEFAULT 300,
    tier2_user_id      UUID REFERENCES oncall_users(id),
    tier3_user_id      UUID REFERENCES oncall_users(id),
    is_default         BOOLEAN      NOT NULL DEFAULT FALSE,
    active             BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_tier1_wait CHECK (tier1_wait_seconds > 0),
    CONSTRAINT chk_tier2_wait CHECK (tier2_wait_seconds > 0)
);

CREATE UNIQUE INDEX uq_escalation_default_policy
    ON escalation_policies (is_default)
    WHERE is_default = TRUE;

CREATE TABLE escalation_jobs (
    id                 UUID PRIMARY KEY,
    incident_id        UUID         NOT NULL,
    incident_title     VARCHAR(255) NOT NULL,
    priority           VARCHAR(10)  NOT NULL,
    policy_id          UUID         NOT NULL REFERENCES escalation_policies(id),
    tier               INTEGER      NOT NULL,
    next_escalation_at TIMESTAMPTZ  NOT NULL,
    status             VARCHAR(32)  NOT NULL,
    lease_owner        VARCHAR(128),
    lease_until        TIMESTAMPTZ,
    last_triggered_at  TIMESTAMPTZ,
    completed_at       TIMESTAMPTZ,
    version            BIGINT       NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_escalation_job_tier CHECK (tier IN (2, 3)),
    CONSTRAINT chk_escalation_job_status CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'))
);

CREATE INDEX idx_escalation_jobs_due
    ON escalation_jobs (next_escalation_at ASC)
    WHERE status IN ('PENDING', 'IN_PROGRESS');

CREATE UNIQUE INDEX uq_active_job_per_incident
    ON escalation_jobs (incident_id)
    WHERE status IN ('PENDING', 'IN_PROGRESS');

CREATE TABLE processed_events (
    event_id     VARCHAR(128) PRIMARY KEY,
    topic        VARCHAR(128) NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL
);
