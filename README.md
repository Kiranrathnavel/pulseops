# PulseOps — Distributed Incident Management Platform

PulseOps is an event-driven incident management and alerting platform sitting between monitoring systems (Prometheus, Grafana, webhooks) and human on-call responders.

See [pulseops-prd-architecture.md](pulseops-prd-architecture.md) for the complete PRD, architecture diagrams, and phase roadmap.

## Local Development Prerequisites

- Docker Desktop (Docker Engine + Compose v2)
- Java 21 LTS
- Maven Wrapper (`./mvnw` / `mvnw.cmd`) once application modules are initialized
- Node.js 20+ (for Phase 1.11 Operator Console)

## Phase 1.0 — Infrastructure Quick Start

1. Copy the example environment file (optional if already created locally):

   ```bash
   cp .env.example .env
   ```

2. Start PostgreSQL 15, Redis 7, Apache Kafka (KRaft mode), topic initialization, and Keycloak 24:

   ```bash
   docker compose up -d
   ```

3. Verify all services are healthy:

   ```bash
   docker compose ps
   ```

### Infrastructure Endpoints

| Service | Host Port | Purpose |
|---|---|---|
| PostgreSQL 15 | `localhost:5432` | Pre-initialized service DBs (`incident_core_db`, `alert_db`, `rule_db`, `incident_db`, `escalation_db`, `notification_db`, `audit_db`, `keycloak_db`) |
| Redis 7 | `localhost:6379` | Exact deduplication (`SETNX`), API-key cache, rule cache |
| Apache Kafka (KRaft) | `localhost:9092` | Event transport (dual listener: `localhost:9092` host / `kafka:29092` internal) |
| Keycloak 24 | `http://localhost:9090` | OAuth2 / OIDC Identity Provider (`pulseops` realm auto-imported) |

### Verify Kafka Topics & Messaging

```bash
docker exec pulseops-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
```

Produce and consume a test event:

```bash
docker exec -i pulseops-kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic alert.raw <<< '{"event_id":"smoke-1","alert_name":"TestAlert"}'
docker exec pulseops-kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic alert.raw --from-beginning --max-messages 1
```

### Local Development Realm Users (`pulseops` realm)

> Local development only — do not reuse these credentials outside local Compose.

| Username | Password | Realm Roles |
|---|---|---|
| `admin@pulseops.io` | `admin123` | `ADMIN`, `OPERATOR` |
| `operator@pulseops.io` | `operator123` | `OPERATOR` |
| `viewer@pulseops.io` | `viewer123` | `VIEWER` |

## Phase 1.3 & 1.4 — Event-Driven Microservices Stack

Run all unit and Testcontainers integration tests across every module (`pulseops-common`, `eureka-server`, `api-gateway`, `alert-ingestion-service`, `incident-lifecycle-service`):

```bash
./mvnw test
```

Start the full distributed stack (`Postgres`, `Redis`, `Kafka KRaft`, `Keycloak`, `Eureka`, `API Gateway`, `Alert Ingestion`, `Incident Lifecycle`):

```bash
docker compose --profile app up -d --build
```

### Application Endpoints

| Service | Host Port | Purpose |
|---|---|---|
| API Gateway | `http://localhost:8080` | Public entry point (`/api/v1/alerts`, `/api/v1/api-keys`, `/api/v1/incidents`), JWT & API-key auth |
| Eureka Server | `http://localhost:8761` | Local service registry dashboard |
| Keycloak 24 | `http://localhost:9090` | OAuth2 / OIDC provider (`pulseops` realm) |

## Phase Delivery Status

- [x] **Phase 1.0:** Docker Compose infrastructure (PostgreSQL 15, Redis 7, Kafka KRaft, Keycloak 24 + `pulseops` realm)
- [x] **Phase 1.1:** Core monolith (`incident-core`) — Alert ingestion, incident CRUD, Flyway, Testcontainers
- [x] **Phase 1.2:** Keycloak OAuth2 Resource Server + RBAC (`ADMIN`, `OPERATOR`, `VIEWER`, `SERVICE_ACCOUNT` API keys)
- [x] **Phase 1.3:** Microservice split (`eureka-server`, `api-gateway`, `alert-ingestion-service`, `incident-lifecycle-service`)
- [x] **Phase 1.4:** Event-driven ingestion via Apache Kafka (`alert.raw`, versioned `EventEnvelope`, `202 Accepted`, consumer idempotency)
- [ ] **Phase 1.5:** Rule Engine service
- [ ] **Phase 1.6:** Notification Dispatch service + MailHog
- [ ] **Phase 1.7:** Redis deduplication & caching
- [ ] **Phase 1.8:** Escalation service (`FOR UPDATE SKIP LOCKED`)
- [ ] **Phase 1.9:** Transactional Outbox pattern
- [ ] **Phase 1.10:** Formal state machine, Audit ledger & Saga
- [ ] **Phase 1.11:** Next.js Operator Console
