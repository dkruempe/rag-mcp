import { useEffect, useState } from "react";

/**
 * Returns a value that only updates after the input has been quiet for
 * `delayMs`. Useful for search-as-you-type fields; the timer is always cleared
 * so fast typing cannot leave stale updates behind.
 */
export function useDebouncedValue<T>(value: T, delayMs = 250): T {
  const [debounced, setDebounced] = useState(value);

  useEffect(() => {
    const timer = window.setTimeout(() => setDebounced(value), delayMs);
    return () => window.clearTimeout(timer);
  }, [value, delayMs]);

  return debounced;
}
