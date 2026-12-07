"use client";

import React, { Suspense, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { completeKeycloakCallback } from "@/lib/auth";
import { useSession } from "@/components/SessionContext";

function CallbackHandler() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { refreshSession } = useSession();
  const [error, setError] = useState<string | null>(null);
  const exchangedRef = useRef(false);

  useEffect(() => {
    if (exchangedRef.current) return;
    exchangedRef.current = true;

    const errParam = searchParams.get("error");
    const errDesc = searchParams.get("error_description");
    if (errParam) {
      setError(errDesc || errParam);
      return;
    }

    const code = searchParams.get("code");
    const state = searchParams.get("state");
    if (!code || !state) {
      setError("Missing authorization code or state from Keycloak callback.");
      return;
    }

    void completeKeycloakCallback(code, state)
      .then(() => {
        refreshSession();
        router.replace("/");
      })
      .catch((err) => {
        setError(err instanceof Error ? err.message : "Failed to complete sign-in.");
      });
  }, [searchParams, refreshSession, router]);

  return (
    <div className="min-h-screen bg-frame flex items-center justify-center p-6">
      <div className="w-full max-w-[420px] bg-sheet border border-line rounded-[14px] p-6">
        <h1 className="text-[18px] font-semibold text-ink">Completing Keycloak sign-in</h1>
        {error ? (
          <div className="mt-3 space-y-3">
            <p className="text-[13px] text-[#831c1e] bg-[#ffedea] border border-[#fecaca] rounded p-3">
              {error}
            </p>
            <Link
              href="/login"
              className="inline-flex h-8 px-3 items-center rounded border border-control text-[13px] font-medium text-ink hover:bg-raised"
            >
              Return to sign in
            </Link>
          </div>
        ) : (
          <p className="mt-2 text-[13px] text-muted">
            Exchanging PKCE authorization code with Keycloak...
          </p>
        )}
      </div>
    </div>
  );
}

export default function AuthCallbackPage() {
  return (
    <Suspense
      fallback={
        <div className="min-h-screen bg-frame flex items-center justify-center p-6 text-[13px] text-muted">
          Loading callback...
        </div>
      }
    >
      <CallbackHandler />
    </Suspense>
  );
}
