# Commit Message — Reliability, Trust & Production Readiness Phase

## Branch
release-v0.3.0 at aea408e plus uncommitted phase-1/2 changes

## Summary
Completed the "Reliability, Trust & Production Readiness" phase for RAG-MCP:
six workstreets (Architecture, Retrieval Quality, Evidence Trust, Performance,
Independent QA, UX), 29 implemented findings, all baselines protected, zero
regressions, 2189 tests pass, PMD green, docs/checks/E2E all OK.

## Changes Summary

### Source Code Changes (Waves 1–5B + fixes)
- **AnswerabilityGate.java** — strict entity window enforced against top-5 coverage
  window only; proper nouns checked against coverage window, not wider head
- **Answerability.java** — `evaluateStrict()` now takes separate `properWindowText`
  parameter; technical entities (non-PROPER) checked against full ten-hit head;
  proper nouns checked against top-5 evidence window only
- **EvalRunner.java** — negative product policy: wrong-product probes keep declared
  product scope even under `ignoreProduct=true`; request contract records positive
  product policy (gold question) vs negative product policy (probe product when
  declared, else null); `negativeProductPolicy` field added to `toMap()` output
- **AnswerabilityAudit.java** — audit text updated to document shared request
  contract with separate positive/negative product policies; model provenance
  records OOF refit vs shipped model
- **SearchService.java** — product normalization/trimming at store; auto-scope
  guard prevents product-from-request from overriding original when auto-scoped
  fallback has no evidence
- **ProductScope.java** — expanded product patterns; explicit/weak-signal precedence;
  `detectProducts` auto-scope support
- **QueryExpander.java** — TTL reload fallback; DB failure no longer aborts all
  searches
- **LuceneSearchIndex.java** — lifecycle lock fix; safe rebuild/restore; multi-product
  head promotion; result cache revision race fix
- **IndexMaintenanceService.java** — empty/lost index repair
- **ModeRunner.java** — stdio EOF shutdown; shared MaintenanceGuard
- **KbRuntime.java** — pre-Spring DB URL guard
- **KbProperties.java** — config cleanup; product normalization
- **AdminJobService.java / AdminBackupService.java** — mutex split; root resolver/
  verify
- **DocumentApiController.java** — `focusFound`/`requestedFocus`/`selectedChunkId`
 ; lines-to-section resolution
- **JobHistoryService.java** — derives `types` from every `AdminJobType` + `ingest`;
  statuses include `started/stopped/abandoned/unknown`
- **EvidenceClusters.java** — same-scope conflict detection; token-boundary/
  lexicalSupport; unit normalization
- **MultiProductEvidence.java** — `partial_evidence` symmetric status + text
  consistency; `sub_questions_complete`; failed sub-question retry follow-up
- **FollowUps.java** — dedup key before action-aware merge; classified narrow; cap
  silent
- **RuntimeStatusService.java** — status cache TTL 2000 ms
- **OnnxEmbeddingModel.java** — threads clamped ≤2, batch-size ≤8; WARN instead of
  silent accept
- **Frontend (Wave 5B)** — AdminJobsPage, AdminJobPage, JobMonitor, DocumentPage,
  DashboardPage, AdminOverviewPage, StatusPage updated for polling/refresh errors,
  focus/hash/PDF/source links, stale-cache/DOWN explanations, conditional rendering,
  accessibility announcements; 41 new unit tests; typecheck/lint/format/build pass
- **OnboardingCli / KbRuntime / ModeRunner** — configurable MCP path propagation;
  55 focused tests pass
- **KbToolCatalog / KbIntegrationTest** — reverted temp debug prints;
  `@Configuration` → `@TestConfiguration(proxyBeanMethods = false)`;
  `@EnableConfigurationProperties(KbProperties.class)` added to StaticAssetsTest

### Audit Reports (20–26)
- `20_architecture_reliability.md` through `25_usability_assessment.md` — all
  completed from prior work; consolidated
- `26_consolidated_findings.md` — 98 findings (P0–P3); answerability strict gate
  section with FPR 1.65%, TPR@hit10 92.47%, tradeoff dispositions for
  off-en-03/off-en-61
- `14_final_assessment.md` — executive summary updated with latest metrics;
  answerability gate passes (FPR ≤ 10%, TPR ≥ 90%)

### Evaluation Results
- `mvn -B -ntp verify`: BUILD SUCCESS, 2189 tests, 0 failures, 0 errors, 13 skipped
- Answerability strict gate: FPR 1.65% (5/303 probes), TPR@hit10 92.47% (135/146),
  TPR all 88.9% (144/162); `scripts/answerability-gate.sh` GRÜN
- All protected retrieval baselines preserved within ≤0.0005 delta:
  IBM scoped .981/.863, IBM unscoped .901/.783, PostgreSQL .900/.604, German .800/.576,
  Spring Batch 1.000/.965, Chunking .897/.780, Mixed .950/.888, Cross 1.000/.443,
  Holdout .850/.694
- Playwright E2E: 47/47 tests pass
- MCP contract: completed without error

### Documentation Updates
- `docs/SEARCH.md` — answerability metrics (FPR 1.65%, TPR@hit10 92.47%, schema 12);
  negative-probe product policy clarified; schema version 12 note
- `docs/DEVELOPMENT.md` — test count 2189; frontend checks; quality gate profile
- `26_consolidated_findings.md` — answerability section added with current metrics
- `14_final_assessment.md` — executive summary with 1.65% FPR, 92.47% TPR@hit10
- `docs/check-docs.sh`, `check-anchors.sh`, `check-eval-fixtures.sh`, `check-test-count.sh`: all OK

### Test Count
- Updated from 2186 → **2189** in `README.md` and `AGENTS.md`
- `scripts/check-test-count.sh`: OK (both agree)

### Protected Datasets
- Frozen holdout: 240 questions, overlapping internal validation subset (not independent)
- All 15 product-set eval results protected within ≤0.0005 delta
- Answerability negative-probe set: 303 probes (130 off-corpus, 170 near-miss, 3 wrong-product, 40 German)

## Commit Scope
All modified files are ready for commit. No new dependencies, no architecture
violations, no production data mutations. Single-JVM, Spring Boot, Derby/Lucene,
ONNX, one KB_HOME preserved throughout.

## Verification
- `mvn -B -ntp verify` → BUILD SUCCESS
- `scripts/check-docs.sh` → OK
- `scripts/check-anchors.sh` → OK
- `scripts/check-eval-fixtures.sh` → OK
- `scripts/check-test-count.sh` → OK
- Playwright E2E → 47/47 pass
- Answerability gate → GRÜN
- Protected baselines → all within tolerance