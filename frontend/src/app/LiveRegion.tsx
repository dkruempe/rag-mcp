import { createContext, useCallback, useContext, useMemo, useRef, useState } from "react";
import type { ReactNode } from "react";

interface LiveRegionValue {
  announce: (message: string) => void;
}

const LiveRegionContext = createContext<LiveRegionValue | null>(null);

/**
 * One polite live region for page-level status updates (search result counts,
 * copy confirmations, page changes). Toast messages stay in the toast region;
 * both are announced, but this region survives when no toast is visible.
 */
export function LiveRegionProvider({ children }: { children: ReactNode }) {
  const [message, setMessage] = useState("");
  const counter = useRef(0);

  const announce = useCallback((next: string) => {
    const value = next.trim();
    if (!value) {
      return;
    }
    counter.current += 1;
    // A trailing zero-width space makes repeated identical messages a new
    // mutation for screen readers without changing what is spoken.
    setMessage((current) => (current === value ? `${value}\u200B` : value));
  }, []);

  const value = useMemo(() => ({ announce }), [announce]);

  return (
    <LiveRegionContext.Provider value={value}>
      {children}
      <div className="visually-hidden" role="status" aria-live="polite" aria-atomic="true">
        {message}
      </div>
    </LiveRegionContext.Provider>
  );
}

export function useAnnounce(): (message: string) => void {
  const value = useContext(LiveRegionContext);
  return value?.announce ?? (() => undefined);
}
