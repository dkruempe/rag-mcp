---
status: active
updated: 2026-10-30
supersedes: []
---

# Plan: answerability as a decision problem (2026-10-30)

Status: proposal. The gate exists (v1/v2/calibrated) and is measured on 300
hand-built probes. That is a regression guard, not a training set. This plan
turns the question "which gate is better" into "which decision minimises cost",
using traffic instead of synthetic probes.

## Objective

```
min_tau  E[cost] = c_FP * (1 - pi) * FPR(tau) + c_FN * pi * FNR(tau)
```

- `pi` = share of real queries the corpus can answer (unknown, must be measured)
- `c_FP / c_FN` = product decision, currently assumed 10:1
- `FPR`, `FNR` from labelled traffic, not from probes

Non-goals: another threshold tuned on the existing probes, a bigger static
model file, or a default switch before `pi` is known.

## Phase 0 - instrumentation (0.5-1 day)

`query_log` stores `ts, query_text, mode, top_doc_id, hit_count, latency_ms`.
That is not enough to estimate `pi` or to stratify.

- Add columns: `product`, `answerable`, `confidence`, `answerability_method`,
  `top_chunk_id`, `expanded_query`, `top_score`, `result_mode`.
- Derby migration: idempotent `ALTER TABLE ... ADD COLUMN` in the bootstrap path
  (the table already exists in production; `CREATE TABLE` alone is not enough).
- Keep the write path non-blocking: a logging failure must never fail a search.
- Test: repository round-trip for the new columns; search still succeeds when
  the log write throws.

Acceptance: `kb_stats` reports the new fields' fill rate; old rows stay readable
with NULLs.

## Phase 1 - measure `pi` (1 day)

Two independent estimates:

1. **Re-run sample**: draw 500 logged queries stratified by `mode` and `product`,
   re-run them through the current `SearchService`, and classify the top-5
   evidence. Report `pi` with a Wilson CI per stratum.
2. **Forward estimate**: after Phase 0 has a week of data, `pi` = share of
   queries with `answerable=true` under the *permissive* gate, corrected by the
   measured FPR of that gate.

Deliverable: `docs/PI-ESTIMATE.md` with the table, the CI and the sampling code.

Acceptance: `pi` known within +-5 pp for the dominant stratum. Decision gate:
if the strata differ by more than 30 pp, a single global `pi` is invalid and the
threshold must be per product.

## Phase 2 - labels from traffic (3-5 days)

- 500 queries from Phase 1's sample, plus 100 deliberately off-corpus queries
  typed by a human (not generated).
- Annotation guide with a single sentence: "answerable = at least one of the top-5
  passages states the asked fact". Include 20 worked examples.
- Two independent annotators (you + one LLM judge), then Cohen's kappa.
- Disagreements get a third adjudication pass and are kept as a `hard` stratum.

Deliverable: `docs/labels/traffic-2026-11.csv` + `docs/ANNOTATION-GUIDE.md`.

Acceptance: kappa >= 0.7 on the main stratum. If kappa < 0.7 the task is
underspecified: tighten the definition (e.g. "top-1 only") before training
anything. Do not proceed with a noisy label set.

## Phase 3 - decision (1-2 days)

- Fit nothing new. Evaluate v1, v2, calibrated on the *traffic* labels.
- Compute expected cost over `c_FP/c_FN in {3, 10, 30}` and `pi` from Phase 1.
- Pick the default; if the choice flips inside the sensitivity range, the gate
  is too fragile - go to Phase 4 instead of tuning.
- Paired bootstrap over queries for every difference; report CI, not point
  estimates.

Deliverable: `docs/decisions/2026-10-31-answerability.md` with the cost table and the chosen
default; config change only after that.

Acceptance: the chosen gate beats v1 on expected cost with a CI that excludes 0.

## Phase 4 - ranker before gate (1-2 weeks, parallel to 0-3)

The gate can only be as good as the ranking. Current state: cross-encoder for
`spring-batch` only (MRR 0.854 -> 0.941, p95 284 ms); IBM stays out because MRR
drops 0.858 -> 0.843.

- Evaluate the existing cross-encoder on IBM top-20 with a *product-aware* input
  (query + heading path + first 200 tokens), not the full chunk.
- Target: nDCG@10 +3 pp on IBM without p95 above 300 ms.
- If it does not move, stop and say so; do not add a second model.

Deliverable: eval report with paired bootstrap and latency; config flag per
product.

Acceptance: a measured gain with CI excluding 0, or a documented negative result.

## Phase 5 - drift monitoring (2-3 days)

- CUSUM on two streams: share of `answerable=true` per day, and the mean `p_hat`
  of the calibrated gate.
- Baseline from Phase 3's first two weeks; `h` tuned for ARL0 ~ 5000.
- Alert into the existing health-check mail path; runbook entry in
  `docs/OPERATIONS.md`.

Acceptance: a synthetic 30 % drift in `p_hat` is detected within 50 queries in a
replay test.

## Dependencies

| Phase | Depends on | Parallel with |
|---|---|---|
| 0 | - | 4 |
| 1 | 0 (or the re-run sample alone) | 4 |
| 2 | 1 | 4 |
| 3 | 1, 2 | 4 |
| 4 | - | 0-3 |
| 5 | 3 | - |

Phase 4 is independent and is the only phase that can improve the ceiling
rather than re-allocating errors.

## Risks

- **Label noise**: mitigated by kappa and the hard stratum; if kappa < 0.7 the
  plan stops at Phase 2.
- **Non-stationary `pi`**: the Spring appendix ingest will change the corpus and
  the mix. Re-measure `pi` after any full rescan; store the measurement date.
- **Circularity**: the current probes define near-miss as "anchor absent", which
  is also v2's rule. Traffic labels break that loop; do not train on probes.
- **Latency**: the ranker is the only phase with a p95 risk; the gate itself is
  already free.

## Immediate next step

Phase 0: add the log columns and the migration. It is small, unblocks `pi`, and
has no effect on ranking or on the gate.
