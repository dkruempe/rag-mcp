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

interface ParsedResponseBody {
  text: string;
  json: unknown;
  jsonContent: boolean;
  jsonParsed: boolean;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

async function readResponseBody(response: Response): Promise<ParsedResponseBody> {
  const contentType = (response.headers.get("content-type") ?? "").toLowerCase();
  let text: string;
  try {
    text = await response.text();
  } catch {
    text = "";
  }
  if (!contentType.includes("application/json")) {
    return { text, json: text, jsonContent: false, jsonParsed: false };
  }
  const trimmed = text.trim();
  if (!trimmed) {
    return { text, json: null, jsonContent: true, jsonParsed: false };
  }
  try {
    const json: unknown = JSON.parse(trimmed);
    return { text, json, jsonContent: true, jsonParsed: true };
  } catch {
    return { text, json: null, jsonContent: true, jsonParsed: false };
  }
}

function parseErrorEnvelope(body: ParsedResponseBody): { error?: string; message?: string } {
  let candidate: unknown = body.jsonParsed ? body.json : null;
  if (!body.jsonContent) {
    const trimmed = body.text.trim();
    if (trimmed.startsWith("{")) {
      try {
        candidate = JSON.parse(trimmed) as unknown;
      } catch {
        candidate = null;
      }
    }
  }
  if (!isRecord(candidate)) {
    return {};
  }
  const error =
    typeof candidate.error === "string" && candidate.error.trim() ? candidate.error : undefined;
  const message =
    typeof candidate.message === "string" && candidate.message.trim()
      ? candidate.message
      : undefined;
  return { error, message };
}

function statusFallbackMessage(status: number): string {
  switch (status) {
    case 401:
      return "Your session has expired or you are not signed in. Sign in again and retry.";
    case 403:
      return "You do not have permission for this action, or the security token is missing or stale. Refresh the page and try again.";
    case 409:
      return "The request conflicts with the current state. Reload the latest data and try again.";
    default:
      return `Request failed (${status})`;
  }
}

function errorFromResponse(response: Response, body: ParsedResponseBody): ApiError {
  const envelope = parseErrorEnvelope(body);
  return new ApiError(
    response.status,
    envelope.error ?? "request_failed",
    envelope.message ?? statusFallbackMessage(response.status),
  );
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
  const parsed = await readResponseBody(response);
  if (!parsed.jsonParsed || !isRecord(parsed.json)) {
    throw new ApiError(response.status, "csrf_unavailable", "CSRF token unavailable");
  }
  const token = typeof parsed.json.token === "string" ? parsed.json.token : "";
  if (!token) {
    throw new ApiError(response.status, "csrf_unavailable", "CSRF token unavailable");
  }
  const data: CsrfData = {
    token,
    headerName:
      typeof parsed.json.headerName === "string" ? parsed.json.headerName : "X-CSRF-TOKEN",
    parameterName:
      typeof parsed.json.parameterName === "string" ? parsed.json.parameterName : "_csrf",
  };
  setCsrf(data);
  return data.token;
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
  const parsed = await readResponseBody(response);
  if (!response.ok) {
    if (response.status === 401 && path.startsWith("/api/")) {
      window.dispatchEvent(new Event("kb:session-expired"));
    }
    throw errorFromResponse(response, parsed);
  }
  if (parsed.jsonContent) {
    if (parsed.jsonParsed) {
      return parsed.json as T;
    }
    if (!parsed.text.trim()) {
      return null as T;
    }
    throw new ApiError(
      response.status,
      "invalid_response",
      "The server returned an unreadable response. Retry the request.",
    );
  }
  return parsed.text as T;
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
    const parsed = await readResponseBody(response);
    throw errorFromResponse(response, parsed);
  }
  return response.text();
}
