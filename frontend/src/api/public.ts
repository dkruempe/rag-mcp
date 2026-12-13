import { apiGet } from "./client";
import type {
  DashboardData,
  DocumentData,
  DocumentsData,
  IngestProgress,
  PdfData,
  PdfOutlineData,
  SearchData,
  SourceData,
  StatusData,
} from "../types/api";

function params(values: Record<string, string | number | null | undefined>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(values)) {
    if (value !== null && value !== undefined && value !== "") {
      search.set(key, String(value));
    }
  }
  const query = search.toString();
  return query ? `?${query}` : "";
}

export function fetchDashboard(signal?: AbortSignal): Promise<DashboardData> {
  return apiGet<DashboardData>("/api/dashboard", { ttlMs: 8_000, signal });
}

export function fetchIngestProgress(signal?: AbortSignal): Promise<IngestProgress | null> {
  return apiGet<IngestProgress | null>("/api/dashboard/progress", { signal });
}

export function fetchStatus(signal?: AbortSignal): Promise<StatusData> {
  return apiGet<StatusData>("/api/status", { ttlMs: 8_000, signal });
}

export interface SearchQuery {
  q: string;
  mode: string;
  product: string;
  lang: string;
  licenseTag: string;
  topK: number;
  offset: number;
}

export function fetchSearch(query: SearchQuery, signal?: AbortSignal): Promise<SearchData> {
  const path = `/api/search${params({
    q: query.q,
    mode: query.mode,
    product: query.product,
    lang: query.lang,
    license_tag: query.licenseTag,
    top_k: query.topK,
    offset: query.offset,
  })}`;
  return apiGet<SearchData>(path, { signal });
}

export function fetchDocuments(
  query: {
    product?: string;
    lang?: string;
    source?: string;
    q?: string;
    sort?: string;
    page?: number;
  },
  signal?: AbortSignal,
): Promise<DocumentsData> {
  return apiGet<DocumentsData>(`/api/documents${params(query)}`, { signal });
}

export function fetchDocument(
  docId: string,
  query: { section?: string; chunk?: string; lines?: string; maxTokens?: number },
  signal?: AbortSignal,
): Promise<DocumentData> {
  return apiGet<DocumentData>(
    `/api/documents/${encodeURIComponent(docId)}${params({
      section: query.section,
      chunk: query.chunk,
      lines: query.lines,
      max_tokens: query.maxTokens,
    })}`,
    { signal },
  );
}

export function fetchSource(
  docId: string,
  query: { start?: number; end?: number },
  signal?: AbortSignal,
): Promise<SourceData> {
  return apiGet<SourceData>(`/api/documents/${encodeURIComponent(docId)}/source${params(query)}`, {
    signal,
  });
}

export function fetchPdfInfo(docId: string, signal?: AbortSignal): Promise<PdfData> {
  return apiGet<PdfData>(`/api/documents/${encodeURIComponent(docId)}/pdf`, { signal });
}

export function fetchPdfOutline(
  docId: string,
  signal?: AbortSignal,
): Promise<PdfOutlineData> {
  return apiGet<PdfOutlineData>(`/api/documents/${encodeURIComponent(docId)}/pdf/outline`, {
    ttlMs: 60_000,
    signal,
  });
}
