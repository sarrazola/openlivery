"use client";

import { useState } from "react";
import { Check, Copy } from "lucide-react";
import { useT } from "@/lib/i18n";

export function CopyButton({ text }: { text: string }) {
  const t = useT();
  const [copied, setCopied] = useState(false);
  return <button type="button" onClick={() => { navigator.clipboard.writeText(text); setCopied(true); window.setTimeout(() => setCopied(false), 1500); }}>
    {copied ? <Check size={15} /> : <Copy size={15} />} {copied ? t("clients.webhooks.copied") : t("clients.webhooks.copy")}
  </button>;
}
