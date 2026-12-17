# 12 — Metrics comparison

> **Phase-1 historical snapshot.** These are the phase-1 results, kept for history.
> Phase-2 final metrics and the current assessment are in
> [`19_next_phase_assessment.md`](19_next_phase_assessment.md) and
> [`15_retrieval_failure_analysis.md`](15_retrieval_failure_analysis.md) /
> [`18_ibm_unscoped.md`](18_ibm_unscoped.md), with report artifacts under
> `audit/implementation-next/phase2/` and `final-evals/`. In particular, the phase-1
> answerability and holdout numbers below are superseded by phase 2: IBM unscoped
> 0.901/0.783, answerability 298/303 rejected (FPR 1.7 %), 144/162 all-positive
> answerable, 135/146 answerable with hit@10 (TPR@hit10 92.5 %), and the 240-question
> validation subset 0.850/0.694. The 240-question set is an overlapping internal
> validation subset, not an independent holdout.

Corpus unchanged: 6,243 documents / 97,313 chunks, fingerprint
`97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`.

## Retrieval — scoped/unscoped hybrid, top-10

| Set | Baseline R@10 / MRR@10 | Final R@10 / MRR@10 | Delta |
|---|---:|---:|---:|
| IBM scoped 162 | 0.969 / 0.852 | 0.969 / 0.852 | 0 / 0 |
| IBM unscoped 162 | 0.802 / 0.651 | 0.802 / 0.647 | 0 / −0.004 |
| Spring Boot 33 | 0.879 / 0.679 | 0.879 / 0.679 | 0 / 0 |
| Spring Batch 23 | 0.957 / 0.922 | 0.957 / 0.922 | 0 / 0 |
| Chunking 29 | 0.862 / 0.776 | 0.862 / 0.776 | 0 / 0 |
| German free-form 35 | 0.657 / 0.507 | 0.657 / 0.507 | 0 / 0 |
| Cross-product 8 | 0.750 / 0.364 | **1.000 / 0.426** | **+0.250 / +0.062** |
| Unscoped mixed 20 | 0.950 / 0.888 | 0.950 / 0.888 | 0 / 0 |
| Holdout 240 (phase-1; overlapping validation subset) | 0.767 / 0.618 (prior recorded) | **0.771 / 0.634** | **+0.004 / +0.016** |

## Additional product sets

| Set | Baseline R/M | Final R/M | Delta |
|---|---:|---:|---:|
| PostgreSQL 20 | 0.350 / 0.241 | 0.350 / 0.241 | 0 / 0 |
| Docker 20 | 0.950 / 0.727 | 0.950 / 0.790 | 0 / +0.062 |
| Kubernetes 20 | 1.000 / 0.772 | 1.000 / 0.772 | 0 / 0 |
| Maven 20 | 0.750 / 0.529 | 0.800 / 0.675 | +0.050 / +0.146 |
| Gradle 20 | 0.900 / 0.475 | 0.950 / 0.575 | +0.050 / +0.100 |
| JUnit 20 | 0.700 / 0.512 | 0.700 / 0.512 | 0 / 0 |
| TypeScript 20 | 0.900 / 0.792 | 0.900 / 0.792 | 0 / 0 |
| Clean Code 20 | 0.650 / 0.607 | 0.650 / 0.607 | 0 / 0 |

## Answerability and latency

> Phase-1 historical values. Phase-2 final answerability is in
> [`19_next_phase_assessment.md`](19_next_phase_assessment.md) and the
> `phase2/final-extra/ibm-unscoped-negatives/` artifacts.

| Metric | Baseline | Final |
|---|---:|---:|
| Negative probes rejected (FPR) | 299/303 (1.3 %) | 299/303 (1.3 %) |
| Positive probes answerable @hit10 | 143/162 (96.9 %) | 143/162 (96.9 %) |
| IBM scoped p50/p95 ms | 82 / 145 | (one run) 214 p95; no extra work on scoped path |
| Cross-product p50/p95 ms | 230 / 439 | 424 p95 (single pass; rejected fusion was 1,284) |
| Mixed 20 p50/p95 ms | 147 / 295 | 225 p95 |
| Holdout p50/p95 ms | prior ~131 / 133 | 146 p95 |
| Default single-product path | unchanged | guard returns immediately when ≤1 product |

Eval p95 values are single-run comparisons on a shared workstation and include JVM/cache
state; they are directional, not a benchmark. Memory/RSS was not measured (FN-22).

## MCP surface / token budget

| Metric | Before | Final |
|---|---:|---:|
| Default MCP tools | 6 | **6** (unchanged) |
| `tools/list` JSON budget test (≤6,000 chars) | pass | **pass** |
| Brief `kb_search` 8-hit payload budget test (≤6,500 chars) | pass | **pass** |
| New additive root fields | — | `scope_strategy`, `scope_reason`; plan `platforms`, `versions`, `document_types`, `scope_strategy` |
| `kb_get_document` | text always duplicated | optional `format=structured|text|both`; focused brief overview ≤20 |

## Build / UI metrics

| Metric | Before | Final |
|---|---:|---:|
| Maven tests | 2,041 | **2,061** (0 failures, 13 skipped) |
| Frontend Vitest | 10 | **10** |
| Playwright E2E | 43 (prior audit) / 45 expected with 2 new | **45/45 PASS** |
| Test-count/docs/holdout/MCP-contract gates | OK | **OK** |
