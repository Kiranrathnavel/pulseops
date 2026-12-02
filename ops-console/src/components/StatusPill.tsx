import React from "react";
import type { PillTheme } from "@/lib/format";

interface StatusPillProps {
  label: string;
  theme: PillTheme;
  showDot?: boolean;
}

export function StatusPill({ label, theme, showDot = false }: StatusPillProps) {
  return (
    <span
      className="inline-flex items-center gap-1.5 px-2 py-0.5 rounded text-[12px] font-medium whitespace-nowrap flex-none border leading-4"
      style={{
        backgroundColor: theme.bg,
        color: theme.text,
        borderColor: theme.border,
      }}
    >
      {showDot && theme.dot ? (
        <span
          className="w-1.5 h-1.5 rounded-full shrink-0"
          style={{ backgroundColor: theme.dot }}
          aria-hidden="true"
        />
      ) : null}
      <span>{label}</span>
    </span>
  );
}
