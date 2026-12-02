"use client";

import React, { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import {
  Activity,
  Bell,
  ExternalLink,
  FileSearch,
  Flame,
  KeyRound,
  LogOut,
  Menu,
  Search,
  ShieldAlert,
  SlidersHorizontal,
  X,
} from "lucide-react";
import { PulseOpsLogo } from "./PulseOpsLogo";
import { useSession } from "./SessionContext";
import { api } from "@/lib/api-client";

interface NavItem {
  href: string;
  label: string;
  icon: React.ComponentType<{ className?: string }>;
  badge?: number;
}

export function ConsoleShell({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  const router = useRouter();
  const { ready, session, runtimeConfig, logout, switchSandboxRole } = useSession();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [firingCount, setFiringCount] = useState<number | null>(null);
  const [searchQuery, setSearchQuery] = useState("");
  const searchInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!session) return;
    let cancelled = false;
    void api
      .listIncidents({ status: "FIRING", size: 1 })
      .then((res) => {
        if (!cancelled) setFiringCount(res.total_elements);
      })
      .catch(() => {
        if (!cancelled) setFiringCount(null);
      });
    return () => {
      cancelled = true;
    };
  }, [session, pathname]);

  useEffect(() => {
    function onKeyDown(e: KeyboardEvent) {
      if (
        e.key === "/" &&
        document.activeElement?.tagName !== "INPUT" &&
        document.activeElement?.tagName !== "TEXTAREA"
      ) {
        e.preventDefault();
        searchInputRef.current?.focus();
      }
    }
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, []);

  if (!ready || !session) {
    return (
      <div className="min-h-screen bg-frame flex items-center justify-center p-6">
        <div className="bg-sheet border border-line rounded-xl px-6 py-5 text-sm text-muted">
          Initializing operator workspace...
        </div>
      </div>
    );
  }

  const primaryNav: NavItem[] = [
    { href: "/", label: "Overview", icon: Activity },
    {
      href: "/incidents",
      label: "Incidents",
      icon: Flame,
      badge: firingCount && firingCount > 0 ? firingCount : undefined,
    },
    { href: "/notifications", label: "Notifications", icon: Bell },
    { href: "/audit", label: "Audit ledger", icon: FileSearch },
  ];

  const configNav: NavItem[] = [
    { href: "/rules", label: "Routing rules", icon: SlidersHorizontal },
    { href: "/escalations", label: "Escalations", icon: ShieldAlert },
    { href: "/api-keys", label: "API keys", icon: KeyRound },
  ];

  function handleSearchSubmit(e: React.FormEvent) {
    e.preventDefault();
    const trimmed = searchQuery.trim();
    router.push(trimmed ? `/incidents?q=${encodeURIComponent(trimmed)}` : "/incidents");
    setMobileOpen(false);
  }

  function isActivePath(href: string): boolean {
    if (href === "/") return pathname === "/";
    return pathname === href || pathname.startsWith(`${href}/`);
  }

  const mailhogHref = runtimeConfig?.mailhogUrl || "http://localhost:8025";

  const sidebarContent = (
    <div className="flex flex-col h-full justify-between px-3 py-3.5">
      <div className="space-y-6">
        <div className="flex items-center justify-between px-2">
          <Link href="/" onClick={() => setMobileOpen(false)} className="focus-visible:rounded">
            <PulseOpsLogo />
          </Link>
          <button
            type="button"
            onClick={() => setMobileOpen(false)}
            aria-label="Close navigation"
            className="lg:hidden p-1.5 rounded text-muted hover:text-ink hover:bg-active"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="px-2">
          <div className="rounded-md bg-sheet border border-line px-2.5 py-1.5 flex items-center justify-between">
            <span className="text-[12px] font-medium text-ink truncate">pulseops · core</span>
            <span
              className="text-[11px] font-medium px-1.5 py-0.5 rounded"
              style={
                session.mode === "keycloak"
                  ? { backgroundColor: "#dcfae5", color: "#04250e" }
                  : { backgroundColor: "#fffbeb", color: "#92400e" }
              }
            >
              {session.mode === "keycloak" ? "Live" : "Sandbox"}
            </span>
          </div>
        </div>

        <nav aria-label="Operations" className="space-y-5">
          <div>
            <p className="px-2.5 mb-1.5 text-[12px] text-faint font-normal">Operations</p>
            <ul className="space-y-0.5">
              {primaryNav.map((item) => {
                const Icon = item.icon;
                const active = isActivePath(item.href);
                return (
                  <li key={item.href}>
                    <Link
                      href={item.href}
                      onClick={() => setMobileOpen(false)}
                      className={`h-[34px] px-2.5 rounded-md flex items-center justify-between text-[14px] transition-colors ${
                        active
                          ? "bg-active text-ink font-medium"
                          : "text-muted hover:text-ink hover:bg-active/60 font-normal"
                      }`}
                    >
                      <span className="flex items-center gap-2.5 min-w-0">
                        <Icon className="w-4 h-4 shrink-0 stroke-[1.6]" />
                        <span className="truncate">{item.label}</span>
                      </span>
                      {item.badge !== undefined ? (
                        <span
                          className="num text-[11px] font-medium px-1.5 py-0.5 rounded-full leading-none"
                          style={{ backgroundColor: "#ffedea", color: "#831c1e" }}
                          title="Firing incidents"
                        >
                          {item.badge}
                        </span>
                      ) : null}
                    </Link>
                  </li>
                );
              })}
            </ul>
          </div>

          <div>
            <p className="px-2.5 mb-1.5 text-[12px] text-faint font-normal">Configuration</p>
            <ul className="space-y-0.5">
              {configNav.map((item) => {
                const Icon = item.icon;
                const active = isActivePath(item.href);
                return (
                  <li key={item.href}>
                    <Link
                      href={item.href}
                      onClick={() => setMobileOpen(false)}
                      className={`h-[34px] px-2.5 rounded-md flex items-center gap-2.5 text-[14px] transition-colors ${
                        active
                          ? "bg-active text-ink font-medium"
                          : "text-muted hover:text-ink hover:bg-active/60 font-normal"
                      }`}
                    >
                      <Icon className="w-4 h-4 shrink-0 stroke-[1.6]" />
                      <span className="truncate">{item.label}</span>
                    </Link>
                  </li>
                );
              })}
            </ul>
          </div>
        </nav>
      </div>

      <div className="pt-4 border-t border-line/80 space-y-2.5">
        {session.mode === "sandbox" ? (
          <div className="px-2">
            <label htmlFor="sandbox-role-select" className="block text-[11px] text-faint mb-1">
              Preview role
            </label>
            <select
              id="sandbox-role-select"
              value={session.roles[0] || "ADMIN"}
              onChange={(e) =>
                switchSandboxRole(e.target.value as "ADMIN" | "OPERATOR" | "VIEWER")
              }
              className="w-full h-7 px-2 rounded border border-control bg-sheet text-[12px] text-ink"
            >
              <option value="ADMIN">ADMIN (Full access)</option>
              <option value="OPERATOR">OPERATOR (Triage)</option>
              <option value="VIEWER">VIEWER (Read-only)</option>
            </select>
          </div>
        ) : null}

        <div className="px-2 flex items-center justify-between gap-2">
          <div className="min-w-0">
            <p className="text-[13px] font-medium text-ink truncate">{session.displayName}</p>
            <p className="text-[11px] text-faint truncate">{session.roles.join(", ")}</p>
          </div>
          <button
            type="button"
            onClick={logout}
            title="Sign out"
            aria-label="Sign out"
            className="p-1.5 rounded text-muted hover:text-ink hover:bg-active shrink-0"
          >
            <LogOut className="w-4 h-4" />
          </button>
        </div>
      </div>
    </div>
  );

  return (
    <div className="min-h-screen bg-frame text-ink flex">
      {/* Desktop persistent left sidebar */}
      <aside className="hidden lg:block w-[228px] shrink-0 sticky top-0 h-screen">
        {sidebarContent}
      </aside>

      {/* Mobile full-height sheet overlay */}
      {mobileOpen ? (
        <div className="fixed inset-0 z-50 lg:hidden flex">
          <div
            className="fixed inset-0 bg-black/25"
            onClick={() => setMobileOpen(false)}
            aria-hidden="true"
          />
          <aside className="relative z-10 w-[260px] max-w-[85vw] bg-frame h-full border-r border-line">
            {sidebarContent}
          </aside>
        </div>
      ) : null}

      {/* Right column: borderless 48px chrome top bar + crisp white sheet */}
      <div className="flex-1 min-w-0 flex flex-col">
        <header className="h-[48px] bg-frame px-3 sm:px-5 flex items-center justify-between gap-3">
          <div className="flex items-center gap-2 lg:hidden">
            <button
              type="button"
              onClick={() => setMobileOpen(true)}
              aria-label="Open menu"
              className="p-1.5 rounded text-ink hover:bg-active"
            >
              <Menu className="w-5 h-5" />
            </button>
            <PulseOpsLogo compact />
          </div>

          <form
            onSubmit={handleSearchSubmit}
            className="hidden sm:flex items-center relative w-full max-w-[460px] lg:mx-auto"
          >
            <Search
              className="w-3.5 h-3.5 text-faint absolute left-3 pointer-events-none"
              aria-hidden="true"
            />
            <input
              ref={searchInputRef}
              type="search"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search incidents, alerts, or fingerprints..."
              aria-label="Search incidents"
              className="w-full h-8 pl-8 pr-10 rounded-md bg-sheet border border-line text-[13px] text-ink placeholder:text-faint focus:border-control"
            />
            <span className="hidden md:inline-block mono-id text-[11px] text-faint border border-line rounded px-1.5 py-0.25 absolute right-2 pointer-events-none">
              /
            </span>
          </form>

          <div className="flex items-center gap-2 shrink-0">
            <a
              href={mailhogHref}
              target="_blank"
              rel="noreferrer"
              className="hidden md:inline-flex items-center gap-1 h-7 px-2.5 rounded border border-control bg-sheet text-[12px] font-medium text-ink hover:bg-raised"
            >
              <span>MailHog</span>
              <ExternalLink className="w-3 h-3 text-faint" aria-hidden="true" />
            </a>
            <Link
              href="/api-keys#simulator"
              className="inline-flex items-center h-7 px-2.5 rounded bg-ink text-white text-[12px] font-medium hover:bg-black"
            >
              Simulate alert
            </Link>
          </div>
        </header>

        <main className="flex-1 px-2 pb-2 lg:pl-0 lg:pr-2.5 lg:pb-2.5">
          <div className="bg-sheet border border-line rounded-[14px] min-h-[calc(100vh-58px)] p-4 sm:p-6">
            {children}
          </div>
        </main>
      </div>
    </div>
  );
}
