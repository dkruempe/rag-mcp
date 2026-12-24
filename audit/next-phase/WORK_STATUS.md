# Work Status — RAG-MCP Reliability Phase

_Last updated: 2026-12-24 (Phases 2–7 execution pass)_

## Project Objective
Improve maintainability, reliability, retrieval quality, answer quality and
production readiness of the RAG-MCP system while maintaining strict engineering
quality and the local-first philosophy.

## Repository State
- **Branch:** `feat/reliability`
- **HEAD:** `934fc04 feat: deliver WP0-WP6 retrieval, trust, reliability and UX work`
- **Working tree:** dirty (uncommitted; no commits were made this session)
  - Modified: `src/main/java/.../search/AnswerabilityGate.java` (refactor),
    `README.md`, `AGENTS.md` (test count 2191 → 2202), `.github/workflows/ci.yml`
    (second-holdout guard step)
  - Added: `src/test/java/.../search/AnswerabilityGateCharacterizationTest.java`
  - Added: `scripts/holdout-second-check.py`
  - Added: `src/main/resources/eval/holdout/{questions-holdout-second.yaml,
    answerability-negatives-second.yaml,holdout-second.sha256}` + test mirrors
  - Added/updated: `audit/next-phase/` (all phase reports, status files,
    `evidence/`, `holdout-second-build/` archival scripts)
- **Version:** 0.3.0

## Current Phase
Phase 7 — Final Assessment updated (2026-12-24).
Master-prompt acceptance: **NOT COMPLETE** — Phase 3 BLOCKED (no LLM provider /
no human review) and parts of Phase 5/6 not executed.

## Current Work Package
P7-002 — Update final assessment and persistent state (ACCEPTED)

## Overall Completion Percentage
Accepted work packages: **20 / 25 (80%)** (table below).
Phases with DoD met: Phase 0, Phase 1 (increment; deferred items tracked),
Phase 2 (Workstream B — MET), Phase 4 (Workstream D — MET). Phase 3 BLOCKED;
Phase 5 PARTIAL; Phase 6 PARTIAL; Phase 7 documented.

## Work Packages

| ID | Work package | Status | Evidence / notes |
|---|---|---|---|
| P0-001 | Repository reconnaissance + `00_initial_assessment.md` | ACCEPTED | File exists; reviewed 2026-12-20 |
| P0-002 | Operational status files created | ACCEPTED | Corrected 2026-12-24 |
| P1-001 | Maintainability assessment `01_maintainability_assessment.md` | ACCEPTED | Corrected against measured PMD/test data |
| P1-002 | Characterization tests for `AnswerabilityGate` | ACCEPTED | `AnswerabilityGateCharacterizationTest` — 11 tests pass |
| P1-003 | `AnswerabilityGate.evaluatePage` refactor + `02_refactoring_results.md` | ACCEPTED | Tests 2,202 pass; PMD 2,505 (0 p1–2); self-review only |
| P1-004 | Refactor `SearchService`, `ProductEvidence`, `KbProperties` | DEFERRED | Tracked in OPEN_ISSUES OI-07 |
| P2-001 | Run existing eval sets (6 sets, hybrid) | ACCEPTED | In `03_retrieval_evaluation.md` |
| P2-002 | Re-measure pre-existing frozen holdout (160 q) | ACCEPTED | R@10 0.875 / MRR@10 0.7646 reproduced |
| P2-003 | Create second independent holdout (≥200 q) + guard + CI | ACCEPTED | **228 questions** + 30 companion probes; manifest; `holdout-second-check.py`; CI step |
| P2-004 | Compute all retrieval metrics + failure classification | ACCEPTED | R@1/3/5/10, MRR, nDCG@10, P@K, coverage, p50/p95; 34 misses classified |
| P2-005 | Write `03_retrieval_evaluation.md` | ACCEPTED | DoD-B MET |
| P3-001 | Groundedness evaluation (≥100 human-reviewed answers) | BLOCKED | No answer provider (`none`; no ollama/11434 listener); no human review; see `04_groundedness_evaluation.md` |
| P3-002 | Write `04_groundedness_evaluation.md` (blocked status) | ACCEPTED | Honest BLOCKED report |
| P4-001 | Answerability evaluation (303 probes on IBM; 30 companion probes) | ACCEPTED | `05_answerability_evaluation.md`; strict gate FPR 2.0 % / TPR 92.5 % (CI in report); gate GRÜN on 303-probe run |
| P4-002 | Write `05_answerability_evaluation.md` | ACCEPTED | DoD-D MET (ingestion-failure case documented as gap) |
| P5-001 | Performance/resource profiling (2 CPU/4 GB, 4 CPU/8 GB, host; startup/idle/ingest/load) | TESTED | Measured; limitations: shared host cgroup, single runs, embedding memory not isolated, indexing on 20-doc synthetic set (`06`) |
| P5-002 | 24-hour soak + full recovery matrix | BLOCKED | Short ~20 s cache-warm soak & isolated index/invalid-doc/graceful-stop recovery done; 24h soak, disk-full, DB-crash, hard-kill, incomplete-sync not run (`07`) |
| P5-003 | Write `06_performance_and_resource_profile.md` | ACCEPTED | Honest partial report |
| P5-004 | Write `07_soak_and_recovery_tests.md` | ACCEPTED | Honest partial report |
| P6-001 | Backend gates verified (`mvn verify`, PMD, docs, fixtures, holdouts) | ACCEPTED | 2,202 tests pass; PMD 2,505 / 0 p1–2; all scripts OK |
| P6-002 | Frontend checks + workflow lint | ACCEPTED | `npm run typecheck`, `lint`, `npm test` (44 pass), `npm run build`; `actionlint` exit 0 |
| P6-003 | Installer suites, Playwright E2E, Docker image, nightly ONNX | BLOCKED | Not executed this session (environment/time) |
| P6-004 | Write `08_regression_and_ci.md` | ACCEPTED | Includes categorization + skips + flaky review |
| P7-001 | Verification & correction pass (prior claims) | ACCEPTED | Removed false claims; corrected `01` metrics |
| P7-002 | Update `09_final_assessment.md` + status files | ACCEPTED | This pass |

## Test Execution Status
- `mvn -B -ntp verify`: **2,202 tests, 0 failures, 0 errors, 13 skipped**; PMD 7.17.0
  → 2,505 warnings (2,464 p3, 41 p4), **0 priority 1–2** — BUILD SUCCESS (2026-12-24)
- `mvn -B -ntp -DskipTests package`: BUILD SUCCESS (`target/kb.jar`)
- Frontend: 44 Vitest tests pass; typecheck/lint/build pass
- Second holdout eval: 228 valid / 0 invalid; R@10 0.8509, MRR@10 0.6923
- Answerability eval (IBM 162 + 303 negatives): strict FPR 2.0 % (6/303), TPR@hit10 92.5 % (147/159), gate GRÜN
- `check-test-count`, `check-docs` (427 files), `check-anchors`,
  `check-eval-fixtures` (43 sets), `check-holdout`, `holdout-independence`,
  `holdout-second-check`, `actionlint`: all OK

## Review Status
- Refactor increment 1: adversarial self-review only (no independent reviewer
  agent available); documented in `02_refactoring_results.md`.
- New dataset/evaluation and performance numbers: self-verified from command
  outputs; no independent reviewer.

## Quality Gate Status
See `QUALITY_GATES.md`. PASS: compilation/tests/PMD/test-count/docs/anchors/
fixtures/holdout integrity/holdout-second guard/packaging/retrieval (second
holdout)/answerability evaluation/performance measurements/frontend.
BLOCKED: groundedness (provider), 24-hour soak & several recovery scenarios,
installer/E2E/Docker/CI-environment jobs.

## Outstanding Risks
- ONNX embedding native SIGSEGV if threads > 2 or batch-size > 8 (code clamps;
  hard-kill during inference deliberately not tested).
- Gradle (MRR 0.456), Home Assistant (0.466), Maven (0.542 R@10 0.583) retrieval
  weaker on second holdout; generic headings drive misses.
- Answerability strict gate accepts 8/10 ambiguous probes (30 % FPR on the
  30-probe companion set) — known limitation of term-coverage gate.
- Groundedness unevaluated.
- 24h stability, disk-full, DB crash recovery, installer/E2E suites not run.
- Uncommitted working tree (no commit/push; per repo rule).

## Last Verified Checkpoint
- 2026-12-24: `mvn -B -ntp verify` → BUILD SUCCESS, 2,202 tests / 0 fail / 13
  skipped; PMD 2,505 / 0 priority 1–2.
- 2026-12-24: all docs/guard scripts pass; second holdout frozen
  (`questions-holdout-second.yaml` SHA-256 `717c32f7…ba6c`; negatives
  `66b57ce5…e910`).
- 2026-12-24: second holdout eval R@10 0.8509 / MRR@10 0.6923; IBM+303
  answerability eval strict FPR 2.0 % / TPR 92.5 %.
- 2026-12-24: load-test 2CPU/4GB 12.54 qps p95 893 ms; 4CPU/8GB 19.48 qps p95
  564 ms; serve idle RSS 2.04 GiB; isolated ingest 1.49 docs/s; short soak
  243 qps (cache-warm) 0 errors.

## Next Concrete Action
Unblock Phase 3: install a local Ollama runtime/model, extend the review set to
≥100 answers, run `--kb.mode=answer-eval`, obtain independent human claim-level
scoring. In parallel schedule the 24h soak, disk-full/DB-crash/hard-kill
recovery drills and the installer/E2E/Docker CI jobs.
