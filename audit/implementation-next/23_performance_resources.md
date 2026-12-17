# 23 — Performance & resource engineering audit

Read-only static audit of the current tree. No builds, load runs, index rebuilds or
file changes were performed.

## Context

Prior findings (`audit/next-stage/04_performance_scalability.md`) partly resolved:
`/live` vs `/ready`, MCP backpressure, graceful-shutdown timeout, retention service,
result cache, chunked MMR, fp16 heading vectors, `--kb.mode=load-test`. Remaining
findings focus on expensive/misconfigured/unmeasured/untested paths.

## P0 findings

### PR-01 — MCP concurrency semaphore gives 40 active permits; ONNX embedding unbounded

- `McpConcurrencyFilter.java:29-31` uses one semaphore of `max-in-flight + queue-capacity`
  = 40 permits, so all 40 may execute simultaneously instead of 8 active + 32 queued.
- `OnnxEmbeddingModel.java:154-170` allows parallel `session.run` under a read lock with
  no inference semaphore; only rerank is synchronized (`OnnxCrossEncoderModel.java:116`).
  40 concurrent cold queries can oversubscribe ONNX threads and native memory.
- **Minimal fix:** separate active permits from waiting/queue capacity or classify tools;
  add global inference semaphore around embedding; set ONNX `allow_spinning=0` for
  embedding session parity with rerank. Test active limit/429 behavior and measure p95/RSS
  at 1/4/8/40 clients.

### PR-02 — `/ready` and `/actuator/health` run expensive status scan on every probe

- `HealthEndpoints.java:40-52` and `KbHealthIndicator.java:20-32` call
  `RuntimeStatusService.status(false)` every request with no cache. That runs multiple
  Derby counts, loads every document `id,content_hash` and hashes via
  `corpusFingerprint()`, and an `EXISTS` coverage query over chunks × embeddings
  (`RuntimeStatusService.java:120-206`, `JdbcDocumentRepository.java:730-741`,
  `JdbcEmbeddingRepository.java:96-115`). `KbReadCache` caches only MCP tools.
- **Minimal fix:** route `/ready` and health indicator through a short-TTL/
  stale-while-revalidate status cache; move corpus fingerprint/embedding coverage out of
  readiness fast path or cache full status; test warm probes don't repeat scans within
  TTL; measure `/ready` p95 under load (target ≤100–500 ms).

### PR-03 — `/api/dashboard` recomputes backup/retention scans on every poll

- `DashboardPageController.java:118-131,159-190` calls `BackupStatus.inspect()` and
  `RetentionService.plan()` per request, uncached. `RetentionService.java:121-155,231-275`
  walks entire `raw/` tree (up to 2M files in a list); `BackupStatus.java:60-88` parses
  every backup manifest. Frontend polls dashboard repeatedly.
- **Minimal fix:** cache backup status and retention plan (30–60 s TTL); test warm
  requests avoid raw walk/manifest parsing; stream retention scans rather than
  materializing all paths.

### PR-04 — `query_log` grows without bound; no index on `ts`

- `SearchService.java:355-367` does synchronous `INSERT INTO query_log` before returning.
- Schema v11 `db/schema.sql:108-139` has no index on `ts`; retention `COUNT`/`DELETE`
  and status queries scan the table; default retention is dry-run.
- `StatsService.java:151-205` scans `query_log` with multiple aggregates and two 20k-row
  latency queries per stats refresh.
- **Minimal fix:** schema migration adding index on `query_log(ts)` (append-only
  `MigrationStep`, bump schema version), batch retention delete, avoid duplicate counts,
  measure log-write contribution independently; add migration idempotence tests.

## P1 findings

- **PR-05 — Document reads repeat full-document loads.** `DocumentService.java:103-152,403-413`
  `readForTool` calls `findById` then `read` repeats `findById`, `sections.findByDocId`,
  `chunks.findByDocId` (full CLOB text), then `KbToolCatalog.sectionContext` repeats both
  queries (`KbToolCatalog.java:770-790`). Use focused chunk/window queries and pass loaded
  sections/chunks; add query-count tests.
- **PR-06 — Backup/export/retention multiple full passes.** `BackupService.java:77-95,108-121`
  copies `raw/`, then walks to count, hashes Derby files, walks `raw/` again for digest;
  `SnapshotService.java:73-110,129-149,152-170` chains backup + zip + rehash + counts;
  `RetentionService.java:162-190` re-runs `plan()` and scans again. Compute digest/count
  in copy pass, stream to zip, add timing/progress metrics, tests for equivalence.
- **PR-07 — MCP payload budgets not enforced/tested at realistic sizes.**
  `KbToolCatalogContractTest.java:63,1799-1816` uses mocked 58×8 = 464-char snippets;
  `kb_search` `top_k=20`, `max_snippet_tokens=1000` can emit ~80 KB; `kb_get_document`
  `hard_budget` is `max_tokens*4` chars on text block only, `section_overview` unbounded
  (`KbToolCatalog.java:799-821,2407-2417,2453-2468`). Add serialized-byte budget/cap,
  trim/metadata, tests with realistic snippets/max args/`format=both`/`profile=full`/
  clusters/sub-questions/section overview.
- **PR-08 — Search hot path redundant work.** `AnswerabilityGate.java:81-149` computes
  all variants even strict; cache hits re-run gate and query-log write
  (`SearchService.java`); hybrid loads up to ~110 stored docs twice; `ranks()` re-reads
  stored docs; heading vector copies/allocates per IBM candidate; regex compiled per
  search (`LuceneSearchIndex.java:463-509,614-638,710-732,944-977,1037-1094`);
  `MmrDiversifier.java:155-171` tokenizes even `lambda=1`; `SnippetExtractor.java:47-55`
  constructs highlighter per search. Avoid unnecessary variants/tokenization, cache
  stored docs per request, hoist patterns, add sub-stage timings; ranking-equivalence
  tests.
- **PR-09 — Result cache/coalescing issues.** `SearchService.java:474-525,536-554`
  cache bounded by entry count not bytes; disabling cache disables coalescing; coalesced
  waiters block `join()` without timeout/cancellation; `SearchResultCache.java:49-64`.
  Keep coalescing when cache off, add deadline/cancellation, byte budget or strip
  diagnostics; tests.
- **PR-10 — Load-test tooling inaccurate.** `LoadTestRunner.java:42-58,165-178`
  pre-embeds even for keyword mode (polluting embedding time/cache), calls
  `searchService.search()` with default logging (writes `query_log`/metrics for warmup
  and measured calls); default 8 queries × 40 searches mostly measures cache hits; no
  cache/coalescing counters or memory/stage split. Only pre-embed for vector modes, use
  `recordQuery=false, recordMetrics=false`, report cache settings/counters/errors/stages,
  document budgets; test keyword mode never calls embedding and no query-log write.
- **PR-11 — Ingest/rebuild round trips.** `EmbeddingService.java:305-363,410-465` does
  one Derby `find` per chunk hash and one `save` per missing vector inside loops;
  `OnnxEmbeddingModel.java:223-251,272-307` `pool()` element-by-element; embedding
  session lacks `allow_spinning=0`; `kb.ingest.max-parallel-fetches` and
  `kb.index.refresh-interval-ms` are unused (`application.yml:24-27,302-306`,
  `KbProperties.java:414,1479`). Batch `findAll`/upsert, hoist bulk FloatBuffer copy,
  sort/pack batches; tests/benchmark.
- **PR-12 — Startup/shutdown/memory defaults.** `EmbeddingWarmup.java:50-74` runs both
  ONNX self-tests synchronously in `@PostConstruct` (~7–8 s); `IndexCatchUpRunner.java:38-53`
  is an `ApplicationRunner` so servlet can accept `/live` before catch-up;
  `KbRuntime.java:58-62` + Derby page cache 32,768×16 KB (~512 MB off-heap), Lucene
  RAM buffer 256 MB, ONNX native memory, 2–3 GB heap defaults. `application.yml:572-575`
  graceful timeout 20 s vs `OnnxEmbeddingModel.close()` lock wait and non-interruptible
  admin jobs (`AdminJobService.java:155-162`), Docker grace 30 s. Measure/phase startup,
  expose memory metrics, add shutdown timing tests.

## P2 findings

- **PR-13 — ANN self-recall probe expensive.** `LuceneSearchIndex.java:1292-1382` runs up
  to 200 KNN queries at `vectorTopK` (default 50) per probe; `kb_health`/doctor pay it;
  `/actuator/health` uses `status(false)` and does not run ANN despite stale
  `docs/OPERATIONS.md:140-147`.
- **PR-14 — `StatusSnapshotService` writes rows every ~10 s TTL** with dashboard
  polling (`StatusSnapshotService.java:118-137,173-199`,
  `MetricSnapshotService.java:35-50`); prune-delete churn. Consider longer min interval
  or only persist on change.

## Missing measurements / observability gaps

- No RSS/heap/native/ONNX arena metrics in `kb_stats`/`kb_health`/`doctor`; no GC/soak.
- No startup phase timing beyond self-test logs; no assertion `/live`/`/ready` reflect
  catch-up state.
- No shutdown timing/grace test under MCP fan-out/ONNX inference.
- No Lucene sub-stage timing (BM25 vs KNN vs heading decode/rerank vs MMR vs snippet).
- No cache hit/miss/coalescing ratios in stats/load-test; cache size entry-count only.
- No MCP payload byte/token percentiles.
- No backup/export/retention duration/I/O metrics; no retention query-log scan measure.
- Micrometer timers exist but only actuator health exposed; no Prometheus surface.
- Docs drift: `/actuator/health` does not run ANN self-recall; `max-parallel-fetches`
  dead; `refresh-interval-ms` unused; `OnnxEmbeddingModel` Javadoc says e5-small while
  default is multilingual-e5-base.

## Existing related tests

`KbToolCatalogContractTest` (short mocked snippet, default payload budgets),
`SearchServiceTest` (cache LRU/generation, coalescing happy path),
`SearchResultCacheTest` (functional only), `HealthEndpointsTest`/`KbHealthIndicatorTest`
(mocked status, no cache assertion), `RetentionServiceTest` (dry-run/apply mocks, no
performance), `LoadTestReportTest` (percentiles only), `DocumentServiceTest`
(functional only), no shutdown/startup/backup streaming/perf CI gate.
