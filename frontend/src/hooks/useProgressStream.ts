import { useEffect, useState } from "react";
import { fetchIngestProgress } from "../api/public";
import type { IngestProgress } from "../types/api";

/**
 * Subscribes to the server-sent progress stream. If EventSource fails, it
 * falls back to one request per two seconds while the page is visible.
 */
export function useProgressStream() {
  const [progress, setProgress] = useState<IngestProgress | null>(null);
  const [connected, setConnected] = useState(false);

  useEffect(() => {
    let source: EventSource | null = null;
    let timer: number | null = null;
    let disposed = false;

    const startPolling = () => {
      if (timer !== null) {
        return;
      }
      const poll = () => {
        if (!disposed && document.visibilityState === "visible") {
          void fetchIngestProgress()
            .then((value) => {
              if (!disposed) {
                setProgress(value);
              }
            })
            .catch(() => undefined);
        }
      };
      poll();
      timer = window.setInterval(poll, 2000);
    };

    if (typeof EventSource === "undefined") {
      startPolling();
    } else {
      source = new EventSource("/api/dashboard/progress/stream");
      source.onopen = () => setConnected(true);
      source.addEventListener("progress", (event) => {
        try {
          setProgress(JSON.parse((event as MessageEvent<string>).data) as IngestProgress);
        } catch {
          // Ignore a malformed event; the next one carries the full snapshot.
        }
      });
      source.onerror = () => {
        setConnected(false);
        source?.close();
        source = null;
        startPolling();
      };
    }

    const onVisibility = () => {
      if (document.visibilityState === "visible" && source === null) {
        startPolling();
      }
    };
    document.addEventListener("visibilitychange", onVisibility);

    return () => {
      disposed = true;
      source?.close();
      if (timer !== null) {
        window.clearInterval(timer);
      }
      document.removeEventListener("visibilitychange", onVisibility);
    };
  }, []);

  return { progress, connected };
}
