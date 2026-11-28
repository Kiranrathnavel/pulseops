# Incident Choreography Saga & Outbox Delivery

PulseOps coordinates incident creation, escalation, operator acknowledgement, notification dispatch, and auto-closure through **choreographed domain events** over Apache Kafka rather than a central blocking orchestrator. Every producer persists domain state changes alongside an `outbox_events` row inside one local PostgreSQL transaction, eliminating dual-write drift between databases and Kafka.

## End-to-End Sequence

```mermaid
sequenceDiagram
    autonumber
    participant WH as Monitoring / Webhook
    participant GW as API Gateway (:8080)
    participant AIS as Alert Ingestion (:8081)
    participant RES as Rule Engine (:8082)
    participant ILS as Incident Lifecycle (:8083)
    participant ESC as Escalation (:8084)
    participant NDS as Notification Dispatch (:8085)
    participant AUD as Audit Service (:8086)
    participant K as Kafka Broker

    WH->>GW: POST /webhooks/v1/alerts (X-PulseOps-Api-Key)
    GW->>AIS: Verify API key, strip caller headers, inject identity
    AIS->>AIS: Tx: save alert + insert outbox_events (alert.raw)
    AIS-->>WH: 202 Accepted

    Note over AIS,K: OutboxPublisher polls every 500ms (FOR UPDATE SKIP LOCKED)
    AIS->>K: Publish alert.raw (key = fingerprint)
    K-->>AUD: Consume alert.raw -> append audit_events (JSONB)

    K-->>RES: Consume alert.raw
    RES->>RES: Evaluate ranked rules (check processed_events)
    RES->>RES: Tx: save evaluation + outbox_events (alert.evaluated)
    RES->>K: Publish alert.evaluated (key = fingerprint)
    K-->>AUD: Consume alert.evaluated -> append audit_events

    K-->>ILS: Consume alert.evaluated
    ILS->>ILS: Redis SETNX storm dedup + Tx: save Incident (FIRING) + outbox
    ILS->>K: Publish incident.created (key = incidentId)
    K-->>AUD: Consume incident.created -> append audit_events

    par Notification & Escalation Fan-Out
        K-->>NDS: Consume incident.created
        NDS->>NDS: SMTP / Slack dispatch + Tx: status + outbox_events
        NDS->>K: Publish notification.dispatched (or notification.failed.dlq)
    and
        K-->>ESC: Consume incident.created
        ESC->>ESC: Schedule Tier-2 / Tier-3 escalation_executions in Postgres
    end
    K-->>AUD: Consume notification.dispatched -> append audit_events

    alt Incident stays unacknowledged past tier delay
        ESC->>ESC: Worker claims due row (FOR UPDATE SKIP LOCKED) + outbox
        ESC->>K: Publish escalation.triggered
        K-->>ILS: Transition FIRING -> ESCALATED -> emit incident.state.changed
        K-->>NDS: Page Tier-2 / Tier-3 responders
        K-->>AUD: Record escalation.triggered & incident.state.changed
    else Operator acknowledges or resolves via API Gateway
        GW->>ILS: PATCH /api/v1/incidents/{id} (ACKNOWLEDGED / RESOLVED)
        ILS->>ILS: Tx: validate state machine + save + outbox (incident.state.changed)
        ILS->>K: Publish incident.state.changed
        K-->>ESC: Cancel remaining pending escalation_executions + outbox
        ESC->>K: Publish escalation.cancelled
        K-->>AUD: Append incident.state.changed & escalation.cancelled
    end

    Note over ILS: IncidentAutoCloseWorker closes RESOLVED incidents past PT24H
    ILS->>K: Publish incident.state.changed (RESOLVED -> CLOSED)
    K-->>AUD: Append final CLOSED transition to audit timeline
```

## Incident State Machine

State transitions are validated inside `IncidentStatus`:

| From State | Allowed Target States | Trigger Source |
|---|---|---|
| `FIRING` | `ACKNOWLEDGED`, `ESCALATED`, `RESOLVED` | Operator API or escalation consumer |
| `ESCALATED` | `ACKNOWLEDGED`, `CRITICAL`, `RESOLVED` | Operator API or higher-tier escalation |
| `CRITICAL` | `ACKNOWLEDGED`, `RESOLVED` | Operator API |
| `ACKNOWLEDGED` | `RESOLVED` | Operator API |
| `RESOLVED` | `CLOSED` | `IncidentAutoCloseWorker` after retention window (`PT24H` default) |
| `CLOSED` | *(none — terminal)* | Rejected with `409 Conflict` (`INVALID_STATE_TRANSITION`) |

## Failure Handling & Guarantees

| Failure Mode | Mitigation Mechanism | Outcome |
|---|---|---|
| **Kafka broker unavailable during ingestion or state change** | `OutboxEventWriter` (`MANDATORY` transaction) stores serialized `EventEnvelope` JSON in each service's `outbox_events` table | Producers return `202 Accepted` / `200 OK`; `OutboxPublisher` buffers rows as `PENDING` and delivers automatically once Kafka recovers |
| **Repeated send failures in `OutboxPublisher`** | Bounded retry counter (`retry_count`) incremented per failed send attempt | Marks exhausted rows `FAILED` with `failed_at` timestamp and truncated `last_error` instead of blocking newer rows forever |
| **Concurrent pollers across service replicas** | `SELECT ... FOR UPDATE SKIP LOCKED` in `OutboxPublisher` and `EscalationJobService` | Multiple replicas poll safely without duplicate Kafka sends or duplicate tier escalations |
| **Duplicate Kafka message delivery** | `processed_events` primary-key tracking in consumers and `audit_events` `event_id` uniqueness | At-least-once broker delivery without duplicate incidents, notifications, or audit entries |
| **Terminal SMTP / Slack dispatch failure** | Exponential backoff retries in `notification-dispatch-service`, then transactional outbox write to `notification.failed.dlq` | Exhausted dispatches leave a queryable attempt record (`FAILED_DLQ`) and emit a dead-letter event |
| **Audit timeline reconstruction** | `audit-service` (`audit-cg`) consumes the 7 core domain topics (excluding `notification.failed.dlq`) | Serves filtered ledger queries (`GET /api/v1/audit/events`) and incident timelines (`GET /api/v1/audit/incidents/{incidentId}/timeline`) |
