"use client";

import React, { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { RefreshCw } from "lucide-react";
import { ConsoleShell } from "@/components/ConsoleShell";
import { CopyIdChip } from "@/components/CopyIdChip";
import { api } from "@/lib/api-client";
import { formatUtcTimestamp, shortId } from "@/lib/format";
import type { AuditEvent } from "@/lib/types";

const KAFKA_TOPICS = [
  "alert.raw",
  "alert.evaluated",
  "incident.created",
  "incident.state.changed",
  "escalation.triggered",
  "escalation.cancelled",
  "notification.dispatched",
];

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export default function AuditPage() {
  const [topic, setTopic] = useState("");
  const [eventType, setEventType] = useState("");
  const [incidentFilter, setIncidentFilter] = useState("");
  const [events, setEvents] = useState<AuditEvent[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [expandedId, setExpandedId] = useState<string | null>(null);
  const trimmedIncidentFilter = incidentFilter.trim();
  const invalidIncidentUuid = trimmedIncidentFilter.length > 0 && !UUID_PATTERN.test(trimmedIncidentFilter);

  const loadAudit = useCallback(async () => {
    if (trimmedIncidentFilter.length > 0 && !UUID_PATTERN.test(trimmedIncidentFilter)) {
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const res = await api.listAuditEvents({
        topic: topic || undefined,
        eventType: eventType.trim() || undefined,
        incidentId: trimmedIncidentFilter || undefined,
        size: 50,
      });
      setEvents(res.content);
      setTotalElements(res.total_elements);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load audit ledger.");
    } finally {
      setLoading(false);
    }
  }, [topic, eventType, trimmedIncidentFilter]);

  useEffect(() => {
    void loadAudit();
  }, [loadAudit]);

  return (
    <ConsoleShell>
      <div className="max-w-[1220px] space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
          <div>
            <h1 className="text-[22px] font-semibold text-ink tracking-tight">Audit ledger</h1>
            <p className="text-[13px] text-muted mt-0.5">
              Immutable JSONB domain event history recorded by audit-service across all 7 core Kafka topics
            </p>
          </div>
          <button
            type="button"
            onClick={() => void loadAudit()}
            className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised inline-flex items-center gap-1.5 self-start"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
            <span>Refresh</span>
          </button>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap items-center gap-2.5">
            <select
              aria-label="Kafka topic filter"
              value={topic}
              onChange={(e) => setTopic(e.target.value)}
              className="h-8 px-2.5 rounded-md border border-control bg-sheet text-[13px]"
            >
              <option value="">All 7 topics</option>
              {KAFKA_TOPICS.map((t) => (
                <option key={t} value={t}>
                  {t}
                </option>
              ))}
            </select>

            <input
              type="search"
              value={eventType}
              onChange={(e) => setEventType(e.target.value)}
              placeholder="Event type (e.g. IncidentCreatedEvent)"
              aria-label="Filter by event type"
              className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] w-60"
            />

            <input
              type="search"
              value={incidentFilter}
              onChange={(e) => setIncidentFilter(e.target.value)}
              placeholder="Incident UUID (optional)"
              aria-label="Filter by incident UUID"
              className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] mono-id w-64"
            />
          </div>

          <span className="text-[12px] text-muted num">
            {invalidIncidentUuid ? "Enter full 36-char UUID to filter" : `${totalElements} ledger records`}
          </span>
        </div>

        {error ? (
          <div className="rounded-md border border-[#fecaca] bg-[#ffedea] px-4 py-3 text-[13px] text-[#831c1e]">
            {error}
          </div>
        ) : null}

        <div className="overflow-x-auto">
          <table className="w-full border-collapse text-left">
            <thead>
              <tr className="text-[12px] text-muted font-normal border-b border-line">
                <th className="py-2.5 pr-3 font-normal">Topic</th>
                <th className="py-2.5 px-3 font-normal">Event type</th>
                <th className="py-2.5 px-3 font-normal">Incident</th>
                <th className="py-2.5 px-3 font-normal">Event ID</th>
                <th className="py-2.5 px-3 font-normal text-right">Occurred</th>
                <th className="py-2.5 pl-3 font-normal text-right">Envelope</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-rule text-[13px]">
              {loading && events.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-8 text-center text-muted">
                    Loading audit events...
                  </td>
                </tr>
              ) : events.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-10 text-center text-muted">
                    No audit events match your filters.
                  </td>
                </tr>
              ) : (
                events.map((ev) => {
                  const open = expandedId === ev.id;
                  return (
                    <React.Fragment key={ev.id}>
                      <tr className="hover:bg-raised">
                        <td className="py-3 pr-3">
                          <span className="mono-id text-[12px] px-2 py-0.5 rounded bg-raised border border-line text-ink">
                            {ev.topic}
                          </span>
                        </td>
                        <td className="py-3 px-3 font-medium text-ink">{ev.event_type}</td>
                        <td className="py-3 px-3">
                          {ev.incident_id ? (
                            <Link
                              href={`/incidents/${ev.incident_id}`}
                              className="mono-id text-[12px] text-accent hover:underline"
                            >
                              {shortId(ev.incident_id, 10)}
                            </Link>
                          ) : (
                            <span className="text-faint">—</span>
                          )}
                        </td>
                        <td className="py-3 px-3">
                          <CopyIdChip value={ev.event_id} previewLength={12} label="event id" />
                        </td>
                        <td className="py-3 px-3 text-right num text-muted whitespace-nowrap">
                          {formatUtcTimestamp(ev.occurred_at)}
                        </td>
                        <td className="py-3 pl-3 text-right">
                          <button
                            type="button"
                            onClick={() => setExpandedId(open ? null : ev.id)}
                            className="text-[12px] font-medium text-accent hover:underline"
                          >
                            {open ? "Hide JSON" : "View JSON"}
                          </button>
                        </td>
                      </tr>
                      {open ? (
                        <tr className="bg-raised">
                          <td colSpan={6} className="px-4 py-3">
                            <pre className="text-[11px] mono-id bg-sheet border border-line rounded p-3 overflow-x-auto">
                              {JSON.stringify(ev.payload, null, 2)}
                            </pre>
                          </td>
                        </tr>
                      ) : null}
                    </React.Fragment>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>
    </ConsoleShell>
  );
}
