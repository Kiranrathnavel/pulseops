import type {
  AddTeamMemberPayload,
  AlertIngestPayload,
  AlertIngestResponse,
  ApiKeySummary,
  AuditEvent,
  CreateApiKeyResponse,
  CreateTeamPayload,
  CreateUserPayload,
  EscalationJob,
  EscalationPolicy,
  IncidentAnnotation,
  IncidentDetail,
  IncidentPriority,
  IncidentStatus,
  NotificationRecord,
  OnCallUser,
  PageResponse,
  PolicyUpsertPayload,
  RoutingRule,
  RuleUpsertPayload,
  Team,
  UpdateIncidentPayload,
} from "./types";
import { INCIDENT_ALLOWED_TRANSITIONS } from "./types";

function minutesAgo(mins: number): string {
  return new Date(Date.now() - mins * 60_000).toISOString();
}

function makeUuid(suffix: string): string {
  return `10000000-0000-4000-8000-${suffix.padStart(12, "0")}`;
}

interface SandboxDatabase {
  users: OnCallUser[];
  teams: Team[];
  policies: EscalationPolicy[];
  rules: RoutingRule[];
  incidents: IncidentDetail[];
  jobs: EscalationJob[];
  notifications: NotificationRecord[];
  auditEvents: AuditEvent[];
  apiKeys: ApiKeySummary[];
  seq: number;
}

function createInitialDb(): SandboxDatabase {
  const arjunId = makeUuid("u1");
  const rajanId = makeUuid("u2");
  const priyaId = makeUuid("u3");
  const teamCoreId = makeUuid("t1");
  const teamPaymentsId = makeUuid("t2");
  const policyDefaultId = makeUuid("p1");
  const policyPaymentsId = makeUuid("p2");

  const inc1Id = makeUuid("i1");
  const inc2Id = makeUuid("i2");
  const inc3Id = makeUuid("i3");
  const inc4Id = makeUuid("i4");
  const inc5Id = makeUuid("i5");

  const fp1 = "a9f4c821b09e1178c5d23f41a9b8e112c34d567890abcdef1234567890abcdef";
  const fp2 = "b7e21d90441f90c2a88d4109f6c31a7e29b104c87f22e90134d567890abcdef0";
  const fp3 = "c4d88210e5a7f9031b4d8290e6c71a2f890b1234567890abcdef1234567890ab";
  const fp4 = "d1a774019c2e8b304f5a67128d9e0f1234567890abcdef1234567890abcdef12";
  const fp5 = "e5b901234c6d78901234567890abcdef1234567890abcdef1234567890abcdef";

  return {
    seq: 100,
    users: [
      {
        id: arjunId,
        username: "admin@pulseops.io",
        email: "admin@pulseops.io",
        display_name: "Arjun Mehta (Staff SRE)",
        slack_webhook_url: "https://hooks.slack.com/services/T00/B00/arjun",
        active: true,
        created_at: minutesAgo(2880),
      },
      {
        id: rajanId,
        username: "operator@pulseops.io",
        email: "operator@pulseops.io",
        display_name: "Rajan Kumar (Primary On-Call)",
        slack_webhook_url: "https://hooks.slack.com/services/T00/B00/rajan",
        active: true,
        created_at: minutesAgo(2600),
      },
      {
        id: priyaId,
        username: "viewer@pulseops.io",
        email: "viewer@pulseops.io",
        display_name: "Priya Nair (Platform Lead)",
        slack_webhook_url: null,
        active: true,
        created_at: minutesAgo(2400),
      },
    ],
    teams: [
      {
        id: teamCoreId,
        name: "Core Infrastructure",
        description: "Database, Redis cache, and Kafka KRaft cluster ownership",
        members: [
          { user_id: rajanId, username: "operator@pulseops.io", email: "operator@pulseops.io", tier_order: 1 },
          { user_id: arjunId, username: "admin@pulseops.io", email: "admin@pulseops.io", tier_order: 2 },
        ],
        created_at: minutesAgo(2200),
      },
      {
        id: teamPaymentsId,
        name: "Payments & Gateway",
        description: "Checkout ledger APIs and settlement edge latency",
        members: [
          { user_id: rajanId, username: "operator@pulseops.io", email: "operator@pulseops.io", tier_order: 1 },
          { user_id: priyaId, username: "viewer@pulseops.io", email: "viewer@pulseops.io", tier_order: 2 },
        ],
        created_at: minutesAgo(2100),
      },
    ],
    policies: [
      {
        id: policyDefaultId,
        name: "Production P1 Immediate Page",
        team_id: teamCoreId,
        tier1_wait_seconds: 180,
        tier2_wait_seconds: 300,
        tier2_user_id: arjunId,
        tier3_user_id: priyaId,
        is_default: true,
        active: true,
        created_at: minutesAgo(1800),
        updated_at: minutesAgo(900),
      },
      {
        id: policyPaymentsId,
        name: "Payments Edge Latency Policy",
        team_id: teamPaymentsId,
        tier1_wait_seconds: 300,
        tier2_wait_seconds: 600,
        tier2_user_id: priyaId,
        tier3_user_id: arjunId,
        is_default: false,
        active: true,
        created_at: minutesAgo(1440),
        updated_at: minutesAgo(720),
      },
    ],
    rules: [
      {
        id: makeUuid("r1"),
        name: "Production Database Disk Exhaustion",
        rank: 1,
        scope: "global",
        source_pattern: "prometheus",
        severity_pattern: "CRITICAL",
        label_conditions: { env: "prod", component: "postgres" },
        priority_mapping: "P1",
        dedup_window_seconds: 300,
        escalation_policy_id: policyDefaultId,
        active: true,
        created_by: "admin@pulseops.io",
        created_at: minutesAgo(1600),
        updated_at: minutesAgo(800),
        version: 1,
      },
      {
        id: makeUuid("r2"),
        name: "Checkout API High p99 Latency",
        rank: 2,
        scope: "global",
        source_pattern: "prometheus",
        severity_pattern: "HIGH",
        label_conditions: { service: "checkout-api" },
        priority_mapping: "P2",
        dedup_window_seconds: 300,
        escalation_policy_id: policyPaymentsId,
        active: true,
        created_by: "admin@pulseops.io",
        created_at: minutesAgo(1400),
        updated_at: minutesAgo(600),
        version: 1,
      },
      {
        id: makeUuid("r3"),
        name: "Kafka Consumer Group Lag Warning",
        rank: 3,
        scope: "global",
        source_pattern: "grafana",
        severity_pattern: "WARNING",
        label_conditions: { cluster: "kraft-prod" },
        priority_mapping: "P3",
        dedup_window_seconds: 600,
        escalation_policy_id: policyDefaultId,
        active: true,
        created_by: "admin@pulseops.io",
        created_at: minutesAgo(1200),
        updated_at: minutesAgo(500),
        version: 0,
      },
    ],
    incidents: [
      {
        id: inc1Id,
        alert_fingerprint: fp1,
        title: "[prometheus] DiskUsageCritical on pg-primary-01",
        source: "prometheus",
        alert_name: "DiskUsageCritical",
        priority: "P1",
        status: "FIRING",
        acknowledged_by: null,
        acknowledged_at: null,
        resolved_by: null,
        resolved_at: null,
        closed_at: null,
        created_at: minutesAgo(4),
        updated_at: minutesAgo(4),
        version: 0,
        annotations: [],
      },
      {
        id: inc2Id,
        alert_fingerprint: fp2,
        title: "[prometheus] CheckoutP99LatencyExceeded on eu-west-1",
        source: "prometheus",
        alert_name: "CheckoutP99LatencyExceeded",
        priority: "P1",
        status: "ESCALATED",
        acknowledged_by: null,
        acknowledged_at: null,
        resolved_by: null,
        resolved_at: null,
        closed_at: null,
        created_at: minutesAgo(14),
        updated_at: minutesAgo(8),
        version: 1,
        annotations: [
          {
            id: makeUuid("n1"),
            author: "escalation-service",
            note: "Escalated to Tier 2 (admin@pulseops.io) after Tier 1 SLA elapsed",
            created_at: minutesAgo(8),
          },
        ],
      },
      {
        id: inc3Id,
        alert_fingerprint: fp3,
        title: "[grafana] KafkaConsumerLagHigh on incident-lifecycle-cg",
        source: "grafana",
        alert_name: "KafkaConsumerLagHigh",
        priority: "P2",
        status: "ACKNOWLEDGED",
        acknowledged_by: "operator@pulseops.io",
        acknowledged_at: minutesAgo(19),
        resolved_by: null,
        resolved_at: null,
        closed_at: null,
        created_at: minutesAgo(28),
        updated_at: minutesAgo(19),
        version: 1,
        annotations: [
          {
            id: makeUuid("n2"),
            author: "operator@pulseops.io",
            note: "Rebalancing consumer partition 3; lag draining steadily",
            created_at: minutesAgo(18),
          },
        ],
      },
      {
        id: inc4Id,
        alert_fingerprint: fp4,
        title: "[datadog] RedisEvictionSpike on session-cache-02",
        source: "datadog",
        alert_name: "RedisEvictionSpike",
        priority: "P3",
        status: "RESOLVED",
        acknowledged_by: "operator@pulseops.io",
        acknowledged_at: minutesAgo(85),
        resolved_by: "operator@pulseops.io",
        resolved_at: minutesAgo(42),
        closed_at: null,
        created_at: minutesAgo(95),
        updated_at: minutesAgo(42),
        version: 2,
        annotations: [
          {
            id: makeUuid("n3"),
            author: "operator@pulseops.io",
            note: "Raised maxmemory threshold to 4GB and evicted stale key TTLs",
            created_at: minutesAgo(42),
          },
        ],
      },
      {
        id: inc5Id,
        alert_fingerprint: fp5,
        title: "[prometheus] PodCrashLoopBackOff on settlement-worker",
        source: "prometheus",
        alert_name: "PodCrashLoopBackOff",
        priority: "P2",
        status: "CLOSED",
        acknowledged_by: "admin@pulseops.io",
        acknowledged_at: minutesAgo(1620),
        resolved_by: "admin@pulseops.io",
        resolved_at: minutesAgo(1560),
        closed_at: minutesAgo(120),
        created_at: minutesAgo(1650),
        updated_at: minutesAgo(120),
        version: 3,
        annotations: [],
      },
    ],
    jobs: [
      {
        id: makeUuid("j1"),
        incident_id: inc1Id,
        incident_title: "[prometheus] DiskUsageCritical on pg-primary-01",
        priority: "P1",
        policy_id: policyDefaultId,
        tier: 2,
        next_escalation_at: new Date(Date.now() + 90_000).toISOString(),
        status: "PENDING",
        lease_owner: null,
        lease_until: null,
        last_triggered_at: null,
        completed_at: null,
      },
      {
        id: makeUuid("j2"),
        incident_id: inc2Id,
        incident_title: "[prometheus] CheckoutP99LatencyExceeded on eu-west-1",
        priority: "P1",
        policy_id: policyDefaultId,
        tier: 3,
        next_escalation_at: new Date(Date.now() + 210_000).toISOString(),
        status: "PENDING",
        lease_owner: "escalation-worker-01",
        lease_until: minutesAgo(7),
        last_triggered_at: minutesAgo(8),
        completed_at: null,
      },
      {
        id: makeUuid("j3"),
        incident_id: inc3Id,
        incident_title: "[grafana] KafkaConsumerLagHigh on incident-lifecycle-cg",
        priority: "P2",
        policy_id: policyPaymentsId,
        tier: 2,
        next_escalation_at: minutesAgo(15),
        status: "CANCELLED",
        lease_owner: null,
        lease_until: null,
        last_triggered_at: null,
        completed_at: minutesAgo(19),
      },
    ],
    notifications: [
      {
        id: makeUuid("nt1"),
        source_event_id: "evt-inc-created-1",
        incident_id: inc1Id,
        event_type: "IncidentCreatedEvent",
        channel: "EMAIL",
        recipient: "operator@pulseops.io",
        subject: "[P1] Incident Firing: [prometheus] DiskUsageCritical on pg-primary-01",
        body: "Incident created for alert DiskUsageCritical (host=pg-primary-01, disk_usage=97%).",
        status: "SENT",
        attempts: 1,
        last_error: null,
        dispatched_at: minutesAgo(4),
        created_at: minutesAgo(4),
        updated_at: minutesAgo(4),
        attempt_history: [
          {
            id: makeUuid("na1"),
            attempt_number: 1,
            status: "SENT",
            error_message: null,
            attempted_at: minutesAgo(4),
          },
        ],
      },
      {
        id: makeUuid("nt2"),
        source_event_id: "evt-esc-trig-2",
        incident_id: inc2Id,
        event_type: "EscalationTriggeredEvent",
        channel: "EMAIL",
        recipient: "admin@pulseops.io",
        subject: "[P1 Tier 2] Escalation Triggered: CheckoutP99LatencyExceeded",
        body: "Unacknowledged P1 incident escalated to Tier 2 owner admin@pulseops.io.",
        status: "SENT",
        attempts: 1,
        last_error: null,
        dispatched_at: minutesAgo(8),
        created_at: minutesAgo(8),
        updated_at: minutesAgo(8),
        attempt_history: [
          {
            id: makeUuid("na2"),
            attempt_number: 1,
            status: "SENT",
            error_message: null,
            attempted_at: minutesAgo(8),
          },
        ],
      },
      {
        id: makeUuid("nt3"),
        source_event_id: "evt-inc-created-2",
        incident_id: inc2Id,
        event_type: "IncidentCreatedEvent",
        channel: "SLACK",
        recipient: "https://hooks.slack.com/services/T00/B00/rajan",
        subject: "Slack Webhook: CheckoutP99LatencyExceeded",
        body: "P1 Incident firing in eu-west-1 checkout cluster.",
        status: "FAILED_DLQ",
        attempts: 3,
        last_error: "503 Service Unavailable from Slack webhook endpoint after 3 attempts; routed to notification.failed.dlq",
        dispatched_at: null,
        created_at: minutesAgo(14),
        updated_at: minutesAgo(13),
        attempt_history: [
          {
            id: makeUuid("na3"),
            attempt_number: 1,
            status: "FAILED",
            error_message: "ConnectTimeoutException: timed out after 2000ms",
            attempted_at: minutesAgo(14),
          },
          {
            id: makeUuid("na4"),
            attempt_number: 2,
            status: "FAILED",
            error_message: "503 Service Unavailable",
            attempted_at: minutesAgo(14),
          },
          {
            id: makeUuid("na5"),
            attempt_number: 3,
            status: "FAILED_DLQ",
            error_message: "503 Service Unavailable; moved to DLQ",
            attempted_at: minutesAgo(13),
          },
        ],
      },
    ],
    auditEvents: [
      {
        id: makeUuid("ae1"),
        event_id: "evt-raw-101",
        topic: "alert.raw",
        schema_version: "1.0",
        event_type: "AlertReceivedEvent",
        trace_id: "tr-9801",
        incident_id: null,
        alert_fingerprint: fp1,
        occurred_at: minutesAgo(4),
        produced_at: minutesAgo(4),
        recorded_at: minutesAgo(4),
        payload: {
          alert_name: "DiskUsageCritical",
          source: "prometheus",
          severity: "CRITICAL",
          labels: { host: "pg-primary-01", env: "prod" },
        },
      },
      {
        id: makeUuid("ae2"),
        event_id: "evt-eval-101",
        topic: "alert.evaluated",
        schema_version: "1.0",
        event_type: "AlertEvaluatedEvent",
        trace_id: "tr-9801",
        incident_id: null,
        alert_fingerprint: fp1,
        occurred_at: minutesAgo(4),
        produced_at: minutesAgo(4),
        recorded_at: minutesAgo(4),
        payload: {
          matched_rule: "Production Database Disk Exhaustion",
          priority: "P1",
          dedup_window_seconds: 300,
        },
      },
      {
        id: makeUuid("ae3"),
        event_id: "evt-inc-101",
        topic: "incident.created",
        schema_version: "1.0",
        event_type: "IncidentCreatedEvent",
        trace_id: "tr-9801",
        incident_id: inc1Id,
        alert_fingerprint: fp1,
        occurred_at: minutesAgo(4),
        produced_at: minutesAgo(4),
        recorded_at: minutesAgo(4),
        payload: {
          incident_id: inc1Id,
          priority: "P1",
          status: "FIRING",
          title: "[prometheus] DiskUsageCritical on pg-primary-01",
        },
      },
      {
        id: makeUuid("ae4"),
        event_id: "evt-notif-101",
        topic: "notification.dispatched",
        schema_version: "1.0",
        event_type: "NotificationDispatchedEvent",
        trace_id: "tr-9801",
        incident_id: inc1Id,
        alert_fingerprint: fp1,
        occurred_at: minutesAgo(4),
        produced_at: minutesAgo(4),
        recorded_at: minutesAgo(4),
        payload: {
          incident_id: inc1Id,
          channel: "EMAIL",
          recipient: "operator@pulseops.io",
          status: "SENT",
        },
      },
      {
        id: makeUuid("ae5"),
        event_id: "evt-esc-202",
        topic: "escalation.triggered",
        schema_version: "1.0",
        event_type: "EscalationTriggeredEvent",
        trace_id: "tr-9742",
        incident_id: inc2Id,
        alert_fingerprint: fp2,
        occurred_at: minutesAgo(8),
        produced_at: minutesAgo(8),
        recorded_at: minutesAgo(8),
        payload: {
          incident_id: inc2Id,
          tier: 2,
          target_status: "ESCALATED",
          target_email: "admin@pulseops.io",
        },
      },
      {
        id: makeUuid("ae6"),
        event_id: "evt-state-202",
        topic: "incident.state.changed",
        schema_version: "1.0",
        event_type: "IncidentStateChangedEvent",
        trace_id: "tr-9742",
        incident_id: inc2Id,
        alert_fingerprint: fp2,
        occurred_at: minutesAgo(8),
        produced_at: minutesAgo(8),
        recorded_at: minutesAgo(8),
        payload: {
          incident_id: inc2Id,
          previous_status: "FIRING",
          new_status: "ESCALATED",
          changed_by: "escalation-service",
        },
      },
      {
        id: makeUuid("ae7"),
        event_id: "evt-state-303",
        topic: "incident.state.changed",
        schema_version: "1.0",
        event_type: "IncidentStateChangedEvent",
        trace_id: "tr-9610",
        incident_id: inc3Id,
        alert_fingerprint: fp3,
        occurred_at: minutesAgo(19),
        produced_at: minutesAgo(19),
        recorded_at: minutesAgo(19),
        payload: {
          incident_id: inc3Id,
          previous_status: "FIRING",
          new_status: "ACKNOWLEDGED",
          changed_by: "operator@pulseops.io",
        },
      },
      {
        id: makeUuid("ae8"),
        event_id: "evt-cancel-303",
        topic: "escalation.cancelled",
        schema_version: "1.0",
        event_type: "EscalationCancelledEvent",
        trace_id: "tr-9610",
        incident_id: inc3Id,
        alert_fingerprint: fp3,
        occurred_at: minutesAgo(19),
        produced_at: minutesAgo(19),
        recorded_at: minutesAgo(19),
        payload: {
          incident_id: inc3Id,
          reason: "Incident ACKNOWLEDGED by operator@pulseops.io",
        },
      },
    ],
    apiKeys: [
      {
        id: makeUuid("k1"),
        name: "prometheus-prod-cluster",
        key_prefix: "pk_live_8a9f",
        roles: "SERVICE_ACCOUNT",
        active: true,
        created_by: "admin@pulseops.io",
        created_at: minutesAgo(3000),
        revoked_at: null,
      },
      {
        id: makeUuid("k2"),
        name: "grafana-alerting-eu",
        key_prefix: "pk_live_4c21",
        roles: "SERVICE_ACCOUNT",
        active: true,
        created_by: "admin@pulseops.io",
        created_at: minutesAgo(1900),
        revoked_at: null,
      },
      {
        id: makeUuid("k3"),
        name: "legacy-staging-probe",
        key_prefix: "pk_live_00e7",
        roles: "SERVICE_ACCOUNT",
        active: false,
        created_by: "admin@pulseops.io",
        created_at: minutesAgo(5000),
        revoked_at: minutesAgo(600),
      },
    ],
  };
}

let db: SandboxDatabase = createInitialDb();

export function resetSandboxDb(): void {
  db = createInitialDb();
}

function nextUuid(prefix: string): string {
  db.seq += 1;
  return makeUuid(`${prefix}${db.seq}`);
}

export const sandboxStore = {
  listIncidents(params?: { status?: IncidentStatus; priority?: IncidentPriority; page?: number; size?: number }): PageResponse<IncidentDetail> {
    const filtered = db.incidents.filter((item) => {
      if (params?.status && item.status !== params.status) return false;
      if (params?.priority && item.priority !== params.priority) return false;
      return true;
    });
    const size = params?.size ?? 20;
    const page = params?.page ?? 0;
    const start = page * size;
    return {
      content: filtered.slice(start, start + size).map((i) => ({ ...i })),
      total_elements: filtered.length,
      total_pages: Math.max(1, Math.ceil(filtered.length / size)),
      number: page,
      size,
    };
  },

  getIncident(id: string): IncidentDetail {
    const found = db.incidents.find((i) => i.id === id);
    if (!found) throw new Error(`Incident ${id} not found`);
    return { ...found, annotations: [...found.annotations] };
  },

  updateIncident(id: string, payload: UpdateIncidentPayload, actor: string): IncidentDetail {
    const idx = db.incidents.findIndex((i) => i.id === id);
    if (idx === -1) throw new Error(`Incident ${id} not found`);
    const inc = db.incidents[idx];
    const now = new Date().toISOString();

    if (payload.status) {
      const allowed = INCIDENT_ALLOWED_TRANSITIONS[inc.status];
      if (!allowed.includes(payload.status)) {
        throw new Error(`Invalid transition from ${inc.status} to ${payload.status}`);
      }
      const prev = inc.status;
      inc.status = payload.status;
      if (payload.status === "ACKNOWLEDGED") {
        inc.acknowledged_by = actor;
        inc.acknowledged_at = now;
      } else if (payload.status === "RESOLVED") {
        inc.resolved_by = actor;
        inc.resolved_at = now;
      } else if (payload.status === "CLOSED") {
        inc.closed_at = now;
      }

      if (payload.status === "ACKNOWLEDGED" || payload.status === "RESOLVED") {
        for (const job of db.jobs) {
          if (job.incident_id === id && job.status === "PENDING") {
            job.status = "CANCELLED";
            job.completed_at = now;
            db.auditEvents.unshift({
              id: nextUuid("ae"),
              event_id: `evt-cancel-${db.seq}`,
              topic: "escalation.cancelled",
              schema_version: "1.0",
              event_type: "EscalationCancelledEvent",
              trace_id: `tr-${db.seq}`,
              incident_id: id,
              alert_fingerprint: inc.alert_fingerprint,
              occurred_at: now,
              produced_at: now,
              recorded_at: now,
              payload: { incident_id: id, reason: `Incident ${payload.status} by ${actor}` },
            });
          }
        }
      }

      db.auditEvents.unshift({
        id: nextUuid("ae"),
        event_id: `evt-state-${db.seq}`,
        topic: "incident.state.changed",
        schema_version: "1.0",
        event_type: "IncidentStateChangedEvent",
        trace_id: `tr-${db.seq}`,
        incident_id: id,
        alert_fingerprint: inc.alert_fingerprint,
        occurred_at: now,
        produced_at: now,
        recorded_at: now,
        payload: {
          incident_id: id,
          previous_status: prev,
          new_status: payload.status,
          changed_by: actor,
        },
      });
    }

    if (payload.note && payload.note.trim()) {
      inc.annotations.push({
        id: nextUuid("an"),
        author: actor,
        note: payload.note.trim(),
        created_at: now,
      });
    }

    inc.updated_at = now;
    inc.version += 1;
    return { ...inc, annotations: [...inc.annotations] };
  },

  addAnnotation(id: string, note: string, actor: string): IncidentAnnotation {
    const inc = db.incidents.find((i) => i.id === id);
    if (!inc) throw new Error(`Incident ${id} not found`);
    const created: IncidentAnnotation = {
      id: nextUuid("an"),
      author: actor,
      note: note.trim(),
      created_at: new Date().toISOString(),
    };
    inc.annotations.push(created);
    inc.updated_at = created.created_at;
    return created;
  },

  listRules(): RoutingRule[] {
    return [...db.rules].sort((a, b) => a.rank - b.rank);
  },

  createRule(payload: RuleUpsertPayload, actor: string): RoutingRule {
    if (db.rules.some((r) => r.rank === payload.rank && r.scope === (payload.scope || "global"))) {
      throw new Error(`Rule rank ${payload.rank} already exists in scope`);
    }
    const now = new Date().toISOString();
    const rule: RoutingRule = {
      id: nextUuid("r"),
      name: payload.name,
      rank: payload.rank,
      scope: payload.scope || "global",
      source_pattern: payload.source_pattern || null,
      severity_pattern: payload.severity_pattern || null,
      label_conditions: payload.label_conditions || {},
      priority_mapping: payload.priority_mapping,
      dedup_window_seconds: payload.dedup_window_seconds ?? 300,
      escalation_policy_id: payload.escalation_policy_id ?? null,
      active: payload.active ?? true,
      created_by: actor,
      created_at: now,
      updated_at: now,
      version: 0,
    };
    db.rules.push(rule);
    return rule;
  },

  updateRule(id: string, payload: RuleUpsertPayload): RoutingRule {
    const idx = db.rules.findIndex((r) => r.id === id);
    if (idx === -1) throw new Error("Rule not found");
    const existing = db.rules[idx];
    const updated: RoutingRule = {
      ...existing,
      name: payload.name,
      rank: payload.rank,
      scope: payload.scope ?? existing.scope,
      source_pattern: payload.source_pattern ?? null,
      severity_pattern: payload.severity_pattern ?? null,
      label_conditions: payload.label_conditions ?? existing.label_conditions,
      priority_mapping: payload.priority_mapping,
      dedup_window_seconds: payload.dedup_window_seconds ?? existing.dedup_window_seconds,
      escalation_policy_id: payload.escalation_policy_id ?? null,
      active: payload.active ?? existing.active,
      updated_at: new Date().toISOString(),
      version: existing.version + 1,
    };
    db.rules[idx] = updated;
    return updated;
  },

  deleteRule(id: string): void {
    db.rules = db.rules.filter((r) => r.id !== id);
  },

  listUsers(): OnCallUser[] {
    return [...db.users];
  },

  createUser(payload: CreateUserPayload): OnCallUser {
    const user: OnCallUser = {
      id: nextUuid("u"),
      username: payload.username,
      email: payload.email,
      display_name: payload.display_name,
      slack_webhook_url: payload.slack_webhook_url || null,
      active: true,
      created_at: new Date().toISOString(),
    };
    db.users.push(user);
    return user;
  },

  listTeams(): Team[] {
    return db.teams.map((t) => ({ ...t, members: [...t.members] }));
  },

  createTeam(payload: CreateTeamPayload): Team {
    const team: Team = {
      id: nextUuid("t"),
      name: payload.name,
      description: payload.description || null,
      members: [],
      created_at: new Date().toISOString(),
    };
    db.teams.push(team);
    return team;
  },

  addTeamMember(teamId: string, payload: AddTeamMemberPayload): Team {
    const team = db.teams.find((t) => t.id === teamId);
    const user = db.users.find((u) => u.id === payload.user_id);
    if (!team || !user) throw new Error("Team or user not found");
    team.members = team.members.filter((m) => m.user_id !== user.id);
    team.members.push({
      user_id: user.id,
      username: user.username,
      email: user.email,
      tier_order: payload.tier_order,
    });
    team.members.sort((a, b) => a.tier_order - b.tier_order);
    return { ...team, members: [...team.members] };
  },

  listPolicies(): EscalationPolicy[] {
    return [...db.policies];
  },

  createPolicy(payload: PolicyUpsertPayload): EscalationPolicy {
    const now = new Date().toISOString();
    const created: EscalationPolicy = {
      id: nextUuid("p"),
      name: payload.name,
      team_id: payload.team_id || null,
      tier1_wait_seconds: payload.tier1_wait_seconds ?? 300,
      tier2_wait_seconds: payload.tier2_wait_seconds ?? 600,
      tier2_user_id: payload.tier2_user_id || null,
      tier3_user_id: payload.tier3_user_id || null,
      is_default: payload.is_default ?? false,
      active: payload.active ?? true,
      created_at: now,
      updated_at: now,
    };
    db.policies.push(created);
    return created;
  },

  updatePolicy(id: string, payload: PolicyUpsertPayload): EscalationPolicy {
    const idx = db.policies.findIndex((p) => p.id === id);
    if (idx === -1) throw new Error("Escalation policy not found");
    const existing = db.policies[idx];
    const updated: EscalationPolicy = {
      ...existing,
      name: payload.name,
      team_id: payload.team_id ?? null,
      tier1_wait_seconds: payload.tier1_wait_seconds ?? existing.tier1_wait_seconds,
      tier2_wait_seconds: payload.tier2_wait_seconds ?? existing.tier2_wait_seconds,
      tier2_user_id: payload.tier2_user_id ?? null,
      tier3_user_id: payload.tier3_user_id ?? null,
      is_default: payload.is_default ?? existing.is_default,
      active: payload.active ?? existing.active,
      updated_at: new Date().toISOString(),
    };
    db.policies[idx] = updated;
    return updated;
  },

  deletePolicy(id: string): void {
    db.policies = db.policies.filter((p) => p.id !== id);
  },

  listJobs(incidentId?: string): EscalationJob[] {
    return incidentId ? db.jobs.filter((j) => j.incident_id === incidentId) : [...db.jobs];
  },

  listNotifications(params?: { incidentId?: string; status?: NotificationRecord["status"] }): PageResponse<NotificationRecord> {
    const filtered = db.notifications.filter((n) => {
      if (params?.incidentId && n.incident_id !== params.incidentId) return false;
      if (params?.status && n.status !== params.status) return false;
      return true;
    });
    return {
      content: filtered,
      total_elements: filtered.length,
      total_pages: 1,
      number: 0,
      size: 20,
    };
  },

  listAuditEvents(params?: { topic?: string; eventType?: string; incidentId?: string }): PageResponse<AuditEvent> {
    const filtered = db.auditEvents.filter((ev) => {
      if (params?.topic && ev.topic !== params.topic) return false;
      if (params?.eventType && ev.event_type !== params.eventType) return false;
      if (params?.incidentId && ev.incident_id !== params.incidentId) return false;
      return true;
    });
    return {
      content: filtered,
      total_elements: filtered.length,
      total_pages: 1,
      number: 0,
      size: 50,
    };
  },

  getIncidentTimeline(incidentId: string): AuditEvent[] {
    return db.auditEvents
      .filter((ev) => ev.incident_id === incidentId)
      .slice()
      .sort((a, b) => Date.parse(a.occurred_at) - Date.parse(b.occurred_at));
  },

  listApiKeys(): ApiKeySummary[] {
    return [...db.apiKeys];
  },

  createApiKey(name: string, actor: string): CreateApiKeyResponse {
    const id = nextUuid("k");
    const suffix = Math.random().toString(16).slice(2, 10);
    const prefix = `pk_live_${suffix.slice(0, 4)}`;
    const now = new Date().toISOString();
    db.apiKeys.unshift({
      id,
      name,
      key_prefix: prefix,
      roles: "SERVICE_ACCOUNT",
      active: true,
      created_by: actor,
      created_at: now,
      revoked_at: null,
    });
    return {
      id,
      name,
      key_prefix: prefix,
      raw_key: `${prefix}.${suffix}demo987654321`,
      roles: "SERVICE_ACCOUNT",
      created_at: now,
    };
  },

  revokeApiKey(id: string): void {
    const key = db.apiKeys.find((k) => k.id === id);
    if (key) {
      key.active = false;
      key.revoked_at = new Date().toISOString();
    }
  },

  ingestAlert(payload: AlertIngestPayload): AlertIngestResponse {
    const alertId = nextUuid("al");
    const now = new Date().toISOString();
    const rawKey = `${payload.source}:${payload.alert_name}:${JSON.stringify(payload.labels)}`;
    const fp = Array.from(rawKey)
      .reduce((acc, ch) => (acc * 31 + ch.charCodeAt(0)) >>> 0, 17)
      .toString(16)
      .padStart(16, "0")
      .repeat(4);

    const priorityMap: Record<AlertIngestPayload["severity"], IncidentPriority> = {
      CRITICAL: "P1",
      HIGH: "P2",
      WARNING: "P3",
      INFO: "P4",
    };
    const priority = priorityMap[payload.severity];
    const incId = nextUuid("inc");
    const title = `[${payload.source}] ${payload.alert_name}`;

    db.incidents.unshift({
      id: incId,
      alert_fingerprint: fp,
      title,
      source: payload.source,
      alert_name: payload.alert_name,
      priority,
      status: "FIRING",
      acknowledged_by: null,
      acknowledged_at: null,
      resolved_by: null,
      resolved_at: null,
      closed_at: null,
      created_at: now,
      updated_at: now,
      version: 0,
      annotations: [],
    });

    db.auditEvents.unshift({
      id: nextUuid("ae"),
      event_id: `evt-inc-${db.seq}`,
      topic: "incident.created",
      schema_version: "1.0",
      event_type: "IncidentCreatedEvent",
      trace_id: `tr-${db.seq}`,
      incident_id: incId,
      alert_fingerprint: fp,
      occurred_at: now,
      produced_at: now,
      recorded_at: now,
      payload: { incident_id: incId, priority, status: "FIRING", title },
    });

    db.notifications.unshift({
      id: nextUuid("nt"),
      source_event_id: `evt-inc-${db.seq}`,
      incident_id: incId,
      event_type: "IncidentCreatedEvent",
      channel: "EMAIL",
      recipient: "operator@pulseops.io",
      subject: `[${priority}] Incident Firing: ${title}`,
      body: `Alert ${payload.alert_name} ingested from ${payload.source}.`,
      status: "SENT",
      attempts: 1,
      last_error: null,
      dispatched_at: now,
      created_at: now,
      updated_at: now,
      attempt_history: [
        { id: nextUuid("na"), attempt_number: 1, status: "SENT", error_message: null, attempted_at: now },
      ],
    });

    return {
      alert_id: alertId,
      event_id: payload.event_id,
      alert_fingerprint: fp,
      status: "ACCEPTED",
      priority,
      received_at: now,
    };
  },
};
