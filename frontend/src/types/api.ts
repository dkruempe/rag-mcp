export type RuntimeState = "READY" | "DEGRADED" | "DOWN";

export interface RuntimeStatus {
  status: RuntimeState;
  reasons: string[];
  nextStep: string;
  details: Record<string, unknown>;
}

export interface SourceSummary {
  id: number;
  kind: string;
  name: string;
  baseUri: string;
  licenseTag: string;
  enabled: boolean;
  lastSyncAt: string | null;
  documentCount: number;
  versions: string[];
}

export interface OnlineMetrics {
  queries: number;
  zeroHits: number;
  zeroHitRate: number | null;
  rowsWithVerdict: number;
  answerable: number;
  answerableRate: number | null;
  latencyP50Ms: number | null;
  latencyP95Ms: number | null;
}

export interface KbStats {
  documents: number;
  chunks: number;
  indexedChunks: number;
  derbyRev: number;
  luceneGen: number;
  indexedAt: string | null;
  retrievedAt: string | null;
  queryCount: number;
  embeddedVectors: number;
  embeddingModel: string;
  embeddingAvailable: boolean;
  sources: SourceSummary[];
  failedDocuments: number;
  unresolvedSkippedItems: number;
  coveredChunks: number;
  embeddingCoverageRatio: number;
  onlineMetrics?: OnlineMetrics;
}

export interface IngestProgress {
  status: "IDLE" | "QUEUED" | "RUNNING" | "COMPLETED" | "FAILED" | "CANCELLED";
  phase: string;
  unit: string;
  processed: number;
  total: number;
  ratePerSecond: number;
  elapsedSeconds: number;
  etaSeconds: number | null;
  message: string;
  startedAt: string | null;
  updatedAt: string | null;
  jobId: number | null;
  source: string | null;
  fullRescan: boolean;
  percent: number;
  running: boolean;
}

export interface JobRun {
  id: number | null;
  status: string;
  startedAt: string | null;
  endedAt: string | null;
  duration: string | null;
  exitCode: string | null;
}

export interface DashboardBackup {
  available: boolean;
  newest: string | null;
  ageDays: number | null;
  stale: boolean;
  bundles: number;
  problem: string | null;
}

export interface DashboardHealth {
  live: boolean;
  ready: boolean;
  status: string;
  nextStep: string;
}

export interface DashboardRetention {
  configured: boolean;
  dryRun: boolean;
  queryLogRows: number;
  queryLogCandidates: number;
  queryLogNotDue: number;
  rawFiles: number;
  rawCandidates: number;
  rawNotDue: number;
  rawProtectedFiles: number;
  rawReferencedPaths: number;
  rawReferencedMissing: number;
  blocked: boolean;
  reasons: string[];
}

export interface DashboardJob {
  id: string;
  source: string;
  type: string;
  status: string;
  createdAt: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  durationMs: number | null;
  processed: number;
  total: number;
  percent: number;
  unit: string;
  message: string | null;
  detail: string | null;
}

export interface DashboardData {
  status: RuntimeStatus;
  stats: KbStats | null;
  statsError: string | null;
  jobs: JobRun[];
  jobsError: string | null;
  progress: IngestProgress | null;
  adminEnabled: boolean;
  capturedAt: string | null;
  stale: boolean;
  backup: DashboardBackup | null;
  health: DashboardHealth | null;
  retention: DashboardRetention | null;
  failedJobs: DashboardJob[];
  runningJobs: DashboardJob[];
}

export interface StatusData {
  status: RuntimeStatus;
  stats: KbStats | null;
  statsError: string | null;
  capturedAt: string | null;
  stale: boolean;
}

export interface FilterOption {
  value: string;
  label: string;
}

export interface SearchFilterOptions {
  products: FilterOption[];
  languages: FilterOption[];
  licenseTags: FilterOption[];
}

export interface SearchHit {
  chunkId: number;
  docId: number;
  title: string;
  uri: string;
  product: string;
  productVersion: string;
  sourceKind: string;
  licenseTag: string;
  lang: string;
  headingPath: string;
  score: number;
  snippet: string;
  lineStart: number;
  lineEnd: number;
  pageFrom: number | null;
  pageTo: number | null;
  keywordRank: number | null;
  vectorRank: number | null;
  chunkKind: string;
  sectionOrdinal: number | null;
  rawScore: number | null;
  scoreBoost: number;
  sourceLineStart: number | null;
  sourceLineEnd: number | null;
  tableRank: number | null;
}

export interface SearchResult {
  query: string;
  expandedQuery: string;
  hits: SearchHit[];
  totalMatches: number;
  returned: number;
  truncated: boolean;
  offset: number;
  mode: string;
  retrievedAt: string;
  candidateMatches: number;
  confidence: number;
  answerable: boolean;
  answerabilityReason: string;
  answerabilityMethod: string;
  passageReranked: boolean;
  coverageV1: number;
  confidenceBasis: string;
  /** Stable decision: answerable | no_match | insufficient_evidence |
      query_too_generic | offset_exhausted | conflicting_evidence |
      partial_evidence. */
  answerabilityStatus: string;
  /** Product scope retrieval actually applied, including automatic scope. */
  effectiveProduct?: string | null;
  effectiveVersion?: string | null;
  /** How scope was chosen: explicit | named_product | evidence_product |
      multi_scope | unscoped | fallback_unscoped. */
  scopeStrategy?: string | null;
  scopeReason?: string | null;
  /** True when the calibrated rule fell back to term coverage. */
  calibrationDegraded?: boolean;
}

export interface SearchData {
  result: SearchResult | null;
  options: SearchFilterOptions;
  presentations: Record<string, string>;
  diagrams: Record<string, DocumentAsset[]>;
}

export interface DocumentSummary {
  id: number;
  title: string;
  uri: string;
  product: string;
  productVersion: string;
  lang: string;
  status: string;
  chunks: number;
  source: string;
}

export interface DocumentsData {
  documents: DocumentSummary[];
  total: number;
  storedTotal: number;
  page: number;
  pageSize: number;
  options: SearchFilterOptions;
  sources: SourceSummary[];
  product: string | null;
  lang: string | null;
  source: string | null;
  query: string | null;
  sort: string | null;
}

export interface DocumentRecord {
  id: number;
  sourceId: number;
  externalId: string;
  uri: string;
  title: string;
  product: string;
  productVersion: string;
  lang: string;
  mime: string;
  licenseTag: string;
  contentHash: string;
  etag: string;
  lastModified: string;
  rawPath: string;
  rev: number;
  status: string;
  fetchedAt: string | null;
  updatedAt: string | null;
}

export interface SectionRecord {
  id: number;
  docId: number;
  parentId: number | null;
  ordinal: number;
  level: number;
  headingPath: string;
  anchor: string;
  pageFrom: number | null;
  pageTo: number | null;
}

export interface ChunkRecord {
  id: number;
  docId: number;
  sectionId: number | null;
  ordinal: number;
  text: string;
  tokenCount: number;
  chunkHash: string;
  kind: string;
  lineStart: number;
  lineEnd: number;
  pageFrom: number | null;
  pageTo: number | null;
  sourceLineStart: number | null;
  sourceLineEnd: number | null;
  presentation: string | null;
}

export interface SectionDetail {
  section: SectionRecord;
  chunks: ChunkRecord[];
}

export interface DocumentAsset {
  docId: number;
  logicalPath: string;
  blobPath: string;
  mime: string;
  size: number;
  description: string | null;
}

export interface DocumentData {
  document: DocumentRecord;
  outline: SectionDetail[];
  sections: SectionDetail[];
  selectedSection: number | null;
  maxTokens: number;
  selectedChunkId: number | null;
  standaloneChunk: ChunkRecord | null;
  assets: DocumentAsset[];
  pdf: { available: boolean; pageCount: number | null };
  source: { available: boolean; lineCount: number | null };
  /** True when a requested chunk/lines focus was actually resolved. */
  focusFound?: boolean;
  /** Requested focus token, e.g. {@code chunk:123} or {@code lines:L10-L20}. */
  requestedFocus?: string | null;
}

export interface SourceData {
  document: DocumentRecord;
  totalLines: number;
  start: number;
  end: number;
  lines: string[];
  truncated: boolean;
  rawUrl: string;
}

export interface PdfData {
  available: boolean;
  pageCount: number | null;
}

export interface PdfOutlineEntry {
  level: number;
  title: string;
  page: number;
}

export interface PdfOutlineData {
  available: boolean;
  pageCount: number | null;
  entries: PdfOutlineEntry[];
}

export interface JobHistoryItem {
  id: string;
  source: "admin" | "batch";
  type: string;
  status: string;
  createdAt: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  durationMs: number | null;
  processed: number;
  total: number;
  percent: number;
  unit: string;
  message: string | null;
  detail: string | null;
  executionId: number | null;
  retryOf: string | null;
}

export interface JobHistoryData {
  items: JobHistoryItem[];
  total: number;
  limit: number;
  offset: number;
  statuses: string[];
  types: string[];
}

export interface AdminJob {
  id: string;
  type: string;
  status: "QUEUED" | "RUNNING" | "COMPLETED" | "FAILED" | "CANCELLED";
  paramsJson: string;
  message: string;
  createdBy: string;
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
  executionId: number | null;
  processed: number;
  total: number;
  unit: string;
  ratePerSecond: number;
  etaSeconds: number | null;
  detail: string | null;
  percent: number;
  running: boolean;
}

export interface AdminOverview {
  status: RuntimeStatus;
  stats: KbStats | null;
  jobs: AdminJob[];
  sources: SourceSummary[];
  capturedAt: string | null;
  stale: boolean;
}

export interface SourceRecord {
  id: number;
  kind: string;
  name: string;
  baseUri: string;
  licenseTag: string;
  configJson: string;
  enabled: boolean;
  lastSyncAt: string | null;
}

export interface SourceConfig {
  product?: string;
  version?: string;
  lang?: string;
  recursive?: boolean;
  [key: string]: unknown;
}

export interface SourceView {
  source: SourceRecord;
  config: SourceConfig;
}

export interface AdminDocumentData {
  documents: DocumentRecord[];
  sources: Record<string, string>;
}

export interface BackupEntry {
  name: string;
  modified: string;
  bytes: number;
  valid: boolean;
}

export interface ImportManifest {
  format?: string;
  createdAt?: string;
  appVersion?: string;
  schemaVersion?: number | null;
  dbProduct?: string;
  dbPath?: string;
  counts?: Record<string, number>;
  sources?: string[];
}

export interface ImportBundle {
  id: string;
  originalName: string;
  bytes: number;
  sha256: string;
  uploadedAt: string;
  uploadedBy: string;
  status: string;
  manifest: ImportManifest | null;
  message: string;
}

export interface ImportResult {
  status: string;
  id: string;
  message: string;
  appliedAt: string;
  backupPath: string;
  schemaVersion: number | null;
}

export interface ImportData {
  bundles: ImportBundle[];
  lastResult: ImportResult | null;
  pendingId: string | null;
  maxBytes: number;
  targetDatabaseLabel: string;
  targetSupportsDerbyImport: boolean;
}

export interface EvalFile {
  name: string;
  /** False for probe-only sets such as answerability-negatives.yaml. */
  runnable: boolean;
}

export interface EvalRun {
  name: string;
  generatedAt: string;
  recall: number;
  mrr: number;
  p95Ms: number;
}

export interface EvalProductCoverage {
  product: string;
  documents: number;
  questions: number;
  sets: string[];
  unscoped: boolean;
}

export interface EvalData {
  files: EvalFile[];
  runs: EvalRun[];
  products: EvalProductCoverage[];
}

export interface EvalSet {
  name: string;
  content: string;
}

export interface EvalReport {
  generatedAt?: string;
  evalFile?: string;
  topK?: number;
  mode?: string;
  totalQuestions?: number;
  validQuestions?: number;
  invalidQuestions?: number;
  recallAtK?: number;
  mrrAtK?: number;
  strictRecallAtK?: number;
  strictMrrAtK?: number;
  p50LatencyMs?: number;
  p95LatencyMs?: number;
  citationChecked?: number;
  citationResolvable?: number;
  termChecked?: number;
  termMatched?: number;
  categories?: Array<{
    category: string;
    questions: number;
    recallAtK: number;
    mrrAtK: number;
  }>;
  results?: Array<{
    id: string;
    question: string;
    category: string;
    status: string;
    rank: number | null;
    latencyMs: number;
    matchedTitle: string | null;
    matchedHeading: string | null;
    top1Title: string | null;
    citationOk: boolean | null;
    termsChecked: boolean | null;
    termsFound: boolean | null;
  }>;
  [key: string]: unknown;
}

export interface RankingAnchorRule {
  when?: string[];
  whenAny?: string[];
  unless?: string[];
  text?: string;
  term?: boolean;
  titleBoost?: number;
  headingBoost?: number;
}

export interface RankingCanonicalRule {
  when?: string[];
  whenAny?: string[];
  unless?: string[];
  append?: string;
}

export interface RankingProfilePayload {
  version?: number;
  label?: string | null;
  bm25Operator?: "AND" | "OR" | null;
  rrfBm25Weight?: number | null;
  rrfVectorWeight?: number | null;
  maxChunksPerDoc?: number | null;
  tableBranchEnabled?: boolean | null;
  tableBranchWeight?: number | null;
  tableBoost?: number | null;
  tableBoostQueryTerms?: string[] | null;
  headingTokenRerank?: boolean | null;
  headingVectorBoost?: number | null;
  mmrLambda?: number | null;
  crossEncoderEnabled?: boolean | null;
  crossEncoderTopN?: number | null;
  passageRerankEnabled?: boolean | null;
  docAuthorityBoost?: number | null;
  navigationPenalty?: number | null;
  appendixPenalty?: number | null;
  anchors?: RankingAnchorRule[] | null;
  canonicalRules?: RankingCanonicalRule[] | null;
}

export interface RankingProductView {
  product: string;
  label: string | null;
  documents: number;
  questions: number;
  sets: string[];
  fromYaml: boolean;
  fromDatabase: boolean;
  rev: number;
  updatedAt: string | null;
  updatedBy: string | null;
  override: RankingProfilePayload | null;
  effective: RankingProfilePayload;
}

export interface RankingView {
  products: RankingProductView[];
  parseErrors: string[];
  coverageError: string | null;
}

export interface OptimizerPolicyRecord {
  name: string;
  policyJson: string;
  rev: number;
  updatedAt: string | null;
  updatedBy: string | null;
  builtIn: boolean;
}

export interface OptimizerRun {
  id: string;
  product: string;
  evalFile: string;
  policyJson: string;
  baselineJson: string | null;
  baselineRankingRev: number;
  baselineProfileJson: string | null;
  yamlProfileHash: string | null;
  status: string;
  jobId: string | null;
  corpusFingerprint: string | null;
  createdBy: string;
  createdAt: string;
  startedAt: string | null;
  finishedAt: string | null;
  recommendationCandidateId: number | null;
  appliedCandidateId: number | null;
  appliedAt: string | null;
  appliedBy: string | null;
  appliedRev: number | null;
  appliedFingerprint: string | null;
  discardedAt: string | null;
  rev: number;
}

export interface OptimizerCandidate {
  id: number;
  runId: string;
  seq: number;
  stage: string;
  profileJson: string;
  metricsJson: string | null;
  feasible: boolean;
  score: number;
  note: string | null;
  capturedAt: string;
}

export interface OptimizerCoverage {
  product: string;
  total: number;
  tune: number;
  validate: number;
  eligible: boolean;
  exploratory: boolean;
  reason: string | null;
}

export interface OptimizerRunView {
  run: OptimizerRun;
  candidates: OptimizerCandidate[];
  coverage: OptimizerCoverage | null;
  exploratory: boolean;
  failureMessage: string | null;
}

export interface OptimizerCandidateMetrics {
  recallAtK?: number;
  mrrAtK?: number;
  strictMrrAtK?: number;
  p50LatencyMs?: number;
  p95LatencyMs?: number;
  totalQuestions?: number;
  validQuestions?: number;
}

export interface SettingsData {
  dbUrl: string;
  indexPath: string;
  embeddingModel: string;
  adminEnabled: boolean;
  mcpPath: string;
  mcpTransport: string;
  version: string;
  rerankEnabled: boolean;
  rerankProducts: string[];
  rrfBm25Weight: number;
  rrfVectorWeight: number;
  tableBoost: number;
  tableBoostProducts: string[];
  tableBranchEnabled: boolean;
}

export interface SessionData {
  authenticated: boolean;
  user: string | null;
  roles: string[];
  adminEnabled: boolean;
}

export interface CsrfData {
  token: string;
  headerName: string;
  parameterName: string;
}
