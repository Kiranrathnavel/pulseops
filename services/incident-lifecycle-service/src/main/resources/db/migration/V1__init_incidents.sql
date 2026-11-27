CREATE TABLE incidents (
    id                UUID PRIMARY KEY,
    alert_fingerprint VARCHAR(64)  NOT NULL,
    title             VARCHAR(255) NOT NULL,
    source            VARCHAR(100) NOT NULL,
    alert_name        VARCHAR(200) NOT NULL,
    priority          VARCHAR(10)  NOT NULL,
    status            VARCHAR(32)  NOT NULL,
    acknowledged_by   VARCHAR(128),
    acknowledged_at   TIMESTAMPTZ,
    resolved_by       VARCHAR(128),
    resolved_at       TIMESTAMPTZ,
    closed_at         TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL,
    version           BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT chk_incidents_priority CHECK (priority IN ('P1', 'P2', 'P3', 'P4')),
    CONSTRAINT chk_incidents_status CHECK (status IN ('FIRING', 'ACKNOWLEDGED', 'ESCALATED', 'CRITICAL', 'RESOLVED', 'CLOSED'))
);

CREATE TABLE incident_annotations (
    id          UUID PRIMARY KEY,
    incident_id UUID         NOT NULL REFERENCES incidents(id) ON DELETE CASCADE,
    author      VARCHAR(128) NOT NULL,
    note        TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_incidents_status_created_at ON incidents (status, created_at DESC);
CREATE INDEX idx_incidents_fingerprint ON incidents (alert_fingerprint);
CREATE INDEX idx_annotations_incident_id ON incident_annotations (incident_id, created_at ASC);
