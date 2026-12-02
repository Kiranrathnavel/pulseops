export interface RuntimeConfig {
  apiGatewayUrl: string;
  keycloakUrl: string;
  keycloakClientId: string;
  mailhogUrl: string;
}

const DEFAULT_CONFIG: RuntimeConfig = {
  apiGatewayUrl: process.env.NEXT_PUBLIC_API_GATEWAY_URL || "http://localhost:8080",
  keycloakUrl:
    process.env.NEXT_PUBLIC_KEYCLOAK_URL || "http://localhost:9090/realms/pulseops",
  keycloakClientId: process.env.NEXT_PUBLIC_KEYCLOAK_CLIENT_ID || "pulseops-console",
  mailhogUrl: process.env.NEXT_PUBLIC_MAILHOG_URL || "http://localhost:8025",
};

let cachedPromise: Promise<RuntimeConfig> | null = null;

export async function getRuntimeConfig(): Promise<RuntimeConfig> {
  if (typeof window === "undefined") {
    return DEFAULT_CONFIG;
  }
  if (!cachedPromise) {
    cachedPromise = fetch("/api/runtime-config", { cache: "no-store" })
      .then(async (res) => {
        if (!res.ok) return DEFAULT_CONFIG;
        const json = (await res.json()) as Partial<RuntimeConfig>;
        return {
          apiGatewayUrl: json.apiGatewayUrl || DEFAULT_CONFIG.apiGatewayUrl,
          keycloakUrl: json.keycloakUrl || DEFAULT_CONFIG.keycloakUrl,
          keycloakClientId: json.keycloakClientId || DEFAULT_CONFIG.keycloakClientId,
          mailhogUrl: json.mailhogUrl || DEFAULT_CONFIG.mailhogUrl,
        };
      })
      .catch(() => DEFAULT_CONFIG);
  }
  return cachedPromise;
}

export function clearRuntimeConfigCache(): void {
  cachedPromise = null;
}
