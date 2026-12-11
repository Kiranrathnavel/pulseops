# Event-Driven Autoscaling Demo (KEDA + HPA)

## Why Standard CPU HPA Falls Short for Kafka Workers

`alert-ingestion-service` is HTTP-bound, so CPU utilization reacts quickly to burst webhook traffic (`HorizontalPodAutoscaler` scaling `1 -> 5` at `70%` CPU).

Downstream pipeline services (`rule-engine-service`, `incident-lifecycle-service`, `notification-dispatch-service`) are **I/O and Kafka-consumer bound**:
- When `alert.raw` accumulates thousands of queued messages, worker pods often block waiting on PostgreSQL transactions or Redis checks rather than pinning CPU at 100%.
- Relying on CPU alone either scales too late (causing alert-to-notification latency spikes) or fails to scale before lag exceeds SLOs.

KEDA polls Kafka consumer-group lag directly against `kafka.pulseops.svc.cluster.local:9092` and drives ReplicaSets from `1` up to `5` replicas within each topic's partition ceiling (`6` partitions on core alert/incident topics).

## Scaler Inventory

| Workload | Scaler Type | Metric / Topic | Consumer Group | Threshold | Replicas |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `alert-ingestion-service` | Kubernetes HPA (`autoscaling/v2`) | CPU utilization | N/A | `70%` avg CPU | `1` to `5` |
| `rule-engine-service` | KEDA `ScaledObject` (`kafka`) | `alert.raw` lag | `rule-engine-cg` | `100` messages | `1` to `5` |
| `incident-lifecycle-service` | KEDA `ScaledObject` (`kafka`) | `alert.evaluated` lag | `incident-lifecycle-cg` | `100` messages | `1` to `5` |
| `notification-dispatch-service` | KEDA `ScaledObject` (`kafka`) | `incident.created`, `escalation.triggered` lag | `notification-cg` | `50` messages | `1` to `5` |

> NetworkPolicy note: [`network-policies.yaml`](../k8s/network/network-policies.yaml) includes `kafka-keda-metrics-ingress` allowing the `keda` namespace to query `kafka:9092` while keeping default-deny isolation intact.

## Running the 5,000 Alerts/Min Burst Test

1. Deploy KEDA into the cluster:
   ```bash
   helm repo add kedacore https://kedacore.github.io/charts
   helm repo update
   helm install keda kedacore/keda --namespace keda --create-namespace
   ```

2. Deploy PulseOps manifests + KEDA `ScaledObject`s and HPA:
   ```bash
   make k8s-up
   make keda-up
   ```

3. Port-forward the gateway and issue or reuse an ingestion API key (`X-PulseOps-Api-Key`), then run the `k6` script (`84 req/s` ~= `5,040 alerts/min`):
   ```bash
   kubectl -n pulseops port-forward svc/api-gateway 8080:8080
   export K6_API_KEY="<your-api-key>"
   make load-test
   ```

4. Watch KEDA and Kubernetes scale worker replicas in real time:
   ```bash
   watch -n 2 "kubectl -n pulseops get hpa,scaledobjects,pods"
   ```

5. Inspect end-to-end consumer lag, HTTP p95 latency, and distributed traces in Grafana (`kubectl -n pulseops port-forward svc/otel-lgtm 3001:3000`). Once the burst ends and consumer lag drains to zero, KEDA scales workers back down to `1` replica after the `60s` cooldown window.
