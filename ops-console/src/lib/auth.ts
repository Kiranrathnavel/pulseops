import { getRuntimeConfig, type RuntimeConfig } from "./runtime-config";
import type { UserRole } from "./types";

export type SessionMode = "keycloak" | "sandbox";

export interface AuthSession {
  mode: SessionMode;
  username: string;
  displayName: string;
  email: string;
  roles: UserRole[];
  accessToken: string | null;
  refreshToken?: string | null;
  idToken?: string | null;
  expiresAt: number | null;
}

interface TokenEndpointResponse {
  access_token: string;
  refresh_token?: string;
  id_token?: string;
}

const SESSION_KEY = "pulseops.session.v1";
const PKCE_KEY = "pulseops.pkce.v1";
export const SESSION_EVENT = "pulseops-session-change";
let pendingRefresh: Promise<AuthSession | null> | null = null;

const VALID_ROLES: ReadonlySet<string> = new Set(["ADMIN", "OPERATOR", "VIEWER"]);

function decodeBase64Url(input: string): string {
  const normalized = input.replace(/-/g, "+").replace(/_/g, "/");
  const padding = normalized.length % 4 === 0 ? "" : "=".repeat(4 - (normalized.length % 4));
  return decodeURIComponent(
    Array.from(atob(normalized + padding))
      .map((ch) => "%" + ch.charCodeAt(0).toString(16).padStart(2, "0"))
      .join("")
  );
}

export function parseJwtClaims(token: string): {
  username: string;
  displayName: string;
  email: string;
  roles: UserRole[];
  expiresAt: number | null;
} {
  const parts = token.split(".");
  if (parts.length < 2) {
    throw new Error("Invalid JWT format");
  }
  const claims = JSON.parse(decodeBase64Url(parts[1])) as Record<string, unknown>;
  const rawRoles: string[] = [];

  const realmAccess = claims.realm_access as Record<string, unknown> | undefined;
  if (realmAccess && Array.isArray(realmAccess.roles)) {
    for (const r of realmAccess.roles) {
      if (typeof r === "string") rawRoles.push(r.toUpperCase());
    }
  }
  if (Array.isArray(claims.roles)) {
    for (const r of claims.roles) {
      if (typeof r === "string") rawRoles.push(r.toUpperCase());
    }
  }

  const roles = Array.from(
    new Set(
      rawRoles
        .map((r) => (r.startsWith("ROLE_") ? r.slice(5) : r))
        .filter((r): r is UserRole => VALID_ROLES.has(r))
    )
  );

  const username =
    (typeof claims.preferred_username === "string" && claims.preferred_username) ||
    (typeof claims.email === "string" && claims.email) ||
    (typeof claims.sub === "string" && claims.sub) ||
    "operator@pulseops.io";

  const email =
    (typeof claims.email === "string" && claims.email) || username;

  const displayName =
    (typeof claims.name === "string" && claims.name.trim()) ||
    username.split("@")[0];

  const expiresAt =
    typeof claims.exp === "number" ? claims.exp * 1000 : null;

  return {
    username,
    displayName,
    email,
    roles: roles.length > 0 ? roles : ["VIEWER"],
    expiresAt,
  };
}

export function getStoredSession(): AuthSession | null {
  if (typeof window === "undefined") return null;
  try {
    const raw = window.sessionStorage.getItem(SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as AuthSession;
    if (
      parsed.mode === "keycloak" &&
      parsed.expiresAt &&
      Date.now() >= parsed.expiresAt &&
      !parsed.refreshToken
    ) {
      window.sessionStorage.removeItem(SESSION_KEY);
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

export function saveSession(session: AuthSession): void {
  if (typeof window === "undefined") return;
  window.sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
  window.dispatchEvent(new Event(SESSION_EVENT));
}

export function clearSession(): void {
  if (typeof window === "undefined") return;
  window.sessionStorage.removeItem(SESSION_KEY);
  window.sessionStorage.removeItem(PKCE_KEY);
  window.dispatchEvent(new Event(SESSION_EVENT));
}

export function canOperateIncidents(session: AuthSession | null): boolean {
  if (!session) return false;
  return session.roles.includes("ADMIN") || session.roles.includes("OPERATOR");
}

export function isAdmin(session: AuthSession | null): boolean {
  if (!session) return false;
  return session.roles.includes("ADMIN");
}

function randomBase64Url(byteCount: number): string {
  const bytes = new Uint8Array(byteCount);
  crypto.getRandomValues(bytes);
  return btoa(String.fromCharCode(...bytes))
    .replace(/\+/g, "-")
    .replace(/\//g, "_")
    .replace(/=+$/, "");
}

async function sha256Base64Url(value: string): Promise<string> {
  const data = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", data);
  return btoa(String.fromCharCode(...new Uint8Array(digest)))
    .replace(/\+/g, "-")
    .replace(/\//g, "_")
    .replace(/=+$/, "");
}

export async function startKeycloakPkceLogin(): Promise<void> {
  const cfg = await getRuntimeConfig();
  const verifier = randomBase64Url(48);
  const state = randomBase64Url(24);
  const challenge = await sha256Base64Url(verifier);

  window.sessionStorage.setItem(PKCE_KEY, JSON.stringify({ verifier, state }));
  const redirectUri = `${window.location.origin}/auth/callback`;
  const params = new URLSearchParams({
    client_id: cfg.keycloakClientId,
    redirect_uri: redirectUri,
    response_type: "code",
    scope: "openid profile email roles",
    code_challenge: challenge,
    code_challenge_method: "S256",
    state,
  });

  window.location.assign(`${cfg.keycloakUrl}/protocol/openid-connect/auth?${params.toString()}`);
}

export async function completeKeycloakCallback(code: string, state: string): Promise<AuthSession> {
  const rawPkce = window.sessionStorage.getItem(PKCE_KEY);
  if (!rawPkce) {
    throw new Error("Sign-in session expired. Please start Keycloak login again.");
  }
  const stored = JSON.parse(rawPkce) as { verifier: string; state: string };
  if (stored.state !== state) {
    throw new Error("OIDC state mismatch. Sign-in aborted for safety.");
  }
  window.sessionStorage.removeItem(PKCE_KEY);

  const cfg = await getRuntimeConfig();
  const body = new URLSearchParams({
    grant_type: "authorization_code",
    client_id: cfg.keycloakClientId,
    code,
    redirect_uri: `${window.location.origin}/auth/callback`,
    code_verifier: stored.verifier,
  });

  const response = await fetch(`${cfg.keycloakUrl}/protocol/openid-connect/token`, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: body.toString(),
  });

  if (!response.ok) {
    throw new Error(`Keycloak token exchange failed (${response.status})`);
  }

  const tokenPayload = (await response.json()) as TokenEndpointResponse;
  return persistKeycloakTokenResponse(tokenPayload);
}

export async function loginWithKeycloakPassword(
  username: string,
  password: string
): Promise<AuthSession> {
  const cfg = await getRuntimeConfig();
  const body = new URLSearchParams({
    grant_type: "password",
    client_id: cfg.keycloakClientId,
    username,
    password,
    scope: "openid profile email roles",
  });

  let response: Response;
  try {
    response = await fetch(`${cfg.keycloakUrl}/protocol/openid-connect/token`, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: body.toString(),
    });
  } catch {
    throw new Error(
      `Could not reach Keycloak at ${cfg.keycloakUrl}. Ensure infrastructure is running or use Preview Sandbox below.`
    );
  }

  if (!response.ok) {
    const errText = await response.text().catch(() => "");
    if (response.status === 401 || errText.includes("invalid_grant")) {
      throw new Error("Invalid Keycloak username or password.");
    }
    throw new Error(`Keycloak authentication failed (${response.status}).`);
  }

  const tokenPayload = (await response.json()) as TokenEndpointResponse;
  return persistKeycloakTokenResponse(tokenPayload);
}

function persistKeycloakTokenResponse(
  tokenPayload: TokenEndpointResponse,
  fallbackRefreshToken?: string | null,
  fallbackIdToken?: string | null
): AuthSession {
  const parsed = parseJwtClaims(tokenPayload.access_token);
  const session: AuthSession = {
    mode: "keycloak",
    ...parsed,
    accessToken: tokenPayload.access_token,
    refreshToken: tokenPayload.refresh_token ?? fallbackRefreshToken ?? null,
    idToken: tokenPayload.id_token ?? fallbackIdToken ?? null,
  };
  saveSession(session);
  return session;
}

export async function refreshKeycloakSession(): Promise<AuthSession | null> {
  const current = getStoredSession();
  if (!current || current.mode !== "keycloak" || !current.refreshToken) {
    return null;
  }
  if (pendingRefresh) {
    return pendingRefresh;
  }

  pendingRefresh = (async () => {
    try {
      const cfg = await getRuntimeConfig();
      const body = new URLSearchParams({
        grant_type: "refresh_token",
        client_id: cfg.keycloakClientId,
        refresh_token: current.refreshToken!,
      });
      const response = await fetch(`${cfg.keycloakUrl}/protocol/openid-connect/token`, {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body: body.toString(),
      });
      if (!response.ok) {
        clearSession();
        return null;
      }
      const tokenPayload = (await response.json()) as TokenEndpointResponse;
      return persistKeycloakTokenResponse(tokenPayload, current.refreshToken, current.idToken);
    } catch {
      return null;
    } finally {
      pendingRefresh = null;
    }
  })();

  return pendingRefresh;
}

export function buildKeycloakLogoutUrl(cfg: RuntimeConfig, idToken?: string | null): string {
  const redirectOrigin = typeof window !== "undefined" ? window.location.origin : "http://localhost:3000";
  const params = new URLSearchParams({
    client_id: cfg.keycloakClientId,
    post_logout_redirect_uri: `${redirectOrigin}/login`,
  });
  if (idToken) {
    params.set("id_token_hint", idToken);
  }
  return `${cfg.keycloakUrl}/protocol/openid-connect/logout?${params.toString()}`;
}

export function enterSandboxSession(role: UserRole = "ADMIN"): AuthSession {
  const presets: Record<UserRole, Omit<AuthSession, "mode" | "accessToken" | "expiresAt">> = {
    ADMIN: {
      username: "admin@pulseops.io",
      displayName: "Arjun Admin",
      email: "admin@pulseops.io",
      roles: ["ADMIN", "OPERATOR"],
    },
    OPERATOR: {
      username: "operator@pulseops.io",
      displayName: "Rajan Operator",
      email: "operator@pulseops.io",
      roles: ["OPERATOR"],
    },
    VIEWER: {
      username: "viewer@pulseops.io",
      displayName: "Priya Viewer",
      email: "viewer@pulseops.io",
      roles: ["VIEWER"],
    },
  };

  const session: AuthSession = {
    mode: "sandbox",
    ...presets[role],
    accessToken: null,
    expiresAt: null,
  };
  saveSession(session);
  return session;
}
