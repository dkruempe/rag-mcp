import { useState } from "react";
import { Button } from "../ui";

export function CopyButton({ text, label = "Copy citation" }: { text: string; label?: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <Button
      size="sm"
      variant="ghost"
      onClick={() => {
        void navigator.clipboard.writeText(text).then(() => {
          setCopied(true);
          window.setTimeout(() => setCopied(false), 1500);
        });
      }}
      aria-label={`${label}: ${text}`}
    >
      {copied ? "Copied" : label}
    </Button>
  );
}
