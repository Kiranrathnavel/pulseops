# PulseOps

[![CI](https://github.com/Kiranrathnavel/pulseops/actions/workflows/ci.yml/badge.svg)](https://github.com/Kiranrathnavel/pulseops/actions/workflows/ci.yml)

Event-driven incident management and alert routing platform built with Java 21, Spring Boot, Apache Kafka, PostgreSQL, Redis, and Keycloak. PulseOps ingests alerts from monitoring webhooks, normalizes and persists payloads, enforces OAuth2/RBAC and API-key authentication at the edge, and drives incident lifecycles asynchronously over Kafka.

## Architecture

```mermaid
flowchart LR
    Prometheus["Monitoring / Webhooks"] -->|POST /webhooks/v1/alerts| GW["API Gateway (:8080)"]
    Client["Operators / API Clients"] -->|JWT / API Key| GW
    KC["Keycloak (:9090)"] -. "OIDC / JWKS" .-> GW
    Eureka["Eureka Server (:8761)"] -. "Service Discovery" .-> GW

    GW --> AIS["Alert Ingestion Service (:8081)"]
    GW --> ILS["Incident Lifecycle Service (:8083)"]

    AIS -->|202 Accepted + publish| Kafka[("Apache Kafka KRaft<br/>alert.raw")]
    AIS --> AlertDB[("PostgreSQL<br/>alert_db")]
    Kafka -->|idempotent consumer| ILS
    ILS --> IncidentDB[("PostgreSQL<br/>incident_db")]
```

### Design Highlights

- **Edge Security & Identity Propagation**: Spring Cloud Gateway terminates Keycloak JWTs and validates hashed service-account API keys (`SHA-256`), strips untrusted headers from callers, and forwards signed identity context (`X-PulseOps-*`) downstream.
- **Event-Driven Ingestion**: `alert-ingestion-service` persists normalized alert records, returns `202 Accepted`, and publishes versioned `EventEnvelope<AlertReceivedEvent>` payloads to Kafka (`alert.raw`).
- **Idempotent Consumers**: `incident-lifecycle-service` tracks processed `event_id` keys in PostgreSQL (`processed_events`) so Kafka redeliveries never duplicate incidents.
- **Database-Per-Service**: Isolated PostgreSQL schemas managed via Flyway (`alert_db`, `incident_db`, `keycloak_db`, plus schemas provisioned for upcoming services).
- **Container-Backed Integration Tests**: Full-stack service tests spin up real PostgreSQL and Kafka containers via Testcontainers rather than H2 mocks.

## Services & Modules

| Module | Port | Status | Responsibility |
|---|---|---|---|
| `libs/pulseops-common` | — | Implemented | Shared domain enums, Kafka topics/envelopes, error responses, gateway header auth filter |
| `services/eureka-server` | `8761` | Implemented | Service registry for internal routing |
| `services/api-gateway` | `8080` | Implemented | Spring Cloud Gateway, JWT resource server, API-key filter, header sanitization |
| `services/alert-ingestion-service` | `8081` | Implemented | Webhook alert ingestion, fingerprinting, API-key management, Kafka producer |
| `services/incident-lifecycle-service` | `8083` | Implemented | Kafka consumer, incident state machine (`OPEN`/`ACK`/`RESOLVED`), annotations |
| `rule-engine-service` | — | Planned | Rule matching & priority assignment from `alert.raw` |
| `escalation-service` | — | Planned | Multi-tier escalation workers using `FOR UPDATE SKIP LOCKED` |
| `notification-service` | — | Planned | Multi-channel dispatch (Email/MailHog, Slack) with DLQ handling |
| `audit-service` | — | Planned | Append-only event ledger & replay API |
| `ops-console` | `3000` | Planned | Next.js operator dashboard |

## Prerequisites

- Docker Engine / Docker Desktop (with Compose v2)
- Java 21 LTS
- Maven Wrapper (`./mvnw` or `mvnw.cmd`)

## Quick Start

### 1. Configure Environment

```bash
cp .env.example .env
```

### 2. Start Infrastructure Only (PostgreSQL, Redis, Kafka KRaft, Keycloak)

```bash
docker compose up -d
docker compose ps
```

### 3. Run the Full Microservices Stack

```bash
docker compose --profile app up -d --build
```

### Service Endpoints

| Service | Address | Purpose |
|---|---|---|
| API Gateway | `http://localhost:8080` | Unified API entry point (`/api/v1/alerts`, `/api/v1/api-keys`, `/api/v1/incidents`, `/webhooks/v1/alerts`) |
| Eureka Dashboard | `http://localhost:8761` | Registered microservice instances |
| Keycloak | `http://localhost:9090` | OIDC realm (`pulseops`) and token issuer |
| PostgreSQL 15 | `localhost:5432` | Backing databases for services |
| Redis 7 | `localhost:6379` | Caching and cooldown/lease store |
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
