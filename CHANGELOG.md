# Changelog

All notable releases and engineering milestones for PulseOps are tracked in this file.

## [1.0.0] - 2026-12-11

### Added
- **Safe Replay API (`audit-service` + `api-gateway`)**: Added `POST /api/v1/replay` (`start_time`, `end_time`, `source_filter`, `dry_run`) restricted to `ADMIN`, publishing matched domain envelopes exclusively onto isolated `replay.<topic>` topics with `X-PulseOps-Replay=true` and `X-PulseOps-Notification-Side-Effects=disabled` headers.
- **Kubernetes Deployment & Helm 3 Chart**: Added root Kustomize deployment ([`k8s/`](k8s)) and full Helm chart ([`helm/pulseops/`](helm/pulseops)) with `restricted` PodSecurity labels, numeric UID `10001` workloads, native Kubernetes DNS service discovery (`EUREKA_ENABLED=false`), graceful shutdown, readiness probe groups, `NetworkPolicy` default-deny segmentation, and root [`Makefile`](Makefile).
- **Event-Driven KEDA Autoscaling & Load Testing**: Added Kafka consumer-lag `ScaledObject`s for `rule-engine-service`, `incident-lifecycle-service`, and `notification-dispatch-service`, CPU `HorizontalPodAutoscaler` for `alert-ingestion-service`, [`alert-ingestion-load.js`](load-tests/k6/alert-ingestion-load.js) (`5,000+` alerts/min burst test), and [`scaling-demo.md`](docs/scaling-demo.md).
- **Release & Deploy Workflows**: Added SHA-pinned [`.github/workflows/release.yml`](.github/workflows/release.yml) (GHCR multi-service container publishing gated on green CI) and [`.github/workflows/deploy.yml`](.github/workflows/deploy.yml) (`workflow_dispatch` Helm rollout with dry-run validation), plus Kustomize and Helm validation inside [`.github/workflows/ci.yml`](.github/workflows/ci.yml).
- **Architecture & API Documentation**: Added Architecture Decision Records ([`ADR-001`](docs/adr/ADR-001.md) through [`ADR-010`](docs/adr/ADR-010.md)), [`docs/architecture.md`](docs/architecture.md), and Postman collection [`docs/postman/pulseops.postman_collection.json`](docs/postman/pulseops.postman_collection.json).

### Changed
- Tightened transactional boundaries in [`AlertEvaluationService`](services/rule-engine-service/src/main/java/io/pulseops/rules/service/AlertEvaluationService.java), [`IncidentService`](services/incident-lifecycle-service/src/main/java/io/pulseops/incident/service/IncidentService.java), [`EscalationJobService`](services/escalation-service/src/main/java/io/pulseops/escalation/service/EscalationJobService.java), [`NotificationDispatchService`](services/notification-dispatch-service/src/main/java/io/pulseops/notification/service/NotificationDispatchService.java), and [`OutboxPublisher`](libs/pulseops-common/src/main/java/io/pulseops/common/outbox/OutboxPublisher.java).
- Hardened webhook URL validation against SSRF metadata endpoints and prevented empty-authority gateway propagation from bypassing downstream role enforcement.
