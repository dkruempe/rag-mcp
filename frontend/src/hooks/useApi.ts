import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError } from "../api/client";

interface ApiState<T> {
  data: T | null;
  loading: boolean;
  error: string | null;
  errorCode: string | null;
}

/* eslint-disable react-hooks/set-state-in-effect -- loading/error state is
   driven by an async request; there is no external store to subscribe to. */
export function useApi<T>(key: string, load: (signal: AbortSignal) => Promise<T>) {
  const loadRef = useRef(load);

  useEffect(() => {
    loadRef.current = load;
  }, [load]);
  const [state, setState] = useState<ApiState<T>>({
    data: null,
    loading: true,
    error: null,
    errorCode: null,
  });
  const [reloadKey, setReloadKey] = useState(0);

  const reload = useCallback(() => setReloadKey((value) => value + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    setState((current) => ({
      data: current.data,
      loading: true,
      error: null,
      errorCode: null,
    }));
    loadRef
      .current(controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) {
          setState({ data, loading: false, error: null, errorCode: null });
        }
      })
      .catch((error: unknown) => {
        if (controller.signal.aborted) {
          return;
        }
        const apiError = error instanceof ApiError ? error : null;
        setState((current) => ({
          data: current.data,
          loading: false,
          error: error instanceof Error ? error.message : "Unknown error",
          errorCode: apiError?.code ?? null,
        }));
      });
    return () => controller.abort();
  }, [key, reloadKey]);

  return { ...state, reload };
}
