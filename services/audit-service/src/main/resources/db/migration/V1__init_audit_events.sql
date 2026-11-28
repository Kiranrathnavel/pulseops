CREATE TABLE audit_events (
    id                UUID PRIMARY KEY,
    event_id          VARCHAR(128) NOT NULL,
    topic             VARCHAR(128) NOT NULL,
    schema_version    VARCHAR(16)  NOT NULL,
    event_type        VARCHAR(64)  NOT NULL,
    trace_id          VARCHAR(128),
    incident_id       UUID,
    alert_fingerprint VARCHAR(64),
    occurred_at       TIMESTAMPTZ  NOT NULL,
    produced_at       TIMESTAMPTZ  NOT NULL,
    recorded_at       TIMESTAMPTZ  NOT NULL,
    payload           JSONB        NOT NULL,
    CONSTRAINT uq_audit_topic_event UNIQUE (topic, event_id)
);

CREATE INDEX idx_audit_incident_timeline
    ON audit_events (incident_id, occurred_at ASC, recorded_at ASC);

CREATE INDEX idx_audit_trace_timeline
    ON audit_events (trace_id, occurred_at ASC, recorded_at ASC)
    WHERE trace_id IS NOT NULL;

CREATE INDEX idx_audit_topic_recorded
    ON audit_events (topic, recorded_at DESC);
