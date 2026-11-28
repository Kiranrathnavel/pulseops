CREATE TABLE notifications (
    id              UUID PRIMARY KEY,
    source_event_id VARCHAR(128) NOT NULL,
    incident_id     UUID         NOT NULL,
    event_type      VARCHAR(64)  NOT NULL,
    channel         VARCHAR(32)  NOT NULL,
    recipient       VARCHAR(255) NOT NULL,
    subject         VARCHAR(255),
    body            TEXT         NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    attempts        INTEGER      NOT NULL DEFAULT 0,
    last_error      TEXT,
    dispatched_at   TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_notifications_idempotency UNIQUE (source_event_id, recipient, channel),
    CONSTRAINT chk_notifications_channel CHECK (channel IN ('EMAIL', 'SLACK')),
    CONSTRAINT chk_notifications_status CHECK (status IN ('PENDING', 'SENT', 'FAILED_DLQ'))
);

CREATE INDEX idx_notifications_incident_created ON notifications (incident_id, created_at DESC);
CREATE INDEX idx_notifications_status_created ON notifications (status, created_at DESC);

CREATE TABLE notification_attempts (
    id              UUID PRIMARY KEY,
    notification_id UUID        NOT NULL REFERENCES notifications(id) ON DELETE CASCADE,
    attempt_number  INTEGER     NOT NULL,
    status          VARCHAR(32) NOT NULL,
    error_message   TEXT,
    attempted_at    TIMESTAMPTZ NOT NULL,
    CONSTRAINT chk_attempts_status CHECK (status IN ('SUCCESS', 'FAILED'))
);

CREATE INDEX idx_notification_attempts_notif_id ON notification_attempts (notification_id, attempt_number ASC);
