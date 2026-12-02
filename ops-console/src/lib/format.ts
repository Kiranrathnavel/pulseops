import type {
  AlertSeverity,
  EscalationJobStatus,
  IncidentPriority,
  IncidentStatus,
  NotificationStatus,
} from "./types";

export interface PillTheme {
  bg: string;
  text: string;
  border: string;
  dot?: string;
}

export const INCIDENT_STATUS_STYLE: Record<IncidentStatus, PillTheme> = {
  FIRING: { bg: "#ffedea", text: "#831c1e", border: "#fecaca", dot: "#dc2626" },
  CRITICAL: { bg: "#ffedea", text: "#831c1e", border: "#fca5a5", dot: "#b91c1c" },
  ESCALATED: { bg: "#fffbeb", text: "#92400e", border: "#fde68a", dot: "#d97706" },
  ACKNOWLEDGED: { bg: "#eff6ff", text: "#1e40af", border: "#bfdbfe", dot: "#1d5fbf" },
  RESOLVED: { bg: "#dcfae5", text: "#04250e", border: "#bbf7d0", dot: "#15803d" },
  CLOSED: { bg: "#f3f4f6", text: "#4b5563", border: "#e5e7eb", dot: "#6b7280" },
};

export const PRIORITY_STYLE: Record<IncidentPriority, PillTheme> = {
  P1: { bg: "#ffedea", text: "#831c1e", border: "#fecaca" },
  P2: { bg: "#fffbeb", text: "#92400e", border: "#fde68a" },
  P3: { bg: "#eff6ff", text: "#1e40af", border: "#bfdbfe" },
  P4: { bg: "#f3f4f6", text: "#4b5563", border: "#e5e7eb" },
};

export const SEVERITY_STYLE: Record<AlertSeverity, PillTheme> = {
  CRITICAL: { bg: "#ffedea", text: "#831c1e", border: "#fecaca" },
  HIGH: { bg: "#fffbeb", text: "#92400e", border: "#fde68a" },
  WARNING: { bg: "#eff6ff", text: "#1e40af", border: "#bfdbfe" },
  INFO: { bg: "#f3f4f6", text: "#4b5563", border: "#e5e7eb" },
};

export const NOTIFICATION_STATUS_STYLE: Record<NotificationStatus, PillTheme> = {
  SENT: { bg: "#dcfae5", text: "#04250e", border: "#bbf7d0", dot: "#15803d" },
  PENDING: { bg: "#fffbeb", text: "#92400e", border: "#fde68a", dot: "#d97706" },
  FAILED_DLQ: { bg: "#ffedea", text: "#831c1e", border: "#fecaca", dot: "#dc2626" },
};

export const ESCALATION_JOB_STYLE: Record<EscalationJobStatus, PillTheme> = {
  PENDING: { bg: "#fffbeb", text: "#92400e", border: "#fde68a" },
  IN_PROGRESS: { bg: "#eff6ff", text: "#1e40af", border: "#bfdbfe" },
  COMPLETED: { bg: "#dcfae5", text: "#04250e", border: "#bbf7d0" },
  CANCELLED: { bg: "#f3f4f6", text: "#4b5563", border: "#e5e7eb" },
};

export function shortId(value: string | null | undefined, length = 8): string {
  if (!value) return "—";
  return value.length <= length ? value : `${value.slice(0, length)}…`;
}

export function formatUtcTimestamp(iso: string | null | undefined): string {
  if (!iso) return "—";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "—";
  return date.toLocaleString("en-GB", {
    month: "short",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hour12: false,
  });
}

export function formatRelativeAge(iso: string | null | undefined, nowMs = Date.now()): string {
  if (!iso) return "—";
  const ts = Date.parse(iso);
  if (Number.isNaN(ts)) return "—";
  const diffSec = Math.max(0, Math.floor((nowMs - ts) / 1000));
  if (diffSec < 60) return `${diffSec}s ago`;
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}m ago`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}h ago`;
  const diffDay = Math.floor(diffHr / 24);
  return `${diffDay}d ago`;
}

export async function copyText(text: string): Promise<boolean> {
  if (typeof navigator === "undefined" || !navigator.clipboard) return false;
  try {
    await navigator.clipboard.writeText(text);
    return true;
  } catch {
    return false;
  }
}
