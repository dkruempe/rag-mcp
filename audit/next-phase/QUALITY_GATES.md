# Quality Gates — RAG-MCP Reliability Phase

**Last verified:** 2026-12-24 (Phases 2–7 pass)
**Aggregate status:** **NOT PASSING** — three required gates remain BLOCKED
(groundedness, 24-hour stability, installer/E2E/Docker jobs)

| # | Gate | Command / procedure | Expected | Actual (2026-12-24) | Evidence | Status |
|---|---|---|---|---|---|---|
| 1 | Compilation / build | `mvn -B -ntp -DskipTests package` | BUILD SUCCESS | BUILD SUCCESS, `target/kb.jar` built | console; `target/kb.jar` | PASS |
| 2 | Unit / integration tests | `mvn -B -ntp verify` | all pass | **2,202 tests, 0 failures, 0 errors, 13 skipped** | `target/surefire-reports/` | PASS |
| 3 | PMD gate | `mvn -B -ntp verify` (pmd:check) | 0 priority 1–2 | 2,505 warnings (2,464 p3, 41 p4), **0 p1–2** | `target/pmd.xml` | PASS |
| 4 | Test-count documentation | `scripts/check-test-count.sh` | README + AGENTS match | `test count OK (2202 tests; README.md and AGENTS.md agree)` | console | PASS |
| 5 | Documentation structure | `scripts/check-docs.sh` | docs check OK | `docs check OK (427 markdown files)` | console | PASS |
| 6 | Documentation anchors | `scripts/check-anchors.sh` | anchors OK | `anchor check OK (16 linked files, 454 anchors)` | console | PASS |
| 7 | Eval fixture mirror | `scripts/check-eval-fixtures.sh` | main/test copies identical | `eval fixtures OK (43 yaml sets identical in both copies)` | console | PASS |
| 8 | Frozen holdout integrity | `scripts/check-holdout.sh` | manifest hashes OK | both existing files OK (unchanged) | console | PASS |
| 9 | Holdout independence (160 q) | `python3 scripts/holdout-independence-check.py` | 0 overlap, frozen | 160 unique, 0 overlap, hashes OK | console | PASS |
| 10 | Second holdout guard | `python3 scripts/holdout-second-check.py` | manifest/schema/overlap OK | `holdout second OK` — 228 questions, 30 probes, 0 overlap vs 1,006 ids / 80 files | console | PASS |
| 11 | CI workflow validity | `actionlint` | exit 0 | exit 0 | console | PASS |
| 12 | Packaging | `mvn -B -ntp -DskipTests package` | jar built | BUILD SUCCESS | `target/kb.jar` | PASS |
| 13 | Frontend checks | `npm run typecheck && npm run lint && npm test && npm run build` | all pass | typecheck/lint/build pass; Vitest **44 tests pass** (13 files) | console | PASS |
| 14 | Retrieval evaluation gate | second holdout eval (228 q) + existing 160 holdout + guards | dataset frozen, metrics reproducible, no regression | **PASS** — 228 valid / 0 invalid; R@10 0.8509, MRR@10 0.6923; existing 160 holdout unchanged (0.875/0.7646); 34 misses classified (`03`) | `data/eval/second-holdout/`; `03_retrieval_evaluation.md` | PASS |
| 15 | Answerability evaluation | `--kb.eval.negatives=…answerability-negatives.yaml` + `scripts/answerability-gate.sh` | FPR ≤ 10 %, TPR ≥ 90 % on strict; calibration recorded | **PASS** — strict FPR 2.0 % (6/303, CI 0.91–4.25 %), TPR@hit10 92.5 % (147/159, CI 87.3–95.6 %), P 96.1 %, gate GRÜN; calibration AUROC 0.9496 / PR-AUC 0.9174; companion 30-probe set FPR 30 % (8 ambiguous accepted) — documented limitation (`05`) | `data/eval/answerability-eval/`; `05_answerability_evaluation.md` | PASS (with documented limitation) |
| 16 | Groundedness | claim-level ≥100 human-reviewed answers | exists | **BLOCKED** — no answer provider (`none`; no ollama binary; no listener on 127.0.0.1:11434); no human annotation | `04_groundedness_evaluation.md` | **BLOCKED** |
| 17 | Performance / resource | 2 CPU/4 GB, 4 CPU/8 GB, host; memory/latency/throughput/CPU | measurements exist | **PASS with caveats** — 2CPU/4GB: 12.54 qps p50 592/p95 893/p99 977 ms, RSS 1.94 GiB; 4CPU/8GB: 19.48 qps p50 360/p95 564/p99 607 ms, RSS 1.89 GiB; serve idle RSS 2.04 GiB, startup 12.2 s; ingest 1.49 docs/s; shared host, single runs, embedding memory not isolated (`06`) | `06_performance_and_resource_profile.md`; `evidence/load-test-*` | PASS (partial coverage) |
| 18 | Stability / soak / recovery | 24 h soak + recovery matrix | executed or blocked | **BLOCKED** — short ~20 s cache-warm soak (243 qps, 0 errors) + isolated Lucene-rebuild, invalid-doc, graceful-SIGTERM and automated recovery tests pass; **24 h soak, disk-full, DB crash, hard-kill, incomplete-sync NOT TESTED** (`07`) | `07_soak_and_recovery_tests.md`; `evidence/soak-short-load-test.md` | **BLOCKED** |
| 19 | Installer / E2E / Docker / nightly | local equivalents of remaining CI jobs | executed | **BLOCKED** — installer suites, Playwright E2E, Docker image/compose, nightly ONNX, release workflow not run this session | `08_regression_and_ci.md` | **BLOCKED** |

## Gate Pass/Fail Criteria
- **PASS**: gate executed and met expected result (evidence recorded above).
- **FAIL**: executed and unmet.
- **BLOCKED**: not executed / evidence missing; work cannot claim completion.

## Evidence Locations
- Surefire: `target/surefire-reports/`
- PMD: `target/pmd.xml`
- Jar: `target/kb.jar`
- Eval reports (local, gitignored): `data/eval/second-holdout/`,
  `data/eval/answerability-eval/`, `data/eval/baseline/`, `data/eval/soak-short/`
- Persistent copies: `audit/next-phase/evidence/` (load reports, failure
  analysis, short-soak report)
- Phase reports: `audit/next-phase/01`–`09`
