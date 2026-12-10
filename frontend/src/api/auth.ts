import { ApiError, apiPost, setCsrf } from "./client";
import type { CsrfData, SessionData } from "../types/api";

export async function fetchCsrf(): Promise<CsrfData> {
  const response = await fetch("/api/csrf", {
    credentials: "same-origin",
    headers: { Accept: "application/json" },
  });
  if (!response.ok) {
    throw new ApiError(response.status, "csrf_unavailable", "CSRF token unavailable");
  }
  const data = (await response.json()) as CsrfData;
  setCsrf(data);
  return data;
}

export async function fetchSession(): Promise<SessionData> {
  const response = await fetch("/api/auth/session", {
    credentials: "same-origin",
    headers: { Accept: "application/json" },
  });
  if (!response.ok) {
    throw new ApiError(response.status, "session_unavailable", "Session unavailable");
  }
  return (await response.json()) as SessionData;
}

export async function login(username: string, password: string): Promise<void> {
  const csrf = await fetchCsrf();
  const body = new URLSearchParams({
    username,
    password,
    [csrf.parameterName]: csrf.token,
  });
  const response = await fetch("/admin/login", {
    method: "POST",
    credentials: "same-origin",
    headers: {
      Accept: "application/json",
      "Content-Type": "application/x-www-form-urlencoded",
      [csrf.headerName]: csrf.token,
    },
    body,
  });
  if (response.ok) {
    // Authentication may rotate the session; always fetch a fresh token.
    await fetchCsrf();
    return;
  }
  const payload = (await response.json().catch(() => null)) as {
    message?: string;
    retryAfterSeconds?: number;
  } | null;
  throw new ApiError(
    response.status,
    response.status === 429 ? "rate_limited" : "invalid_credentials",
    payload?.message ??
      (response.status === 429
        ? "Too many failed sign-in attempts. Try again later."
        : "Invalid username or password."),
  );
}

export async function logout(): Promise<void> {
  await apiPost<void>("/api/auth/logout");
}
