"use client";

import React, { useState } from "react";
import { useRouter } from "next/navigation";
import { ArrowRight, KeyRound, Play, ShieldCheck } from "lucide-react";
import { PulseOpsLogo } from "@/components/PulseOpsLogo";
import { useSession } from "@/components/SessionContext";
import {
  enterSandboxSession,
  loginWithKeycloakPassword,
  startKeycloakPkceLogin,
} from "@/lib/auth";
import type { UserRole } from "@/lib/types";

const DEV_PRESETS: Array<{ label: string; email: string; password: string; role: string }> = [
  { label: "Admin", email: "admin@pulseops.io", password: "admin123", role: "ADMIN, OPERATOR" },
  { label: "Operator", email: "operator@pulseops.io", password: "operator123", role: "OPERATOR" },
  { label: "Viewer", email: "viewer@pulseops.io", password: "viewer123", role: "VIEWER" },
];

export default function LoginPage() {
  const router = useRouter();
  const { refreshSession, runtimeConfig } = useSession();
  const [username, setUsername] = useState("admin@pulseops.io");
  const [password, setPassword] = useState("admin123");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handlePkce() {
    setError(null);
    setBusy(true);
    try {
      await startKeycloakPkceLogin();
    } catch (err) {
      setBusy(false);
      setError(err instanceof Error ? err.message : "Could not launch Keycloak login.");
    }
  }

  async function handlePasswordSignIn(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setBusy(true);
    try {
      await loginWithKeycloakPassword(username.trim(), password);
      refreshSession();
      router.replace("/");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Authentication failed.");
    } finally {
      setBusy(false);
    }
  }

  function handleSandbox(role: UserRole) {
    enterSandboxSession(role);
    refreshSession();
    router.replace("/");
  }

  return (
    <div className="min-h-screen bg-frame flex items-center justify-center p-4 sm:p-6">
      <div className="w-full max-w-[460px] bg-sheet border border-line rounded-[16px] p-6 sm:p-8 space-y-6">
        <div className="flex items-center justify-between">
          <PulseOpsLogo />
          <span className="mono-id text-[11px] text-muted border border-line bg-raised rounded px-2 py-0.5">
            realm: pulseops
          </span>
        </div>

        <div>
          <h1 className="text-[22px] font-semibold text-ink tracking-tight">
            Sign in to Operator Console
          </h1>
          <p className="text-[13px] text-muted mt-1">
            Authenticate via Keycloak to reach API Gateway at{" "}
            <span className="mono-id text-ink">
              {runtimeConfig?.apiGatewayUrl || "http://localhost:8080"}
            </span>
          </p>
        </div>

        {error ? (
          <div
            role="alert"
            className="rounded-md border border-[#fecaca] bg-[#ffedea] px-3.5 py-2.5 text-[13px] text-[#831c1e]"
          >
            {error}
          </div>
        ) : null}

        <div className="space-y-3">
          <button
            type="button"
            disabled={busy}
            onClick={handlePkce}
            className="w-full h-10 px-4 rounded-md bg-ink text-white text-[14px] font-medium hover:bg-black disabled:opacity-50 inline-flex items-center justify-center gap-2"
          >
            <ShieldCheck className="w-4 h-4 text-[#ea580c]" />
            <span>Continue with Keycloak OIDC (PKCE)</span>
          </button>
        </div>

        <div className="relative">
          <div className="absolute inset-0 flex items-center" aria-hidden="true">
            <div className="w-full border-t border-line" />
          </div>
          <div className="relative flex justify-center text-[12px]">
            <span className="bg-sheet px-2.5 text-faint">Or local realm credentials</span>
          </div>
        </div>

        <form onSubmit={handlePasswordSignIn} className="space-y-3.5">
          <div className="flex flex-wrap gap-1.5">
            {DEV_PRESETS.map((preset) => (
              <button
                key={preset.email}
                type="button"
                onClick={() => {
                  setUsername(preset.email);
                  setPassword(preset.password);
                  setError(null);
                }}
                className="h-7 px-2.5 rounded border border-control bg-raised text-[12px] text-ink hover:bg-active"
              >
                {preset.label} ({preset.role})
              </button>
            ))}
          </div>

          <div>
            <label htmlFor="kc-username" className="block text-[13px] font-medium text-ink mb-1">
              Email or username
            </label>
            <input
              id="kc-username"
              type="text"
              required
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px] text-ink"
            />
          </div>

          <div>
            <label htmlFor="kc-password" className="block text-[13px] font-medium text-ink mb-1">
              Password
            </label>
            <input
              id="kc-password"
              type="password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              className="w-full h-9 px-3 rounded-md border border-control bg-sheet text-[13px] text-ink"
            />
          </div>

          <button
            type="submit"
            disabled={busy}
            className="w-full h-9 px-3.5 rounded-md border border-control bg-sheet text-[13px] font-medium text-ink hover:bg-raised disabled:opacity-50 inline-flex items-center justify-center gap-1.5"
          >
            <KeyRound className="w-3.5 h-3.5 text-muted" />
            <span>{busy ? "Authenticating..." : "Sign in with password grant"}</span>
          </button>
        </form>

        <div className="pt-4 border-t border-line flex items-center justify-between gap-3 flex-wrap">
          <div className="text-[12px] text-muted">
            Backend services offline locally?
          </div>
          <button
            type="button"
            onClick={() => handleSandbox("ADMIN")}
            className="h-8 px-3 rounded-md border border-line bg-raised text-[12px] font-medium text-ink hover:bg-active inline-flex items-center gap-1.5"
          >
            <Play className="w-3.5 h-3.5 text-accent" />
            <span>Open preview sandbox</span>
            <ArrowRight className="w-3.5 h-3.5 text-faint" />
          </button>
        </div>
      </div>
    </div>
  );
}
