# PulseOps Architecture Reference

## System Topology

```mermaid
flowchart TB
    subgraph Clients["External Clients & Sources"]
        Webhooks["Monitoring Webhooks<br/>(Prometheus, Grafana, k6)"]
        Operators["Operators & SREs<br/>(Keycloak OIDC PKCE)"]
    end

    subgraph Edge["Edge Layer (Kubernetes LoadBalancer / Compose Edge)"]
        Console["ops-console :3000<br/>(Next.js 15 App Router)"]
        Gateway["api-gateway :8080<br/>(Spring Cloud Gateway + JWT + API Key)"]
        KC["Keycloak :9090 -> :8080<br/>(OIDC / JWKS)"]
    end

    subgraph Core["Event-Driven Core Services (Private ClusterIP)"]
        AIS["alert-ingestion-service :8081<br/>(HPA 1..5)"]
        RES["rule-engine-service :8082<br/>(KEDA 1..5)"]
        ILS["incident-lifecycle-service :8083<br/>(KEDA 1..5)"]
        ESC["escalation-service :8084<br/>(SKIP LOCKED Timers)"]
        NDS["notification-dispatch-service :8085<br/>(KEDA 1..5, Bulkhead/CB)"]
        AUD["audit-service :8086<br/>(Audit Ledger + Safe Replay)"]
    end

    subgraph Data["Messaging, State & Observability"]
        Kafka[("Apache Kafka KRaft<br/>Domain + replay.* Topics")]
        PG[("PostgreSQL 15<br/>7 Isolated DBs")]
        Redis[("Redis 7<br/>SETNX Dedup + Cache")]
        Obs["Prometheus + Grafana otel-lgtm<br/>(OTLP + Loki + Tempo)"]
    end

    Operators --> Console --> Gateway
    Operators -->|Direct REST / Postman| Gateway
    Webhooks -->|X-PulseOps-Api-Key| Gateway
    Gateway -.->|JWKS| KC
    Gateway -->|Verify Key| AIS
    Gateway --> AIS & RES & ILS & ESC & NDS & AUD

    AIS -->|alert.raw| Kafka
    Kafka -->|alert.raw| RES
    RES -->|alert.evaluated| Kafka
    Kafka -->|alert.evaluated| ILS
    ILS -->|incident.created / state.changed| Kafka
    Kafka -->|incident.created / state.changed| ESC
    ESC -->|escalation.triggered / cancelled| Kafka
    Kafka -->|incident.* / escalation.triggered| NDS
    Kafka -->|7 live domain topics| AUD
    AUD -.->|POST /api/v1/replay| Kafka

    AIS & RES & ILS & ESC & NDS & AUD <--> PG
    AIS & RES & ILS & NDS <--> Redis
    Gateway & Core -.->|OTLP + /actuator/prometheus| Obs
```

## Kafka Topic Inventory

| Topic | Partitions | Producer | Primary Consumers | Notes |
| :--- | :---: | :--- | :--- | :--- |
| `alert.raw` | 6 | `alert-ingestion-service` | `rule-engine-service`, `audit-service` | Canonical ingested webhook payloads |
| `alert.evaluated` | 6 | `rule-engine-service` | `incident-lifecycle-service`, `audit-service` | Rule classification + priority + dedup window |
| `incident.created` | 6 | `incident-lifecycle-service` | `escalation-service`, `notification-dispatch-service`, `audit-service` | Triggers Tier-1 notifications and escalation timers |
| `incident.state.changed` | 6 | `incident-lifecycle-service` | `escalation-service`, `notification-dispatch-service`, `audit-service` | Cancels pending escalations on ack/resolve |
| `escalation.triggered` | 3 | `escalation-service` | `incident-lifecycle-service`, `notification-dispatch-service`, `audit-service` | Drives multi-tier escalation paging |
| `escalation.cancelled` | 3 | `escalation-service` | `audit-service` | Audit record when ack/resolve stops escalation |
| `notification.dispatched` | 3 | `notification-dispatch-service` | `audit-service` | Recorded SMTP/Slack delivery results |
| `notification.failed.dlq` | 1 | `notification-dispatch-service` | Operator inspection / alerting | Exhausted notification deliveries after retries |
| `replay.<domain-topic>` | 3 | `audit-service` | Offline sandboxes / reprocessing tools | Isolated replay stream with `X-PulseOps-Notification-Side-Effects=disabled` |

## Key Engineering References

- [Saga Flow & Failure Recovery](saga-flow.md)
- [Event-Driven Autoscaling with KEDA & k6](scaling-demo.md)
- [Architecture Decision Records (ADR-001 through ADR-010)](adr/ADR-001.md)
- [Postman API Collection](postman/pulseops.postman_collection.json)
