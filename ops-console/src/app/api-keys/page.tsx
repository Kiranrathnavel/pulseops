"use client";

import React, { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { KeyRound, Plus, RefreshCw, Send, Trash2 } from "lucide-react";
import { ConsoleShell } from "@/components/ConsoleShell";
import { CopyIdChip } from "@/components/CopyIdChip";
import { useSession } from "@/components/SessionContext";
import { StatusPill } from "@/components/StatusPill";
import { api } from "@/lib/api-client";
import { isAdmin } from "@/lib/auth";
import { formatUtcTimestamp, PRIORITY_STYLE } from "@/lib/format";
import type {
  AlertIngestResponse,
  AlertSeverity,
  ApiKeySummary,
  CreateApiKeyResponse,
} from "@/lib/types";

export default function ApiKeysPage() {
  const { session, runtimeConfig } = useSession();
  const admin = isAdmin(session);

  const [keys, setKeys] = useState<ApiKeySummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [newKeyName, setNewKeyName] = useState("");
  const [issuedKey, setIssuedKey] = useState<CreateApiKeyResponse | null>(null);
  const [creatingKey, setCreatingKey] = useState(false);

  // Simulator state
  const [simSource, setSimSource] = useState("prometheus");
  const [simAlertName, setSimAlertName] = useState("DiskUsageCritical");
  const [simSeverity, setSimSeverity] = useState<AlertSeverity>("CRITICAL");
  const [simLabels, setSimLabels] = useState("env=prod, component=postgres, host=db-01");
  const [simApiKey, setSimApiKey] = useState("");
  const [simBusy, setSimBusy] = useState(false);
  const [simError, setSimError] = useState<string | null>(null);
  const [simResult, setSimResult] = useState<AlertIngestResponse | null>(null);

  const loadKeys = useCallback(async () => {
    if (!admin) {
      setLoading(false);
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const list = await api.listApiKeys();
      setKeys(list);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load API keys.");
    } finally {
      setLoading(false);
    }
  }, [admin]);

  useEffect(() => {
    void loadKeys();
  }, [loadKeys]);

  async function handleCreateKey(e: React.FormEvent) {
    e.preventDefault();
    if (!newKeyName.trim()) return;
    setCreatingKey(true);
    setError(null);
    try {
      const created = await api.createApiKey(newKeyName.trim());
      setIssuedKey(created);
      setSimApiKey(created.raw_key);
      setNewKeyName("");
      await loadKeys();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to issue API key.");
    } finally {
      setCreatingKey(false);
    }
  }

  async function handleRevoke(id: string) {
    setError(null);
    try {
      await api.revokeApiKey(id);
      await loadKeys();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to revoke API key.");
    }
  }

  async function handleSimulateAlert(e: React.FormEvent) {
    e.preventDefault();
    setSimBusy(true);
    setSimError(null);
    const labels: Record<string, string> = {};
    for (const part of simLabels.split(",")) {
      const trimmed = part.trim();
      const idx = trimmed.indexOf("=");
      if (idx > 0) {
        labels[trimmed.slice(0, idx).trim()] = trimmed.slice(idx + 1).trim();
      }
    }

    try {
      const res = await api.ingestTestAlert(
        {
          event_id: `evt-console-${Date.now()}`,
          occurred_at: new Date().toISOString(),
          source: simSource.trim(),
          alert_name: simAlertName.trim(),
          severity: simSeverity,
          labels,
          payload: { triggered_by: session?.username || "console", check: "manual-simulation" },
        },
        simApiKey.trim() || undefined
      );
      setSimResult(res);
    } catch (err) {
      setSimError(err instanceof Error ? err.message : "Alert ingestion failed.");
    } finally {
      setSimBusy(false);
    }
  }

  const gatewayUrl = runtimeConfig?.apiGatewayUrl || "http://localhost:8080";

  return (
    <ConsoleShell>
      <div className="max-w-[1220px] space-y-8">
        {/* Section 1: API Keys */}
        <section className="space-y-4">
          <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
            <div>
              <h1 className="text-[22px] font-semibold text-ink tracking-tight">
                API keys & webhook ingestion
              </h1>
              <p className="text-[13px] text-muted mt-0.5">
                SHA-256 hashed machine credentials for monitoring webhooks (/webhooks/v1/alerts)
              </p>
            </div>
            {admin ? (
              <button
                type="button"
                onClick={() => void loadKeys()}
                className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised inline-flex items-center gap-1.5 self-start"
              >
                <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
                <span>Refresh</span>
              </button>
            ) : null}
          </div>

          {!admin ? (
            <div className="rounded-md border border-[#fde68a] bg-[#fffbeb] px-4 py-3 text-[13px] text-[#92400e]">
              API key issuance and listing require the <strong className="font-semibold">ADMIN</strong> role. If you have a provisioned <span className="mono-id">X-PulseOps-Api-Key</span>, you can still use the Webhook Alert Simulator below.
            </div>
          ) : (
            <>
              <form onSubmit={handleCreateKey} className="flex flex-wrap items-center gap-2.5">
                <input
                  required
                  value={newKeyName}
                  onChange={(e) => setNewKeyName(e.target.value)}
                  placeholder="Service account name (e.g. prometheus-prod)"
                  aria-label="New API key name"
                  className="h-9 px-3 rounded-md border border-control bg-sheet text-[13px] w-full sm:w-80"
                />
                <button
                  type="submit"
                  disabled={creatingKey}
                  className="h-9 px-3.5 rounded-md bg-ink text-white text-[13px] font-medium hover:bg-black inline-flex items-center gap-1.5"
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>{creatingKey ? "Issuing..." : "Issue API key"}</span>
                </button>
              </form>

              {error ? (
                <div className="rounded-md border border-[#fecaca] bg-[#ffedea] px-4 py-3 text-[13px] text-[#831c1e]">
                  {error}
                </div>
              ) : null}

              {issuedKey ? (
                <div className="rounded-[10px] border border-[#bbf7d0] bg-[#dcfae5] p-4 space-y-2 text-[#04250e]">
                  <div className="flex items-center gap-2 text-[13px] font-semibold">
                    <KeyRound className="w-4 h-4" />
                    <span>Save this API key now — raw secret is shown once</span>
                  </div>
                  <div className="flex items-center gap-2 flex-wrap">
                    <code className="mono-id text-[12px] bg-white px-2.5 py-1 rounded border border-[#86efac] text-ink">
                      {issuedKey.raw_key}
                    </code>
                    <CopyIdChip value={issuedKey.raw_key} previewLength={16} label="API key" />
                  </div>
                  <pre className="text-[11px] mono-id bg-white/80 rounded p-2.5 overflow-x-auto text-ink">
{`curl -X POST ${gatewayUrl}/webhooks/v1/alerts \\
  -H "X-PulseOps-Api-Key: ${issuedKey.raw_key}" \\
  -H "Content-Type: application/json" \\
  -d '{"event_id":"evt-1","occurred_at":"2026-12-02T12:00:00Z","source":"prometheus","alert_name":"DiskFull","severity":"CRITICAL","labels":{"env":"prod"}}'`}
                  </pre>
                </div>
              ) : null}

              <div className="overflow-x-auto">
                <table className="w-full border-collapse text-left">
                  <thead>
                    <tr className="text-[12px] text-muted font-normal border-b border-line">
                      <th className="py-2.5 pr-3 font-normal">Name</th>
                      <th className="py-2.5 px-3 font-normal">Key prefix</th>
                      <th className="py-2.5 px-3 font-normal">Status</th>
                      <th className="py-2.5 px-3 font-normal">Created by</th>
                      <th className="py-2.5 px-3 font-normal text-right">Created</th>
                      <th className="py-2.5 pl-3 font-normal text-right">Action</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-rule text-[13px]">
                    {keys.map((k) => (
                      <tr key={k.id} className="hover:bg-raised">
                        <td className="py-3 pr-3 font-medium text-ink">{k.name}</td>
                        <td className="py-3 px-3 mono-id text-[12px] text-muted">{k.key_prefix}…</td>
                        <td className="py-3 px-3">
                          <StatusPill
                            label={k.active ? "Active" : "Revoked"}
                            theme={
                              k.active
                                ? { bg: "#dcfae5", text: "#04250e", border: "#bbf7d0" }
                                : { bg: "#f3f4f6", text: "#4b5563", border: "#e5e7eb" }
                            }
                          />
                        </td>
                        <td className="py-3 px-3 text-muted">{k.created_by}</td>
                        <td className="py-3 px-3 text-right num text-muted">
                          {formatUtcTimestamp(k.created_at)}
                        </td>
                        <td className="py-3 pl-3 text-right">
                          {k.active ? (
                            <button
                              type="button"
                              onClick={() => void handleRevoke(k.id)}
                              className="text-[12px] text-[#c4242a] hover:underline inline-flex items-center gap-1"
                            >
                              <Trash2 className="w-3.5 h-3.5" />
                              <span>Revoke</span>
                            </button>
                          ) : (
                            <span className="text-[12px] text-faint">Revoked</span>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          )}
        </section>

        {/* Section 2: Webhook Alert Simulator */}
        <section id="simulator" className="pt-6 border-t border-line space-y-4">
          <div>
            <h2 className="text-[18px] font-semibold text-ink">Webhook alert simulator</h2>
            <p className="text-[13px] text-muted mt-0.5">
              Send a canonical alert envelope through API Gateway to verify rules, Redis dedup, escalation scheduling, and audit logging.
            </p>
          </div>

          <form
            onSubmit={handleSimulateAlert}
            className="border border-line rounded-[10px] bg-raised p-5 space-y-4"
          >
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
              <div>
                <label htmlFor="sim-source" className="block text-[13px] font-medium text-ink mb-1">
                  Source
                </label>
                <input
                  id="sim-source"
                  required
                  value={simSource}
                  onChange={(e) => setSimSource(e.target.value)}
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px]"
                />
              </div>

              <div>
                <label htmlFor="sim-alert" className="block text-[13px] font-medium text-ink mb-1">
                  Alert name
                </label>
                <input
                  id="sim-alert"
                  required
                  value={simAlertName}
                  onChange={(e) => setSimAlertName(e.target.value)}
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px]"
                />
              </div>

              <div>
                <label htmlFor="sim-severity" className="block text-[13px] font-medium text-ink mb-1">
                  Severity
                </label>
                <select
                  id="sim-severity"
                  value={simSeverity}
                  onChange={(e) => setSimSeverity(e.target.value as AlertSeverity)}
                  className="w-full h-9 px-2.5 rounded-md border border-control bg-sheet text-[13px]"
                >
                  <option value="CRITICAL">CRITICAL</option>
                  <option value="HIGH">HIGH</option>
                  <option value="WARNING">WARNING</option>
                  <option value="INFO">INFO</option>
                </select>
              </div>

              <div>
                <label htmlFor="sim-key" className="block text-[13px] font-medium text-ink mb-1">
                  API key (optional for Admin)
                </label>
                <input
                  id="sim-key"
                  value={simApiKey}
                  onChange={(e) => setSimApiKey(e.target.value)}
                  placeholder="pk_live_..."
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px] mono-id"
                />
              </div>
            </div>

            <div>
              <label htmlFor="sim-labels" className="block text-[13px] font-medium text-ink mb-1">
                Labels (key=value, comma separated)
              </label>
              <input
                id="sim-labels"
                value={simLabels}
                onChange={(e) => setSimLabels(e.target.value)}
                className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px] mono-id"
              />
            </div>

            {simError ? (
              <div className="rounded border border-[#fecaca] bg-[#ffedea] px-3 py-2 text-[12px] text-[#831c1e]">
                {simError}
              </div>
            ) : null}

            {simResult ? (
              <div className="rounded-md border border-[#bbf7d0] bg-[#dcfae5] px-4 py-3 text-[13px] text-[#04250e] flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-2.5 flex-wrap">
                  <span className="font-semibold">{simResult.status}</span>
                  <StatusPill label={simResult.priority} theme={PRIORITY_STYLE[simResult.priority]} />
                  <span>Fingerprint:</span>
                  <CopyIdChip value={simResult.alert_fingerprint} previewLength={12} label="fingerprint" />
                </div>
                <Link href="/incidents" className="font-medium underline">
                  Inspect in incident queue
                </Link>
              </div>
            ) : null}

            <div className="flex justify-end">
              <button
                type="submit"
                disabled={simBusy}
                className="h-9 px-4 rounded-md bg-ink text-white text-[13px] font-medium hover:bg-black disabled:opacity-50 inline-flex items-center gap-1.5"
              >
                <Send className="w-3.5 h-3.5" />
                <span>{simBusy ? "Dispatching alert..." : "Send webhook alert"}</span>
              </button>
            </div>
          </form>
        </section>
      </div>
    </ConsoleShell>
  );
}
