"use client";

import React, { useCallback, useEffect, useState } from "react";
import { Plus, RefreshCw, Trash2 } from "lucide-react";
import { ConsoleShell } from "@/components/ConsoleShell";
import { useSession } from "@/components/SessionContext";
import { StatusPill } from "@/components/StatusPill";
import { api } from "@/lib/api-client";
import { isAdmin } from "@/lib/auth";
import { PRIORITY_STYLE } from "@/lib/format";
import type {
  EscalationPolicy,
  IncidentPriority,
  RoutingRule,
  RuleUpsertPayload,
} from "@/lib/types";

function parseLabels(raw: string): Record<string, string> {
  const out: Record<string, string> = {};
  for (const part of raw.split(",")) {
    const trimmed = part.trim();
    if (!trimmed) continue;
    const eq = trimmed.indexOf("=");
    if (eq > 0) {
      out[trimmed.slice(0, eq).trim()] = trimmed.slice(eq + 1).trim();
    }
  }
  return out;
}

function formatLabels(labels: Record<string, string>): string {
  return Object.entries(labels)
    .map(([k, v]) => `${k}=${v}`)
    .join(", ");
}

export default function RulesPage() {
  const { session } = useSession();
  const admin = isAdmin(session);

  const [rules, setRules] = useState<RoutingRule[]>([]);
  const [policies, setPolicies] = useState<EscalationPolicy[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [formOpen, setFormOpen] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const [name, setName] = useState("");
  const [rank, setRank] = useState("1");
  const [scope, setScope] = useState("global");
  const [sourcePattern, setSourcePattern] = useState("prometheus");
  const [severityPattern, setSeverityPattern] = useState("CRITICAL");
  const [labelsInput, setLabelsInput] = useState("env=prod");
  const [priority, setPriority] = useState<IncidentPriority>("P1");
  const [dedupWindow, setDedupWindow] = useState("300");
  const [policyId, setPolicyId] = useState("");
  const [active, setActive] = useState(true);

  const loadData = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [rulesRes, polRes] = await Promise.allSettled([
        api.listRules(),
        api.listPolicies(),
      ]);
      if (rulesRes.status === "fulfilled") {
        setRules(rulesRes.value);
      } else {
        throw rulesRes.reason;
      }
      if (polRes.status === "fulfilled") {
        setPolicies(polRes.value);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load routing rules.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  function openNewForm() {
    const nextRank = rules.length > 0 ? Math.max(...rules.map((r) => r.rank)) + 1 : 1;
    setEditingId(null);
    setName("");
    setRank(String(nextRank));
    setScope("global");
    setSourcePattern("prometheus");
    setSeverityPattern("CRITICAL");
    setLabelsInput("");
    setPriority("P1");
    setDedupWindow("300");
    setPolicyId(policies[0]?.id || "");
    setActive(true);
    setFormOpen(true);
    setError(null);
  }

  function openEditForm(rule: RoutingRule) {
    setEditingId(rule.id);
    setName(rule.name);
    setRank(String(rule.rank));
    setScope(rule.scope);
    setSourcePattern(rule.source_pattern || "");
    setSeverityPattern(rule.severity_pattern || "");
    setLabelsInput(formatLabels(rule.label_conditions));
    setPriority(rule.priority_mapping);
    setDedupWindow(String(rule.dedup_window_seconds));
    setPolicyId(rule.escalation_policy_id || "");
    setActive(rule.active);
    setFormOpen(true);
    setError(null);
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setSaving(true);
    setError(null);
    const parsedRank = Number.parseInt(rank, 10);
    const payload: RuleUpsertPayload = {
      name: name.trim(),
      rank: Number.isNaN(parsedRank) ? 1 : parsedRank,
      scope: scope.trim() || "global",
      source_pattern: sourcePattern.trim() || null,
      severity_pattern: severityPattern.trim() || null,
      label_conditions: parseLabels(labelsInput),
      priority_mapping: priority,
      dedup_window_seconds: Number.parseInt(dedupWindow, 10) || 300,
      escalation_policy_id: policyId || null,
      active,
    };

    try {
      if (editingId) {
        await api.updateRule(editingId, payload);
      } else {
        await api.createRule(payload);
      }
      setFormOpen(false);
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not save rule.");
    } finally {
      setSaving(false);
    }
  }

  async function handleDelete(rule: RoutingRule) {
    setError(null);
    try {
      await api.deleteRule(rule.id);
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : `Could not delete ${rule.name}.`);
    }
  }

  return (
    <ConsoleShell>
      <div className="max-w-[1220px] space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
          <div>
            <h1 className="text-[22px] font-semibold text-ink tracking-tight">Routing rules</h1>
            <p className="text-[13px] text-muted mt-0.5">
              Ranked matching rules evaluated against alert.raw events before creating incidents
            </p>
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => void loadData()}
              className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised inline-flex items-center gap-1.5"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
              <span>Refresh</span>
            </button>
            <button
              type="button"
              disabled={!admin}
              onClick={openNewForm}
              title={admin ? "Create ranked routing rule" : "ADMIN role required"}
              className="h-8 px-3.5 rounded-md bg-ink text-white text-[13px] font-medium hover:bg-black disabled:opacity-45 disabled:cursor-not-allowed inline-flex items-center gap-1.5"
            >
              <Plus className="w-3.5 h-3.5" />
              <span>New rule</span>
            </button>
          </div>
        </div>

        {!admin ? (
          <div className="rounded-md border border-[#fde68a] bg-[#fffbeb] px-3.5 py-2.5 text-[12px] text-[#92400e]">
            Read-only access: rule creation, editing, and deletion require the <strong className="font-semibold">ADMIN</strong> role.
          </div>
        ) : null}

        {error ? (
          <div className="rounded-md border border-[#fecaca] bg-[#ffedea] px-4 py-3 text-[13px] text-[#831c1e]">
            {error}
          </div>
        ) : null}

        {formOpen && admin ? (
          <form
            onSubmit={handleSubmit}
            className="border border-line rounded-[10px] bg-raised p-5 space-y-4"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-[15px] font-semibold text-ink">
                {editingId ? "Edit routing rule" : "Create routing rule"}
              </h2>
              <button
                type="button"
                onClick={() => setFormOpen(false)}
                className="text-[12px] text-muted hover:text-ink"
              >
                Cancel
              </button>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
              <div className="sm:col-span-2">
                <label htmlFor="rule-name" className="block text-[13px] font-medium text-ink mb-1">
                  Rule name
                </label>
                <input
                  id="rule-name"
                  required
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Production Postgres Critical"
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px]"
                />
              </div>

              <div>
                <label htmlFor="rule-rank" className="block text-[13px] font-medium text-ink mb-1">
                  Rank (unique per scope)
                </label>
                <input
                  id="rule-rank"
                  type="number"
                  min={0}
                  required
                  value={rank}
                  onChange={(e) => setRank(e.target.value)}
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px] num"
                />
              </div>

              <div>
                <label htmlFor="rule-scope" className="block text-[13px] font-medium text-ink mb-1">
                  Scope
                </label>
                <input
                  id="rule-scope"
                  value={scope}
                  onChange={(e) => setScope(e.target.value)}
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px]"
                />
              </div>

              <div>
                <label htmlFor="rule-source" className="block text-[13px] font-medium text-ink mb-1">
                  Source pattern
                </label>
                <input
                  id="rule-source"
                  value={sourcePattern}
                  onChange={(e) => setSourcePattern(e.target.value)}
                  placeholder="prometheus or *"
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px] mono-id"
                />
              </div>

              <div>
                <label htmlFor="rule-severity" className="block text-[13px] font-medium text-ink mb-1">
                  Severity pattern
                </label>
                <input
                  id="rule-severity"
                  value={severityPattern}
                  onChange={(e) => setSeverityPattern(e.target.value)}
                  placeholder="CRITICAL,HIGH"
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px] mono-id"
                />
              </div>

              <div>
                <label htmlFor="rule-priority" className="block text-[13px] font-medium text-ink mb-1">
                  Mapped priority
                </label>
                <select
                  id="rule-priority"
                  value={priority}
                  onChange={(e) => setPriority(e.target.value as IncidentPriority)}
                  className="w-full h-9 px-2.5 rounded-md border border-control bg-sheet text-[13px]"
                >
                  <option value="P1">P1 · Critical</option>
                  <option value="P2">P2 · High</option>
                  <option value="P3">P3 · Warning</option>
                  <option value="P4">P4 · Info</option>
                </select>
              </div>

              <div>
                <label htmlFor="rule-dedup" className="block text-[13px] font-medium text-ink mb-1">
                  Dedup window (seconds)
                </label>
                <input
                  id="rule-dedup"
                  type="number"
                  min={1}
                  value={dedupWindow}
                  onChange={(e) => setDedupWindow(e.target.value)}
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px] num"
                />
              </div>

              <div className="sm:col-span-2">
                <label htmlFor="rule-labels" className="block text-[13px] font-medium text-ink mb-1">
                  Label conditions (comma-separated key=value)
                </label>
                <input
                  id="rule-labels"
                  value={labelsInput}
                  onChange={(e) => setLabelsInput(e.target.value)}
                  placeholder="env=prod, service=checkout-api"
                  className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px] mono-id"
                />
              </div>

              <div>
                <label htmlFor="rule-policy" className="block text-[13px] font-medium text-ink mb-1">
                  Escalation policy
                </label>
                <select
                  id="rule-policy"
                  value={policyId}
                  onChange={(e) => setPolicyId(e.target.value)}
                  className="w-full h-9 px-2.5 rounded-md border border-control bg-sheet text-[13px]"
                >
                  <option value="">Default policy</option>
                  {policies.map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.name}
                    </option>
                  ))}
                </select>
              </div>

              <div className="flex items-end pb-2">
                <label className="inline-flex items-center gap-2 text-[13px] text-ink cursor-pointer">
                  <input
                    type="checkbox"
                    checked={active}
                    onChange={(e) => setActive(e.target.checked)}
                    className="rounded border-control"
                  />
                  <span>Rule active</span>
                </label>
              </div>
            </div>

            <div className="flex justify-end gap-2 pt-2">
              <button
                type="submit"
                disabled={saving}
                className="h-9 px-4 rounded-md bg-ink text-white text-[13px] font-medium hover:bg-black disabled:opacity-50"
              >
                {saving ? "Saving..." : editingId ? "Save rule changes" : "Create rule"}
              </button>
            </div>
          </form>
        ) : null}

        <div className="overflow-x-auto">
          <table className="w-full border-collapse text-left">
            <thead>
              <tr className="text-[12px] text-muted font-normal border-b border-line">
                <th className="py-2.5 pr-3 font-normal text-right w-16">Rank</th>
                <th className="py-2.5 px-3 font-normal">Rule name</th>
                <th className="py-2.5 px-3 font-normal">Matchers</th>
                <th className="py-2.5 px-3 font-normal">Priority</th>
                <th className="py-2.5 px-3 font-normal text-right">Dedup</th>
                <th className="py-2.5 px-3 font-normal">State</th>
                {admin ? <th className="py-2.5 pl-3 font-normal text-right">Actions</th> : null}
              </tr>
            </thead>
            <tbody className="divide-y divide-rule text-[13px]">
              {loading && rules.length === 0 ? (
                <tr>
                  <td colSpan={admin ? 7 : 6} className="py-8 text-center text-muted">
                    Loading rules...
                  </td>
                </tr>
              ) : rules.length === 0 ? (
                <tr>
                  <td colSpan={admin ? 7 : 6} className="py-10 text-center text-muted">
                    No routing rules configured. Alerts without matching rules are filtered out by rule-engine-service.
                  </td>
                </tr>
              ) : (
                rules.map((rule) => (
                  <tr key={rule.id} className="hover:bg-raised transition-colors">
                    <td className="py-3 pr-3 text-right num font-medium text-ink">
                      #{rule.rank}
                    </td>
                    <td className="py-3 px-3">
                      <div className="font-medium text-ink">{rule.name}</div>
                      <div className="text-[12px] text-muted">Scope: {rule.scope}</div>
                    </td>
                    <td className="py-3 px-3 mono-id text-[12px] text-ink">
                      <div>
                        source={rule.source_pattern || "*"} · severity={rule.severity_pattern || "*"}
                      </div>
                      {Object.keys(rule.label_conditions || {}).length > 0 ? (
                        <div className="text-muted mt-0.5">{formatLabels(rule.label_conditions)}</div>
                      ) : null}
                    </td>
                    <td className="py-3 px-3">
                      <StatusPill
                        label={rule.priority_mapping}
                        theme={PRIORITY_STYLE[rule.priority_mapping]}
                      />
                    </td>
                    <td className="py-3 px-3 text-right num text-muted">
                      {rule.dedup_window_seconds}s
                    </td>
                    <td className="py-3 px-3">
                      <StatusPill
                        label={rule.active ? "Active" : "Paused"}
                        theme={
                          rule.active
                            ? { bg: "#dcfae5", text: "#04250e", border: "#bbf7d0" }
                            : { bg: "#f3f4f6", text: "#4b5563", border: "#e5e7eb" }
                        }
                      />
                    </td>
                    {admin ? (
                      <td className="py-3 pl-3 text-right whitespace-nowrap">
                        <button
                          type="button"
                          onClick={() => openEditForm(rule)}
                          className="text-[12px] font-medium text-ink hover:underline mr-3"
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          onClick={() => void handleDelete(rule)}
                          aria-label={`Delete ${rule.name}`}
                          className="text-muted hover:text-[#c4242a] inline-flex items-center align-middle"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </td>
                    ) : null}
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
    </ConsoleShell>
  );
}
