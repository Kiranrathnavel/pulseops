"use client";

import React, { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { Plus, RefreshCw, Trash2 } from "lucide-react";
import { ConsoleShell } from "@/components/ConsoleShell";
import { CopyIdChip } from "@/components/CopyIdChip";
import { useSession } from "@/components/SessionContext";
import { StatusPill } from "@/components/StatusPill";
import { api } from "@/lib/api-client";
import { isAdmin } from "@/lib/auth";
import {
  ESCALATION_JOB_STYLE,
  formatUtcTimestamp,
  PRIORITY_STYLE,
} from "@/lib/format";
import type {
  EscalationJob,
  EscalationPolicy,
  OnCallUser,
  Team,
} from "@/lib/types";

export default function EscalationsPage() {
  const { session } = useSession();
  const admin = isAdmin(session);

  const [tab, setTab] = useState<"policies" | "jobs" | "teams" | "users">("policies");
  const [policies, setPolicies] = useState<EscalationPolicy[]>([]);
  const [jobs, setJobs] = useState<EscalationJob[]>([]);
  const [teams, setTeams] = useState<Team[]>([]);
  const [users, setUsers] = useState<OnCallUser[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  // Policy create form
  const [polName, setPolName] = useState("");
  const [polTeamId, setPolTeamId] = useState("");
  const [tier1Wait, setTier1Wait] = useState("180");
  const [tier2Wait, setTier2Wait] = useState("300");
  const [tier2UserId, setTier2UserId] = useState("");
  const [tier3UserId, setTier3UserId] = useState("");
  const [polDefault, setPolDefault] = useState(false);

  // Team create / member form
  const [teamName, setTeamName] = useState("");
  const [teamDesc, setTeamDesc] = useState("");
  const [memberTeamId, setMemberTeamId] = useState("");
  const [memberUserId, setMemberUserId] = useState("");
  const [memberTier, setMemberTier] = useState("1");

  // User create form
  const [uUsername, setUUsername] = useState("");
  const [uEmail, setUEmail] = useState("");
  const [uDisplay, setUDisplay] = useState("");
  const [uSlack, setUSlack] = useState("");

  const loadAll = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [polRes, jobRes, teamRes, userRes] = await Promise.allSettled([
        api.listPolicies(),
        api.listEscalationJobs(),
        api.listTeams(),
        api.listUsers(),
      ]);
      if (polRes.status === "fulfilled") setPolicies(polRes.value);
      else throw polRes.reason;

      setJobs(jobRes.status === "fulfilled" ? jobRes.value : []);
      if (teamRes.status === "fulfilled") {
        setTeams(teamRes.value);
        if (teamRes.value[0]) {
          setMemberTeamId((prev) => prev || teamRes.value[0].id);
        }
      }
      if (userRes.status === "fulfilled") {
        setUsers(userRes.value);
        if (userRes.value[0]) {
          setMemberUserId((prev) => prev || userRes.value[0].id);
        }
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load escalation configuration.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  const userNameById = new Map(users.map((u) => [u.id, u.display_name || u.email]));
  const teamNameById = new Map(teams.map((t) => [t.id, t.name]));

  async function handleCreatePolicy(e: React.FormEvent) {
    e.preventDefault();
    setSaving(true);
    setError(null);
    try {
      await api.createPolicy({
        name: polName.trim(),
        team_id: polTeamId || null,
        tier1_wait_seconds: Number.parseInt(tier1Wait, 10) || 300,
        tier2_wait_seconds: Number.parseInt(tier2Wait, 10) || 600,
        tier2_user_id: tier2UserId || null,
        tier3_user_id: tier3UserId || null,
        is_default: polDefault,
        active: true,
      });
      setPolName("");
      await loadAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not create escalation policy.");
    } finally {
      setSaving(false);
    }
  }

  async function handleDeletePolicy(id: string) {
    setError(null);
    try {
      await api.deletePolicy(id);
      await loadAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not delete policy.");
    }
  }

  async function handleCreateTeam(e: React.FormEvent) {
    e.preventDefault();
    setSaving(true);
    setError(null);
    try {
      await api.createTeam({ name: teamName.trim(), description: teamDesc.trim() || undefined });
      setTeamName("");
      setTeamDesc("");
      await loadAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not create team.");
    } finally {
      setSaving(false);
    }
  }

  async function handleAddMember(e: React.FormEvent) {
    e.preventDefault();
    if (!memberTeamId || !memberUserId) return;
    setSaving(true);
    setError(null);
    try {
      await api.addTeamMember(memberTeamId, {
        user_id: memberUserId,
        tier_order: Number.parseInt(memberTier, 10) || 1,
      });
      await loadAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not assign team member.");
    } finally {
      setSaving(false);
    }
  }

  async function handleCreateUser(e: React.FormEvent) {
    e.preventDefault();
    setSaving(true);
    setError(null);
    try {
      await api.createUser({
        username: uUsername.trim(),
        email: uEmail.trim(),
        display_name: uDisplay.trim(),
        slack_webhook_url: uSlack.trim() || null,
      });
      setUUsername("");
      setUEmail("");
      setUDisplay("");
      setUSlack("");
      await loadAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not add on-call responder.");
    } finally {
      setSaving(false);
    }
  }

  return (
    <ConsoleShell>
      <div className="max-w-[1220px] space-y-5">
        <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
          <div>
            <h1 className="text-[22px] font-semibold text-ink tracking-tight">Escalations & directory</h1>
            <p className="text-[13px] text-muted mt-0.5">
              PostgreSQL SKIP LOCKED escalation jobs, multi-tier wait policies, teams, and on-call contacts
            </p>
          </div>
          <button
            type="button"
            onClick={() => void loadAll()}
            className="h-8 px-3 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised inline-flex items-center gap-1.5 self-start"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
            <span>Refresh</span>
          </button>
        </div>

        <div className="border-b border-line flex items-center gap-6 overflow-x-auto text-[13px]">
          {(
            [
              { id: "policies", label: `Policies (${policies.length})` },
              { id: "jobs", label: `Scheduled jobs (${jobs.length})` },
              { id: "teams", label: `Teams (${teams.length})` },
              { id: "users", label: `On-call users (${users.length})` },
            ] as const
          ).map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={() => setTab(item.id)}
              className={`py-2.5 border-b-2 whitespace-nowrap transition-colors ${
                tab === item.id
                  ? "border-accent text-ink font-medium"
                  : "border-transparent text-muted hover:text-ink"
              }`}
            >
              {item.label}
            </button>
          ))}
        </div>

        {error ? (
          <div className="rounded-md border border-[#fecaca] bg-[#ffedea] px-4 py-3 text-[13px] text-[#831c1e]">
            {error}
          </div>
        ) : null}

        {tab === "policies" ? (
          <div className="space-y-6">
            {admin ? (
              <form
                onSubmit={handleCreatePolicy}
                className="border border-line rounded-[10px] bg-raised p-4 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 items-end"
              >
                <div className="sm:col-span-2">
                  <label htmlFor="pol-name" className="block text-[12px] font-medium text-ink mb-1">
                    New policy name
                  </label>
                  <input
                    id="pol-name"
                    required
                    value={polName}
                    onChange={(e) => setPolName(e.target.value)}
                    placeholder="Critical Payments Escalation"
                    className="w-full h-8 px-2.5 rounded border border-control bg-sheet text-[13px]"
                  />
                </div>
                <div>
                  <label htmlFor="pol-team" className="block text-[12px] font-medium text-ink mb-1">
                    Team
                  </label>
                  <select
                    id="pol-team"
                    value={polTeamId}
                    onChange={(e) => setPolTeamId(e.target.value)}
                    className="w-full h-8 px-2 rounded border border-control bg-sheet text-[13px]"
                  >
                    <option value="">Any team</option>
                    {teams.map((t) => (
                      <option key={t.id} value={t.id}>
                        {t.name}
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label htmlFor="pol-t1" className="block text-[12px] font-medium text-ink mb-1">
                    Tier 1 wait (sec)
                  </label>
                  <input
                    id="pol-t1"
                    type="number"
                    min={1}
                    value={tier1Wait}
                    onChange={(e) => setTier1Wait(e.target.value)}
                    className="w-full h-8 px-2.5 rounded border border-control bg-sheet text-[13px] num"
                  />
                </div>
                <div>
                  <label htmlFor="pol-t2" className="block text-[12px] font-medium text-ink mb-1">
                    Tier 2 wait (sec)
                  </label>
                  <input
                    id="pol-t2"
                    type="number"
                    min={1}
                    value={tier2Wait}
                    onChange={(e) => setTier2Wait(e.target.value)}
                    className="w-full h-8 px-2.5 rounded border border-control bg-sheet text-[13px] num"
                  />
                </div>
                <div>
                  <label htmlFor="pol-u2" className="block text-[12px] font-medium text-ink mb-1">
                    Tier 2 user
                  </label>
                  <select
                    id="pol-u2"
                    value={tier2UserId}
                    onChange={(e) => setTier2UserId(e.target.value)}
                    className="w-full h-8 px-2 rounded border border-control bg-sheet text-[13px]"
                  >
                    <option value="">Team Tier 2 default</option>
                    {users.map((u) => (
                      <option key={u.id} value={u.id}>
                        {u.display_name}
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label htmlFor="pol-u3" className="block text-[12px] font-medium text-ink mb-1">
                    Tier 3 user
                  </label>
                  <select
                    id="pol-u3"
                    value={tier3UserId}
                    onChange={(e) => setTier3UserId(e.target.value)}
                    className="w-full h-8 px-2 rounded border border-control bg-sheet text-[13px]"
                  >
                    <option value="">Optional</option>
                    {users.map((u) => (
                      <option key={u.id} value={u.id}>
                        {u.display_name}
                      </option>
                    ))}
                  </select>
                </div>
                <div className="flex items-center justify-between gap-2">
                  <label className="inline-flex items-center gap-1.5 text-[12px] text-ink">
                    <input
                      type="checkbox"
                      checked={polDefault}
                      onChange={(e) => setPolDefault(e.target.checked)}
                    />
                    <span>Default</span>
                  </label>
                  <button
                    type="submit"
                    disabled={saving}
                    className="h-8 px-3 rounded bg-ink text-white text-[12px] font-medium hover:bg-black inline-flex items-center gap-1"
                  >
                    <Plus className="w-3.5 h-3.5" />
                    <span>Add policy</span>
                  </button>
                </div>
              </form>
            ) : null}

            <div className="overflow-x-auto">
              <table className="w-full border-collapse text-left">
                <thead>
                  <tr className="text-[12px] text-muted font-normal border-b border-line">
                    <th className="py-2.5 pr-3 font-normal">Policy</th>
                    <th className="py-2.5 px-3 font-normal">Team</th>
                    <th className="py-2.5 px-3 font-normal text-right">Tier 1 SLA</th>
                    <th className="py-2.5 px-3 font-normal text-right">Tier 2 SLA</th>
                    <th className="py-2.5 px-3 font-normal">Escalation targets</th>
                    {admin ? <th className="py-2.5 pl-3 font-normal text-right">Action</th> : null}
                  </tr>
                </thead>
                <tbody className="divide-y divide-rule text-[13px]">
                  {policies.map((p) => (
                    <tr key={p.id} className="hover:bg-raised">
                      <td className="py-3 pr-3 font-medium text-ink">
                        {p.name}{" "}
                        {p.is_default ? (
                          <span className="ml-1.5 text-[11px] px-1.5 py-0.5 rounded bg-raised border border-line text-muted font-normal">
                            default
                          </span>
                        ) : null}
                      </td>
                      <td className="py-3 px-3 text-muted">
                        {p.team_id ? teamNameById.get(p.team_id) || p.team_id : "—"}
                      </td>
                      <td className="py-3 px-3 text-right num">{p.tier1_wait_seconds}s</td>
                      <td className="py-3 px-3 text-right num">{p.tier2_wait_seconds}s</td>
                      <td className="py-3 px-3 text-[12px] text-muted">
                        T2: {p.tier2_user_id ? userNameById.get(p.tier2_user_id) || "User" : "—"} · T3:{" "}
                        {p.tier3_user_id ? userNameById.get(p.tier3_user_id) || "User" : "—"}
                      </td>
                      {admin ? (
                        <td className="py-3 pl-3 text-right">
                          <button
                            type="button"
                            onClick={() => void handleDeletePolicy(p.id)}
                            aria-label={`Delete ${p.name}`}
                            className="text-muted hover:text-[#c4242a]"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </td>
                      ) : null}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        ) : tab === "jobs" ? (
          <div className="overflow-x-auto">
            <table className="w-full border-collapse text-left">
              <thead>
                <tr className="text-[12px] text-muted font-normal border-b border-line">
                  <th className="py-2.5 pr-3 font-normal">Incident</th>
                  <th className="py-2.5 px-3 font-normal">Priority</th>
                  <th className="py-2.5 px-3 font-normal text-right">Target tier</th>
                  <th className="py-2.5 px-3 font-normal">Job status</th>
                  <th className="py-2.5 px-3 font-normal">Worker lease</th>
                  <th className="py-2.5 pl-3 font-normal text-right">Next trigger</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-rule text-[13px]">
                {jobs.length === 0 ? (
                  <tr>
                    <td colSpan={6} className="py-10 text-center text-muted">
                      No escalation jobs in escalation_db.
                    </td>
                  </tr>
                ) : (
                  jobs.map((job) => (
                    <tr key={job.id} className="hover:bg-raised">
                      <td className="py-3 pr-3">
                        <Link
                          href={`/incidents/${job.incident_id}`}
                          className="font-medium text-ink hover:underline"
                        >
                          {job.incident_title}
                        </Link>
                        <div className="mt-0.5">
                          <CopyIdChip value={job.incident_id} label="incident id" />
                        </div>
                      </td>
                      <td className="py-3 px-3">
                        <StatusPill label={job.priority} theme={PRIORITY_STYLE[job.priority]} />
                      </td>
                      <td className="py-3 px-3 text-right num font-medium">Tier {job.tier}</td>
                      <td className="py-3 px-3">
                        <StatusPill label={job.status} theme={ESCALATION_JOB_STYLE[job.status]} />
                      </td>
                      <td className="py-3 px-3 mono-id text-[12px] text-muted">
                        {job.lease_owner || "—"}
                      </td>
                      <td className="py-3 pl-3 text-right num text-muted whitespace-nowrap">
                        {formatUtcTimestamp(job.next_escalation_at)}
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        ) : tab === "teams" ? (
          <div className="space-y-6">
            {admin ? (
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
                <form
                  onSubmit={handleCreateTeam}
                  className="border border-line rounded-[10px] bg-raised p-4 space-y-3"
                >
                  <h2 className="text-[14px] font-semibold text-ink">Create team</h2>
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                    <input
                      required
                      value={teamName}
                      onChange={(e) => setTeamName(e.target.value)}
                      placeholder="Team name"
                      aria-label="Team name"
                      className="h-8 px-2.5 rounded border border-control bg-sheet text-[13px]"
                    />
                    <input
                      value={teamDesc}
                      onChange={(e) => setTeamDesc(e.target.value)}
                      placeholder="Ownership description"
                      aria-label="Team description"
                      className="h-8 px-2.5 rounded border border-control bg-sheet text-[13px]"
                    />
                  </div>
                  <button
                    type="submit"
                    disabled={saving}
                    className="h-8 px-3 rounded bg-ink text-white text-[12px] font-medium hover:bg-black"
                  >
                    Create team
                  </button>
                </form>

                <form
                  onSubmit={handleAddMember}
                  className="border border-line rounded-[10px] bg-raised p-4 space-y-3"
                >
                  <h2 className="text-[14px] font-semibold text-ink">Assign tier responder</h2>
                  <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
                    <select
                      value={memberTeamId}
                      onChange={(e) => setMemberTeamId(e.target.value)}
                      aria-label="Select team"
                      className="h-8 px-2 rounded border border-control bg-sheet text-[13px]"
                    >
                      {teams.map((t) => (
                        <option key={t.id} value={t.id}>
                          {t.name}
                        </option>
                      ))}
                    </select>
                    <select
                      value={memberUserId}
                      onChange={(e) => setMemberUserId(e.target.value)}
                      aria-label="Select user"
                      className="h-8 px-2 rounded border border-control bg-sheet text-[13px]"
                    >
                      {users.map((u) => (
                        <option key={u.id} value={u.id}>
                          {u.display_name}
                        </option>
                      ))}
                    </select>
                    <select
                      value={memberTier}
                      onChange={(e) => setMemberTier(e.target.value)}
                      aria-label="Select tier order"
                      className="h-8 px-2 rounded border border-control bg-sheet text-[13px]"
                    >
                      <option value="1">Tier 1 (Primary)</option>
                      <option value="2">Tier 2 (Secondary)</option>
                      <option value="3">Tier 3 (Exec)</option>
                    </select>
                  </div>
                  <button
                    type="submit"
                    disabled={saving || teams.length === 0 || users.length === 0}
                    className="h-8 px-3 rounded border border-control bg-sheet text-[12px] font-medium text-ink hover:bg-active"
                  >
                    Assign member
                  </button>
                </form>
              </div>
            ) : null}

            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              {teams.map((t) => (
                <div key={t.id} className="border border-line rounded-[10px] p-4 space-y-3 bg-sheet">
                  <div>
                    <h3 className="text-[15px] font-semibold text-ink">{t.name}</h3>
                    <p className="text-[12px] text-muted">{t.description || "No description"}</p>
                  </div>
                  <ul className="divide-y divide-rule text-[13px]">
                    {t.members.length === 0 ? (
                      <li className="py-2 text-muted text-[12px]">No tier members assigned.</li>
                    ) : (
                      t.members.map((m) => (
                        <li key={`${t.id}-${m.user_id}`} className="py-2 flex items-center justify-between">
                          <span className="text-ink">{m.email}</span>
                          <span className="mono-id text-[12px] text-muted">Tier {m.tier_order}</span>
                        </li>
                      ))
                    )}
                  </ul>
                </div>
              ))}
            </div>
          </div>
        ) : (
          <div className="space-y-6">
            {admin ? (
              <form
                onSubmit={handleCreateUser}
                className="border border-line rounded-[10px] bg-raised p-4 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-3 items-end"
              >
                <div>
                  <label htmlFor="u-name" className="block text-[12px] font-medium text-ink mb-1">
                    Username
                  </label>
                  <input
                    id="u-name"
                    required
                    value={uUsername}
                    onChange={(e) => setUUsername(e.target.value)}
                    placeholder="sre-lead@pulseops.io"
                    className="w-full h-8 px-2.5 rounded border border-control bg-sheet text-[13px]"
                  />
                </div>
                <div>
                  <label htmlFor="u-email" className="block text-[12px] font-medium text-ink mb-1">
                    Email
                  </label>
                  <input
                    id="u-email"
                    type="email"
                    required
                    value={uEmail}
                    onChange={(e) => setUEmail(e.target.value)}
                    placeholder="sre-lead@pulseops.io"
                    className="w-full h-8 px-2.5 rounded border border-control bg-sheet text-[13px]"
                  />
                </div>
                <div>
                  <label htmlFor="u-display" className="block text-[12px] font-medium text-ink mb-1">
                    Display name
                  </label>
                  <input
                    id="u-display"
                    required
                    value={uDisplay}
                    onChange={(e) => setUDisplay(e.target.value)}
                    placeholder="Devika Rao"
                    className="w-full h-8 px-2.5 rounded border border-control bg-sheet text-[13px]"
                  />
                </div>
                <div>
                  <label htmlFor="u-slack" className="block text-[12px] font-medium text-ink mb-1">
                    Slack webhook URL
                  </label>
                  <input
                    id="u-slack"
                    value={uSlack}
                    onChange={(e) => setUSlack(e.target.value)}
                    placeholder="https://hooks.slack.com/..."
                    className="w-full h-8 px-2.5 rounded border border-control bg-sheet text-[13px]"
                  />
                </div>
                <button
                  type="submit"
                  disabled={saving}
                  className="h-8 px-3 rounded bg-ink text-white text-[12px] font-medium hover:bg-black"
                >
                  Add responder
                </button>
              </form>
            ) : null}

            <div className="overflow-x-auto">
              <table className="w-full border-collapse text-left">
                <thead>
                  <tr className="text-[12px] text-muted font-normal border-b border-line">
                    <th className="py-2.5 pr-3 font-normal">Responder</th>
                    <th className="py-2.5 px-3 font-normal">Email</th>
                    <th className="py-2.5 px-3 font-normal">Slack webhook</th>
                    <th className="py-2.5 pl-3 font-normal text-right">Created</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-rule text-[13px]">
                  {users.map((u) => (
                    <tr key={u.id} className="hover:bg-raised">
                      <td className="py-3 pr-3 font-medium text-ink">{u.display_name}</td>
                      <td className="py-3 px-3 text-muted">{u.email}</td>
                      <td className="py-3 px-3 mono-id text-[12px] text-muted">
                        {u.slack_webhook_url ? "Configured" : "Email only"}
                      </td>
                      <td className="py-3 pl-3 text-right num text-muted">
                        {formatUtcTimestamp(u.created_at)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        )}
      </div>
    </ConsoleShell>
  );
}
