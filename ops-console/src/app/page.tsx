"use client";

import React, { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { ArrowRight, RefreshCw } from "lucide-react";
import { ConsoleShell } from "@/components/ConsoleShell";
import { CopyIdChip } from "@/components/CopyIdChip";
import { IncidentDrawer } from "@/components/IncidentDrawer";
import { StatusPill } from "@/components/StatusPill";
import { api } from "@/lib/api-client";
import {
  formatRelativeAge,
  formatUtcTimestamp,
  INCIDENT_STATUS_STYLE,
  PRIORITY_STYLE,
} from "@/lib/format";
import type {
  AuditEvent,
  IncidentPriority,
  IncidentSummary,
  NotificationRecord,
  RoutingRule,
} from "@/lib/types";

type MetricMode = "firing" | "escalated" | "notifications" | "dlq";

export default function OverviewPage() {
  const [incidents, setIncidents] = useState<IncidentSummary[]>([]);
  const [totalIncidents, setTotalIncidents] = useState(0);
  const [rules, setRules] = useState<RoutingRule[]>([]);
  const [notifications, setNotifications] = useState<NotificationRecord[]>([]);
  const [auditEvents, setAuditEvents] = useState<AuditEvent[]>([]);
  const [apiKeyCount, setApiKeyCount] = useState<number | null>(null);
  const [policyCount, setPolicyCount] = useState<number>(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [updatedAt, setUpdatedAt] = useState<string | null>(null);
  const [selectedMetric, setSelectedMetric] = useState<MetricMode>("firing");
  const [drawerIncidentId, setDrawerIncidentId] = useState<string | null>(null);

  const loadOverview = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [incRes, rulesRes, notifRes, auditRes, policyRes, keysRes] = await Promise.allSettled([
        api.listIncidents({ size: 50 }),
        api.listRules(),
        api.listNotifications({ size: 50 }),
        api.listAuditEvents({ size: 40 }),
        api.listPolicies(),
        api.listApiKeys(),
      ]);

      if (incRes.status === "fulfilled") {
        setIncidents(incRes.value.content);
        setTotalIncidents(incRes.value.total_elements);
      } else {
        throw incRes.reason;
      }

      setRules(rulesRes.status === "fulfilled" ? rulesRes.value : []);
      setNotifications(notifRes.status === "fulfilled" ? notifRes.value.content : []);
      setAuditEvents(auditRes.status === "fulfilled" ? auditRes.value.content : []);
      setPolicyCount(policyRes.status === "fulfilled" ? policyRes.value.length : 0);
      setApiKeyCount(keysRes.status === "fulfilled" ? keysRes.value.filter((k) => k.active).length : null);
      setUpdatedAt(new Date().toISOString());
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load overview metrics.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadOverview();
  }, [loadOverview]);

  const firingCount = incidents.filter((i) => i.status === "FIRING").length;
  const escalatedCount = incidents.filter(
    (i) => i.status === "ESCALATED" || i.status === "CRITICAL"
  ).length;
  const sentCount = notifications.filter((n) => n.status === "SENT").length;
  const dlqCount = notifications.filter((n) => n.status === "FAILED_DLQ").length;

  const activeTotal = firingCount + escalatedCount;
  const headlineFinding =
    dlqCount > 0
      ? `${activeTotal} active unacknowledged incidents · ${dlqCount} notification failure${dlqCount === 1 ? "" : "s"} in dead-letter queue.`
      : activeTotal > 0
        ? `${activeTotal} active unacknowledged incidents across ${incidents.length} loaded cases.`
        : "Zero active firing or escalated incidents right now.";

  const priorityRows: Array<{ label: IncidentPriority; count: number }> = (
    ["P1", "P2", "P3", "P4"] as const
  ).map((p) => ({
    label: p,
    count: incidents.filter((i) => i.priority === p).length,
  }));

  const topicMap = new Map<string, number>();
  for (const ev of auditEvents) {
    topicMap.set(ev.topic, (topicMap.get(ev.topic) || 0) + 1);
  }
  const topicRows = Array.from(topicMap.entries())
    .map(([label, count]) => ({ label, count }))
    .sort((a, b) => b.count - a.count)
    .slice(0, 6);

  const chartRows =
    selectedMetric === "notifications" || selectedMetric === "dlq"
      ? [
          { label: "Delivered (SENT)", count: sentCount },
          { label: "Queued (PENDING)", count: notifications.filter((n) => n.status === "PENDING").length },
          { label: "Dead-letter (FAILED_DLQ)", count: dlqCount },
        ]
      : selectedMetric === "escalated"
        ? topicRows.length > 0
          ? topicRows
          : [{ label: "No events loaded", count: 0 }]
        : priorityRows;

  const maxBar = Math.max(1, ...chartRows.map((r) => r.count));

  return (
    <ConsoleShell>
      <div className="max-w-[1220px] space-y-6">
        {/* Title Row */}
        <div className="flex flex-col sm:flex-row sm:items-start sm:justify-between gap-3">
          <div>
            <div className="flex items-center gap-2.5">
              <h1 className="text-[22px] font-semibold text-ink tracking-tight">Overview</h1>
              {updatedAt ? (
                <span className="inline-flex items-center gap-1.5 text-[12px] text-muted num">
                  <span className="w-1.5 h-1.5 rounded-full bg-[#247b50]" aria-hidden="true" />
                  Updated {formatUtcTimestamp(updatedAt)}
                </span>
              ) : null}
            </div>
            <p className="text-[14px] text-muted mt-1">{headlineFinding}</p>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={() => void loadOverview()}
              disabled={loading}
              className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised inline-flex items-center gap-1.5 disabled:opacity-50"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
              <span>Refresh</span>
            </button>
            <Link
              href="/incidents"
              className="h-8 px-3.5 rounded-md bg-ink text-white text-[13px] font-medium hover:bg-black inline-flex items-center gap-1.5"
            >
              <span>Open queue</span>
              <ArrowRight className="w-3.5 h-3.5" />
            </Link>
          </div>
        </div>

        {error ? (
          <div className="rounded-lg border border-[#fecaca] bg-[#ffedea] px-4 py-3 text-[13px] text-[#831c1e] flex items-center justify-between gap-3">
            <span>{error}</span>
            <button type="button" onClick={() => void loadOverview()} className="underline font-medium shrink-0">
              Retry
            </button>
          </div>
        ) : null}

        {/* Pipeline Configuration Strip (4 equal cells divided by 1px borders) */}
        <div className="border border-line rounded-[10px] grid grid-cols-2 lg:grid-cols-4 divide-y lg:divide-y-0 lg:divide-x divide-line bg-sheet">
          <Link href="/api-keys" className="p-4 hover:bg-raised transition-colors flex flex-col justify-between gap-1">
            <div className="flex items-center justify-between text-[13px] font-medium text-ink">
              <span>Ingestion API keys</span>
              <ArrowRight className="w-3.5 h-3.5 text-faint" />
            </div>
            <p className="text-[12px] text-muted num">
              {apiKeyCount === null ? "Admin access required" : `${apiKeyCount} active service keys`}
            </p>
          </Link>

          <Link href="/rules" className="p-4 hover:bg-raised transition-colors flex flex-col justify-between gap-1">
            <div className="flex items-center justify-between text-[13px] font-medium text-ink">
              <span>Routing rules</span>
              <ArrowRight className="w-3.5 h-3.5 text-faint" />
            </div>
            <p className="text-[12px] text-muted num">{rules.filter((r) => r.active).length} active ranked rules</p>
          </Link>

          <Link href="/escalations" className="p-4 hover:bg-raised transition-colors flex flex-col justify-between gap-1">
            <div className="flex items-center justify-between text-[13px] font-medium text-ink">
              <span>Escalation policies</span>
              <ArrowRight className="w-3.5 h-3.5 text-faint" />
            </div>
            <p className="text-[12px] text-muted num">{policyCount} configured tier schedules</p>
          </Link>

          <Link href="/audit" className="p-4 hover:bg-raised transition-colors flex flex-col justify-between gap-1">
            <div className="flex items-center justify-between text-[13px] font-medium text-ink">
              <span>Audit event ledger</span>
              <ArrowRight className="w-3.5 h-3.5 text-faint" />
            </div>
            <p className="text-[12px] text-muted num">{auditEvents.length} recent envelopes captured</p>
          </Link>
        </div>

        {/* Divided KPI Strip + Metric-Switchable Distribution */}
        <section className="rounded-[10px] border border-line bg-raised p-1.5 space-y-1.5">
          <div className="grid grid-cols-2 lg:grid-cols-4 bg-sheet rounded-md border border-line divide-y lg:divide-y-0 lg:divide-x divide-line overflow-hidden">
            {(
              [
                {
                  id: "firing",
                  label: "Firing incidents",
                  value: firingCount,
                  unit: `of ${totalIncidents} total`,
                  danger: false,
                },
                {
                  id: "escalated",
                  label: "Escalated / Critical",
                  value: escalatedCount,
                  unit: "Tier 2+ active",
                  danger: false,
                },
                {
                  id: "notifications",
                  label: "Notifications sent",
                  value: sentCount,
                  unit: `of ${notifications.length} dispatches`,
                  danger: false,
                },
                {
                  id: "dlq",
                  label: "Dead-letter queue",
                  value: dlqCount,
                  unit: "notification.failed.dlq",
                  danger: dlqCount > 0,
                },
              ] as const
            ).map((cell) => {
              const selected = selectedMetric === cell.id;
              return (
                <button
                  key={cell.id}
                  type="button"
                  onClick={() => setSelectedMetric(cell.id)}
                  className={`text-left p-4 transition-colors border-t-2 ${
                    selected ? "border-t-accent bg-sheet" : "border-t-transparent hover:bg-raised"
                  }`}
                >
                  <span className={`block text-[13px] ${selected ? "font-medium text-ink" : "text-muted"}`}>
                    {cell.label}
                  </span>
                  <div className="mt-1.5 flex items-baseline gap-2">
                    <span
                      className={`num text-[26px] font-normal leading-none ${
                        cell.danger ? "text-[#c4242a]" : "text-ink"
                      }`}
                    >
                      {loading && !updatedAt ? "—" : cell.value}
                    </span>
                    <span className="text-[12px] text-faint num">{cell.unit}</span>
                  </div>
                </button>
              );
            })}
          </div>

          {/* Single-Series Bar Breakdown controlled directly by the KPI cells */}
          <div className="bg-sheet rounded-md border border-line p-5">
            <div className="flex items-center justify-between mb-4">
              <h2 className="text-[15px] font-medium text-ink">
                {selectedMetric === "firing"
                  ? "Incidents by priority"
                  : selectedMetric === "escalated"
                    ? "Recent Kafka audit volume by topic"
                    : "Notification dispatch outcome"}
              </h2>
              <span className="text-[12px] text-muted">
                Select any metric above to switch breakdown
              </span>
            </div>

            <div className="space-y-3">
              {chartRows.map((row) => {
                const pct = Math.round((row.count / maxBar) * 100);
                return (
                  <div key={row.label} className="grid grid-cols-[160px_1fr_48px] items-center gap-3 text-[13px]">
                    <span className="text-ink truncate mono-id text-[12px]">{row.label}</span>
                    <div className="h-2.5 bg-rule rounded-sm overflow-hidden">
                      <div
                        className="h-full rounded-sm transition-[width]"
                        style={{
                          width: `${row.count === 0 ? 0 : Math.max(4, pct)}%`,
                          backgroundColor: "#ea580c",
                        }}
                      />
                    </div>
                    <span className="num text-right text-ink font-medium">{row.count}</span>
                  </div>
                );
              })}
            </div>
          </div>
        </section>

        {/* Bottom Balanced Row: Recent Incidents (2/3) + Latest Audit Events (1/3) */}
        <div className="grid grid-cols-1 lg:grid-cols-3 gap-6 items-start">
          <section className="lg:col-span-2 border border-line rounded-[10px] bg-sheet overflow-hidden">
            <div className="px-5 py-3.5 border-b border-line flex items-center justify-between">
              <h2 className="text-[16px] font-medium text-ink">Recent incidents</h2>
              <Link href="/incidents" className="text-[13px] font-medium text-accent hover:underline">
                View all ({totalIncidents})
              </Link>
            </div>

            {incidents.length === 0 ? (
              <div className="p-6 text-center text-[13px] text-muted">
                No incidents found. Send a webhook alert from{" "}
                <Link href="/api-keys#simulator" className="text-accent underline">
                  Simulate alert
                </Link>{" "}
                to test the pipeline.
              </div>
            ) : (
              <div className="divide-y divide-rule">
                {incidents.slice(0, 5).map((inc) => (
                  <div
                    key={inc.id}
                    onClick={() => setDrawerIncidentId(inc.id)}
                    className="px-5 py-3 flex items-center justify-between gap-4 hover:bg-raised cursor-pointer transition-colors"
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-2 flex-wrap">
                        <StatusPill label={inc.priority} theme={PRIORITY_STYLE[inc.priority]} />
                        <span className="text-[14px] font-medium text-ink truncate">{inc.title}</span>
                      </div>
                      <div className="mt-1 flex items-center gap-3 text-[12px] text-muted">
                        <CopyIdChip value={inc.id} label="incident id" />
                        <span>{inc.source}</span>
                        <span>{inc.alert_name}</span>
                      </div>
                    </div>
                    <div className="flex items-center gap-3 shrink-0">
                      <StatusPill label={inc.status} theme={INCIDENT_STATUS_STYLE[inc.status]} showDot />
                      <span className="text-[12px] text-muted num w-16 text-right">
                        {formatRelativeAge(inc.created_at)}
                      </span>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </section>

          <section className="border border-line rounded-[10px] bg-sheet overflow-hidden">
            <div className="px-5 py-3.5 border-b border-line flex items-center justify-between">
              <h2 className="text-[16px] font-medium text-ink">Latest audit trail</h2>
              <Link href="/audit" className="text-[13px] font-medium text-accent hover:underline">
                Explore
              </Link>
            </div>

            {auditEvents.length === 0 ? (
              <div className="p-6 text-center text-[13px] text-muted">No domain events captured yet.</div>
            ) : (
              <ul className="divide-y divide-rule">
                {auditEvents.slice(0, 5).map((ev) => (
                  <li key={ev.id} className="px-5 py-3 space-y-1">
                    <div className="flex items-center justify-between gap-2">
                      <span className="mono-id text-[12px] font-medium text-ink truncate">{ev.topic}</span>
                      <span className="num text-[12px] text-muted shrink-0">
                        {formatRelativeAge(ev.occurred_at)}
                      </span>
                    </div>
                    <p className="text-[12px] text-muted truncate">{ev.event_type}</p>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </div>
      </div>

      <IncidentDrawer
        incidentId={drawerIncidentId}
        onClose={() => setDrawerIncidentId(null)}
        onUpdated={() => void loadOverview()}
      />
    </ConsoleShell>
  );
}
