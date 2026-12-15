import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";
import type { ReactNode } from "react";
import { clearApiCache } from "../api/client";
import {
  fetchCsrf,
  fetchSession,
  login as loginRequest,
  logout as logoutRequest,
} from "../api/auth";
import type { SessionData } from "../types/api";

interface AuthContextValue {
  session: SessionData | null;
  loading: boolean;
  error: string | null;
  isAdmin: boolean;
  login: (username: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
  refresh: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

/* eslint-disable react-hooks/set-state-in-effect -- session bootstrap is an
   external async request. */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<SessionData | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const refresh = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [nextSession] = await Promise.all([fetchSession(), fetchCsrf()]);
      setSession(nextSession);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Session unavailable");
      setSession(null);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    const onExpired = () => {
      setSession(null);
      setError("Your session expired. Sign in again.");
    };
    window.addEventListener("kb:session-expired", onExpired);
    return () => window.removeEventListener("kb:session-expired", onExpired);
  }, []);

  const login = useCallback(
    async (username: string, password: string) => {
      clearApiCache();
      await loginRequest(username, password);
      await refresh();
    },
    [refresh],
  );

  const logout = useCallback(async () => {
    await logoutRequest();
    clearApiCache();
    await refresh();
  }, [refresh]);

  const value = useMemo<AuthContextValue>(
    () => ({
      session,
      loading,
      error,
      isAdmin: Boolean(session?.roles.includes("ROLE_ADMIN")),
      login,
      logout,
      refresh,
    }),
    [session, loading, error, login, logout, refresh],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext);
  if (!value) {
    throw new Error("useAuth must be used inside AuthProvider");
  }
  return value;
}
