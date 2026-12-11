import React from "react";
import { beforeEach, describe, expect, it } from "vitest";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { buildKeycloakLogoutUrl, enterSandboxSession, clearSession, parseJwtClaims } from "@/lib/auth";
import { resetSandboxDb, sandboxStore } from "@/lib/sandbox-store";
import { normalizePage } from "@/lib/types";
import { SessionProvider } from "@/components/SessionContext";
import IncidentsPage from "@/app/incidents/page";

function makeUnsignedJwt(payload: Record<string, unknown>): string {
  const encode = (obj: unknown) =>
    btoa(JSON.stringify(obj)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  return `${encode({ alg: "none" })}.${encode(payload)}.sig`;
}

describe("PulseOps Console core auth, store, and UI", () => {
  beforeEach(() => {
    clearSession();
    resetSandboxDb();
  });

  it("extracts Keycloak realm_access roles and username matching Gateway converter", () => {
    const token = makeUnsignedJwt({
      preferred_username: "operator@pulseops.io",
      email: "operator@pulseops.io",
      name: "Rajan Operator",
      realm_access: { roles: ["operator", "offline_access"] },
      exp: Math.floor(Date.now() / 1000) + 3600,
    });

    const parsed = parseJwtClaims(token);
    expect(parsed.username).toBe("operator@pulseops.io");
    expect(parsed.displayName).toBe("Rajan Operator");
    expect(parsed.roles).toEqual(["OPERATOR"]);
  });

  it("normalizes Spring Data Page payloads in snake_case and camelCase", () => {
    const snake = normalizePage<{ id: string }>({
      content: [{ id: "1" }],
      total_elements: 15,
      total_pages: 3,
      number: 1,
      size: 5,
    });
    expect(snake.total_elements).toBe(15);
    expect(snake.total_pages).toBe(3);

    const camel = normalizePage<{ id: string }>({
      content: [{ id: "2" }],
      totalElements: 9,
      totalPages: 2,
    });
    expect(camel.total_elements).toBe(9);
    expect(camel.total_pages).toBe(2);

    const viaDto = normalizePage<{ id: string }>({
      content: [{ id: "3" }],
      page: {
        total_elements: 42,
        total_pages: 3,
        number: 1,
        size: 20,
      },
    });
    expect(viaDto.total_elements).toBe(42);
    expect(viaDto.total_pages).toBe(3);
    expect(viaDto.number).toBe(1);
    expect(viaDto.size).toBe(20);
  });

  it("enforces incident state machine, cancels pending jobs, and appends audit timeline on ack", () => {
    const ingested = sandboxStore.ingestAlert({
      event_id: "evt-test-1",
      occurred_at: new Date().toISOString(),
      source: "prometheus",
      alert_name: "ReplicationLag",
      severity: "CRITICAL",
      labels: { env: "prod" },
      payload: {},
    });
    expect(ingested.priority).toBe("P1");

    const firing = sandboxStore.listIncidents({ status: "FIRING" }).content[0];
    expect(() =>
      sandboxStore.updateIncident(firing.id, { status: "CLOSED" }, "operator@pulseops.io")
    ).toThrow(/Invalid transition/);

    const acked = sandboxStore.updateIncident(
      firing.id,
      { status: "ACKNOWLEDGED", note: "Checking replica IOPS" },
      "operator@pulseops.io"
    );
    expect(acked.status).toBe("ACKNOWLEDGED");
    expect(acked.annotations).toHaveLength(1);

    const timeline = sandboxStore.getIncidentTimeline(firing.id);
    expect(timeline.some((ev) => ev.topic === "incident.created")).toBe(true);
    expect(timeline.some((ev) => ev.topic === "incident.state.changed")).toBe(true);

    // Existing incident j1 starts PENDING and cancels when i1 is acknowledged
    const inc1 = sandboxStore.listIncidents({ status: "FIRING" }).content.find((i) =>
      i.alert_name.includes("DiskUsageCritical")
    );
    expect(inc1).toBeDefined();
    if (inc1) {
      sandboxStore.updateIncident(inc1.id, { status: "ACKNOWLEDGED" }, "operator@pulseops.io");
      const cancelledJob = sandboxStore.listJobs(inc1.id)[0];
      expect(cancelledJob.status).toBe("CANCELLED");
    }
  });

  it("renders Incidents feed in sandbox mode and lets operators open drawer & acknowledge", async () => {
    enterSandboxSession("OPERATOR");

    render(
      <SessionProvider>
        <IncidentsPage />
      </SessionProvider>
    );

    const rowTitles = await screen.findAllByText(/DiskUsageCritical on pg-primary-01/i);
    expect(rowTitles.length).toBeGreaterThan(0);

    fireEvent.click(rowTitles[0]);

    const dialog = await screen.findByRole("dialog", { name: /Incident inspector/i });
    expect(dialog).toBeInTheDocument();

    const ackButtons = await screen.findAllByRole("button", { name: /^Acknowledge$/i });
    fireEvent.click(ackButtons[0]);

    await waitFor(() => {
      expect(screen.getAllByText("ACKNOWLEDGED").length).toBeGreaterThan(0);
    });
  });

  it("builds OIDC RP-initiated logout URL with id_token_hint when configured", () => {
    const url = buildKeycloakLogoutUrl(
      {
        apiGatewayUrl: "http://localhost:8080",
        keycloakUrl: "http://localhost:9090/realms/pulseops",
        keycloakClientId: "pulseops-console",
        mailhogUrl: "http://localhost:8025",
      },
      "id-tok-123"
    );
    expect(url).toContain("http://localhost:9090/realms/pulseops/protocol/openid-connect/logout");
    expect(url).toContain("client_id=pulseops-console");
    expect(url).toContain("id_token_hint=id-tok-123");
  });
});
