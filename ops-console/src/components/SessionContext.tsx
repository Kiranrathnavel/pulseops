"use client";

import React, { createContext, useCallback, useContext, useEffect, useState } from "react";
import { usePathname, useRouter } from "next/navigation";
import {
  buildKeycloakLogoutUrl,
  clearSession,
  enterSandboxSession,
  getStoredSession,
  SESSION_EVENT,
  type AuthSession,
} from "@/lib/auth";
import { getRuntimeConfig, type RuntimeConfig } from "@/lib/runtime-config";
import type { UserRole } from "@/lib/types";

interface SessionContextValue {
  ready: boolean;
  session: AuthSession | null;
  runtimeConfig: RuntimeConfig | null;
  refreshSession: () => void;
  logout: () => void;
  switchSandboxRole: (role: UserRole) => void;
}

const SessionContext = createContext<SessionContextValue | null>(null);

const PUBLIC_PATHS = new Set(["/login", "/auth/callback"]);

export function SessionProvider({ children }: { children: React.ReactNode }) {
  const [ready, setReady] = useState(false);
  const [session, setSession] = useState<AuthSession | null>(null);
  const [runtimeConfig, setRuntimeConfig] = useState<RuntimeConfig | null>(null);
  const pathname = usePathname();
  const router = useRouter();

  const refreshSession = useCallback(() => {
    setSession(getStoredSession());
  }, []);

  useEffect(() => {
    refreshSession();
    setReady(true);
    void getRuntimeConfig().then(setRuntimeConfig);

    const onChange = () => refreshSession();
    window.addEventListener(SESSION_EVENT, onChange);
    window.addEventListener("storage", onChange);
    return () => {
      window.removeEventListener(SESSION_EVENT, onChange);
      window.removeEventListener("storage", onChange);
    };
  }, [refreshSession]);

  useEffect(() => {
    if (!ready) return;
    if (!session && !PUBLIC_PATHS.has(pathname)) {
      router.replace("/login");
    }
  }, [ready, session, pathname, router]);

  const logout = useCallback(() => {
    const current = session || getStoredSession();
    clearSession();
    setSession(null);
    if (current?.mode === "keycloak") {
      void (runtimeConfig ? Promise.resolve(runtimeConfig) : getRuntimeConfig()).then((cfg) => {
        window.location.assign(buildKeycloakLogoutUrl(cfg, current.idToken));
      });
      return;
    }
    router.replace("/login");
  }, [router, runtimeConfig, session]);

  const switchSandboxRole = useCallback((role: UserRole) => {
    const next = enterSandboxSession(role);
    setSession(next);
  }, []);

  return (
    <SessionContext.Provider
      value={{ ready, session, runtimeConfig, refreshSession, logout, switchSandboxRole }}
    >
      {children}
    </SessionContext.Provider>
  );
}

export function useSession(): SessionContextValue {
  const ctx = useContext(SessionContext);
  if (!ctx) {
    throw new Error("useSession must be used inside SessionProvider");
  }
  return ctx;
}
