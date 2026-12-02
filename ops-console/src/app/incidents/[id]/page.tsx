"use client";

import React, { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { ArrowLeft, CheckCircle2, Clock, MessageSquarePlus, RefreshCw } from "lucide-react";
import { ConsoleShell } from "@/components/ConsoleShell";
import { CopyIdChip } from "@/components/CopyIdChip";
import { useSession } from "@/components/SessionContext";
import { StatusPill } from "@/components/StatusPill";
import { api } from "@/lib/api-client";
import { canOperateIncidents } from "@/lib/auth";
import {
  ESCALATION_JOB_STYLE,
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

export default function IncidentDetailPage() {
  const params = useParams<{ id: string }>();
  const incidentId = params?.id || "";
  const { session } = useSession();

  const [incident, setIncident] = useState<IncidentDetail | null>(null);
  const [timeline, setTimeline] = useState<AuditEvent[]>([]);
  const [jobs, setJobs] = useState<EscalationJob[]>([]);
  const [notifications, setNotifications] = useState<NotificationRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [noteInput, setNoteInput] = useState("");
  const [busy, setBusy] = useState(false);
  const [expandedAuditId, setExpandedAuditId] = useState<string | null>(null);

  const loadAll = useCallback(async () => {
    if (!incidentId) return;
    setLoading(true);
    setError(null);
    try {
      const [incRes, timeRes, jobsRes, notifRes] = await Promise.allSettled([
        api.getIncident(incidentId),
        api.getIncidentTimeline(incidentId),
        api.listEscalationJobs(incidentId),
        api.listNotifications({ incidentId, size: 20 }),
      ]);
      if (incRes.status === "fulfilled") {
        setIncident(incRes.value);
      } else {
        throw incRes.reason;
      }
      setTimeline(timeRes.status === "fulfilled" ? timeRes.value : []);
      setJobs(jobsRes.status === "fulfilled" ? jobsRes.value : []);
      setNotifications(notifRes.status === "fulfilled" ? notifRes.value.content : []);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load incident.");
    } finally {
      setLoading(false);
    }
  }, [incidentId]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const canOperate = canOperateIncidents(session);
  const allowedTargets = incident ? INCIDENT_ALLOWED_TRANSITIONS[incident.status] : [];

  async function handleTransition(target: IncidentStatus) {
    if (!incident) return;
    setBusy(true);
    setActionError(null);
    try {
      const updated = await api.updateIncident(incident.id, {
        status: target,
        note: noteInput.trim() || undefined,
      });
      setIncident(updated);
      setNoteInput("");
      await loadAll();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to update status.");
    } finally {
      setBusy(false);
    }
  }

  async function handleNoteSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!incident || !noteInput.trim()) return;
    setBusy(true);
    setActionError(null);
    try {
      await api.addIncidentAnnotation(incident.id, noteInput.trim());
      setNoteInput("");
      await loadAll();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Failed to add note.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <ConsoleShell>
      <div className="max-w-[1200px] space-y-6">
        <div className="flex items-center justify-between gap-3 flex-wrap">
          <Link
            href="/incidents"
            className="inline-flex items-center gap-1.5 text-[13px] font-medium text-muted hover:text-ink"
          >
            <ArrowLeft className="w-4 h-4" />
            <span>Back to incidents</span>
          </Link>
          <button
            type="button"
            onClick={() => void loadAll()}
            className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised inline-flex items-center gap-1.5"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
            <span>Refresh</span>
          </button>
        </div>

        {error ? (
          <div className="rounded-lg border border-[#fecaca] bg-[#ffedea] p-4 text-[13px] text-[#831c1e]">
            {error}
          </div>
        ) : !incident ? (
          <div className="py-12 text-center text-[13px] text-muted">Loading incident...</div>
        ) : (
          <>
            {/* Header & State Machine Controls */}
            <div className="border border-line rounded-[12px] p-5 bg-sheet space-y-4">
              <div className="flex flex-col lg:flex-row lg:items-start lg:justify-between gap-4">
                <div className="space-y-2 min-w-0">
                  <div className="flex items-center gap-2 flex-wrap">
                    <StatusPill label={incident.priority} theme={PRIORITY_STYLE[incident.priority]} />
                    <StatusPill
                      label={incident.status}
                      theme={INCIDENT_STATUS_STYLE[incident.status]}
                      showDot
                    />
                    <CopyIdChip value={incident.id} previewLength={12} label="incident id" />
                  </div>
                  <h1 className="text-[22px] font-semibold text-ink tracking-tight break-words">
                    {incident.title}
                  </h1>
                  <p className="text-[13px] text-muted">
                    Source: <strong className="font-medium text-ink">{incident.source}</strong> · Alert:{" "}
                    <span className="mono-id text-ink">{incident.alert_name}</span> · Fingerprint:{" "}
                    <CopyIdChip
                      value={incident.alert_fingerprint}
                      previewLength={14}
                      label="fingerprint"
                    />
                  </p>
                </div>

                <div className="flex items-center gap-2 shrink-0 flex-wrap">
                  <button
                    type="button"
                    disabled={!canOperate || !allowedTargets.includes("ACKNOWLEDGED") || busy}
                    onClick={() => void handleTransition("ACKNOWLEDGED")}
                    className="h-9 px-3.5 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised disabled:opacity-45 disabled:cursor-not-allowed"
                  >
                    Acknowledge
                  </button>
                  <button
                    type="button"
                    disabled={!canOperate || !allowedTargets.includes("RESOLVED") || busy}
                    onClick={() => void handleTransition("RESOLVED")}
                    className="h-9 px-3.5 rounded-md bg-ink text-white text-[13px] font-medium hover:bg-black disabled:opacity-45 disabled:cursor-not-allowed inline-flex items-center gap-1.5"
                  >
                    <CheckCircle2 className="w-4 h-4" />
                    <span>Resolve incident</span>
                  </button>
                </div>
              </div>

              {actionError ? (
                <div className="rounded border border-[#fecaca] bg-[#ffedea] px-3 py-2 text-[12px] text-[#831c1e]">
                  {actionError}
                </div>
              ) : null}

              <dl className="grid grid-cols-2 sm:grid-cols-4 gap-4 pt-3 border-t border-rule text-[12px]">
                <div>
                  <dt className="text-muted">Created</dt>
                  <dd className="mt-0.5 font-medium text-ink num">
                    {formatUtcTimestamp(incident.created_at)}
                  </dd>
                </div>
                <div>
                  <dt className="text-muted">Acknowledged</dt>
                  <dd className="mt-0.5 font-medium text-ink num">
                    {incident.acknowledged_by
                      ? `${incident.acknowledged_by} (${formatUtcTimestamp(incident.acknowledged_at)})`
                      : "—"}
                  </dd>
                </div>
                <div>
                  <dt className="text-muted">Resolved</dt>
                  <dd className="mt-0.5 font-medium text-ink num">
                    {incident.resolved_by
                      ? `${incident.resolved_by} (${formatUtcTimestamp(incident.resolved_at)})`
                      : "—"}
                  </dd>
                </div>
                <div>
                  <dt className="text-muted">Closed / Version</dt>
                  <dd className="mt-0.5 font-medium text-ink num">
                    {incident.closed_at ? formatUtcTimestamp(incident.closed_at) : "Active"} · v
                    {incident.version}
                  </dd>
                </div>
              </dl>
            </div>

            <div className="grid grid-cols-1 lg:grid-cols-3 gap-6 items-start">
              {/* Left 2 cols: Audit Timeline + Annotations */}
              <div className="lg:col-span-2 space-y-6">
                <section className="border border-line rounded-[12px] bg-sheet p-5 space-y-4">
                  <div className="flex items-center justify-between">
                    <h2 className="text-[16px] font-semibold text-ink">
                      Immutable audit timeline ({timeline.length})
                    </h2>
                    <span className="text-[12px] text-muted">Source: audit-service</span>
                  </div>

                  {timeline.length === 0 ? (
                    <div className="rounded border border-dashed border-control p-6 text-center text-[13px] text-muted">
                      No Kafka events recorded for this incident ID yet.
                    </div>
                  ) : (
                    <ol className="space-y-3">
                      {timeline.map((ev) => {
                        const expanded = expandedAuditId === ev.id;
                        return (
                          <li key={ev.id} className="rounded-md border border-line p-3.5">
                            <div className="flex items-center justify-between gap-2 flex-wrap">
                              <div className="flex items-center gap-2">
                                <span className="mono-id text-[12px] font-medium px-2 py-0.5 rounded bg-raised border border-line">
                                  {ev.topic}
                                </span>
                                <span className="text-[13px] font-medium text-ink">{ev.event_type}</span>
                              </div>
                              <span className="num text-[12px] text-muted">
                                {formatUtcTimestamp(ev.occurred_at)}
                              </span>
                            </div>
                            <div className="mt-2 flex items-center justify-between text-[12px] text-faint">
                              <span className="mono-id">
                                trace: {ev.trace_id || "—"} · event: {shortId(ev.event_id, 14)}
                              </span>
                              <button
                                type="button"
                                onClick={() => setExpandedAuditId(expanded ? null : ev.id)}
                                className="text-accent font-medium hover:underline"
                              >
                                {expanded ? "Hide JSON" : "Show envelope payload"}
                              </button>
                            </div>
                            {expanded ? (
                              <pre className="mt-2.5 p-3 rounded bg-raised border border-line text-[11px] mono-id overflow-x-auto">
                                {JSON.stringify(ev.payload, null, 2)}
                              </pre>
                            ) : null}
                          </li>
                        );
                      })}
                    </ol>
                  )}
                </section>

                <section className="border border-line rounded-[12px] bg-sheet p-5 space-y-4">
                  <h2 className="text-[16px] font-semibold text-ink">
                    Investigation annotations ({incident.annotations.length})
                  </h2>

                  {canOperate ? (
                    <form onSubmit={handleNoteSubmit} className="space-y-2.5">
                      <label htmlFor="detail-note" className="block text-[13px] font-medium text-ink">
                        Add responder note
                      </label>
                      <textarea
                        id="detail-note"
                        rows={3}
                        value={noteInput}
                        onChange={(e) => setNoteInput(e.target.value)}
                        placeholder="Add mitigation context or handoff instructions..."
                        className="w-full rounded-md border border-control bg-sheet p-3 text-[13px] text-ink placeholder:text-faint"
                      />
                      <div className="flex justify-end">
                        <button
                          type="submit"
                          disabled={busy || !noteInput.trim()}
                          className="h-8 px-3 rounded-md bg-ink text-white text-[13px] font-medium hover:bg-black disabled:opacity-45 inline-flex items-center gap-1.5"
                        >
                          <MessageSquarePlus className="w-3.5 h-3.5" />
                          <span>Post note</span>
                        </button>
                      </div>
                    </form>
                  ) : null}

                  {incident.annotations.length === 0 ? (
                    <p className="text-[13px] text-muted border border-dashed border-control rounded p-4 text-center">
                      No annotations recorded on this incident.
                    </p>
                  ) : (
                    <ul className="space-y-2.5">
                      {incident.annotations.map((ann) => (
                        <li key={ann.id} className="rounded-md border border-line bg-raised p-3">
                          <div className="flex items-center justify-between text-[12px] text-muted mb-1">
                            <span className="font-medium text-ink">{ann.author}</span>
                            <span className="num">{formatUtcTimestamp(ann.created_at)}</span>
                          </div>
                          <p className="text-[13px] text-ink whitespace-pre-wrap">{ann.note}</p>
                        </li>
                      ))}
                    </ul>
                  )}
                </section>
              </div>

              {/* Right Column: Escalations & Notifications */}
              <div className="space-y-6">
                <section className="border border-line rounded-[12px] bg-sheet p-5 space-y-3">
                  <h2 className="text-[15px] font-semibold text-ink">Escalation jobs ({jobs.length})</h2>
                  {jobs.length === 0 ? (
                    <p className="text-[13px] text-muted">No escalation jobs scheduled.</p>
                  ) : (
                    <ul className="space-y-2.5">
                      {jobs.map((job) => (
                        <li key={job.id} className="rounded border border-line p-3 text-[12px] space-y-1">
                          <div className="flex items-center justify-between">
                            <span className="font-medium text-ink">Tier {job.tier}</span>
                            <StatusPill label={job.status} theme={ESCALATION_JOB_STYLE[job.status]} />
                          </div>
                          <p className="text-muted num inline-flex items-center gap-1">
                            <Clock className="w-3 h-3" /> Next: {formatUtcTimestamp(job.next_escalation_at)}
                          </p>
                          <p className="text-faint mono-id text-[11px]">
                            Lease: {job.lease_owner || "—"}
                          </p>
                        </li>
                      ))}
                    </ul>
                  )}
                </section>

                <section className="border border-line rounded-[12px] bg-sheet p-5 space-y-3">
                  <h2 className="text-[15px] font-semibold text-ink">
                    Notifications ({notifications.length})
                  </h2>
                  {notifications.length === 0 ? (
                    <p className="text-[13px] text-muted">No notifications sent yet.</p>
                  ) : (
                    <ul className="space-y-2.5">
                      {notifications.map((notif) => (
                        <li key={notif.id} className="rounded border border-line p-3 text-[12px] space-y-1">
                          <div className="flex items-center justify-between gap-2">
                            <span className="font-medium text-ink">{notif.channel}</span>
                            <StatusPill
                              label={notif.status}
                              theme={NOTIFICATION_STATUS_STYLE[notif.status]}
                              showDot
                            />
                          </div>
                          <p className="text-muted truncate">{notif.recipient}</p>
                          <p className="text-faint num">{notif.attempts} attempt(s)</p>
                        </li>
                      ))}
                    </ul>
                  )}
                </section>
              </div>
            </div>
          </>
        )}
      </div>
    </ConsoleShell>
  );
}
