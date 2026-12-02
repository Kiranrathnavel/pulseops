import React from "react";

export function PulseOpsLogo({ compact = false }: { compact?: boolean }) {
  return (
    <span className="inline-flex items-center gap-2.5 select-none">
      <svg
        width="26"
        height="26"
        viewBox="0 0 32 32"
        fill="none"
        aria-hidden="true"
        className="shrink-0"
      >
        <rect width="32" height="32" rx="7" fill="#18181b" />
        <path
          d="M5 17H9.5L12.5 9.5L16.5 22.5L20 13.5L22.5 17H27"
          stroke="#ea580c"
          strokeWidth="2.4"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
      {!compact ? (
        <span className="flex flex-col leading-none">
          <span className="text-[15px] font-semibold tracking-tight text-ink">PulseOps</span>
          <span className="text-[11px] font-normal text-muted mt-0.5">Incident console</span>
        </span>
      ) : null}
    </span>
  );
}
