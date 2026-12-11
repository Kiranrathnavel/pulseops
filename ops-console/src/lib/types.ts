export type AlertSeverity = "CRITICAL" | "HIGH" | "WARNING" | "INFO";
export type IncidentPriority = "P1" | "P2" | "P3" | "P4";
export type IncidentStatus =
  | "FIRING"
  | "ACKNOWLEDGED"
  | "ESCALATED"
  | "CRITICAL"
  | "RESOLVED"
  | "CLOSED";

export type EscalationJobStatus = "PENDING" | "IN_PROGRESS" | "COMPLETED" | "CANCELLED";
export type NotificationChannel = "EMAIL" | "SLACK";
export type NotificationStatus = "PENDING" | "SENT" | "FAILED_DLQ";
export type UserRole = "ADMIN" | "OPERATOR" | "VIEWER";

export const INCIDENT_ALLOWED_TRANSITIONS: Record<IncidentStatus, IncidentStatus[]> = {
  FIRING: ["ACKNOWLEDGED", "ESCALATED", "RESOLVED"],
  ESCALATED: ["ACKNOWLEDGED", "CRITICAL", "RESOLVED"],
  CRITICAL: ["ACKNOWLEDGED", "RESOLVED"],
  ACKNOWLEDGED: ["RESOLVED"],
  RESOLVED: ["CLOSED"],
  CLOSED: [],
};

export interface IncidentSummary {
  id: string;
  alert_fingerprint: string;
  title: string;
  source: string;
  alert_name: string;
  priority: IncidentPriority;
  status: IncidentStatus;
  created_at: string;
  updated_at: string;
}

export interface IncidentAnnotation {
  id: string;
  author: string;
  note: string;
  created_at: string;
}

export interface IncidentDetail extends IncidentSummary {
  acknowledged_by: string | null;
  acknowledged_at: string | null;
  resolved_by: string | null;
  resolved_at: string | null;
  closed_at: string | null;
  version: number;
  annotations: IncidentAnnotation[];
}

export interface UpdateIncidentPayload {
  status?: IncidentStatus;
  note?: string;
  actor?: string;
}

export interface RoutingRule {
  id: string;
  name: string;
  rank: number;
  scope: string;
  source_pattern: string | null;
  severity_pattern: string | null;
  label_conditions: Record<string, string>;
  priority_mapping: IncidentPriority;
  dedup_window_seconds: number;
  escalation_policy_id: string | null;
  active: boolean;
  created_by: string;
  created_at: string;
  updated_at: string;
  version: number;
}

export interface RuleUpsertPayload {
  name: string;
  rank: number;
  scope?: string;
  source_pattern?: string | null;
  severity_pattern?: string | null;
  label_conditions?: Record<string, string>;
  priority_mapping: IncidentPriority;
  dedup_window_seconds?: number;
  escalation_policy_id?: string | null;
  active?: boolean;
}

export interface OnCallUser {
  id: string;
  username: string;
  email: string;
  display_name: string;
  slack_webhook_url: string | null;
  active: boolean;
  created_at: string;
}

export interface CreateUserPayload {
  username: string;
  email: string;
  display_name: string;
  slack_webhook_url?: string | null;
}

export interface TeamMember {
  user_id: string;
  username: string;
  email: string;
  tier_order: number;
}

export interface Team {
  id: string;
  name: string;
  description: string | null;
  members: TeamMember[];
  created_at: string;
}

export interface CreateTeamPayload {
  name: string;
  description?: string;
}

export interface AddTeamMemberPayload {
  user_id: string;
  tier_order: number;
}

export interface EscalationPolicy {
  id: string;
  name: string;
  team_id: string | null;
  tier1_wait_seconds: number;
  tier2_wait_seconds: number;
  tier2_user_id: string | null;
  tier3_user_id: string | null;
  is_default: boolean;
  active: boolean;
  created_at: string;
  updated_at: string;
}

export interface PolicyUpsertPayload {
  name: string;
  team_id?: string | null;
  tier1_wait_seconds?: number;
  tier2_wait_seconds?: number;
  tier2_user_id?: string | null;
  tier3_user_id?: string | null;
  is_default?: boolean;
  active?: boolean;
}

export interface EscalationJob {
  id: string;
  incident_id: string;
  incident_title: string;
  priority: IncidentPriority;
  policy_id: string;
  tier: number;
  next_escalation_at: string;
  status: EscalationJobStatus;
  lease_owner: string | null;
  lease_until: string | null;
  last_triggered_at: string | null;
  completed_at: string | null;
}

export interface NotificationAttempt {
  id: string;
  attempt_number: number;
  status: string;
  error_message: string | null;
  attempted_at: string;
}

export interface NotificationRecord {
  id: string;
  source_event_id: string;
  incident_id: string;
  event_type: string;
  channel: NotificationChannel;
  recipient: string;
  subject: string;
  body: string;
  status: NotificationStatus;
  attempts: number;
  last_error: string | null;
  dispatched_at: string | null;
  created_at: string;
  updated_at: string;
  attempt_history: NotificationAttempt[];
}

export interface AuditEvent {
  id: string;
  event_id: string;
  topic: string;
  schema_version: string;
  event_type: string;
  trace_id: string | null;
  incident_id: string | null;
  alert_fingerprint: string | null;
  occurred_at: string;
  produced_at: string;
  recorded_at: string;
  payload: Record<string, unknown>;
}

export interface ApiKeySummary {
  id: string;
  name: string;
  key_prefix: string;
  roles: string;
  active: boolean;
  created_by: string;
  created_at: string;
  revoked_at: string | null;
}

export interface CreateApiKeyResponse {
  id: string;
  name: string;
  key_prefix: string;
  raw_key: string;
  roles: string;
  created_at: string;
}

export interface AlertIngestPayload {
  event_id: string;
  occurred_at: string;
  source: string;
  alert_name: string;
  severity: AlertSeverity;
  labels: Record<string, string>;
  payload: Record<string, unknown>;
}

export interface AlertIngestResponse {
  alert_id: string;
  event_id: string;
  alert_fingerprint: string;
  status: string;
  priority: IncidentPriority;
  received_at: string;
}

export interface PageResponse<T> {
  content: T[];
  total_elements: number;
  total_pages: number;
  number: number;
  size: number;
}

export interface ApiErrorBody {
  timestamp?: string;
  status?: number;
  error?: string;
  code?: string;
  message?: string;
  path?: string;
  field_errors?: Record<string, string>;
}

export function normalizePage<T>(raw: Record<string, unknown>): PageResponse<T> {
  const content = Array.isArray(raw.content) ? (raw.content as T[]) : [];
  const meta =
    raw.page && typeof raw.page === "object"
      ? (raw.page as Record<string, unknown>)
      : raw;
  const totalElements =
    typeof meta.total_elements === "number"
      ? meta.total_elements
      : typeof meta.totalElements === "number"
        ? meta.totalElements
        : content.length;
  const totalPages =
    typeof meta.total_pages === "number"
      ? meta.total_pages
      : typeof meta.totalPages === "number"
        ? meta.totalPages
        : 1;
  const number = typeof meta.number === "number" ? meta.number : 0;
  const size = typeof meta.size === "number" ? meta.size : content.length || 20;

  return {
    content,
    total_elements: totalElements,
    total_pages: totalPages,
    number,
    size,
  };
}
