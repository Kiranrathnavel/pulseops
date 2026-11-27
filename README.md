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

## Phase 1.1 — Core Application (`incident-core`)

Run unit and Testcontainers integration tests:

```bash
./mvnw test
```

Run `incident-core` alongside PostgreSQL in Docker Compose:

```bash
docker compose --profile app up -d --build
```

Smoke-test the REST API:

```bash
curl -s -X POST http://localhost:8080/api/v1/alerts \
  -H "Content-Type: application/json" \
  -d '{
    "event_id": "evt-demo-001",
    "occurred_at": "2026-11-27T12:00:00Z",
    "source": "prometheus",
    "alert_name": "HighErrorRate",
    "severity": "CRITICAL",
    "labels": {"service": "payments-api", "env": "prod"},
    "payload": {"error_rate": 0.99}
  }'
```

## Phase Delivery Status

- [x] **Phase 1.0:** Docker Compose infrastructure (PostgreSQL 15, Redis 7, Kafka KRaft, Keycloak 24 + `pulseops` realm)
- [x] **Phase 1.1:** Core monolith (`incident-core`) — Alert ingestion, incident CRUD, Flyway, Testcontainers, Docker Compose app profile
- [ ] **Phase 1.2:** Spring Security OAuth2 Resource Server + RBAC
- [ ] **Phase 1.3:** Microservice split + Eureka + Spring Cloud Gateway
- [ ] **Phase 1.4:** Event-driven ingestion via Kafka
- [ ] **Phase 1.5:** Rule Engine service
- [ ] **Phase 1.6:** Notification Dispatch service + MailHog
- [ ] **Phase 1.7:** Redis deduplication & caching
- [ ] **Phase 1.8:** Escalation service (`FOR UPDATE SKIP LOCKED`)
- [ ] **Phase 1.9:** Transactional Outbox pattern
- [ ] **Phase 1.10:** Formal state machine, Audit ledger & Saga
- [ ] **Phase 1.11:** Next.js Operator Console
