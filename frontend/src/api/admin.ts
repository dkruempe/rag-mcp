import { apiGet, apiPost, apiText, apiUpload } from "./client";
import type {
  AdminDocumentData,
  AdminJob,
  AdminOverview,
  BackupEntry,
  EvalData,
  EvalReport,
  EvalSet,
  ImportBundle,
  ImportData,
  JobHistoryData,
  OptimizerCoverage,
  OptimizerPolicyRecord,
  OptimizerRun,
  OptimizerRunView,
  RankingProfilePayload,
  RankingView,
  SettingsData,
  SourceRecord,
  SourceSummary,
  SourceView,
} from "../types/api";

export function fetchOverview(signal?: AbortSignal): Promise<AdminOverview> {
  return apiGet<AdminOverview>("/api/admin/overview", { ttlMs: 5_000, signal });
}

export function fetchJobs(signal?: AbortSignal): Promise<AdminJob[]> {
  return apiGet<AdminJob[]>("/api/admin/jobs", { signal });
}

export function fetchJobHistory(
  query: { limit?: number; offset?: number; status?: string; type?: string },
  signal?: AbortSignal,
): Promise<JobHistoryData> {
  const params = new URLSearchParams();
  if (query.limit != null) {
    params.set("limit", String(query.limit));
  }
  if (query.offset != null) {
    params.set("offset", String(query.offset));
  }
  if (query.status) {
    params.set("status", query.status);
  }
  if (query.type) {
    params.set("type", query.type);
  }
  const suffix = params.toString() ? `?${params}` : "";
  return apiGet<JobHistoryData>(`/api/admin/jobs/history${suffix}`, { signal });
}

export function fetchJob(id: string, signal?: AbortSignal): Promise<AdminJob> {
  return apiGet<AdminJob>(`/api/admin/jobs/${encodeURIComponent(id)}`, { signal });
}

export function startJob(type: string, params: Record<string, string> = {}): Promise<AdminJob> {
  return apiPost<AdminJob>("/api/admin/jobs", { type, ...params });
}

export function cancelJob(id: string): Promise<AdminJob> {
  return apiPost<AdminJob>(`/api/admin/jobs/${encodeURIComponent(id)}/cancel`);
}

export function retryJob(id: string): Promise<AdminJob> {
  return apiPost<AdminJob>(`/api/admin/jobs/${encodeURIComponent(id)}/retry`);
}

export function fetchSources(signal?: AbortSignal): Promise<SourceSummary[]> {
  return apiGet<SourceSummary[]>("/api/admin/sources", { signal });
}

export function fetchSource(id: string, signal?: AbortSignal): Promise<SourceView> {
  return apiGet<SourceView>(`/api/admin/sources/${encodeURIComponent(id)}`, { signal });
}

export interface SourcePayload {
  id: number | null;
  kind: string;
  name: string;
  baseUri: string;
  licenseTag: string;
  product: string;
  version: string;
  lang: string;
  recursive: boolean;
  configJson: string;
  enabled: boolean;
}

export function saveSource(payload: SourcePayload): Promise<SourceRecord> {
  return apiPost<SourceRecord>("/api/admin/sources", payload);
}

export function setSourceEnabled(id: number, enabled: boolean): Promise<SourceRecord> {
  return apiPost<SourceRecord>(`/api/admin/sources/${id}/${enabled ? "enable" : "disable"}`);
}

export function testSource(
  id: number,
  limits: { limit: number; previewChunks: number },
): Promise<AdminJob> {
  return apiPost<AdminJob>(`/api/admin/sources/${id}/test`, limits);
}

export function ingestSource(id: number, fullRescan: boolean): Promise<AdminJob> {
  return apiPost<AdminJob>(`/api/admin/sources/${id}/ingest`, { fullRescan });
}

export function fetchAdminDocuments(
  query: { q?: string; status?: string },
  signal?: AbortSignal,
): Promise<AdminDocumentData> {
  const params = new URLSearchParams();
  if (query.q) {
    params.set("q", query.q);
  }
  if (query.status) {
    params.set("status", query.status);
  }
  const suffix = params.toString() ? `?${params}` : "";
  return apiGet<AdminDocumentData>(`/api/admin/documents${suffix}`, { signal });
}

export function setDocumentEnabled(id: number, enabled: boolean): Promise<AdminJob> {
  return apiPost<AdminJob>(`/api/admin/documents/${id}/${enabled ? "enable" : "disable"}`);
}

export function fetchOptimizerPolicies(signal?: AbortSignal): Promise<OptimizerPolicyRecord[]> {
  return apiGet<OptimizerPolicyRecord[]>("/api/admin/optimizer/policies", { signal });
}

export function fetchOptimizerRuns(signal?: AbortSignal): Promise<OptimizerRun[]> {
  return apiGet<OptimizerRun[]>("/api/admin/optimizer/runs", { signal });
}

export function fetchOptimizerRun(id: string, signal?: AbortSignal): Promise<OptimizerRunView> {
  return apiGet<OptimizerRunView>(`/api/admin/optimizer/runs/${encodeURIComponent(id)}`, {
    signal,
  });
}

export function fetchOptimizerCoverage(
  evalFile: string,
  policy: string,
  signal?: AbortSignal,
): Promise<OptimizerCoverage[]> {
  const params = new URLSearchParams({ evalFile, policy });
  return apiGet<OptimizerCoverage[]>(`/api/admin/optimizer/coverage?${params}`, { signal });
}

export function startOptimizer(request: {
  product: string;
  evalFile: string;
  policy: string;
  mode: string;
  topK: number;
}): Promise<OptimizerRun> {
  return apiPost<OptimizerRun>("/api/admin/ranking/optimize", request);
}

export function applyOptimizerCandidate(
  runId: string,
  candidateId: number,
  expectedRev: number,
): Promise<OptimizerRun> {
  return apiPost<OptimizerRun>(`/api/admin/optimizer/runs/${encodeURIComponent(runId)}/apply`, {
    candidateId,
    expectedRev,
  });
}

export function discardOptimizerRun(runId: string): Promise<OptimizerRun> {
  return apiPost<OptimizerRun>(
    `/api/admin/optimizer/runs/${encodeURIComponent(runId)}/discard`,
    {},
  );
}

export function saveOptimizerPolicy(
  name: string,
  policyJson: string,
  expectedRev: number,
): Promise<OptimizerPolicyRecord> {
  return apiPost<OptimizerPolicyRecord>("/api/admin/optimizer/policies", {
    name,
    policyJson,
    expectedRev,
  });
}

export function resetOptimizerPolicy(name: string): Promise<{ deleted: boolean }> {
  return apiPost<{ deleted: boolean }>("/api/admin/optimizer/policies/reset", { name });
}

export function fetchRanking(signal?: AbortSignal): Promise<RankingView> {
  return apiGet<RankingView>("/api/admin/ranking", { signal });
}

export function saveRankingProfile(
  product: string,
  profile: RankingProfilePayload,
  expectedRev: number,
): Promise<RankingView> {
  return apiPost<RankingView>("/api/admin/ranking/profiles", {
    product,
    profileJson: JSON.stringify(profile),
    expectedRev,
  });
}

export function resetRankingProfile(product: string): Promise<RankingView> {
  return apiPost<RankingView>("/api/admin/ranking/profiles/reset", { product });
}

export function fetchSettings(signal?: AbortSignal): Promise<SettingsData> {
  return apiGet<SettingsData>("/api/admin/settings", { signal });
}

export function fetchBackups(signal?: AbortSignal): Promise<BackupEntry[]> {
  return apiGet<BackupEntry[]>("/api/admin/backups", { signal });
}

export function createBackup(): Promise<AdminJob> {
  return apiPost<AdminJob>("/api/admin/backups");
}

export function verifyBackup(name: string): Promise<{ message: string }> {
  return apiPost<{ message: string }>(`/api/admin/backups/${encodeURIComponent(name)}/verify`);
}

export function fetchImports(signal?: AbortSignal): Promise<ImportData> {
  return apiGet<ImportData>("/api/admin/import", { signal });
}

export function uploadImport(file: File): Promise<ImportBundle> {
  return apiUpload<ImportBundle>("/api/admin/import", file);
}

export function markImportPending(id: string): Promise<ImportBundle> {
  return apiPost<ImportBundle>(`/api/admin/import/${encodeURIComponent(id)}/pending`);
}

export function deleteImport(id: string): Promise<{ deleted: boolean }> {
  return apiPost<{ deleted: boolean }>(`/api/admin/import/${encodeURIComponent(id)}/delete`);
}

export function fetchEvals(signal?: AbortSignal): Promise<EvalData> {
  return apiGet<EvalData>("/api/admin/evals", { signal });
}

export function startEval(payload: {
  file: string;
  mode: string;
  topK: number;
  diagnostics: boolean;
}): Promise<AdminJob> {
  return apiPost<AdminJob>("/api/admin/evals", payload);
}

export function fetchEvalSets(signal?: AbortSignal): Promise<EvalSet[]> {
  return apiGet<EvalSet[]>("/api/admin/evals/sets", { signal });
}

export function saveEvalSet(name: string, content: string): Promise<EvalSet> {
  return apiPost<EvalSet>("/api/admin/evals/sets", { name, content });
}

export function deleteEvalSet(name: string): Promise<{ deleted: boolean }> {
  return apiPost<{ deleted: boolean }>(`/api/admin/evals/sets/${encodeURIComponent(name)}/delete`);
}

export function fetchEvalReport(name: string): Promise<EvalReport> {
  return apiGet<EvalReport>(`/api/admin/evals/${encodeURIComponent(name)}/report.json`);
}

export function fetchEvalReportText(name: string): Promise<string> {
  return apiText(`/api/admin/evals/${encodeURIComponent(name)}/report`);
}
