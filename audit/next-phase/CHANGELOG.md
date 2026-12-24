# Changelog — RAG-MCP Reliability Phase

_Updated: 2026-12-24 (Phases 2–7 execution pass)_

## 2026-12-24 — Phases 2–7 execution pass

### Added
- **Second independent holdout:** `src/main/resources/eval/holdout/questions-holdout-second.yaml`
  (228 questions; 17 products; 8 categories) + `answerability-negatives-second.yaml`
  (30 probes: 10 off-corpus / 10 near-miss / 10 ambiguous) + `holdout-second.sha256`;
  mirrored under `src/test/resources/eval/holdout/`.
- `scripts/holdout-second-check.py` — corpus-free guard (manifest, schema,
  uniqueness, 0 overlap against other eval sets, probe format).
- CI step `Check second independent holdout` in `.github/workflows/ci.yml` (docs job).
- `audit/next-phase/evidence/` — load-test reports (2 CPU/4 GB, 4 CPU/8 GB),
  short-soak report, second-holdout failure analysis.
- `audit/next-phase/holdout-second-build/` — archived deterministic selection
  and generation scripts for the second holdout.

### Evaluated / measured
- Second holdout eval (hybrid, top-10, ONNX clamps): 228 valid / 0 invalid;
  R@1 0.614, R@3 0.759, R@5 0.798, R@10 **0.851**, MRR@10 **0.692**,
  nDCG@10 **0.731**; p50 89 ms / p95 222 ms; 34 misses classified
  (`03_retrieval_evaluation.md`).
- Existing 160-question holdout re-run: R@10 0.875 / MRR 0.7646 (unchanged).
- Answerability (IBM 162 + existing 303 probes): strict gate FPR 2.0 %
  (CI 0.91–4.25 %), TPR@hit10 92.5 % (CI 87.3–95.6 %), precision 96.1 %,
  gate GRÜN; calibration AUROC 0.9496 / PR-AUC 0.9174; companion 30-probe run
  strict FPR 30 % (8/10 ambiguous accepted) documented (`05_answerability_evaluation.md`).
- Performance: 2 CPU/4 GB load 12.54 qps p95 893 ms RSS 1.94 GiB; 4 CPU/8 GB
  19.48 qps p95 564 ms RSS 1.89 GiB; host 20.23 qps p95 602 ms; serve idle RSS
  2.04 GiB, startup 12.2 s; isolated synthetic ingest 20 docs / 60 chunks in
  13.4 s (1.49 docs/s); short cache-warm soak 243 qps 0 errors (`06`, `07`).
- Recovery drills (isolated home): Lucene delete → rebuild-index → doctor READY;
  corrupt PDF → failed/skipped with DEGRADED status + retry guidance; graceful
  SIGTERM shutdown; targeted recovery tests 35/35 pass (`07`).

### Changed
- `03_retrieval_evaluation.md` rewritten with dataset contract, metrics,
  per-category/product tables, failure analysis, DoD-B checklist.
- `04_groundedness_evaluation.md` — BLOCKED status with provider evidence.
- `05_answerability_evaluation.md` — full metrics, calibration, limitations.
- `06_performance_and_resource_profile.md`, `07_soak_and_recovery_tests.md`,
  `08_regression_and_ci.md` — finalized with measurements and gaps.
- `WORK_STATUS.md`, `QUALITY_GATES.md`, `NEXT_ACTION.md`, `OPEN_ISSUES.md`,
  `DECISIONS.md`, `CHANGELOG.md`, `09_final_assessment.md` updated.
- `.github/workflows/ci.yml` — added second-holdout guard step.

### Verified (2026-12-24 end of pass)
- `mvn -B -ntp verify` → BUILD SUCCESS; 2,202 tests, 0 failures, 0 errors,
  13 skipped; PMD 2,505 warnings, 0 priority 1–2.
- `check-test-count` OK (2202); `check-docs` OK (427 markdown files);
  `check-anchors` OK; `check-eval-fixtures` OK (43 sets); `check-holdout` OK;
  `holdout-independence-check.py` OK; `holdout-second-check.py` OK.
- `actionlint` exit 0; frontend typecheck/lint/Vitest (44 pass)/build OK.
- No production Java or config change in this pass (only resources/CI/docs/guard).

---

## 2026-12-24 — Verification & correction pass (Phase 7 documentation)

### Verification findings (corrected from prior claims)
- Prior `WORK_STATUS.md` contradicted itself and said gates PENDING;
  `NEXT_ACTION.md` claimed all phases complete; `QUALITY_GATES.md` was never
  updated from Phase 0 PENDING.
- Claimed `AnswerabilityGateCharacterizationTest` did not exist in the tree;
  stale failing Surefire report for deleted SearchService test remained.
- `01_maintainability_assessment.md` had wrong package counts (ingest 550 vs
  17,663 lines), wrong cognitive-complexity count (11 vs 177), wrong PMD
  priority split (all p3 vs 2,466 p3 + 41 p4), wrong ProductEvidence/KbRuntime
  line counts; required deliverables 02–09 were missing.

### Added
- `02_refactoring_results.md` … `09_final_assessment.md`; corrected `01`.
- `src/test/java/.../search/AnswerabilityGateCharacterizationTest.java` — 11 tests.

### Changed
- `src/main/java/.../search/AnswerabilityGate.java` — `evaluatePage` decomposed
  into helpers/private records (cognitive 49 → violation removed; class PMD 6 → 4).
- `README.md`, `AGENTS.md` — test count 2,191 → 2,202.
- `WORK_STATUS.md`, `NEXT_ACTION.md`, `QUALITY_GATES.md`, `OPEN_ISSUES.md`,
  `DECISIONS.md` rewritten accurately.

### Cleaned
- Stale surefire report; moved stray repo-root `eval/` baseline out of repo.

---

## Phase 0 — Initial Assessment (2026-12-20, historical)

### Added
- `audit/next-phase/` status files: `WORK_STATUS.md`, `NEXT_ACTION.md`,
  `OPEN_ISSUES.md`, `DECISIONS.md`, `QUALITY_GATES.md`, `CHANGELOG.md`,
  `00_initial_assessment.md`, `01_maintainability_assessment.md`.

### Recorded
- Branch `feat/reliability`, HEAD `934fc04`, version 0.3.0.
- Corpus fingerprint `97313:6243:24178:a20a203e…` (6,243 docs / 97,313 chunks).
- Baseline test run: 2,191 tests, 0 failures, 0 errors, 13 skipped.
- PMD: 2,507 warnings (2,466 p3 + 41 p4, 0 priority 1–2).

### Planned (not completed in Phase 0)
- Workstreams A–G per master prompt; see `WORK_STATUS.md` for actual status.
