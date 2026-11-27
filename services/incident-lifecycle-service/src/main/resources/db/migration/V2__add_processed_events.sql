CREATE TABLE processed_events (
    event_id     VARCHAR(128) PRIMARY KEY,
    topic        VARCHAR(128) NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL
);
