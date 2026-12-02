"use client";

import React, { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { ArrowUpRight, CheckCircle2, Clock, MessageSquarePlus, ShieldAlert, X } from "lucide-react";
import { api, PulseOpsApiError } from "@/lib/api-client";
import { canOperateIncidents } from "@/lib/auth";
import {
  ESCALATION_JOB_STYLE,
  formatRelativeAge,
  formatUtcTimestamp,
  INCIDENT_STATUS_STYLE,
  NOTIFICATION_STATUS_STYLE,
  PRIORITY_STYLE,
  shortId,
} from "@/lib/format";
import {
  INCIDENT_ALLOWED_TRANSITIONS,
  type AuditEvent,
  type EscalationJob,
  type IncidentDetail,
  type IncidentStatus,
  type NotificationRecord,
} from "@/lib/types";
import { CopyIdChip } from "./CopyIdChip";
import { useSession } from "./SessionContext";
import { StatusPill } from "./StatusPill";

interface IncidentDrawerProps {
  incidentId: string | null;
  onClose: () => void;
  onUpdated: (updated: IncidentDetail) => void;
}

export function IncidentDrawer({ incidentId, onClose, onUpdated }: IncidentDrawerProps) {
  const { session } = useSession();
  const [detail, setDetail] = useState<IncidentDetail | null>(null);
  const [timeline, setTimeline] = useState<AuditEvent[]>([]);
  const [jobs, setJobs] = useState<EscalationJob[]>([]);
  const [notifications, setNotifications] = useState<NotificationRecord[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [noteInput, setNoteInput] = useState("");
  const [activeTab, setActiveTab] = useState<"timeline" | "notes" | "dispatch">("timeline");
  const [expandedEventId, setExpandedEventId] = useState<string | null>(null);

  const loadContext = useCallback(async (id: string) => {
    setLoading(true);
    setError(null);
    try {
      const [incRes, auditRes, jobRes, notifRes] = await Promise.allSettled([
        api.getIncident(id),
        api.getIncidentTimeline(id),
        api.listEscalationJobs(id),
        api.listNotifications({ incidentId: id, size: 10 }),
      ]);

      if (incRes.status === "fulfilled") {
        setDetail(incRes.value);
      } else {
        throw incRes.reason;
      }

      setTimeline(auditRes.status === "fulfilled" ? auditRes.value : []);
      setJobs(jobRes.status === "fulfilled" ? jobRes.value : []);
      setNotifications(notifRes.status === "fulfilled" ? notifRes.value.content : []);
    } catch (err) {
      const msg =
        err instanceof PulseOpsApiError || err instanceof Error
          ? err.message
          : "Could not load incident details.";
      setError(msg);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!incidentId) {
      setDetail(null);
      return;
    }
    setActionError(null);
    setNoteInput("");
    void loadContext(incidentId);
  }, [incidentId, loadContext]);

  useEffect(() => {
    if (!incidentId) return;
    function onEsc(e: KeyboardEvent) {
      if (e.key === "Escape") onClose();
    }
    window.addEventListener("keydown", onEsc);
    return () => window.removeEventListener("keydown", onEsc);
  }, [incidentId, onClose]);

  if (!incidentId) return null;

  const canOperate = canOperateIncidents(session);
  const allowedTargets = detail ? INCIDENT_ALLOWED_TRANSITIONS[detail.status] : [];
  const canAck = canOperate && allowedTargets.includes("ACKNOWLEDGED");
  const canResolve = canOperate && allowedTargets.includes("RESOLVED");

  async function handleTransition(target: IncidentStatus) {
    if (!detail) return;
    setSubmitting(true);
    setActionError(null);
    try {
      const updated = await api.updateIncident(detail.id, {
        status: target,
        note: noteInput.trim() || undefined,
      });
      setDetail(updated);
      setNoteInput("");
      onUpdated(updated);
      await loadContext(detail.id);
    } catch (err) {
      setActionError(
        err instanceof Error ? err.message : `Could not transition incident to ${target}.`
      );
    } finally {
      setSubmitting(false);
    }
  }

  async function handleAddNote(e: React.FormEvent) {
    e.preventDefault();
    if (!detail || !noteInput.trim()) return;
    setSubmitting(true);
    setActionError(null);
    try {
      await api.addIncidentAnnotation(detail.id, noteInput.trim());
      setNoteInput("");
      const updated = await api.getIncident(detail.id);
      setDetail(updated);
      onUpdated(updated);
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to save investigation note.");
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="fixed inset-0 z-40 flex justify-end" role="dialog" aria-modal="true" aria-label="Incident inspector">
      <div className="fixed inset-0 bg-black/20" onClick={onClose} aria-hidden="true" />
      <section className="relative z-10 w-full max-w-[560px] bg-sheet border-l border-line h-full flex flex-col shadow-xl">
        {/* Drawer Header */}
        <div className="px-5 py-4 border-b border-line flex items-start justify-between gap-3">
          <div className="min-w-0">
            <div className="flex items-center gap-2 flex-wrap mb-1.5">
              <CopyIdChip value={incidentId} label="incident id" />
              {detail ? (
                <>
                  <StatusPill label={detail.priority} theme={PRIORITY_STYLE[detail.priority]} />
                  <StatusPill
                    label={detail.status}
                    theme={INCIDENT_STATUS_STYLE[detail.status]}
                    showDot
                  />
                </>
              ) : null}
            </div>
            <h2 className="text-[16px] font-semibold text-ink break-words">
              {detail ? detail.title : "Loading incident..."}
            </h2>
            {detail ? (
              <p className="text-[12px] text-muted mt-1 num">
                {detail.source} · {detail.alert_name} · Opened {formatRelativeAge(detail.created_at)}
              </p>
            ) : null}
          </div>

          <div className="flex items-center gap-1 shrink-0">
            <Link
              href={`/incidents/${incidentId}`}
              className="inline-flex items-center gap-1 h-7 px-2 rounded border border-control text-[12px] font-medium text-ink hover:bg-raised"
            >
              <span>Full view</span>
              <ArrowUpRight className="w-3.5 h-3.5" />
            </Link>
            <button
              type="button"
              onClick={onClose}
              aria-label="Close inspector"
              className="p-1.5 rounded text-muted hover:text-ink hover:bg-raised"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Action Strip */}
        {detail ? (
          <div className="px-5 py-3 bg-raised border-b border-line flex items-center justify-between gap-3 flex-wrap">
            <div className="text-[12px] text-muted">
              Fingerprint <CopyIdChip value={detail.alert_fingerprint} previewLength={12} label="fingerprint" />
            </div>
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={!canAck || submitting}
                onClick={() => handleTransition("ACKNOWLEDGED")}
                title={canOperate ? "Acknowledge incident and cancel pending escalations" : "Requires OPERATOR or ADMIN role"}
                className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-active disabled:opacity-45 disabled:cursor-not-allowed"
              >
                Acknowledge
              </button>
              <button
                type="button"
                disabled={!canResolve || submitting}
                onClick={() => handleTransition("RESOLVED")}
                title={canOperate ? "Mark incident resolved" : "Requires OPERATOR or ADMIN role"}
                className="h-8 px-3 rounded-md bg-ink text-white text-[13px] font-medium hover:bg-black disabled:opacity-45 disabled:cursor-not-allowed inline-flex items-center gap-1.5"
              >
                <CheckCircle2 className="w-3.5 h-3.5" />
                <span>Resolve</span>
              </button>
            </div>
          </div>
        ) : null}

        {actionError ? (
          <div className="mx-5 mt-3 px-3 py-2 rounded border border-[#fecaca] bg-[#ffedea] text-[12px] text-[#831c1e]">
            {actionError}
          </div>
        ) : null}

        {/* Underline Tabs */}
        <div className="px-5 border-b border-line flex items-center gap-5 text-[13px]">
          {(
            [
              { id: "timeline", label: `Audit timeline (${timeline.length})` },
              { id: "notes", label: `Notes (${detail?.annotations.length ?? 0})` },
              { id: "dispatch", label: `Escalations & Alerts (${jobs.length + notifications.length})` },
            ] as const
          ).map((tab) => {
            const active = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => setActiveTab(tab.id)}
                className={`py-2.5 border-b-2 transition-colors whitespace-nowrap ${
                  active
                    ? "border-accent text-ink font-medium"
                    : "border-transparent text-muted hover:text-ink"
                }`}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        {/* Body */}
        <div className="flex-1 overflow-y-auto px-5 py-4 space-y-4">
          {loading && !detail ? (
            <div className="space-y-3">
              <div className="h-12 rounded bg-rule" />
              <div className="h-20 rounded bg-rule" />
              <div className="h-20 rounded bg-rule" />
            </div>
          ) : error ? (
            <div className="rounded-lg border border-[#fecaca] bg-[#ffedea] p-4 text-[13px] text-[#831c1e]">
              <p>{error}</p>
              <button
                type="button"
                onClick={() => void loadContext(incidentId)}
                className="mt-2 underline font-medium"
              >
                Retry
              </button>
            </div>
          ) : activeTab === "timeline" ? (
            timeline.length === 0 ? (
              <div className="rounded-lg border border-dashed border-control px-4 py-6 text-center text-[13px] text-muted">
                No audit events recorded yet for this incident.
              </div>
            ) : (
              <ol className="space-y-3">
                {timeline.map((ev) => {
                  const expanded = expandedEventId === ev.id;
                  return (
                    <li key={ev.id} className="rounded-lg border border-line bg-sheet p-3">
                      <div className="flex items-center justify-between gap-2">
                        <div className="flex items-center gap-2 min-w-0">
                          <span className="mono-id text-[12px] font-medium px-1.5 py-0.5 rounded bg-raised border border-line text-ink">
                            {ev.topic}
                          </span>
                          <span className="text-[13px] font-medium text-ink truncate">
                            {ev.event_type}
                          </span>
                        </div>
                        <span className="text-[12px] text-muted num shrink-0">
                          {formatUtcTimestamp(ev.occurred_at)}
                        </span>
                      </div>
                      <div className="mt-1.5 flex items-center justify-between text-[12px] text-faint">
                        <span className="mono-id">event_id: {shortId(ev.event_id, 14)}</span>
                        <button
                          type="button"
                          onClick={() => setExpandedEventId(expanded ? null : ev.id)}
                          className="text-accent hover:underline font-medium"
                        >
                          {expanded ? "Hide JSON" : "Inspect payload"}
                        </button>
                      </div>
                      {expanded ? (
                        <pre className="mt-2 p-2.5 rounded bg-raised border border-line text-[11px] mono-id overflow-x-auto text-ink">
                          {JSON.stringify(ev.payload, null, 2)}
                        </pre>
                      ) : null}
                    </li>
                  );
                })}
              </ol>
            )
          ) : activeTab === "notes" ? (
            <div className="space-y-4">
              {canOperate ? (
                <form onSubmit={handleAddNote} className="space-y-2">
                  <label htmlFor="drawer-note" className="block text-[13px] font-medium text-ink">
                    Add investigation note
                  </label>
                  <textarea
                    id="drawer-note"
                    rows={3}
                    value={noteInput}
                    onChange={(e) => setNoteInput(e.target.value)}
                    placeholder="Record mitigation steps, root cause hypotheses, or handoff notes..."
                    className="w-full rounded-md border border-control bg-sheet p-2.5 text-[13px] text-ink placeholder:text-faint"
                  />
                  <div className="flex justify-end">
                    <button
                      type="submit"
                      disabled={submitting || !noteInput.trim()}
                      className="h-8 px-3 rounded-md bg-ink text-white text-[13px] font-medium hover:bg-black disabled:opacity-45 inline-flex items-center gap-1.5"
                    >
                      <MessageSquarePlus className="w-3.5 h-3.5" />
                      <span>Save note</span>
                    </button>
                  </div>
                </form>
              ) : (
                <p className="text-[12px] text-muted bg-raised border border-line rounded px-3 py-2">
                  Signed in as read-only viewer. Operator or Admin role is required to add notes or update status.
                </p>
              )}

              {detail && detail.annotations.length === 0 ? (
                <div className="rounded-lg border border-dashed border-control px-4 py-6 text-center text-[13px] text-muted">
                  No operator annotations yet.
                </div>
              ) : (
                <ul className="space-y-2.5">
                  {detail?.annotations.map((ann) => (
                    <li key={ann.id} className="rounded-lg border border-line p-3 bg-raised">
                      <div className="flex items-center justify-between text-[12px] text-muted mb-1">
                        <span className="font-medium text-ink">{ann.author}</span>
                        <span className="num">{formatUtcTimestamp(ann.created_at)}</span>
                      </div>
                      <p className="text-[13px] text-ink whitespace-pre-wrap">{ann.note}</p>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          ) : (
            <div className="space-y-5">
              <div>
                <h3 className="text-[13px] font-semibold text-ink mb-2 flex items-center gap-1.5">
                  <ShieldAlert className="w-4 h-4 text-accent" />
                  <span>Escalation schedule ({jobs.length})</span>
                </h3>
                {jobs.length === 0 ? (
                  <p className="text-[13px] text-muted border border-dashed border-control rounded px-3 py-3">
                    No escalation jobs attached to this incident.
                  </p>
                ) : (
                  <ul className="space-y-2">
                    {jobs.map((job) => (
                      <li key={job.id} className="border border-line rounded-md p-3 text-[12px] space-y-1">
                        <div className="flex items-center justify-between">
                          <span className="font-medium text-ink">Tier {job.tier}</span>
                          <StatusPill label={job.status} theme={ESCALATION_JOB_STYLE[job.status]} />
                        </div>
                        <div className="flex items-center justify-between text-muted num">
                          <span className="inline-flex items-center gap-1">
                            <Clock className="w-3 h-3" /> Next check: {formatUtcTimestamp(job.next_escalation_at)}
                          </span>
                          <span>{job.lease_owner || "unleased"}</span>
                        </div>
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              <div>
                <h3 className="text-[13px] font-semibold text-ink mb-2">
                  Notifications ({notifications.length})
                </h3>
                {notifications.length === 0 ? (
                  <p className="text-[13px] text-muted border border-dashed border-control rounded px-3 py-3">
                    No notifications recorded yet for this incident.
                  </p>
                ) : (
                  <ul className="space-y-2">
                    {notifications.map((notif) => (
                      <li key={notif.id} className="border border-line rounded-md p-3 text-[12px] space-y-1">
                        <div className="flex items-center justify-between gap-2">
                          <span className="font-medium text-ink truncate">
                            {notif.channel} · {notif.recipient}
                          </span>
                          <StatusPill
                            label={notif.status}
                            theme={NOTIFICATION_STATUS_STYLE[notif.status]}
                            showDot
                          />
                        </div>
                        <p className="text-muted truncate">{notif.subject}</p>
                        {notif.last_error ? (
                          <p className="text-[#831c1e] text-[11px]">{notif.last_error}</p>
                        ) : null}
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            </div>
          )}
        </div>
      </section>
    </div>
  );
}
