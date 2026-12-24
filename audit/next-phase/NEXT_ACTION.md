# Next Action — RAG-MCP Reliability Phase

_Updated: 2026-12-24 (after Phases 2–7 pass)_

## Current State
- Phase 2 (Workstream B) **DONE**: second independent holdout (228 q + 30
  probes) frozen, guarded, evaluated; `03_retrieval_evaluation.md`.
- Phase 4 (Workstream D) **DONE**: answerability metrics/calibration recorded;
  `05_answerability_evaluation.md`.
- Phase 5 (Workstream E) **PARTIAL**: performance measurements recorded (`06`);
  short soak + partial recovery (`07`); 24 h soak and several fault drills not run.
- Phase 6 (Workstream F) **PARTIAL**: backend + frontend + workflow checks pass
  (`08`); installer/E2E/Docker jobs not run.
- Phase 3 (Workstream C) **BLOCKED**: no answer provider / no human review
  (`04`).
- All status files and `01`–`09` updated. `mvn verify` green: 2,202 tests,
  0 failures, PMD 2,505 warnings / 0 priority 1–2.

## Completed Since Last Checkpoint
- Created `questions-holdout-second.yaml` (228 q) + `answerability-negatives-second.yaml`
  (30 probes) + `holdout-second.sha256` (main + test mirrors) + CI guard step.
- Retrieval metrics (R@1/3/5/10, MRR, nDCG@10, P@K, coverage, latency) and 34-miss
  failure analysis.
- Answerability evaluation with 303 existing probes + 30-second-holdout probes;
  gate GRÜN on the 303-probe run.
- Performance runs under 2 CPU/4 GB, 4 CPU/8 GB and host; startup/idle/ingest;
  short cache-warm soak; isolated Lucene-rebuild + invalid-doc + graceful-stop
  recovery drills; frontend typecheck/lint/Vitest/build; actionlint.

## Next Concrete Step (priority order)
1. **P3-001 (BLOCKED):** install local Ollama + CPU model; verify
   `127.0.0.1:11434/api/tags`; extend review population to ≥100 answers; run
   `--kb.mode=answer-eval`; obtain independent human claim-level scoring per
   `docs/ANSWER-SYNTHESIS.md`; fill `04_groundedness_evaluation.md`.
2. **P5-002 (BLOCKED):** schedule 24 h soak (mixed cold queries) on target
   environments; run disk-full, DB-crash, hard-kill (respecting the ONNX
   SIGSEGV warning — after single-flight guard/without killing inference), and
   incomplete-source-sync drills.
3. **P6-003 (BLOCKED):** run installer suites (`install/tests/run.sh`/`run.ps1`
   / Homebrew / systemd), Playwright E2E, Docker compose/image smoke, nightly
   ONNX and shellcheck jobs.
4. **Retrieval follow-ups** from `03`: Gradle/Home Assistant/Maven weak spots;
   generic-heading misses; ambiguous-probe FPR (8/10) is a gate limitation to
   design around (product-ambiguity detection), not a labelling change.
5. **P1-004 (DEFERRED):** `ProductEvidence.analyze` (cognitive 73),
   `SearchService.execute` (27), `KbProperties` (3,135 lines) refactors with
   characterization tests before touching.
6. Commit is pending explicit authorization; working tree remains uncommitted.

## Dependencies
- ONNX safety clamps remain active (`threads ≤ 2`, `batch-size ≤ 8`).
- Existing frozen holdouts and manifests unchanged (SHA-256 verified).
- `data/` evaluation artifacts are gitignored; persistent evidence summaries are
  in `audit/next-phase/evidence/` and `01`–`09`.

## Blocking Issues
- Groundedness blocked by missing provider and human review.
- Stability blocked by session duration / unsafe hard-kill during inference.
- Installer/E2E/Docker blocked by environment availability this session.
- New benchmark/holdout definitions must not change silently; any edit requires
  manifest + guard update reviewed explicitly.

## Unblocking Actions
- Provision Ollama and a human reviewer for Phase 3.
- Schedule soak/recovery drills in an isolated environment.
- Run remaining CI jobs locally or in GitHub Actions.
