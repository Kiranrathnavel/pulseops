"use client";

import React, { useState } from "react";
import { Check, Copy } from "lucide-react";
import { copyText, shortId } from "@/lib/format";

interface CopyIdChipProps {
  value: string;
  previewLength?: number;
  label?: string;
}

export function CopyIdChip({ value, previewLength = 8, label }: CopyIdChipProps) {
  const [copied, setCopied] = useState(false);

  async function handleCopy(e: React.MouseEvent) {
    e.stopPropagation();
    const ok = await copyText(value);
    if (ok) {
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1400);
    }
  }

  return (
    <button
      type="button"
      onClick={handleCopy}
      title={`Copy ${label || "identifier"}: ${value}`}
      className="inline-flex items-center gap-1.5 mono-id text-[12px] text-muted hover:text-ink rounded px-1.5 py-0.5 border border-transparent hover:border-line hover:bg-raised transition-colors"
    >
      <span>{shortId(value, previewLength)}</span>
      {copied ? (
        <Check className="w-3 h-3 text-[#247b50]" aria-hidden="true" />
      ) : (
        <Copy className="w-3 h-3 text-faint" aria-hidden="true" />
      )}
    </button>
  );
}
