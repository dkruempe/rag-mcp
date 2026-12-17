# 20 — Architecture & reliability audit

Read-only audit of `/home/dominik/rag-mcp` at branch `release-v0.3.0` with the
uncommitted phase-1/2 working tree (commit `aea408e`). No files changed, no tests run.

## Verdict

Phase-1/2 changes stay inside the single-JVM, single-`KB_HOME`, Derby + Lucene +
optional ONNX architecture and remain additive at the API level. The main risks are
**lifecycle/concurrency around Lucene rebuild and process shutdown, duplicated
mutation guards, cache invalidation races, semantic-scope heuristics that can silently
mis-scope, and duplicated backup/validation logic**.

## Findings

| ID | Severity | Area | Location |
|---|---|---|---|
| AR-01 | High | Lucene rebuild/close races live searches; failed open can leave index closed | `LuceneSearchIndex.java:252-285,1584-1677,1781-1852,1881-1883` |
| AR-02 | High | Empty/lost Lucene index never rebuilt when `index_state` watermark matches Derby | `IndexMaintenanceService.java:65-110` |
| AR-03 | High | `stdio` mode has no termination path; latch never released | `ModeRunner.java:75,151-155` |
| AR-04 | High | MCP `kb_ingest` and admin jobs use separate locks; concurrent rebuild/backup/status possible | `AdminIngestService.java:94-118`, `AdminJobService.java:168-200`, `IngestScheduler.java:121-127` |
| AR-05 | High | Multi-product head promotion breaks offset paging and inflates `total_matches` | `LuceneSearchIndex.java:730-736,768-854` |
| AR-06 | High | Result cache race stores old-ranking outcome under new ranking revision | `SearchService.java:488-491,635-638` |
| AR-07 | Mid | Custom `kb.mcp.path` disables concurrency backpressure and breaks discovery/routing | `McpConcurrencyFilter.java:38-45`, `McpDiscoveryController.java:49-54` |
| AR-08 | Mid | MCP numeric validation accepts fractions, whitespace, overflow silently | `KbToolCatalog.java:323-328,686-691,2751-2786` |
| AR-09 | Mid | Broad phase-2 product signals can silently auto-scope to wrong product or refuse named scope | `ProductScope.java:53-91,101-120` |
| AR-10 | Mid | Backup target/verification disagree across admin, CLI, doctor, retention | `AdminJobService.java:403-407`, `AdminBackupService.java:25-26,64-70`, `BackupService.java:48-50`, `ConfigDiagnostics.java:66` |
| AR-11 | Mid | `QueryExpander` cache reload failure aborts every search when TTL expires | `QueryExpander.java:596-623`, `SearchService.java:671-683` |
| AR-12 | Mid | MCP tool wrapper rethrows unexpected exceptions instead of error envelope | `KbToolCatalog.java:197-221,359-363,451-459` |
| AR-13 | Mid | `doctor` reports false H2 and OAuth findings | `ConfigDiagnostics.java:107-140,201-211` |
| AR-14 | Low | Experimental defaults contradict comments; `multi-product-scope-weight` dead config | `KbProperties.java:694-717,732-740,1331-1337` |
| AR-15 | Low | Pre-Spring DB URL resolution diverges from Spring binding | `KbRuntime.java:111-115`, `application.yml:20` |
| AR-16 | Low | Explicit product normalized for decisions but not returned/stored canonically | `SearchService.java:796-801`, `SearchRequest.java:44-79` |

### Details and minimal fixes

- **AR-01** `search()`/`productTermStats()` acquire a searcher without synchronizing with
  `rebuild()`/`close()` and release via the mutable `searcherManager` field. Guard
  acquire/use/release with a read/write lock (read in search/stats, write in
  rebuild/close/swap), keep old directory until new open succeeds, and null-guard
  lifecycle fields. Test concurrent search during rebuild plus injected open failure.
- **AR-02** Catch-up only uses `findChangedSince(derbyRev)`; an empty/lost Lucene index
  with matching `index_state.derbyRev` is never repaired. Compare Lucene
  `stats().chunkCount()` with Derby active chunks at catch-up/startup and force a
  rebuild on mismatch; persist `index_state` only after a successful open/commit.
  Test seeded Derby + empty Lucene directory.
- **AR-03** `stopLatch` is never counted down in `stdio`; closed stdin keeps JVM and
  lock alive. Wire stdin EOF / transport close to latch release and Spring shutdown.
  Test handshake + close stdin + process exits and lock can be reacquired.
- **AR-04** Three independent mutation guards (`AdminJobService`, `AdminIngestService`,
  `IngestScheduler`) allow overlapping backup/rebuild/ingest. Introduce one shared
  exclusive-job coordinator and structured conflict responses. Test concurrent launch
  rejection.
- **AR-05** `ensureMultiProductHead` works on the requested page window; page 2 can
  duplicate a promoted chunk and drop another; `total_matches` is inflated. Apply
  promotion to the stable full reachable list before slicing, remove duplicate later
  occurrence, keep `total_matches` from reachable count. Test page concatenation.
- **AR-06** Cache stores with fresh `rankingRevision` instead of the captured lookup
  revision; `clear()` nulls generation allowing stale re-seed. Store only if captured
  revision/generation still match; keep generation monotonic. Test profile change
  during in-flight search and concurrent clear/put.
- **AR-07** `McpConcurrencyFilter.shouldNotFilter()` hardcodes `/mcp`;
  discovery/resource and SPA fallback also assume `/mcp`. Use configured path
  everywhere; test custom path backpressure, discovery resource, SPA routing.
- **AR-08** `malformedInteger` accepts any `Number` and untrimmed numeric strings but
  conversion truncates/defaults. Validate exact integral values (string trims before
  parse, rejects fractions/overflow/whitespace) and return `invalid_argument`. Extend
  contract tests.
- **AR-09** Broad phase-2 signals (`CALL/MOVE/SEARCH/STRING/...`, `execution plan`,
  Docker volume phrases) can mis-scope. Qualify generic signals, require context,
  test adversarial queries (e.g. “Db2 execution plan”, uppercase ordinary words).
- **AR-10** Admin backup ignores `kb.backup-root`/`kb.backup-dir`; `AdminBackupService`
  hardcodes `home/backup` and treats payload-only directories complete without
  manifest. One resolver + `BackupBundle.verify` delegation; test configured root and
  missing manifest.
- **AR-11** Reload exception escapes `aliases()` on TTL expiry. Keep previous cache list
  on reload failure and log warning; test repository failure after initial load.
- **AR-12** `timed()` rethrows unexpected runtime exceptions. Catch in wrapper and
  return structured `internal_error` envelope without leaking internals; test mock
  handler throwing.
- **AR-13** `inspectDatabase` flags any `home/derby` directory created by
  `KbRuntime.prepare`; `inspectMcp` ignores OAuth-only configuration. Check actual
  Derby payload and OAuth settings; add `ConfigDiagnosticsTest` cases.
- **AR-14** Update comments/docs to measured defaults and remove/wire dead
  `multiProductScopeWeight`; align `SCOPE_MULTI_SCOPE` docs.
- **AR-15** Resolve pre-Spring DB URL consistently (derive default from resolved
  `kb.home`, honor additional config or require explicit flag); test H2 additional YAML.
- **AR-16** Canonicalize `product` (trim/lowercase/blank) for explicit results/cache/log;
  test `" DB2 "`.

## Overgrown / duplicated component debt

- `KbToolCatalog.java` (~2,793 lines) mixes schemas, arg parsing, formatting, search
  orchestration, document views, errors. Split into focused collaborators only if
  justified; keep behavior tests.
- `LuceneSearchIndex.java` (~1,962 lines) mixes search/rerank/rebuild/state; lifecycle
  lock fix should centralize ownership.
- Three mutation paths and three backup implementations duplicate policy.
- `AdminJobService.runEval` mutates shared `KbProperties.Eval` while a job runs; prefer
  immutable `EvalRunConfig`.
- `EvalRunner` capture calls `searchService.productEvidence(question, null)` separately
  from the request; reuse request tokens or record override-aware evidence.

## Checked without new blocking findings

- `SearchResult`/`QueryPlanner.Plan` compatibility constructors keep old callers compiling.
- `AnswerabilityGate` product-mismatch offset fix works as intended.
- `McpTokenFilter` hashes/constant-time compares; exposure guard matches OAuth check
  except doctor diagnostic AR-13.
