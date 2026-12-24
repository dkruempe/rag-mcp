# 08 — Regression and CI Verification

**Date:** 2026-12-24
**Workstream F status:** PARTIAL→ mostly verified — backend + docs + frontend + workflow syntax executed; installer/Docker/E2E not run
**DoD-F:** partially met (no tests weakened; CI protects datasets; some CI jobs not executed locally)

---

## 1. CI structure (inspected, `.github/workflows/ci.yml`)

| Job | Purpose |
|---|---|
| `docs` | `check-docs.sh`, `check-anchors.sh`, `check-eval-fixtures.sh`, `check-holdout.sh`, `holdout-independence-check.py`, **`holdout-second-check.py` (added 2026-12-24)**, overlap report |
| `build` | `mvn -B -ntp verify` (tests + PMD gate), `check-test-count.sh`, installer archives, jar checksum/upload |
| `frontend` | Node 24 `npm ci`, typecheck, lint, Vitest, Vite build; Playwright E2E against packaged jar |
| `installer*` | Ubuntu, macOS, Windows (PowerShell 5.1/7), systemd, Homebrew installer tests |
| `scripts` | ShellCheck, Actionlint, PowerShell syntax/ASCII |
| `image` | Docker Compose config, image build, container smoke |

Also: `nightly.yml` (ONNX tests with cached models), `release.yml` (tag check,
artifacts), `.gitea/workflows/deploy.yml` (internal; not to merge to GitHub).

## 2. Executed in this session (2026-12-24)

| Command | Result |
|---|---|
| `mvn -B -ntp verify` | **BUILD SUCCESS** — 2,202 tests, 0 failures, 0 errors, 13 skipped; PMD 7.17.0: 2,505 warnings, **0 priority 1–2** |
| `mvn -B -ntp -DskipTests package` | BUILD SUCCESS, `target/kb.jar` built (re-built after adding holdout resources) |
| `scripts/check-test-count.sh` | `test count OK (2202 tests; README.md and AGENTS.md agree)` |
| `scripts/check-docs.sh` | `docs check OK` (was 416 files before new reports; 43× docs re-checked 2026-12-24) |
| `scripts/check-anchors.sh` | `anchor check OK (16 linked files, 454 anchors)` |
| `scripts/check-eval-fixtures.sh` | `eval fixtures OK (43 yaml sets identical in both copies)` (was 41; +2 new holdout YAMLs) |
| `scripts/check-holdout.sh` | existing holdouts OK (unchanged) |
| `python3 scripts/holdout-independence-check.py` | OK — 160 unique; 0 overlap; frozen hashes |
| `python3 scripts/holdout-second-check.py` | **NEW** — `holdout second OK` (228 questions, 30 probes, 0 overlap) |
| `actionlint` | exit 0 (modified `ci.yml` valid) |
| `cd frontend && npm run typecheck` | pass |
| `cd frontend && npm run lint` | pass (`eslint . --max-warnings=0`) |
| `cd frontend && npm test` | **44 tests passed** (13 files) |
| `cd frontend && npm run build` | Vite production build OK |
| Eval runs | see `03` and `05`; artifacts under `data/eval/` |

Evidence: console output recorded here; `target/surefire-reports/`,
`target/pmd.xml`, `target/kb.jar`, `data/eval/second-holdout/`,
`data/eval/answerability-eval/`.

## 3. Test-suite categories (from target/surefire-reports, 2026-12-24)

| Category | How represented | Evidence |
|---|---|---|
| Unit tests | JUnit 5 classes across `config`, `answer`, `search`, `index`, `ingest`, `store.jdbc`, `web`, `mcp`, `ops`, `eval`, `embed`, `rerank` | 2,202 total |
| Spring/integration tests | `AdminLoginRateLimitIntegrationTest`, `AdminSecurityIntegrationTest`, `EvalIntegrationTest`, `IngestFailureIntegrationTest`, `KbIntegrationTest` (5 classes) | in suite |
| MCP contract tests | `KbToolCatalogContractTest` (96 tests), `Mcp*` classes | in suite |
| Evaluation/retrieval tests | `eval/*` package (EvalRunner, EvalSetCoverage, HoldoutFreeze, EvalSplit, etc.) | in suite |
| Opt-in audits | 13 skipped tests (`AnswerabilityModelTrainingTest`, `AnswerabilityProbeVerificationTest`, `EvalQuestionResolvabilityAuditTest`, `CorpusCatalogChunkingAuditTest`, `SqlCodeReachabilityAuditTest`, `CobolSyntaxDiagramAuditTest`, `PdfColumnOrderAuditTest`, `PdfFooterAuditTest`, `PdfSideColumnAuditTest`, `PdfTableQualityAuditTest`, `TableQualityMeasurementTest`, `ProductEvidenceAuditTest`, `TableIntentLabelTest`) | skipped by design; run with audit flags |
| E2E | Playwright in `frontend/` against packaged jar (CI job) | **NOT RUN** locally (browser install not performed) |
| Installer tests | `install/tests/run.sh`, `run.ps1`, Homebrew, systemd | **NOT RUN** |
| Performance/load/recovery | `--kb.mode=load-test`, synthetic ingest, isolated recovery drills; opt-in audit classes | executed manually (`06`/`07`) |

## 4. Flaky / nondeterministic test review

- Multiple full runs in this session (baseline 2,191; post-change 2,202; `mvn
  verify` after all source changes) all ended 0 failures / 0 errors with the same
  13 skipped tests. No flaky failure observed.
- 39 `@Disabled`/`assumeTrue` occurrences exist across tests; the 13 skipped
  tests in the default suite are all opt-in corpus/audit tests (keys in
  `AGENTS.md`: `-Dkb.audit.*`, opt-in PDF/corpus audits). They are not
  unverified failures and were not newly skipped.
- No test retries were introduced; no test was disabled or loosened in this
  phase. The 11 characterization tests added earlier (2026-12-24) are active and
  passing; suite total 2,202 (README/AGENTS updated together).
- Untested locally by design: frontend **E2E** (`npm run test:e2e` needs
  Playwright browser binaries), installer suites, Docker image build/smoke,
  nightly ONNX job, release workflow.

## 5. Baseline / dataset changes in this phase

- Added `questions-holdout-second.yaml` + `answerability-negatives-second.yaml`
  + `holdout-second.sha256` in main and test eval trees (frozen; guard added).
- CI `docs` job gains `Check second independent holdout`.
- No existing eval set, holdout file, or manifest was modified (hashes still
  verify).
- No production source/config changed in Phases 2–6; the only production change
  in the whole session remains the `AnswerabilityGate` refactor recorded in `02`.
- Test count unchanged from 2,202 (2,191 baseline + 11 characterization tests).

## 6. Not executed (honest gaps)

Frontend Playwright E2E; installer test suites; ShellCheck on all shell scripts
(no shell script changed; Actionlint run); Docker image/compose smoke; nightly
ONNX job; release/tag workflow. Those remain CI responsibilities, not claimed as
locally passed.
