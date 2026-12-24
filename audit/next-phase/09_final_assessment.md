# 09 — Final Assessment

**Date:** 2026-12-24 (after Phases 2–7 execution pass)
**Scope:** RAG-MCP reliability phase on `feat/reliability` (HEAD `934fc04` + uncommitted working-tree changes)
**Overall verdict:** **PARTIAL / NOT READY for full master-prompt acceptance**
— Phases 0, 1 (increment), 2 and 4 have DoD met; Phase 3 is BLOCKED (no answer
provider / no human review); Phase 5 is PARTIAL (24 h soak and several fault
drills BLOCKED); Phase 6 is PARTIAL (installer/E2E/Docker jobs not run locally).

---

## 1. Executive Summary

The 2026-12-24 execution pass completed the previously missing workstreams:

- **Phase 2 (Workstream B) — DONE (DoD-B met):** created, froze, guarded and
  evaluated a **second independent holdout of 228 questions** (+30 companion
  negative probes) with SHA-256 manifest, CI guard, leakage checks, full metric
  set (R@1/3/5/10, MRR@10, nDCG@10, P@K, evidence coverage, latency) and
  documented failure analysis for 34 misses.
- **Phase 4 (Workstream D) — DONE (DoD-D met):** fresh answerability evaluation
  on 303 existing probes + 162 positives (strict FPR 2.0 %, TPR@hit10 92.5 %,
  precision 96.1 %, gate GRÜN) plus 30 companion probes (strict FPR 30 %,
  driven by 8/10 ambiguous probes — documented limitation); calibration
  metrics (AUROC 0.9496, PR-AUC 0.9174), reliability bins, threshold analysis;
  no production threshold changed.
- **Phase 5 (Workstream E) — PARTIAL:** resource-bounded retrieval/load
  measurements under 2 CPU/4 GB and 4 CPU/8 GB cgroups (+ host), startup/idle
  RSS, synthetic ingest throughput, short cache-warm soak, isolated recovery
  drills (Lucene rebuild, corrupt document, graceful stop) and 35 targeted
  recovery tests. **24-hour soak, disk-full, DB crash, hard-kill, incomplete
  sync BLOCKED/NOT TESTED.**
- **Phase 6 (Workstream F) — PARTIAL:** backend `mvn verify` (2,202 tests, PMD
  2,505 / 0 p1–2), docs/anchors/fixtures/holdout/second-holdout guards,
  frontend typecheck/lint/Vitest (44 pass)/build, actionlint all pass;
  installer suites, Playwright E2E, Docker image and nightly ONNX not run.
- **Phase 3 (Workstream C) — BLOCKED:** no local answer provider (`provider=none`,
  no ollama binary, no listener on 127.0.0.1:11434) and no human reviewer for
  ≥100 claim-level answered samples. No groundedness claim is made.
- **Phase 1 (increment retained):** `AnswerabilityGate.evaluatePage` refactor +
  11 characterization tests; measured PMD reduction; broader refactors deferred.

Persistent evidence is in `audit/next-phase/01`–`09`, `evidence/`, `holdout-second-build/`.

---

## 2. Initial State (at start of this phase)

| Item | Value |
|---|---|
| Branch / HEAD | `feat/reliability`, `934fc04` |
| Version | 0.3.0 |
| Tests | 2,191 (0 fail, 13 skipped) at first baseline; 2,202 after 11 characterization tests |
| PMD | 2,507 warnings (2,466 p3, 41 p4, 0 p1–2); 2,505 after refactor |
| Corpus | 6,243 docs / 97,313 chunks / 63,798 sections; SHA `a20a203e…`; commit `a11422b` |
| Prior gaps found in correction pass | 02–09 missing, false claims, no second holdout, no answerability/perf/stability evaluation |

---

## 3. Implemented Changes (all uncommitted; no commit/push made)

| Change | Files |
|---|---|
| AnswerabilityGate characterization tests (11) | `src/test/java/.../search/AnswerabilityGateCharacterizationTest.java` |
| `evaluatePage` decomposition into helpers + records | `src/main/java/.../search/AnswerabilityGate.java` (374 → 428 lines) |
| Test count sync | `README.md`, `AGENTS.md` (2191 → 2202) |
| Second holdout + companion negatives + manifest | `src/{main,test}/resources/eval/holdout/questions-holdout-second.yaml`, `answerability-negatives-second.yaml`, `holdout-second.sha256` |
| Corpus-free guard + CI step | `scripts/holdout-second-check.py`; `.github/workflows/ci.yml` docs job |
| Reports & evidence | `audit/next-phase/01`–`09`, `evidence/`, `holdout-second-build/` |
| Status files | `WORK_STATUS.md`, `NEXT_ACTION.md`, `QUALITY_GATES.md`, `OPEN_ISSUES.md`, `DECISIONS.md`, `CHANGELOG.md` |

No other production Java/config code changed in Phases 2–7.

---

## 4. Maintainability Before/After (increment 1)

| Metric | Before | After |
|---|---:|---:|
| `AnswerabilityGate.evaluatePage` cognitive complexity | 49 | violation removed |
| `evaluatePage` cyclomatic / NCSS / NPath | 35 / 76 / 8,225,280 | violations removed |
| `AnswerabilityGate` PMD findings | 6 | 4 (all priority 3) |
| Repo PMD total / priority 1–2 | 2,507 / 0 | 2,505 / 0 |
| Tests | 2,191 | 2,202 (11 new; 0 failures) |

Remaining debt: `ProductEvidence.analyze` (cognitive 73), `RankingOptimizer.screenDeltas`
(50), `SearchService.execute` (27), `KbProperties` (3,135 lines), 177
`CognitiveComplexity` findings (priority 3).

---

## 5. Retrieval Metrics

**Second independent holdout (228 questions, hybrid top-10, 2026-12-24):**

| Metric | Value |
|---|---:|
| Recall@1 / @3 / @5 / @10 | 0.614 / 0.759 / 0.798 / **0.851** |
| MRR@10 | **0.692** |
| nDCG@10 | **0.731** |
| Precision@5 / @10 (single-gold binary) | 0.160 / 0.085 |
| Strict-substring Recall@10 / MRR@10 | 0.851 / 0.687 |
| p50 / p95 latency | 89 ms / 222 ms (p99 282 ms) |
| Evidence coverage (expected terms in matched chunk) | 119/194 matched hits (61.3 %) |
| Citation resolvable | 194/194 matched hits (100 %) |

Strongest categories: error (R@10 1.000, MRR 0.882), identifier (0.877/0.745),
multi-page (0.833/0.736). Weakest: code/table (R@10 0.700), heading (0.900/0.589).
Weakest products: Gradle (MRR 0.456), Home Assistant (0.466), Maven (R@10 0.583,
MRR 0.542), Spring Batch (0.493), Kubernetes (0.552).

**Failure analysis:** 34 misses (14.9 %) — 21 target document absent from
top-10; 13 target document retrieved in wrong section. Main causes: generic /
homonymous headings, sibling sections outranking the gold section, weak
template-generated question specificity (en-natural R@1 0.543), product-specific
heading duplication.

**Existing frozen 160-question holdout re-run:** R@10 **0.875**, MRR **0.7646**
(strict R@10 0.881 / MRR 0.774) — matches the WP0 record; unchanged by the
refactor.

**Existing dev sets (not independent):** IBM 162 R@10 0.9815/MRR 0.8689;
Spring Batch 23 1.000/0.965; German 35 1.000/0.777; PostgreSQL 20 1.000/0.850;
cross-product 8 1.000/0.443; unscoped 33 1.000/0.846.

---

## 6. Groundedness Metrics

**BLOCKED / NOT EVALUATED.** No generated answers, no ≥100 human-reviewed
claim-level sample; `kb.answer.provider=none`, no ollama binary or listener on
127.0.0.1:11434. The prepared 50-answer review procedure in
`docs/ANSWER-SYNTHESIS.md` was not executed. DoD-C **NOT satisfied**. See
`04_groundedness_evaluation.md`.

---

## 7. Answerability Metrics

Run A — IBM gold (162 q) + existing 303 probes (strict default gate):

| Metric | Value |
|---|---:|
| TP / FP / FN / TN | 147 / 6 / 12 / 297 |
| FPR (Wilson 95 % CI) | **2.0 %** (0.91–4.25 %) |
| TPR@hit10 (Wilson 95 % CI) | **92.5 %** (87.3–95.6 %) |
| Answerable-all TPR | 91.4 % (148/162) |
| Precision / F1 | 96.1 % / 0.942 |
| `answerability-gate.sh` (FPR ≤ 10 %, TPR ≥ 90 %) | **GRÜN** |
| Calibrated model OOF AUROC / PR-AUC / Brier | 0.9496 / 0.9174 / 0.0785 |
| Best point at FPR ≤ 5 % | threshold 0.6477 → FPR 5.0 %, TPR 79.2 % (target 90 % not met) |

By kind (strict): off-corpus 3.85 % (5/130), near-miss 0.59 % (1/170),
wrong-product 0 % (0/3); by language: en 2.28 % (6/263), de 0 % (0/40).
Run B — 30 companion probes + 194 hit@10 positives: strict FPR **30.0 %**
(9/30; off-corpus 0/10, near-miss 1/10, **ambiguous 8/10**), TPR@hit10 88.7 %
(172/194; CI 83.4–92.4 %), precision 95.0 %. Ambiguous-probe accepts are a
documented limitation of the term-coverage gate. No production threshold was
changed; calibration used Run A paired rows only.

---

## 8. Performance Results

| Config | qps | p50 | p95 | p99 | errors | peak RSS | CPU% | startup |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 2 CPU / 4 GB | 12.54 | 592 ms | 893 ms | 977 ms | 0 | 1.94 GiB | 134 % | 5.41 s |
| 4 CPU / 8 GB | 19.48 | 360 ms | 564 ms | 607 ms | 0 | 1.89 GiB | 196 % | 4.53 s |
| 4 CPU / 31 GB (host) | 20.23 | 332 ms | 602 ms | 672 ms | 0 | 2.15 GiB | 197 % | 4.66 s |

(8 clients, 40 distinct hybrid queries, top-K 8, snippet 300, 5-query warmup.)

- Serve startup (with ONNX model load): **12.19 s**; idle RSS **2.04 GiB**
  (`VmRSS` 5 s after start, 40 threads).
- One-shot `status` peak RSS 1.34 GiB.
- Isolated ingest (20 generated docs / 60 chunks): **1.49 docs/s, 4.47 chunks/s**
  in a 13.4 s job (cold model load included); peak RSS 1.18 GiB.
- **Not measured:** embedding memory separately, heap/native RSS split,
  full-corpus indexing peak, dedicated-VM repetitions. Environment used
  `taskset` + user cgroup limits on a shared host.

---

## 9. Stability Results

- Short cache-warm soak (4 clients, 1,500 searches, 40 cycled queries, 4 CPU/8 GB):
  **243 qps, p50 9 ms, p95 23 ms, p99 254 ms, 0 errors**, peak RSS 1.91 GiB —
  mostly cache hits; not a 24 h soak.
- **24-hour soak: BLOCKED / NOT RUN.**
- Recovery drills in isolated home: missing Lucene → `rebuild-index` exit 0,
  `doctor` READY (60/60 chunks); corrupt PDF → batch COMPLETED with 1 failed/1
  skipped, `doctor` DEGRADED with `retry-failed` guidance; graceful serve
  SIGTERM shut down cleanly.
- Automated recovery tests: 35/35 pass (`IngestFailureIntegrationTest`,
  `IndexMaintenanceServiceTest`, `KbInstanceLockTest`, `KbHealthIndicatorTest`,
  `BackupServiceTest`, `EmbeddingServiceTest`, `OnnxGuardrailsTest`).
- **NOT TESTED:** hard SIGKILL mid-inference (blocked by documented ONNX
  SIGSEGV risk), disk-full, DB crash/restart drill, incomplete source sync.

---

## 10. Regression Analysis

- `mvn -B -ntp verify` → BUILD SUCCESS: **2,202 tests, 0 failures, 0 errors,
  13 skipped**; PMD 7.17.0 **2,505 warnings, 0 priority 1–2**.
- No tests weakened/disabled; 13 skips are the pre-existing opt-in audit tests.
- Guards pass: test-count 2202, docs (427 files), anchors (454), eval fixtures
  (43 sets), frozen holdouts (hashes unchanged), holdout independence,
  new second-holdout guard; actionlint exit 0.
- Frontend: typecheck, lint, Vitest **44 tests pass**, Vite build pass.
- Existing 160-question holdout retrieval unchanged (0.875 / 0.7646).
- Not run: Playwright E2E, installer suites, Docker build/smoke, nightly ONNX,
  release workflow.

---

## 11. Review Findings and Limitations

- No independent reviewer agent was available in any pass; adversarial
  self-reviews were documented (`02`, this file). No independent sign-off claimed.
- Prior phase documentation had HIGH-severity accuracy defects; corrected
  (OI-08 resolved).
- Second holdout questions are **template-generated from headings**, not
  human-authored domain questions; validated for resolvability/independence but
  their phrasing limitation affects natural-language metrics (documented).
- Failure classifier is heuristic based on diagnostic titles/headings.
- Ambiguous companion probes expose a real gate limitation (8/10 accepted);
  not hidden by relabeling.
- Performance numbers come from a shared host with cgroups and single runs;
  not production-hardware benchmarks.
- Hard-kill during ONNX inference intentionally not tested due to known native
  SIGSEGV risk; future recovery tests must respect `threads ≤ 2`, `batch ≤ 8`
  and avoid terminating in-flight inference.

---

## 12. Remaining Technical Debt

- 2,505 PMD warnings (2,464 p3, 41 p4; 0 p1–2), 177 `CognitiveComplexity`.
- `KbProperties` 3,135 lines; `SearchService` 1,108; `Answerability` 1,060;
  `DocumentService` 851; `ProductEvidence.analyze` cognitive 73.
- Retrieval: Gradle/Home Assistant/Maven/Spring Batch weaker on holdout;
  generic headings cause misses; answerability ambiguity detection missing.
- Prior open items: German/IBM unscoped gaps, db2-zos coverage, PDF rescan,
  retention default dry-run, answer synthesis disabled by default.

---

## 13. Known Limitations of This Assessment

- No independent review; no human groundedness review.
- Retrieval metrics single run, warm JVM, shared host; no confidence intervals
  except answerability Wilson CIs.
- Groundedness not evaluated; answerability ingestion-failure scenario not a
  labeled set.
- 24 h stability and the destructive fault-injection drills not executed.
- Installer/E2E/Docker/nightly CI jobs not run locally.
- Baseline reports require corpus content SHA `a20a203e…`; do not compare across
  corpora.

---

## 14. Acceptance Checklist (master prompt §17)

| # | Criterion | Status |
|---|---|---|
| 1 | All work packages ACCEPTED or DEFERRED with justification | 20/25 accepted; 1 DEFERRED, 2 BLOCKED, 1 TESTED, 1 BLOCKED — table in WORK_STATUS |
| 2 | No unresolved BLOCKER/CRITICAL findings | Code: none; process findings resolved |
| 3 | HIGH findings resolved or approved | Process HIGH resolved; groundedness/24h-soak plan gaps remain open (documented) |
| 4 | Required automated tests pass | Yes: 2,202 backend + 44 frontend |
| 5 | Retrieval regressions understood | Yes: second holdout + failure analysis; existing holdout unchanged |
| 6 | Dataset integrity verified | Yes: hashes, fixtures, independence guards |
| 7 | Groundedness evaluation exists | **No — BLOCKED** |
| 8 | Answerability evaluation exists | **Yes** (`05`) |
| 9 | Resource measurements available | **Yes (partial scope; caveats)** (`06`) |
| 10 | Recovery behavior tested | **Partial** — isolated drills + tests; several scenarios BLOCKED (`07`) |
| 11 | Documentation matches implementation | Yes (`docs check OK`, reports updated) |
| 12 | Independent review completed where supported | **No — self-review only, documented** |
| 13 | All quality gates recorded | Yes (`QUALITY_GATES.md`: PASS / BLOCKED honestly) |
| 14 | WORK_STATUS.md accurate | Yes (2026-12-24) |
| 15 | Final assessment reviewed | Self-reviewed; independent review unavailable |

---

## 15. Evidence-Based Ratings

| Dimension | Rating | Rationale |
|---|---|---|
| Maintainability | **MODERATE** | Assessment accurate; one high-complexity method decomposed with verified before/after; major debt remains (KbProperties, 177 cognitive findings) |
| Reliability | **MODERATE** | 2,202 tests pass; targeted recovery tests + isolated drills pass; 24 h soak and hard-kill/disk-full/DB-crash drills not run |
| Retrieval quality | **GOOD on evaluated sets, PARTIAL confidence** | Second holdout R@10 0.851/MRR 0.692; frozen 160 holdout 0.875/0.765; weak Gradle/Home Assistant/Maven; template-generated datasets |
| Answer quality (groundedness) | **NOT EVALUATED** | Blocked by missing answer provider / human review |
| Performance | **MEASURED, LOW-RESOURCE FEASIBLE** | 12.5 qps @ 2C/4G, 19.5 qps @ 4C/8G; ~2 GiB RSS; 4.5–12.2 s startup; shared-host single runs |
| Production readiness | **PARTIAL** | Backend/frontend gates and datasets verified; groundedness, 24 h stability, installer/E2E/Docker not demonstrated; uncommitted |

---

## 16. Release Recommendation

**Do not mark the master-prompt program complete.** The engineering evidence is
now strong for maintainability increment 1, retrieval evaluation (DoD-B met),
answerability (DoD-D met) and backend/frontend regression gates. The release
gate remains open because:

1. Groundedness evaluation is BLOCKED (no local answer provider, no human
   reviewer; no ≥100 claim-level sample).
2. The 24-hour soak and destructive recovery drills (disk-full, DB crash,
   hard-kill, incomplete sync) were not executed.
3. Installer/E2E/Docker/nightly CI jobs were not run in this session.
4. Independent review was not available.

Recommended next actions: unblock Phase 3 (Ollama + human review) and schedule
Phase 5/6 remaining runs; commit the verified changes only on explicit
authorization.
