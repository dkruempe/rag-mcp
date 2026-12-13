import { useState } from "react";
import { Button } from "../ui";
import { useAnnounce } from "../../app/LiveRegion";

export function CopyButton({ text, label = "Copy citation" }: { text: string; label?: string }) {
  const [copied, setCopied] = useState(false);
  const announce = useAnnounce();
  return (
    <Button
      size="sm"
      variant="ghost"
      onClick={() => {
        void navigator.clipboard
          .writeText(text)
          .then(() => {
            setCopied(true);
            announce(`Copied citation ${text}`);
            window.setTimeout(() => setCopied(false), 1500);
          })
          .catch(() => announce("Copying is not available in this browser."));
      }}
      aria-label={`${label}: ${text}`}
    >
      {copied ? "Copied" : label}
    </Button>
  );
}
