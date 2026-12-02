"use client";

import React, { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { ExternalLink, RefreshCw } from "lucide-react";
import { ConsoleShell } from "@/components/ConsoleShell";
import { CopyIdChip } from "@/components/CopyIdChip";
import { useSession } from "@/components/SessionContext";
import { StatusPill } from "@/components/StatusPill";
import { api } from "@/lib/api-client";
import { formatUtcTimestamp, NOTIFICATION_STATUS_STYLE } from "@/lib/format";
import type { NotificationRecord, NotificationStatus } from "@/lib/types";

export default function NotificationsPage() {
  const { runtimeConfig } = useSession();
  const [statusFilter, setStatusFilter] = useState<NotificationStatus | "ALL">("ALL");
  const [items, setItems] = useState<NotificationRecord[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [expandedId, setExpandedId] = useState<string | null>(null);

  const loadNotifications = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.listNotifications({
        status: statusFilter === "ALL" ? undefined : statusFilter,
        size: 30,
      });
      setItems(res.content);
      setTotalElements(res.total_elements);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load notifications.");
    } finally {
      setLoading(false);
    }
  }, [statusFilter]);

  useEffect(() => {
    void loadNotifications();
  }, [loadNotifications]);

  return (
    <ConsoleShell>
      <div className="max-w-[1220px] space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
          <div>
            <h1 className="text-[22px] font-semibold text-ink tracking-tight">Notifications</h1>
            <p className="text-[13px] text-muted mt-0.5">
              Multi-channel dispatch attempts across SMTP (MailHog) and Slack webhooks with DLQ visibility
            </p>
          </div>
          <div className="flex items-center gap-2">
            <a
              href={runtimeConfig?.mailhogUrl || "http://localhost:8025"}
              target="_blank"
              rel="noreferrer"
              className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised inline-flex items-center gap-1.5"
            >
              <span>Inspect MailHog inbox</span>
              <ExternalLink className="w-3.5 h-3.5 text-faint" />
            </a>
            <button
              type="button"
              onClick={() => void loadNotifications()}
              className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised inline-flex items-center gap-1.5"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
              <span>Refresh</span>
            </button>
          </div>
        </div>

        <div className="border-b border-line flex items-center justify-between gap-4">
          <div className="flex items-center gap-5 text-[13px]">
            {(
              [
                { id: "ALL", label: "All" },
                { id: "SENT", label: "Sent" },
                { id: "PENDING", label: "Pending" },
                { id: "FAILED_DLQ", label: "Dead-letter (DLQ)" },
              ] as const
            ).map((tab) => (
              <button
                key={tab.id}
                type="button"
                onClick={() => setStatusFilter(tab.id)}
                className={`py-2.5 border-b-2 transition-colors ${
                  statusFilter === tab.id
                    ? "border-accent text-ink font-medium"
                    : "border-transparent text-muted hover:text-ink"
                }`}
              >
                {tab.label}
              </button>
            ))}
          </div>
          <span className="text-[12px] text-muted num">{totalElements} total</span>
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
                <th className="py-2.5 pr-3 font-normal">Channel & Recipient</th>
                <th className="py-2.5 px-3 font-normal">Subject / Trigger</th>
                <th className="py-2.5 px-3 font-normal">Status</th>
                <th className="py-2.5 px-3 font-normal text-right">Attempts</th>
                <th className="py-2.5 px-3 font-normal text-right">Timestamp</th>
                <th className="py-2.5 pl-3 font-normal text-right">Log</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-rule text-[13px]">
              {loading && items.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-8 text-center text-muted">
                    Loading notification logs...
                  </td>
                </tr>
              ) : items.length === 0 ? (
                <tr>
                  <td colSpan={6} className="py-10 text-center text-muted">
                    No notifications found for the selected filter.
                  </td>
                </tr>
              ) : (
                items.map((n) => {
                  const open = expandedId === n.id;
                  return (
                    <React.Fragment key={n.id}>
                      <tr className="hover:bg-raised">
                        <td className="py-3 pr-3">
                          <div className="font-medium text-ink">{n.channel}</div>
                          <div className="text-[12px] text-muted truncate max-w-[240px]">
                            {n.recipient}
                          </div>
                        </td>
                        <td className="py-3 px-3">
                          <div className="text-ink truncate max-w-[340px]">{n.subject}</div>
                          <div className="mt-0.5 text-[12px] text-muted flex items-center gap-2">
                            <span>{n.event_type}</span>
                            <span>·</span>
                            <Link
                              href={`/incidents/${n.incident_id}`}
                              className="text-accent hover:underline"
                            >
                              Incident
                            </Link>
                            <CopyIdChip value={n.incident_id} label="incident id" />
                          </div>
                        </td>
                        <td className="py-3 px-3">
                          <StatusPill
                            label={n.status}
                            theme={NOTIFICATION_STATUS_STYLE[n.status]}
                            showDot
                          />
                        </td>
                        <td className="py-3 px-3 text-right num font-medium">{n.attempts}</td>
                        <td className="py-3 px-3 text-right num text-muted whitespace-nowrap">
                          {formatUtcTimestamp(n.dispatched_at || n.updated_at)}
                        </td>
                        <td className="py-3 pl-3 text-right">
                          <button
                            type="button"
                            onClick={() => setExpandedId(open ? null : n.id)}
                            className="text-[12px] font-medium text-accent hover:underline"
                          >
                            {open ? "Hide" : "History"}
                          </button>
                        </td>
                      </tr>
                      {open ? (
                        <tr className="bg-raised">
                          <td colSpan={6} className="px-4 py-3 text-[12px] space-y-2">
                            {n.last_error ? (
                              <p className="text-[#831c1e] font-medium">{n.last_error}</p>
                            ) : null}
                            <div className="space-y-1">
                              {n.attempt_history.map((att) => (
                                <div
                                  key={att.id}
                                  className="flex items-center justify-between gap-4 border border-line bg-sheet rounded px-3 py-1.5"
                                >
                                  <span className="num font-medium text-ink">
                                    Attempt #{att.attempt_number} · {att.status}
                                  </span>
                                  <span className="text-muted truncate flex-1">
                                    {att.error_message || "Delivered cleanly"}
                                  </span>
                                  <span className="num text-muted shrink-0">
                                    {formatUtcTimestamp(att.attempted_at)}
                                  </span>
                                </div>
                              ))}
                            </div>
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
