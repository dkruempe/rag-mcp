import type { CsrfData } from "../types/api";

const API_BASE = import.meta.env.VITE_API_BASE ?? "";

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.code = code;
  }
}

let csrfToken: string | null = null;
let csrfHeader = "X-CSRF-TOKEN";
let csrfParameter = "_csrf";

const cache = new Map<string, { expiresAt: number; value: unknown }>();
const inFlight = new Map<string, Promise<unknown>>();

export function setCsrf(data: CsrfData): void {
  csrfToken = data.token;
  csrfHeader = data.headerName || "X-CSRF-TOKEN";
  csrfParameter = data.parameterName || "_csrf";
}

export function csrfFormField(): [string, string] {
  return [csrfParameter, csrfToken ?? ""];
}

export function clearApiCache(): void {
  cache.clear();
  inFlight.clear();
}

async function ensureCsrf(): Promise<string> {
  if (csrfToken) {
    return csrfToken;
  }
  const response = await fetch(`${API_BASE}/api/csrf`, {
    credentials: "same-origin",
    headers: { Accept: "application/json" },
  });
  if (!response.ok) {
    throw new ApiError(response.status, "csrf_unavailable", "CSRF token unavailable");
  }
  const data = (await response.json()) as CsrfData;
  setCsrf(data);
  return data.token;
}

function errorFromResponse(response: Response, body: unknown): ApiError {
  const candidate = body as { error?: string; message?: string } | null;
  return new ApiError(
    response.status,
    candidate?.error ?? "request_failed",
    candidate?.message ?? `Request failed (${response.status})`,
  );
}

export async function apiRequest<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? "GET").toUpperCase();
  const headers = new Headers(init.headers);
  headers.set("Accept", "application/json");
  if (method !== "GET" && method !== "HEAD" && method !== "OPTIONS") {
    const token = await ensureCsrf();
    headers.set(csrfHeader, token);
  }
  const response = await fetch(`${API_BASE}${path}`, {
    ...init,
    credentials: "same-origin",
    headers,
  });
  const contentType = response.headers.get("content-type") ?? "";
  const body: unknown = contentType.includes("application/json")
    ? await response.json()
    : await response.text();
  if (!response.ok) {
    if (response.status === 401 && path.startsWith("/api/")) {
      window.dispatchEvent(new Event("kb:session-expired"));
    }
    throw errorFromResponse(response, body);
  }
  return body as T;
}

export async function apiGet<T>(
  path: string,
  options: { ttlMs?: number; signal?: AbortSignal } = {},
): Promise<T> {
  const ttl = options.ttlMs ?? 0;
  if (ttl > 0) {
    const hit = cache.get(path);
    if (hit && hit.expiresAt > Date.now()) {
      return hit.value as T;
    }
    const pending = inFlight.get(path);
    if (pending) {
      return pending as Promise<T>;
    }
  }
  const request = apiRequest<T>(path, options.signal ? { signal: options.signal } : {}).then(
    (value) => {
      if (ttl > 0) {
        cache.set(path, { expiresAt: Date.now() + ttl, value });
      }
      return value;
    },
  );
  if (ttl > 0) {
    inFlight.set(path, request);
    request.finally(() => inFlight.delete(path)).catch(() => undefined);
  }
  return request;
}

export async function apiPost<T>(path: string, body?: unknown): Promise<T> {
  return apiRequest<T>(path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

export async function apiPostForm<T>(path: string, fields: Record<string, string>): Promise<T> {
  const body = new URLSearchParams(fields);
  return apiRequest<T>(path, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body,
  });
}

export async function apiUpload<T>(path: string, file: File): Promise<T> {
  const body = new FormData();
  body.append("file", file);
  return apiRequest<T>(path, { method: "POST", body });
}

export async function apiText(path: string): Promise<string> {
  const token = await ensureCsrf();
  const response = await fetch(`${API_BASE}${path}`, {
    credentials: "same-origin",
    headers: { Accept: "text/plain", [csrfHeader]: token },
  });
  if (!response.ok) {
    throw new ApiError(response.status, "request_failed", `Request failed (${response.status})`);
  }
  return response.text();
}
