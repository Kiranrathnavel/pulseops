import { clearSession, getStoredSession, refreshKeycloakSession } from "./auth";
import { getRuntimeConfig } from "./runtime-config";
import { sandboxStore } from "./sandbox-store";
import {
  normalizePage,
  type AddTeamMemberPayload,
  type AlertIngestPayload,
  type AlertIngestResponse,
  type ApiErrorBody,
  type ApiKeySummary,
  type AuditEvent,
  type CreateApiKeyResponse,
  type CreateTeamPayload,
  type CreateUserPayload,
  type EscalationJob,
  type EscalationPolicy,
  type IncidentAnnotation,
  type IncidentDetail,
  type IncidentPriority,
  type IncidentStatus,
  type IncidentSummary,
  type NotificationRecord,
  type NotificationStatus,
  type OnCallUser,
  type PageResponse,
  type PolicyUpsertPayload,
  type RoutingRule,
  type RuleUpsertPayload,
  type Team,
  type UpdateIncidentPayload,
} from "./types";

export class PulseOpsApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fieldErrors: Record<string, string>;

  constructor(status: number, code: string, message: string, fieldErrors: Record<string, string> = {}) {
    super(message);
    this.name = "PulseOpsApiError";
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors;
  }
}

function isSandbox(): boolean {
  return getStoredSession()?.mode === "sandbox";
}

function actorName(): string {
  return getStoredSession()?.username || "operator@pulseops.io";
}

async function resolveActiveSession(): Promise<ReturnType<typeof getStoredSession>> {
  const session = getStoredSession();
  if (!session || session.mode !== "keycloak") {
    return session;
  }
  const expiresSoon = session.expiresAt !== null && Date.now() >= session.expiresAt - 30_000;
  if (expiresSoon && session.refreshToken) {
    return (await refreshKeycloakSession()) ?? null;
  }
  return session;
}

async function request<T>(
  path: string,
  init: RequestInit = {},
  overrideApiKey?: string,
  allowRefreshRetry = true
): Promise<T> {
  const cfg = await getRuntimeConfig();
  const session = overrideApiKey ? null : await resolveActiveSession();
  const headers = new Headers(init.headers);
  if (init.body && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json");
  }
  if (overrideApiKey) {
    headers.set("X-PulseOps-Api-Key", overrideApiKey);
  } else if (session?.accessToken) {
    headers.set("Authorization", `Bearer ${session.accessToken}`);
  }

  let response: Response;
  try {
    response = await fetch(`${cfg.apiGatewayUrl}${path}`, {
      ...init,
      headers,
      cache: "no-store",
    });
  } catch {
    throw new PulseOpsApiError(
      0,
      "GATEWAY_UNREACHABLE",
      `Could not connect to API Gateway at ${cfg.apiGatewayUrl}. Verify Docker Compose services are running.`
    );
  }

  if (response.status === 401 && !overrideApiKey) {
    if (allowRefreshRetry && session?.mode === "keycloak" && session.refreshToken) {
      const refreshed = await refreshKeycloakSession();
      if (refreshed?.accessToken) {
        return request<T>(path, init, undefined, false);
      }
    }
    clearSession();
    throw new PulseOpsApiError(401, "UNAUTHORIZED", "Session expired. Please sign in again.");
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  let parsed: unknown = {};
  if (text) {
    try {
      parsed = JSON.parse(text) as unknown;
    } catch {
      parsed = { message: text.slice(0, 240) };
    }
  }

  if (!response.ok) {
    const err = parsed as ApiErrorBody;
    throw new PulseOpsApiError(
      response.status,
      err.code || `HTTP_${response.status}`,
      err.message || response.statusText || "Request failed",
      err.field_errors || {}
    );
  }

  return parsed as T;
}

export const api = {
  async listIncidents(params?: {
    status?: IncidentStatus;
    priority?: IncidentPriority;
    page?: number;
    size?: number;
  }): Promise<PageResponse<IncidentSummary>> {
    if (isSandbox()) {
      return sandboxStore.listIncidents(params);
    }
    const qs = new URLSearchParams();
    if (params?.status) qs.set("status", params.status);
    if (params?.priority) qs.set("priority", params.priority);
    if (params?.page !== undefined) qs.set("page", String(params.page));
    if (params?.size !== undefined) qs.set("size", String(params.size));
    const query = qs.toString();
    const raw = await request<Record<string, unknown>>(`/api/v1/incidents${query ? `?${query}` : ""}`);
    return normalizePage<IncidentSummary>(raw);
  },

  async getIncident(id: string): Promise<IncidentDetail> {
    if (isSandbox()) return sandboxStore.getIncident(id);
    return request<IncidentDetail>(`/api/v1/incidents/${encodeURIComponent(id)}`);
  },

  async updateIncident(id: string, payload: UpdateIncidentPayload): Promise<IncidentDetail> {
    if (isSandbox()) return sandboxStore.updateIncident(id, payload, actorName());
    return request<IncidentDetail>(`/api/v1/incidents/${encodeURIComponent(id)}`, {
      method: "PATCH",
      body: JSON.stringify(payload),
    });
  },

  async addIncidentAnnotation(id: string, note: string): Promise<IncidentAnnotation> {
    if (isSandbox()) return sandboxStore.addAnnotation(id, note, actorName());
    return request<IncidentAnnotation>(`/api/v1/incidents/${encodeURIComponent(id)}/annotations`, {
      method: "POST",
      body: JSON.stringify({ note }),
    });
  },

  async listRules(): Promise<RoutingRule[]> {
    if (isSandbox()) return sandboxStore.listRules();
    return request<RoutingRule[]>("/api/v1/rules");
  },

  async createRule(payload: RuleUpsertPayload): Promise<RoutingRule> {
    if (isSandbox()) return sandboxStore.createRule(payload, actorName());
    return request<RoutingRule>("/api/v1/rules", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },

  async updateRule(id: string, payload: RuleUpsertPayload): Promise<RoutingRule> {
    if (isSandbox()) return sandboxStore.updateRule(id, payload);
    return request<RoutingRule>(`/api/v1/rules/${encodeURIComponent(id)}`, {
      method: "PUT",
      body: JSON.stringify(payload),
    });
  },

  async deleteRule(id: string): Promise<void> {
    if (isSandbox()) {
      sandboxStore.deleteRule(id);
      return;
    }
    await request<void>(`/api/v1/rules/${encodeURIComponent(id)}`, { method: "DELETE" });
  },

  async listPolicies(): Promise<EscalationPolicy[]> {
    if (isSandbox()) return sandboxStore.listPolicies();
    return request<EscalationPolicy[]>("/api/v1/escalation-policies");
  },

  async createPolicy(payload: PolicyUpsertPayload): Promise<EscalationPolicy> {
    if (isSandbox()) return sandboxStore.createPolicy(payload);
    return request<EscalationPolicy>("/api/v1/escalation-policies", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },

  async updatePolicy(id: string, payload: PolicyUpsertPayload): Promise<EscalationPolicy> {
    if (isSandbox()) return sandboxStore.updatePolicy(id, payload);
    return request<EscalationPolicy>(`/api/v1/escalation-policies/${encodeURIComponent(id)}`, {
      method: "PUT",
      body: JSON.stringify(payload),
    });
  },

  async deletePolicy(id: string): Promise<void> {
    if (isSandbox()) {
      sandboxStore.deletePolicy(id);
      return;
    }
    await request<void>(`/api/v1/escalation-policies/${encodeURIComponent(id)}`, { method: "DELETE" });
  },

  async listEscalationJobs(incidentId?: string): Promise<EscalationJob[]> {
    if (isSandbox()) return sandboxStore.listJobs(incidentId);
    const q = incidentId ? `?incident_id=${encodeURIComponent(incidentId)}` : "";
    return request<EscalationJob[]>(`/api/v1/escalation-policies/jobs${q}`);
  },

  async listTeams(): Promise<Team[]> {
    if (isSandbox()) return sandboxStore.listTeams();
    return request<Team[]>("/api/v1/teams");
  },

  async createTeam(payload: CreateTeamPayload): Promise<Team> {
    if (isSandbox()) return sandboxStore.createTeam(payload);
    return request<Team>("/api/v1/teams", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },

  async addTeamMember(teamId: string, payload: AddTeamMemberPayload): Promise<Team> {
    if (isSandbox()) return sandboxStore.addTeamMember(teamId, payload);
    return request<Team>(`/api/v1/teams/${encodeURIComponent(teamId)}/members`, {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },

  async listUsers(): Promise<OnCallUser[]> {
    if (isSandbox()) return sandboxStore.listUsers();
    return request<OnCallUser[]>("/api/v1/users");
  },

  async createUser(payload: CreateUserPayload): Promise<OnCallUser> {
    if (isSandbox()) return sandboxStore.createUser(payload);
    return request<OnCallUser>("/api/v1/users", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },

  async listNotifications(params?: {
    incidentId?: string;
    status?: NotificationStatus;
    page?: number;
    size?: number;
  }): Promise<PageResponse<NotificationRecord>> {
    if (isSandbox()) return sandboxStore.listNotifications(params);
    const qs = new URLSearchParams();
    if (params?.incidentId) qs.set("incident_id", params.incidentId);
    if (params?.status) qs.set("status", params.status);
    if (params?.page !== undefined) qs.set("page", String(params.page));
    if (params?.size !== undefined) qs.set("size", String(params.size));
    const q = qs.toString();
    const raw = await request<Record<string, unknown>>(`/api/v1/notifications${q ? `?${q}` : ""}`);
    return normalizePage<NotificationRecord>(raw);
  },

  async listAuditEvents(params?: {
    topic?: string;
    eventType?: string;
    incidentId?: string;
    page?: number;
    size?: number;
  }): Promise<PageResponse<AuditEvent>> {
    if (isSandbox()) return sandboxStore.listAuditEvents(params);
    const qs = new URLSearchParams();
    if (params?.topic) qs.set("topic", params.topic);
    if (params?.eventType) qs.set("event_type", params.eventType);
    if (params?.incidentId) qs.set("incident_id", params.incidentId);
    if (params?.page !== undefined) qs.set("page", String(params.page));
    if (params?.size !== undefined) qs.set("size", String(params.size));
    const q = qs.toString();
    const raw = await request<Record<string, unknown>>(`/api/v1/audit/events${q ? `?${q}` : ""}`);
    return normalizePage<AuditEvent>(raw);
  },

  async getIncidentTimeline(incidentId: string): Promise<AuditEvent[]> {
    if (isSandbox()) return sandboxStore.getIncidentTimeline(incidentId);
    return request<AuditEvent[]>(`/api/v1/audit/incidents/${encodeURIComponent(incidentId)}/timeline`);
  },

  async listApiKeys(): Promise<ApiKeySummary[]> {
    if (isSandbox()) return sandboxStore.listApiKeys();
    return request<ApiKeySummary[]>("/api/v1/api-keys");
  },

  async createApiKey(name: string): Promise<CreateApiKeyResponse> {
    if (isSandbox()) return sandboxStore.createApiKey(name, actorName());
    return request<CreateApiKeyResponse>("/api/v1/api-keys", {
      method: "POST",
      body: JSON.stringify({ name }),
    });
  },

  async revokeApiKey(id: string): Promise<void> {
    if (isSandbox()) {
      sandboxStore.revokeApiKey(id);
      return;
    }
    await request<void>(`/api/v1/api-keys/${encodeURIComponent(id)}`, { method: "DELETE" });
  },

  async ingestTestAlert(payload: AlertIngestPayload, apiKey?: string): Promise<AlertIngestResponse> {
    if (isSandbox()) return sandboxStore.ingestAlert(payload);
    const cleanKey = apiKey?.trim();
    if (cleanKey) {
      return request<AlertIngestResponse>(
        "/webhooks/v1/alerts",
        {
          method: "POST",
          body: JSON.stringify(payload),
        },
        cleanKey
      );
    }
    return request<AlertIngestResponse>("/api/v1/alerts", {
      method: "POST",
      body: JSON.stringify(payload),
    });
  },
};
