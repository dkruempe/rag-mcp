import { useEffect } from "react";

export function usePolling(active: boolean, reload: () => void, intervalMs = 2000) {
  useEffect(() => {
    if (!active) {
      return;
    }
    const timer = window.setInterval(reload, intervalMs);
    return () => window.clearInterval(timer);
  }, [active, reload, intervalMs]);
}
