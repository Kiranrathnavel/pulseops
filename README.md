# PulseOps

[![CI](https://github.com/Kiranrathnavel/pulseops/actions/workflows/ci.yml/badge.svg)](https://github.com/Kiranrathnavel/pulseops/actions/workflows/ci.yml)

Event-driven incident management and alert routing platform built with Java 21, Spring Boot, Apache Kafka, PostgreSQL, Redis, and Keycloak. PulseOps ingests alerts from monitoring webhooks, evaluates routing rules, suppresses duplicate alert storms, manages incident lifecycles and multi-tier escalations, and dispatches multi-channel notifications asynchronously over Kafka.

## Architecture

```mermaid
flowchart LR
    Prometheus["Monitoring / Webhooks"] -->|POST /webhooks/v1/alerts| GW["API Gateway (:8080)"]
    Client["Operators / API Clients"] -->|JWT / API Key| GW
    KC["Keycloak (:9090)"] -. "OIDC / JWKS" .-> GW
    Eureka["Eureka Server (:8761)"] -. "Service Discovery" .-> GW

    GW --> AIS["Alert Ingestion (:8081)"]
    GW --> RES["Rule Engine (:8082)"]
    GW --> ILS["Incident Lifecycle (:8083)"]
    GW --> ESC["Escalation (:8084)"]
    GW --> NDS["Notification Dispatch (:8085)"]
    GW --> AUD["Audit Service (:8086)"]

    AIS -->|alert.raw| Kafka[("Apache Kafka KRaft")]
    Kafka -->|alert.raw| RES
    RES -->|alert.evaluated| Kafka
    Kafka -->|alert.evaluated| ILS
    ILS -->|incident.created / state.changed| Kafka
    Kafka -->|incident.created / state.changed| ESC
    Kafka -->|incident.created / state.changed / escalation.triggered| NDS
    ESC -->|escalation.triggered / cancelled| Kafka
    Kafka -->|escalation.triggered| ILS
    Kafka -->|7 core domain topics| AUD

    AIS & RES & ILS <--> Redis[("Redis 7<br/>Dedup · Cache")]
    NDS -->|SMTP / Webhook| MailHog["MailHog (:8025) / Slack"]
```

### Design Highlights

- **Edge Security & Identity Propagation**: Spring Cloud Gateway terminates Keycloak JWTs and validates hashed service-account API keys (`SHA-256`), strips caller identity headers, and injects verified context (`X-User-Id`, `X-Roles`) downstream.
- **Transactional Outbox Delivery**: Every Kafka producer writes serialized `EventEnvelope` payloads into a local PostgreSQL `outbox_events` table inside the same `@Transactional` unit as business state changes; `OutboxPublisher` polls `PENDING` rows with `FOR UPDATE SKIP LOCKED` and buffers outages until Kafka recovers.
- **Ranked Rule Filtering**: `rule-engine-service` evaluates incoming `alert.raw` events against ranked rules (glob/regex/label matching) with per-scope rank uniqueness and drops unmatched alert noise before creating incidents.
- **Redis Deduplication & Caching**: Atomic Redis `SETNX` TTL buckets (`dedup:{fingerprint}:{window}`) suppress alert storms without delaying ingestion, paired with a 5-minute Redis Hash API-key cache (`apikey:{hash}`) evicted immediately on revocation and Redis response caching on rule listings (`rule-list:*`).
- **Durable `FOR UPDATE SKIP LOCKED` Escalation & Auto-Close**: `escalation-service` schedules Tier-2/Tier-3 jobs in PostgreSQL, coordinates workers safely with short row leases (`FOR UPDATE SKIP LOCKED`), cancels pending jobs when an incident is acknowledged or resolved, and `incident-lifecycle-service` auto-closes stale `RESOLVED` incidents to `CLOSED`.
- **At-Least-Once Notifications & DLQ**: `notification-dispatch-service` enforces PostgreSQL idempotency on `(source_event_id, recipient, channel)`, retries transient SMTP/Slack failures with exponential backoff, records every attempt, and routes exhausted failures to `notification.failed.dlq`.
- **Immutable Audit Ledger**: `audit-service` consumes the 7 core domain topics into PostgreSQL JSONB (`audit_events`) and reconstructs full incident timelines; see [Saga Flow & Recovery](docs/saga-flow.md).
- **Operator Console UI**: Next.js App Router workspace (`ops-console :3000`) authenticated via Keycloak OIDC PKCE, featuring live triage queues, a slide-over incident inspector backed by `audit-service`, rule/escalation editors, notification DLQ inspection, and a webhook simulator.
- **End-to-End Observability**: Every service exposes `/actuator/prometheus`, emits Logstash-compatible structured JSON logs with `traceId`/`spanId` MDC correlation, and propagates W3C `traceparent` across HTTP, WebFlux Gateway, PostgreSQL `outbox_events`, and Apache Kafka into Grafana `otel-lgtm` and Prometheus.
- **Fault Tolerance & Bulkhead Isolation**: `api-gateway` isolates downstream outages with per-service Resilience4j circuit breakers (`503 SERVICE_UNAVAILABLE` JSON fallbacks), `notification-dispatch-service` separates Email and Slack into independent semaphore bulkheads and circuit breakers, `rule-engine-service` enforces a `100ms` fail-fast `TimeLimiter` on rule evaluation, and `OutboxPublisher` wraps Kafka sends with exponential-backoff retries and a broker circuit breaker.
- **Container-Backed Integration Tests**: Full-stack tests spin up real PostgreSQL, Kafka, Redis, and MailHog containers via Testcontainers.

## Services & Modules

| Module | Port | Status | Responsibility |
|---|---|---|---|
| `libs/pulseops-common` | — | Implemented | Shared domain enums, Kafka topics/envelopes, outbox publisher/writer, error contracts, security auto-config |
| `services/eureka-server` | `8761` | Implemented | Service registry for internal routing |
| `services/api-gateway` | `8080` | Implemented | Spring Cloud Gateway, JWT resource server, API-key filter, header sanitization |
| `services/alert-ingestion-service` | `8081` | Implemented | Webhook alert ingestion, fingerprinting, API-key management + Redis cache, transactional outbox |
| `services/rule-engine-service` | `8082` | Implemented | Rule CRUD, ranked alert evaluation (`alert.raw` to `alert.evaluated`), Redis rule cache |
| `services/incident-lifecycle-service` | `8083` | Implemented | Redis `SETNX` dedup, incident state machine, auto-close worker, escalation & domain events |
| `services/escalation-service` | `8084` | Implemented | On-call directory, escalation policies, durable PostgreSQL `SKIP LOCKED` job workers |
| `services/notification-dispatch-service` | `8085` | Implemented | Email (SMTP/MailHog) + Slack dispatch, exponential backoff retries, attempt log, DLQ |
| `services/audit-service` | `8086` | Implemented | Append-only JSONB event ledger, incident timelines, and topic-isolated Safe Replay API (`/api/v1/replay`) |
| `ops-console` | `3000` | Implemented | Next.js operator dashboard (Keycloak PKCE auth, incident triage, audit timeline, rule/policy admin) |

## Prerequisites

- Docker Engine / Docker Desktop (with Compose v2)
- Java 21 LTS
- Node.js 22 LTS & npm (for `ops-console` development outside Docker)
- Maven Wrapper (`./mvnw` or `mvnw.cmd`)

## Quick Start

### 1. Configure Environment

```bash
cp .env.example .env
```

### 2. Start Infrastructure Only (PostgreSQL, Redis, Kafka KRaft, Keycloak, MailHog)

```bash
docker compose up -d
docker compose ps
```

### 3. Run the Full Microservices Stack

```bash
docker compose --profile app up -d --build
```

### 4. Run with Prometheus, Grafana, and OpenTelemetry (`otel-lgtm`)

```bash
OTEL_TRACING_EXPORT_ENABLED=true docker compose --profile app --profile observability up -d --build
```

### Service Endpoints

| Service | Address | Purpose |
|---|---|---|
| Operator Console | `http://localhost:3000` | Next.js triage dashboard, audit timelines, rules, escalations, and webhook simulator |
| Grafana (`otel-lgtm`) | `http://localhost:3001` | Pre-provisioned `PulseOps Platform Overview` dashboard, Loki logs, Tempo traces (`--profile observability`) |
| Prometheus | `http://localhost:9091` | Scrapes `/actuator/prometheus` across all 8 Java services + evaluates `monitoring/alerts/pulseops-rules.yml` |
| API Gateway | `http://localhost:8080` | Unified API entry point (`/api/v1/alerts`, `/api/v1/rules`, `/api/v1/incidents`, `/api/v1/escalation-policies`, `/api/v1/teams`, `/api/v1/users`, `/api/v1/notifications`, `/api/v1/audit`, `/api/v1/replay`, `/webhooks/v1/alerts`) |
| Eureka Dashboard | `http://localhost:8761` | Registered microservice instances |
| Keycloak | `http://localhost:9090` | OIDC realm (`pulseops`) and token issuer |
| MailHog Web UI | `http://localhost:8025` | Local email inbox inspecting SMTP notifications (SMTP port `1025`) |
| PostgreSQL 15 | `localhost:5432` | Backing databases (`alert_db`, `rule_db`, `incident_db`, `escalation_db`, `notification_db`, `audit_db`, `keycloak_db`) |
| Redis 7 | `localhost:6379` | Deduplication (`SETNX`) and API-key/rule caches |
| Apache Kafka | `localhost:9092` | KRaft event broker (`localhost:9092` host, `kafka:29092` internal) |

> [!NOTE]
> The local Compose Keycloak import provisions development users in the `pulseops` realm (`admin@pulseops.io` / `admin123`, `operator@pulseops.io` / `operator123`, `viewer@pulseops.io` / `viewer123`). These credentials are for local testing only.

## Verification

Run all unit tests and Testcontainers integration tests across every module (requires a running Docker daemon):

```bash
./mvnw verify
```

Smoke-check Kafka topic creation and event flow locally:

```bash
docker exec pulseops-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
```

Inspect exposed Prometheus custom counters directly on any service (e.g. `alert-ingestion-service`, `api-gateway`, `eureka-server`):

```bash
docker compose exec alert-ingestion-service wget -qO- http://localhost:8081/actuator/prometheus | grep pulseops_
```

## Kubernetes, Helm & Autoscaling

PulseOps ships both plain Kustomize manifests ([`k8s/`](k8s)) and a parameterized Helm 3 chart ([`helm/pulseops/`](helm/pulseops)) running in a `restricted` Pod Security namespace with native Kubernetes DNS (`EUREKA_ENABLED=false`), `NetworkPolicy` default-deny segmentation, graceful shutdown, and KEDA Kafka consumer-lag autoscaling ([`k8s/keda/`](k8s/keda)).

```bash
# Validate Kustomize manifests offline
make k8s-validate

# Deploy core stack with Helm (dev overlay) or Kustomize
make helm-up
# or, after creating pulseops-secrets from k8s/base/02-secrets.yaml.example:
make k8s-up && make keda-up

# Run the 5,000 alerts/min k6 burst load test against API Gateway
export K6_API_KEY="<your-api-key>"
make load-test
```

## Safe Event Replay API

Administrators (`ADMIN` role) can preview (`dry_run=true`) or republish historical audit windows (`start_time`, `end_time`, optional `source_filter`) onto isolated `replay.<topic>` topics without triggering live email or Slack notifications (`X-PulseOps-Notification-Side-Effects: disabled`):

```bash
curl -X POST http://localhost:8080/api/v1/replay \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"start_time":"2026-12-01T00:00:00Z","end_time":"2026-12-01T01:00:00Z","source_filter":"prometheus","dry_run":true}'
```

## Documentation & CI/CD

- **Architecture & Decisions**: [Architecture Reference](docs/architecture.md), [Saga Flow & Recovery](docs/saga-flow.md), [KEDA Scaling Demo](docs/scaling-demo.md), and [ADRs 001–010](docs/adr/ADR-001.md)
- **API Testing**: [Postman Collection](docs/postman/pulseops.postman_collection.json)
- **Changelog & Releases**: [CHANGELOG.md](CHANGELOG.md), [CI Workflow](.github/workflows/ci.yml), [GHCR Release Workflow](.github/workflows/release.yml), and [Kubernetes Deploy Workflow](.github/workflows/deploy.yml)
