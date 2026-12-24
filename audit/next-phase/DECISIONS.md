# Decisions — RAG-MCP Reliability Phase

_Updated: 2026-12-24 (Phases 2–7 pass)_

## Phase 0 Decisions (historical, still in force)

1. **Baseline preservation**: existing eval sets and baseline metrics are
   preserved as-is; no tuning against final holdout data.
2. **ONNX safety clamp**: `threads ≤ 2` and `batch-size ≤ 8`; higher values
   previously caused native SIGSEGV.
3. **Phase ordering**: phases 0–7 are ordered; a phase is not complete while
   BLOCKER/CRITICAL findings are unresolved; blocked phases may leave
   independent work continue with explicit documentation.
4. **Prior audit baseline**: findings in `audit/implementation-next/` were
   treated as baseline, not re-implemented.
5. **Write location**: this phase writes to `audit/next-phase/`.
6. **No force-push / no history rewrite** on `feat/reliability`.
7. **Worktree isolation** if any worktree is used.

### Architectural decisions (verified against current code)

| ADR | Decision | Status |
|---|---|---|
| 1 | Derby = default system of record; H2 optional | Verified |
| 2 | One JVM process per `KB_HOME` | Verified |
| 3 | Official MCP Java SDK instead of Spring AI | Verified |
| 4 | Hybrid search with RRF | Verified |
| 5 | Multilingual embeddings, e5-base 768 dim | Verified |
| 6 | Lucene is a library, not a service | Verified |
| 7 | BM25 is baseline, vectors additive | Verified |

## Decisions from the 2026-12-24 verification & correction pass

1. **Evidence-first status correction.** Status/metrics docs cite only measured
   values; earlier false claims removed (OI-08 resolved).
2. **Maintainability increment scope.** Only `AnswerabilityGate.evaluatePage`
   refactored; `SearchService`, `ProductEvidence`, `KbProperties` deferred
   (avoid large rewrite without per-target characterization tests).
3. **Test-count coupling.** Adding 11 characterization tests changed the
   Surefire total 2,191 → 2,202; `README.md` and `AGENTS.md` updated together.
4. **Eval home / cleanup.** Eval runs used `KB_HOME=data` (gitignored);
   baseline reports under `data/eval/baseline/`; stray repo-root `eval/` moved
   out of the repository.
5. **No commits or pushes** were made (commit/push only when explicitly asked).

## Decisions from the 2026-12-24 Phases 2–7 pass

6. **Second holdout methodology.** Because no human-authored question corpus
   was available, the second independent holdout was generated deterministically
   from the live frozen index (seed `second-holdout-2026-12-24`, 228 questions,
   heading-disjoint target selection, fixed per-product quotas/categories,
   scripted `must_contain_terms`). It is frozen with a SHA-256 manifest and
   guarded by `scripts/holdout-second-check.py`; methodology and limitations
   are documented in `03_retrieval_evaluation.md` and the generator scripts are
   archived under `holdout-second-build/`. It is not presented as human gold.
7. **Existing holdouts untouched.** Existing `questions-holdout.yaml` (240) and
   `questions-holdout-new.yaml` (160) and their manifest were not modified;
   the new dataset lives in new files in the same holdout directory with its
   own manifest (`holdout-second.sha256`) and its own guard/CI step.
8. **Companion negative probes.** Unanswerable/ambiguous coverage is supplied
   as 30 companion probes (10 off-corpus, 10 near-miss, 10 ambiguous) in
   `answerability-negatives-second.yaml`. First-draft off-corpus probes whose
   technology names (Kafka/Elasticsearch/MySQL/etc.) appear in the corpus were
   replaced before freezing with genuinely absent subjects; anchor terms of
   off-corpus/near-miss probes were verified as word-boundary absent in the
   live index. Ambiguous probes intentionally contain topic vocabulary and
   expose a gate limitation (8/10 accepted by strict gate); they were not
   relabelled to hide the result.
9. **Holdout discipline.** No retrieval/answerability parameter was tuned on the
   second holdout. Answerability calibration analysis used the dev run
   (IBM + 303 probes); no production threshold was changed because the
   analysis did not support a change.
10. **Performance environment.** Required low-resource configurations were
    approximated on a shared 4-vCPU/31-GiB host using `taskset` CPU affinity and
    user-scope `systemd-run -p MemoryMax=4G|8G` cgroups; single runs only.
    Limitations recorded in `06_performance_and_resource_profile.md`.
11. **Stability scope.** Only a short ~20 s cache-warm soak, isolated Lucene
    rebuild, corrupt-document ingestion and graceful SIGTERM were executed;
    the 24 h soak and destructive/fault-injection drills (disk-full, DB crash,
    hard SIGKILL during inference, incomplete sync) were not attempted and are
    recorded BLOCKED. Hard-killing inference remains disallowed by the documented
    ONNX SIGSEGV risk.
12. **Groundedness remains blocked.** No local answer provider exists
    (`provider=none`, no ollama binary/listener) and no human reviewer is
    available; the prepared 50-answer review procedure in
    `docs/ANSWER-SYNTHESIS.md` was not executed and the ≥100 human-reviewed
    requirement is unmet. No groundedness claim is made.
13. **Frontend/CI scope.** Frontend typecheck/lint/Vitest/build and actionlint
    were run; Playwright E2E, installer suites, Docker image and nightly ONNX
    were not executed and remain CI responsibilities.
