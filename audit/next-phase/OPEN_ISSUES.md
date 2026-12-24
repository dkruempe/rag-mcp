# Open Issues — RAG-MCP Reliability Phase

_Updated: 2026-12-24 (after Phases 2–7 pass)_

## Resolved in the 2026-12-24 pass

| ID | Issue | Resolution |
|---|---|---|
| OI-08 | Prior status docs contained unverified claims / wrong metrics | RESOLVED (2026-12-24 verification pass) |
| OI-09 | Stray `eval/baseline/` at repo root | RESOLVED (moved to `/tmp/opencode/stray-eval-baseline-2026-12-24`) |
| OI-01 | Second independent holdout (≥200 q) missing | RESOLVED — 228 q + 30 companion probes frozen/guarded/evaluated (`03`) |
| OI-02 | Retrieval failure classification missing | RESOLVED — 34 misses classified (`03`, evidence file) |
| OI-04 | Answerability evaluation not re-run | RESOLVED — 303 + 30 probe evaluation, gate GRÜN on dev run (`05`) |
| OI-07 | Remaining maintainability refactors | Still DEFERRED (not resolved); status retained below |

## Still open / blocked

| ID | Issue | Severity | Status |
|---|---|---|---|
| OI-03 | Groundedness not evaluated (no answer provider, no ≥100 human-reviewed answers) | HIGH (plan gap) | **BLOCKED** — `provider=none`, no ollama binary, no listener on 127.0.0.1:11434; `04` |
| OI-05 | 24 h soak and several recovery scenarios not run (disk-full, DB crash, hard-kill mid-inference, incomplete source sync) | HIGH (plan gap) | **BLOCKED** — short soak and partial drills only; `07` |
| OI-06 | Installer suites, Playwright E2E, Docker image/compose, nightly ONNX not executed this session | MEDIUM | **BLOCKED** — `08` |
| OI-11 | Answerability strict gate accepts 8/10 ambiguous companion probes (30 % FPR on 30-probe set) and 1/10 near-miss | MEDIUM (design gap) | OPEN — term-coverage gate has no cross-product ambiguity detector; documented in `05`, no threshold change made |
| OI-12 | Retrieval weak on second holdout for Gradle (MRR 0.456), Home Assistant (0.466), Maven (R@10 0.583); generic headings cause misses | MEDIUM | OPEN — failure evidence in `03`; no tuning done on holdout |
| OI-13 | Second holdout questions are template-generated from headings (not human-authored domain gold) | MEDIUM (validity) | OPEN — methodology documented; human-authored extension/review recommended |
| OI-14 | Performance measured on shared host with cgroup/affinity, single runs; embedding memory not isolated; indexing throughput only on 20 synthetic docs | MEDIUM | OPEN — dedicated-environment repeat and heap/native breakdown recommended |
| OI-15 | Answerability evaluation gap: ingestion-failure case not part of a labeled answerability set | LOW | OPEN — noted in `05` |
| OI-10 | Working tree uncommitted; no commit/push made | INFO | OPEN (awaiting explicit authorization) |

## Maintainability debt (deferred from earlier pass)

- OI-07: `ProductEvidence.analyze` cognitive 73, `RankingOptimizer.screenDeltas`
  50, `SearchService.execute` 27, `KbProperties` 3,135 lines; 177
  `CognitiveComplexity` PMD findings (priority 3); residual
  `AnswerabilityGate.selectDecision` complexity 15 + literal/CollapsibleIf
  warnings.

## Prior-round issues still relevant (not re-implemented)

1. German unscoped retrieval below target (historical 0.657/0.507; scoped
   `de-freeform` 1.000/0.777; second holdout German R@10 0.800 / MRR 0.642).
2. IBM unscoped retrieval below target (historical 0.802/0.651).
3. db2-zos coverage codes-only.
4. PDF production rescan blocked (`--kb.full-rescan=true` required).
5. Retention apply blocked by default (dry-run).
6. Answer synthesis unavailable (`KB_ANSWER_PROVIDER none`).
7. Multi-query planner/fusion opt-in default false (neutral-to-negative measured).
