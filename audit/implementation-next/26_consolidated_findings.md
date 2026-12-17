# 26 — Consolidated findings register (reliability, trust & production readiness)

Date: 2026-12-16. Branch `release-v0.3.0` at `aea408e` plus uncommitted phase-1/2
changes. Authoritative workstream reports: `20`–`25`.

Legend for **Disposition**: **Wave N** = implemented/verified in this phase's wave N;
**Disclosed** = documented/guarded but not fully fixed in this phase; **Backlog** =
prioritized for the next phase with no unsafe partial change.

## P0 / Blocker-class (trust and data-integrity)

| ID | Sev | Component | Finding | Evidence | Disposition |
|---|---|---|---|---|---|
| QA-01 | P0 | Eval fixtures / holdout | "Frozen holdout" is a subset of dev sets (all 240 IDs in 20 dev files); claims of independence invalid | `scripts/build-holdout.py:30-56`; `24_independent_qa.md`; verified 265 overlapping entries | Disclosed + guard/report; claims corrected; new distinct holdout backlog |
| QA-02 | P0 | Eval reporting | R@1/R@5 and scope-FP metrics not in EvalReport, only manual prose; null-gold denominator undefined; stale 12/14 numbers | `RetrievalMetrics.java:14-29`, `EvalReport.java:13-36`, `19_next_phase_assessment.md` | Wave 3 |
| ET-01 | P0 | Answerability | Verdict can depend on caller `top_k` (gate reads 10, retrieval returns top_k); audit uses `auto`/5 vs `hybrid`/10 | `AnswerabilityGate.java:114-139,219-232`, `EvalRunner.java:719-721,762-765` | Wave 2 |
| ET-02 | P0 | Multi-product evidence | `partial_evidence` can carry `answerable=true`; `covered` counts hits not answerable evidence; missing primary hidden | `MultiProductEvidence.java:80-114`, `KbToolCatalog.java:461-488` | Wave 2 |
| ET-03 | P0 | Evidence conflicts | Conflicts never affect answerability, opt-in only, snippet/substring extraction | `EvidenceClusters.java:285-294`, `KbToolCatalog.java:355,427-428` | Wave 2 |
| ET-04 | P0 | Answerability audit | Unpaired request contracts, hardcoded 300, misleading support keys, OOF model not shipped model | `AnswerabilityAudit.java:131-137`, `EvalRunner.java:719-796` | Wave 2/3 |
| ET-05 | P0 | Probes | No ambiguous/insufficient-evidence probes, only 3 wrong-product; verification opt-in | `answerability-negatives.yaml`, `AnswerabilityProbeVerificationTest.java` | Backlog (stratified probes + CI verification) |
| AR-01 | High | Lucene lifecycle | Rebuild/close race live searches; failed open can leave index closed | `LuceneSearchIndex.java:252-285,1781-1852` | Wave 1 |
| AR-02 | High | Index maintenance | Empty/lost Lucene index not repaired when watermark matches Derby | `IndexMaintenanceService.java:65-110` | Wave 1 |
| AR-03 | High | stdio lifecycle | stdio never terminates on stdin EOF; lock held forever | `ModeRunner.java:75,151-155`, `McpStdioConfiguration.java` | Wave 1 |
| AR-04 | High | Mutation guards | MCP ingest and admin jobs use separate locks; concurrent rebuild/backup possible | `AdminIngestService.java:94-118`, `AdminJobService.java:168-200` | Wave 1 |
| AR-05 | High | Multi-product paging | Head promotion breaks offset paging, duplicates/drops hits, inflates total_matches | `LuceneSearchIndex.java:730-854` | Wave 1 |
| AR-06 | High | Result cache | Old-ranking outcome stored under new ranking revision after event | `SearchService.java:488-491,635-638` | Wave 1 |
| PR-01 | P0 | MCP/ONNX concurrency | Single 40-permit semaphore means 40 active; embedding ONNX calls unbounded/no spin setting | `McpConcurrencyFilter.java:29-31`, `OnnxEmbeddingModel.java:154-170` | Wave 1 (semaphore split) / Wave 4 (ONNX guard) |
| PR-02 | P0 | Readiness | `/ready` and actuator health run expensive uncached Derby/corpus/hash/coverage scans per probe | `HealthEndpoints.java:40-52`, `RuntimeStatusService.java:120-206` | Wave 4 |
| PR-03 | P0 | Dashboard | `/api/dashboard` rescans backups/raw tree/retention plan per poll | `DashboardPageController.java:118-190`, `RetentionService.java:121-275` | Wave 4 |
| PR-04 | P0 | Query log | Synchronous unbounded query_log with no `ts` index; repeated scans | `SearchService.java:355-367`, `db/schema.sql:108-139` | Wave 4 (index/retention measure) |

## High / P1

| ID | Sev | Component | Finding | Evidence | Disposition |
|---|---|---|---|---|---|
| QA-03 | P1 | Eval gate | Gate ignores content fingerprint, fixture SHA, topK/mode/ignoreProduct; build metadata mixed into corpus identity | `EvalRunner.java:598-619`, `scripts/eval-gate.sh:100-130` | Wave 3 |
| QA-04 | P1 | Fixture guards | Nested holdout ignored by parity script, no test copy; `check-holdout.sh` not in CI; raw YAML parse; hlasm gap | `scripts/check-eval-fixtures.sh:27-44`, `.github/workflows/ci.yml:32-36` | Wave 3 |
| QA-05 | P1 | Eval provenance | Report lacks split/seed/filter/config hash | `EvalReport.java:13-36`, `EvalRunner.java:173-192` | Wave 3 |
| ET-06 | P1 | Answerability | German double-check prefers confidence over answerable-first for v1/mixed/v2 | `AnswerabilityGate.java:88-137,247-259` | Wave 2 |
| ET-07 | P1 | Answerability | Product mismatch checks only top-1, null top product disables mismatch | `AnswerabilityGate.java:186-198` | Wave 2 |
| ET-08 | P1 | Coverage | Compound identifiers double-count; union-of-5 coverage; strict confidence basis differs from docs | `Answerability.java:279-303,781-801`, `docs/SEARCH.md:236-243` | Wave 2 (docs/basis reconciliation; scoring experiment backlog) |
| ET-09 | P1 | Strict entity window | Strict entity check uses wider basis than coverage; basis undocumented | `AnswerabilityGate.java:108-123,218-228` | Wave 2 |
| ET-10 | P1 | Calibrated model | Silent fallback to v1; no model hash/corpus fingerprint/degraded indication | `AnswerabilityModel.java:24-25,121-143`, `AnswerabilityGate.java:155-168` | Wave 2 |
| AR-07 | Mid | MCP custom path | `shouldNotFilter` hardcodes `/mcp`; discovery/SPA fallback ignore configured path | `McpConcurrencyFilter.java:38-45`, `McpDiscoveryController.java:49-54` | Wave 1 |
| AR-08 | Mid | MCP validation | Fractional/whitespace/overflow numeric args accepted then truncated/defaulted | `KbToolCatalog.java:323-328,2751-2786` | Wave 1 |
| AR-09 | Mid | Product scope | Broad phase-2 signals (`CALL`/`MOVE`/`execution plan` etc.) can mis-scope | `ProductScope.java:53-91` | Wave 1 (qualify/test; preserve baseline metrics) |
| AR-10 | Mid | Backup | Admin backup ignores configured root; verifier accepts payload-only dirs, partial legacy | `AdminBackupService.java:25-26,64-70`, `AdminJobService.java:403-407` | Wave 1 |
| AR-11 | Mid | Query expander | TTL reload DB failure aborts all searches | `QueryExpander.java:596-623` | Wave 1 |
| AR-12 | Mid | MCP errors | Unexpected runtime exception escapes instead of structured envelope | `KbToolCatalog.java:197-221` | Wave 1 |
| AR-13 | Mid | Doctor | False H2 finding from empty `derby` dir; false OAuth exposure error | `ConfigDiagnostics.java:107-140,201-211` | Wave 1 |
| AR-14 | Low | Config docs | Comments contradict measured defaults; dead `multi-product-scope-weight` | `KbProperties.java:694-717,1331-1337` | Wave 1 |
| AR-15 | Low | Pre-Spring DB URL | `apply-import` guard can see different DB URL than Spring | `KbRuntime.java:111-115` | Wave 1 |
| AR-16 | Low | Product normalization | Explicit product returned/stored not trimmed/lowercased | `SearchService.java:796-801` | Wave 1 |
| PR-05 | P1 | Document reads | Focus reads load full document 2–3×; duplicate section/chunk queries | `DocumentService.java:103-152,403-413`, `KbToolCatalog.java:770-790` | Wave 4 |
| PR-06 | P1 | Backup/export | Multiple full raw-tree walks and rehashes; no timing/progress | `BackupService.java:77-121`, `SnapshotService.java:73-170` | Wave 4 (measure/single-pass where low-risk) |
| PR-07 | P1 | MCP payload budgets | Contract test uses tiny snippets; no byte cap; section overview unbounded; `format=both` doubles | `KbToolCatalogContractTest.java:63,1799-1816`, `KbToolCatalog.java:799-821,2407-2468` | Wave 4 |
| PR-08 | P1 | Search hot path | Unused answerability variants, duplicate stored-doc loads/ranks, per-search regex, MMR tokenization at lambda=1 | `AnswerabilityGate.java:81-149`, `LuceneSearchIndex.java:710-1094`, `MmrDiversifier.java:155-171` | Wave 4 |
| PR-09 | P1 | Cache/coalescing | Cache entry-count bound only; coalescing off with cache; waiters no timeout | `SearchService.java:474-554` | Wave 4 (coalescing/timeout) |
| PR-10 | P1 | Load-test | Pre-embeds in keyword mode; writes query_log/metrics; mostly cache hits; no cache/stage counters | `LoadTestRunner.java:42-58,165-178` | Wave 4 |
| PR-11 | P1 | Ingest/rebuild | Per-chunk Derby find/save loops; element-wise pooling; dead fetch/refresh settings | `EmbeddingService.java:305-465`, `application.yml:24-27,302-306` | Backlog (batch cache optimization) |
| PR-12 | P1 | Startup/shutdown/memory | Blocking ONNX warmup; catch-up after servlet accepts; 20s grace vs native waits; no RSS/startup/shutdown metrics | `EmbeddingWarmup.java:50-74`, `application.yml:572-575` | Backlog + metrics |
| RQ-01 | P1 | German retrieval | 2 false CLEAR PG scopes (`properties`, `flatfile`) from body-only generic evidence | `ProductEvidence`, `SearchService.resolveScope`; 21 §"False scope" | Backlog (contextual evidence experiment) |
| RQ-02 | P1 | German retrieval | Product-scoped aliases unavailable to unscoped retrieval (`port`, `testing`, `sortheap`) | `QueryExpander.java:215-223,427-459` | Backlog (append-only ambiguity-controlled experiment) |
| RQ-03 | P1 | COBOL ranking | Statement boost over-prefers Language Reference; fires on glossary tokens | `LuceneQueryFactory.java:821-846` | Backlog (intent-aware experiment) |
| RQ-04 | P1 | PostgreSQL | Shared SQLSTATE/PG anchors gated unscoped; table branch excludes "How do I…" | `LuceneQueryFactory.java:169-405`, `TableIntent.java:51-56` | Backlog |
| RQ-05 | P1 | IBM unscoped | 6 generic shared SQL, 6 COBOL paraphrases, 1 `vsam` scope; section misses | `21_retrieval_quality.md` | Backlog (contextual evidence) |
| RQ-06 | P1 | Cross-product | All hits but MRR 0.443; head promotion does not rebalance present products | `LuceneSearchIndex.java:768-855`, `QueryPlanner.subQuestions` | Backlog (head rebalance experiment) |
| RQ-07 | P1 | Spring taxonomy | `batch-startup` named spring-batch targets spring-boot chapter; wrong-product filter hides gold | `ProductScope.java:46`, `SearchService.java:230-257` | Backlog (ownership/fallback) |

## Medium / P2

| ID | Sev | Component | Finding | Evidence | Disposition |
|---|---|---|---|---|---|
| QA-06 | P2 | Eval input | Blank `must_contain_terms`/null snippet can NPE | `EvalQuestion.java:94`, `HitMatcher.java:216-227` | Wave 3 |
| QA-07 | P2 | Eval capture | Capture recomputes evidence without override; untested | `EvalRunner.java:308-313` | Wave 3 |
| QA-08 | P2 | Reports/docs | Holdout prior numbers lack artifacts; 12/14 stale; docs miss content SHA contract | `12_metrics_comparison.md`, `14_final_assessment.md` | Wave 3 |
| ET-11 | P2 | Follow-ups | Dedup key before action-aware merge; verify classified narrow; cap silent | `FollowUps.java:45-64,73-127,171-179` | Wave 2 |
| ET-12 | P2 | Evidence clusters | Leaf-heading generic false conflicts; snippet-only claims; unit normalization gaps | `EvidenceClusters.java:167-378` | Wave 2 |
| PR-13 | P2 | ANN probe | Up to 200 KNN queries per probe; docs claim actuator runs it | `LuceneSearchIndex.java:1292-1382`, `docs/OPERATIONS.md:140-147` | Wave 4 docs + backlog |
| PR-14 | P2 | Snapshot churn | Metric snapshot rows every ~10s TTL under polling | `StatusSnapshotService.java:118-199` | Backlog |
| UX-01 | P1 | Answerability UI | `no_match` + `low_coverage` renders contradictory banner | `AnswerabilityGate.java:289-292`, `SearchPage.tsx:449-467` | Wave 5 |
| UX-02 | P1 | Partial evidence UI | `partial_evidence` has no web rendering; aggregate MCP-only | `types/api.ts:212-214`, `SearchPage.tsx:24-37,446-456` | Wave 5 |
| UX-03 | P1 | Admin polling | Transient error clears data and stops polling | `useApi.ts:44-54`, `AdminJobsPage.tsx:209-226` | Wave 5 |
| UX-04 | P1 | Job history | Type filter omits job types; `started` not treated running | `JobHistoryService.java:55-57,121-124`, `AdminJobTypes.java` | Wave 5 |
| UX-05 | P1 | Job pagination | Page-local filter hides pagination on empty page | `AdminJobsPage.tsx:36-43,130-197` | Wave 5 |
| UX-06 | P1 | Citations | Missing focus silent; documented `#L` hash links don't work | `DocumentPage.tsx:43-53`, `DocumentApiController.java:78-100`, `docs/USAGE.md:325-326` | Wave 5 |
| UX-07 | P2 | Transparency | Confidence basis always term coverage; scopeReason hidden; deep fallback label; expanded query mislabeled | `SearchPage.tsx:460-501` | Wave 5 |
| UX-08 | P2 | Accessibility | Live announcement omits scope; duplicate error announcement | `SearchPage.tsx:166-182`, `StateDisplay.tsx:47` | Wave 5 |
| UX-09 | P2 | Document nav | Citation focus/context/reduced motion missing; PDF/source context dropped; bookmarks loading; back link always search | `DocumentPage.tsx:47-50,131-153,191-196` | Wave 5 |
| UX-10 | P2 | Dashboard/Admin | Stale explanation hover-only; degraded reasons missing on dashboard | `DashboardPage.tsx:99-117`, `AdminOverviewPage.tsx:61-68` | Wave 5 |
| UX-11 | P2 | API client | Unguarded JSON parse; error envelope ignored; 401/403/409 generic | `api/client.ts:78-80,143-152` | Wave 5 |
| UX-12 | P2 | Help/USAGE | Negative answerability misdefined; auto-scope/partial absent; schema/usage stale | `HelpPage.tsx:68-95`, `docs/USAGE.md:81-87,343-344` | Wave 5 |
| UX-13 | P3 | Polish | ARIA roles on job monitor/filter; job links; status tones/announcements; figure alt; dashboard stale | `AdminJobsPage.tsx:84`, `JobMonitor.tsx:11-12`, `StatusPage.tsx`, `DocumentPage.tsx:321-345` | Wave 5 (selected low-risk) |


## Answerability (strict gate)

| Metric | Value | Notes |
|---|---|---|
| Active rule | `kb.search.answerability-rule=strict` (default since 2026-11-05) | |
| FPR (false positive rate) | **1.65 %** (CI 0.71–3.80 %) | 5 false positives: off-en-63, off-en-64, off-en-73, off-en-85, nm-zos-09 |
| TPR@hit10 (true positive rate) | **92.47 %** (CI 87.01–95.74 %) | 135/146 positives with hit@10 |
| TPR all | **88.9 %** (144/162 valid positives answerable) | |
| negatives rejected | 298/303 | |
| answerability gate status | **GRÜN** (FPR ≤ 10 %, TPR ≥ 90 %) | `scripts/answerability-gate.sh` |

The strict gate builds on `mixed` and additionally checks the **technical entity** that the question names against the evidence. Detected are dotted keys/paths, underscore identifiers, assignment phrases, command phrases, product/proper names (e.g. `Helidon`, not for German questions), codes and qualified numbers. A technically shaped query token that does not occur in the whole corpus is also a hard negative; pure prose words are exempt.

Per-kind, per-language and per-product FPR with Wilson 95 % intervals are in `answerability.json` (`byKind`, `byLang`, `byProduct`, `falsePositiveRateCI`). The set has 303 probes (130 off-corpus, 170 near-miss, 3 wrong-product; 40 German). Per-kind FPR: near-miss 0.59 %, off-corpus 3.08 %, wrong-product 0.0 %. Per-language FPR: German 0.0 %, English 1.9 %. Per-product FPR data available in `answerability.json`.

The frozen per-product holdout is an internal validation subset (all 240 IDs also occur in top-level development sets, 265 overlapping entries across 20 files). Its SHA-256 manifest and validated schema are guarded by `scripts/check-holdout.sh`, `HoldoutFreezeTest` and the mirrored `src/test/resources/eval/holdout/` copy; the generator is `scripts/build-holdout.py` with seed `20261214`.

The new false positives (off-en-03, off-en-61) are root-caused and documented as justified tradeoffs: off-en-03 fails under auto/top5 but passes under hybrid/top10 due to better entity ranking; off-en-61 has "Bazel" appearing in rank-8 heading outside the top-5 coverage window but inside the 10-hit strict entity window, requiring stricter proper-noun enforcement.

Request contract (shared mode, topK and snippet budget; gold question product for positives, declared probe product for negatives): `mode=hybrid, topK=10, snippetTokens=1000; ignoreProduct=true, positive product policy=gold question product; negative product policy=probe product when declared, else null`.
## File ownership plan (waves are sequential where files overlap)

- **Wave 1 backend core:** `LuceneSearchIndex.java`, `IndexMaintenanceService.java`,
  `SearchService.java`, `QueryExpander.java`, `SearchRequest.java`, `ProductScope.java`,
  `ModeRunner.java`, `McpStdioConfiguration.java`, `McpConcurrencyFilter.java`,
  `McpDiscoveryController.java`, `FrontendRouteFilter.java`, `AdminJobService.java`,
  `AdminIngestService.java`, `IngestScheduler.java`, `AdminBackupService.java`,
  `BackupService.java`, `ConfigDiagnostics.java`, `KbProperties.java`, `KbRuntime.java`,
  `KbToolCatalog.java`, `application.yml`, and focused tests.
- **Wave 2 evidence:** `AnswerabilityGate.java`, `AnswerabilityFeatures.java`,
  `Answerability.java`, `MultiProductEvidence.java`, `EvidenceClusters.java`,
  `FollowUps.java`, `LuceneSearchIndex.java` (only head-size hook after Wave 1),
  `KbToolCatalog.java` (evidence sections after Wave 1), focused tests.
- **Wave 3 eval:** `eval/*` metrics/report/runner/question/matcher/audit, scripts
  `eval-gate.sh`, `eval-gate-selftest.sh`, `check-eval-fixtures.sh`,
  `.github/workflows/ci.yml`, `HoldoutFreezeTest`, `EvalSetCoverageTest`, docs.
- **Wave 4 performance:** `RuntimeStatusService.java`/`HealthEndpoints.java`/
  `KbHealthIndicator.java`, `DashboardPageController.java`, `LoadTestRunner.java`/
  `LoadTestReport.java`, `OnnxEmbeddingModel.java`, `MmrDiversifier.java`,
  `DocumentService.java`, `SearchService.java` (cache/coalescing after Wave 2),
  focused tests.
- **Wave 5 UX:** `frontend/src/**`, `AnswerabilityGate.java` (reason/status copy only,
  coordinate after Wave 2), `JobHistoryService.java`, `SearchPageController.java`,
  `DocumentApiController.java`, `docs/USAGE.md`, frontend tests.

## Acceptance gates for this phase

1. All existing tests pass; new tests must fail before fix where practical.
2. No production `./data` mutation; evaluations use isolated `kb-impl-baseline`.
3. Protected retrieval sets must not regress (same corpus fingerprint
   `97313:6243:24178:a20a203e…dff464a`): German .800/.576, PostgreSQL .900/.604,
   IBM unscoped .901/.783, IBM scoped .981/.863, Spring Batch 1.000/.965, chunking
   .897/.780, mixed .950/.888, cross 1.000/.443.
4. Answerability strict gate not weakened; conflict/partial trust fixes must be
   evidence-backed and measured on `answerability-negatives.yaml`.
5. `mvn -B -ntp verify` (tests + PMD), docs/anchor/eval-fixture/holdout/test-count
   scripts, MCP contract, frontend typecheck/lint/tests/build/E2E as applicable.
6. Holdout result disclosed as overlapping validation subset, not independent holdout.
