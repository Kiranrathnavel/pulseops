import { NextResponse } from "next/server";

export const dynamic = "force-dynamic";

export async function GET() {
  return NextResponse.json({
    apiGatewayUrl:
      process.env.NEXT_PUBLIC_API_GATEWAY_URL ||
      process.env.API_GATEWAY_URL ||
      "http://localhost:8080",
    keycloakUrl:
      process.env.NEXT_PUBLIC_KEYCLOAK_URL ||
      process.env.KEYCLOAK_URL ||
      "http://localhost:9090/realms/pulseops",
    keycloakClientId:
      process.env.NEXT_PUBLIC_KEYCLOAK_CLIENT_ID ||
      process.env.KEYCLOAK_CLIENT_ID ||
      "pulseops-console",
    mailhogUrl:
      process.env.NEXT_PUBLIC_MAILHOG_URL ||
      process.env.MAILHOG_URL ||
      "http://localhost:8025",
  });
}
