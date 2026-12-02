"use client";

import React, { Suspense, useCallback, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import { RefreshCw, Search } from "lucide-react";
import { ConsoleShell } from "@/components/ConsoleShell";
import { CopyIdChip } from "@/components/CopyIdChip";
import { IncidentDrawer } from "@/components/IncidentDrawer";
import { useSession } from "@/components/SessionContext";
import { StatusPill } from "@/components/StatusPill";
import { api } from "@/lib/api-client";
import { canOperateIncidents } from "@/lib/auth";
import {
  formatRelativeAge,
  formatUtcTimestamp,
  INCIDENT_STATUS_STYLE,
  PRIORITY_STYLE,
} from "@/lib/format";
import {
  INCIDENT_ALLOWED_TRANSITIONS,
  type IncidentPriority,
  type IncidentStatus,
  type IncidentSummary,
} from "@/lib/types";

const STATUS_TABS: Array<{ id: IncidentStatus | "ALL"; label: string }> = [
  { id: "ALL", label: "All" },
  { id: "FIRING", label: "Firing" },
  { id: "ESCALATED", label: "Escalated" },
  { id: "CRITICAL", label: "Critical" },
  { id: "ACKNOWLEDGED", label: "Acknowledged" },
  { id: "RESOLVED", label: "Resolved" },
  { id: "CLOSED", label: "Closed" },
];

function IncidentsWorkspace() {
  const { session } = useSession();
  const searchParams = useSearchParams();
  const initialQuery = searchParams.get("q") || "";

  const [statusFilter, setStatusFilter] = useState<IncidentStatus | "ALL">("ALL");
  const [priorityFilter, setPriorityFilter] = useState<IncidentPriority | "ALL">("ALL");
  const [searchText, setSearchText] = useState(initialQuery);
  const [autoRefresh, setAutoRefresh] = useState(true);
  const [page, setPage] = useState(0);

  const [rows, setRows] = useState<IncidentSummary[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busyRowId, setBusyRowId] = useState<string | null>(null);
  const [selectedId, setSelectedId] = useState<string | null>(null);

  useEffect(() => {
    setSearchText(initialQuery);
  }, [initialQuery]);

  const loadIncidents = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.listIncidents({
        status: statusFilter === "ALL" ? undefined : statusFilter,
        priority: priorityFilter === "ALL" ? undefined : priorityFilter,
        page,
        size: 20,
      });
      setRows(res.content);
      setTotalElements(res.total_elements);
      setTotalPages(Math.max(1, res.total_pages));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load incident feed.");
    } finally {
      setLoading(false);
    }
  }, [statusFilter, priorityFilter, page]);

  useEffect(() => {
    void loadIncidents();
  }, [loadIncidents]);

  useEffect(() => {
    if (!autoRefresh) return;
    const timer = window.setInterval(() => {
      void loadIncidents();
    }, 10_000);
    return () => window.clearInterval(timer);
  }, [autoRefresh, loadIncidents]);

  const canOperate = canOperateIncidents(session);
  const q = searchText.trim().toLowerCase();
  const visibleRows = q
    ? rows.filter(
        (r) =>
          r.title.toLowerCase().includes(q) ||
          r.source.toLowerCase().includes(q) ||
          r.alert_name.toLowerCase().includes(q) ||
          r.alert_fingerprint.toLowerCase().includes(q) ||
          r.id.toLowerCase().includes(q)
      )
    : rows;

  async function quickAcknowledge(e: React.MouseEvent, inc: IncidentSummary) {
    e.stopPropagation();
    setBusyRowId(inc.id);
    setError(null);
    try {
      await api.updateIncident(inc.id, { status: "ACKNOWLEDGED" });
      await loadIncidents();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to acknowledge incident.");
    } finally {
      setBusyRowId(null);
    }
  }

  return (
    <ConsoleShell>
      <div className="max-w-[1240px] space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
          <div>
            <h1 className="text-[22px] font-semibold text-ink tracking-tight">Incidents</h1>
            <p className="text-[13px] text-muted mt-0.5">
              Deduplicated incident queue across PostgreSQL and Kafka event streams
            </p>
          </div>
          <div className="flex items-center gap-2.5">
            <label className="inline-flex items-center gap-1.5 text-[12px] text-muted cursor-pointer select-none">
              <input
                type="checkbox"
                checked={autoRefresh}
                onChange={(e) => setAutoRefresh(e.target.checked)}
                className="rounded border-control"
              />
              <span>Auto-poll (10s)</span>
            </label>
            <button
              type="button"
              onClick={() => void loadIncidents()}
              className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised inline-flex items-center gap-1.5"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
              <span>Refresh</span>
            </button>
          </div>
        </div>

        {/* Underline Status Tabs */}
        <div className="border-b border-line flex items-center gap-5 overflow-x-auto text-[13px]">
          {STATUS_TABS.map((tab) => {
            const active = statusFilter === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => {
                  setStatusFilter(tab.id);
                  setPage(0);
                }}
                className={`py-2.5 border-b-2 whitespace-nowrap transition-colors ${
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

        {/* Toolbar */}
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="flex items-center gap-2.5 flex-wrap">
            <div className="relative w-full sm:w-[290px]">
              <Search className="w-3.5 h-3.5 text-faint absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
              <input
                type="search"
                value={searchText}
                onChange={(e) => setSearchText(e.target.value)}
                placeholder="Filter by title, source, or fingerprint..."
                aria-label="Filter incidents"
                className="w-full h-8 pl-8 pr-3 rounded-md border border-control bg-sheet text-[13px] text-ink placeholder:text-faint"
              />
            </div>

            <select
              aria-label="Priority filter"
              value={priorityFilter}
              onChange={(e) => {
                setPriorityFilter(e.target.value as IncidentPriority | "ALL");
                setPage(0);
              }}
              className="h-8 px-2.5 rounded-md border border-control bg-sheet text-[13px] text-ink"
            >
              <option value="ALL">All priorities</option>
              <option value="P1">P1 · Critical</option>
              <option value="P2">P2 · High</option>
              <option value="P3">P3 · Warning</option>
              <option value="P4">P4 · Info</option>
            </select>
          </div>

          <span className="text-[12px] text-muted num">
            {visibleRows.length} shown · {totalElements} total incidents
          </span>
        </div>

        {error ? (
          <div className="rounded-lg border border-[#fecaca] bg-[#ffedea] px-4 py-3 text-[13px] text-[#831c1e] flex items-center justify-between">
            <span>{error}</span>
            <button type="button" onClick={() => void loadIncidents()} className="underline font-medium">
              Retry
            </button>
          </div>
        ) : null}

        {/* Desktop Table */}
        <div className="hidden md:block overflow-x-auto">
          <table className="w-full border-collapse text-left">
            <thead>
              <tr className="text-[12px] text-muted font-normal border-b border-line">
                <th className="py-2.5 pr-3 font-normal w-[42%]">Incident</th>
                <th className="py-2.5 px-3 font-normal">Priority</th>
                <th className="py-2.5 px-3 font-normal">State</th>
                <th className="py-2.5 px-3 font-normal">Fingerprint</th>
                <th className="py-2.5 px-3 font-normal text-right">Age</th>
                <th className="py-2.5 pl-3 font-normal text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-rule text-[13px]">
              {loading && visibleRows.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-8 text-center text-muted">
                    Loading incidents...
                  </td>
                </tr>
              ) : visibleRows.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-10 text-center text-muted">
                    No incidents match the active filters.
                  </td>
                </tr>
              ) : (
                visibleRows.map((inc) => {
                  const selected = selectedId === inc.id;
                  const canAck =
                    canOperate && INCIDENT_ALLOWED_TRANSITIONS[inc.status].includes("ACKNOWLEDGED");
                  return (
                    <tr
                      key={inc.id}
                      onClick={() => setSelectedId(inc.id)}
                      className={`cursor-pointer transition-colors ${
                        selected ? "bg-active" : "hover:bg-raised"
                      }`}
                    >
                      <td className="py-3 pr-3">
                        <div className="font-medium text-ink truncate max-w-[440px]">
                          {inc.title}
                        </div>
                        <div className="text-[12px] text-muted mt-0.5 flex items-center gap-2">
                          <CopyIdChip value={inc.id} label="incident id" />
                          <span>{inc.source}</span>
                          <span>·</span>
                          <span>{inc.alert_name}</span>
                        </div>
                      </td>
                      <td className="py-3 px-3">
                        <StatusPill label={inc.priority} theme={PRIORITY_STYLE[inc.priority]} />
                      </td>
                      <td className="py-3 px-3">
                        <StatusPill
                          label={inc.status}
                          theme={INCIDENT_STATUS_STYLE[inc.status]}
                          showDot
                        />
                      </td>
                      <td className="py-3 px-3">
                        <CopyIdChip value={inc.alert_fingerprint} previewLength={10} label="fingerprint" />
                      </td>
                      <td
                        className="py-3 px-3 text-right num text-muted whitespace-nowrap"
                        title={formatUtcTimestamp(inc.created_at)}
                      >
                        {formatRelativeAge(inc.created_at)}
                      </td>
                      <td className="py-3 pl-3 text-right">
                        {canAck ? (
                          <button
                            type="button"
                            disabled={busyRowId === inc.id}
                            onClick={(e) => void quickAcknowledge(e, inc)}
                            className="h-7 px-2.5 rounded border border-control bg-sheet text-[12px] font-medium text-ink hover:bg-active disabled:opacity-50"
                          >
                            {busyRowId === inc.id ? "Saving..." : "Ack"}
                          </button>
                        ) : (
                          <span className="text-[12px] text-faint">Inspect</span>
                        )}
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>

        {/* Mobile Two-Line Rows */}
        <div className="md:hidden divide-y divide-rule border-t border-line">
          {visibleRows.length === 0 ? (
            <p className="py-8 text-center text-[13px] text-muted">
              {loading ? "Loading incidents..." : "No matching incidents."}
            </p>
          ) : (
            visibleRows.map((inc) => (
              <div
                key={inc.id}
                onClick={() => setSelectedId(inc.id)}
                className="py-3 flex items-start justify-between gap-3 cursor-pointer"
              >
                <div className="min-w-0 space-y-1">
                  <p className="text-[14px] font-medium text-ink truncate">{inc.title}</p>
                  <div className="flex items-center gap-2 flex-wrap">
                    <StatusPill label={inc.priority} theme={PRIORITY_STYLE[inc.priority]} />
                    <StatusPill label={inc.status} theme={INCIDENT_STATUS_STYLE[inc.status]} showDot />
                    <span className="text-[12px] text-muted num">
                      {formatRelativeAge(inc.created_at)}
                    </span>
                  </div>
                </div>
              </div>
            ))
          )}
        </div>

        {/* Pagination */}
        {totalPages > 1 ? (
          <div className="pt-2 flex items-center justify-between text-[12px] text-muted">
            <span className="num">
              Page {page + 1} of {totalPages}
            </span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={page === 0}
                onClick={() => setPage((p) => Math.max(0, p - 1))}
                className="h-7 px-2.5 rounded border border-control bg-sheet text-ink disabled:opacity-45"
              >
                Previous
              </button>
              <button
                type="button"
                disabled={page + 1 >= totalPages}
                onClick={() => setPage((p) => p + 1)}
                className="h-7 px-2.5 rounded border border-control bg-sheet text-ink disabled:opacity-45"
              >
                Next
              </button>
            </div>
          </div>
        ) : null}
      </div>

      <IncidentDrawer
        incidentId={selectedId}
        onClose={() => setSelectedId(null)}
        onUpdated={() => void loadIncidents()}
      />
    </ConsoleShell>
  );
}

export default function IncidentsPage() {
  return (
    <Suspense
      fallback={
        <ConsoleShell>
          <div className="text-[13px] text-muted py-12 text-center">Loading incident feed...</div>
        </ConsoleShell>
      }
    >
      <IncidentsWorkspace />
    </Suspense>
  );
}
