# 33 — Evaluation and Answerability Metrics Audit

> Corrected for WP0 on 2026-12-18. Earlier versions of this report contained a
> superseded holdout fingerprint and unverified metric claims. The definitions,
> formulas, denominators, and values below reflect the current code and
> recorded WP0 evaluations.

## Purpose

Verify that the evaluation/answerability metrics are defined on explicit
populations, reproducible from report metadata, and not conflated across
retrieval-conditioned and end-to-end denominators.

## Metric definitions and current values

### Two positive populations — never mix them

| Metric | Formula | Independent holdout (160 Q, WP0) | Historical IBM unscoped run (162 Q) |
|---|---|---|---|
| `tprAll` | `answerableAll / positivesTotal` | 139 / 160 = **86.875 %** | 144 / 162 = 88.889 % |
| `tprGivenHit10` (also `truePositiveRate` on strict row) | `answerableWithHit / positivesWithHit` | 126 / 140 = **90.0 %** | 135 / 146 = 92.466 % |
| `supportAt1` (deprecated alias) | alias for `tprAll` | 0.86875 | 0.88889 |
| `supportAt5` (deprecated alias) | alias for `tprGivenHit10` | 0.9 | 0.92466 |
| `positivesTotal` | all valid positive questions | 160 | 162 |
| `answerableAll` | positives declared answerable | 139 | 144 |
| `positivesWithHit` | positives with a top-10 retrieval hit | 140 | 146 |
| `answerableWithHit` | hit positives declared answerable | 126 | 135 |

- **Retrieval-conditioned TPR (`tprGivenHit10`)** answers: given a relevant hit
  exists in the top-10 window, was the question answerable? Its denominator is
  only `positivesWithHit`.
- **End-to-end TPR (`tprAll`)** answers: across every valid positive question,
  including retrieval failures, what fraction did the system declare answerable?
- On the historical IBM set the 18 no-hit positives explain the gap between
  144/162 and 135/146; both numbers are correct for their own populations.

### Negative probes and strict gate

| Metric | Formula | Independent holdout (303 probes) | Historical IBM run (303 probes) |
|---|---|---|---|
| `probes` | total negative probes | 303 | 303 |
| `rejected` | correctly refused probes | 298 | 298 |
| `falsePositiveRate` / strict `fpr` | `fp / (fp + tn) = (probes - rejected) / probes` | 5 / 303 = **1.650 %** | 5 / 303 = 1.650 % |
| Wilson 95 % CI | FPR interval | **0.71–3.80 %** | 0.71–3.80 % |
| strict `tp / fp / fn / tn` | paired rows | 126 / 5 / 14 / 298 | 135 / 5 / 11 / 298 |
| strict `precision` | `tp / (tp + fp)` | 96.2 % | 96.4 % |
| strict `tpr` | `tp / (tp + fn)` (paired positive rows) | 90.0 % | 92.5 % |

`scripts/answerability-gate.sh` enforces absolute thresholds: FPR ≤ 10 % and
TPR ≥ 90 %, strict rule by default. The independent-holdout run passed with exit
0 (**GRÜN**).

The per-rule paired rows on the independent holdout (`answerability.json`)
were: `v1` 137/102/3/201 (FPR 33.7 %, TPR 97.9 %), `v2` 130/28/10/275 (9.2 %,
92.9 %), `mixed` 137/55/3/248 (18.2 %, 97.9 %), **`strict`
126/5/14/298 (1.65 %, 90.0 %)**, calibrated 61/2/79/301 (0.66 %, 43.6 %).
Calibrated is an opt-in out-of-fold refit, not the default gate; `modelNote`
records the refit provenance.

## Current implementation contract

- `EvalReport` records `recallAt1`, `recallAt5`, `recallAtK`, `mrrAtK` plus
  strict-substring `strictRecallAt*`/`strictMrrAtK`, p50/p95 latency, warmup,
  citation/term checks, scope counts, category rows, per-question results, and
  corpus/run-config metadata.
- `AnswerabilityAudit` writes `answerability.json` with the top-level
  `falsePositiveRate`/Wilson CI, positive denominators above, `tprAll`,
  `tprGivenHit10`, `positivesTotal`, `positivesWithHit`, `answerableAll`,
  `answerableWithHit`, deprecated `supportAt1`/`supportAt5` aliases, `rules`
  rows, `requestContract`, `modelNote`, and `byKind`/`byLang`/`byProduct`
  stratifications.
- Positive rows use the gold question product (honoring `ignoreProduct`);
  negative probes keep their declared probe product when present and are
  unscoped otherwise. Both rows share mode, topK, and snippet budget, recorded
  in `requestContract` (for WP0: mode `hybrid`, topK 10, snippet budget 1000,
  `ignoreProduct=false`).
- Strict answerability checks proper nouns against the top-5 evidence window
  and non-PROPER technical entities against the wider ten-hit head; fixed
  ten-hit gate window is independent of caller top-k.

## Reproducibility metadata

Every eval report must be compared only when the following match (enforced by
`scripts/eval-gate.sh` contract checks, plus corpus/content SHA checks):

| Dimension | WP0 independent-holdout value |
|---|---|
| `eval_file_sha256` | `292701a76b4a3da4d2c9f509ec1447441f9b5f276303f835d6fb3878a6033203` |
| `mode` / `topK` | `hybrid` / 10 |
| `ignoreProduct` | `false` (explicit gold product per question) |
| corpus `contentSha` | `a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a` |
| corpus counts / schema | 6,243 docs / 97,313 chunks / 63,798 sections; schema 12; generation 549; Derby rev 24,178 |
| embedding model | `multilingual-e5-base` |
| rerank model | `mmarco-mMiniLMv2-L12-H384-v1` for `spring-batch` only |
| question set | frozen independent holdout, 160 valid / 0 invalid |

Report paths for the current independent holdout:
`audit/implementation-next/wp0-evals/holdout-independent/`

## Protected baseline preservation (WP0 evidence)

No production retrieval/answerability code was modified in WP0. Fresh isolated
reruns on the frozen corpus with the current runtime reproduced 14 protected
positive eval sets exactly (Δ = 0.000000, well within ≤ 0.0005):
chunking 0.897/0.780, cross-product 1.000/0.443, German free-form 0.800/0.576,
Docker 0.950/0.790, Gradle 0.950/0.575, historical holdout 0.850/0.694, IBM
scoped 0.981/0.863, IBM unscoped 0.901/0.783, Kubernetes 1.000/0.772, Maven
0.800/0.675, PostgreSQL 0.900/0.604, Spring Batch 1.000/0.965, Spring Boot
0.879/0.679, unscoped-set 0.950/0.888; the negative-probe answerability set
also reproduced at FPR 1.65 % (5/303), TPR@hit10 92.47 % (135/146). Exact
commands/values are in [`wp0-metric-sheet.md`](wp0-metric-sheet.md).

**Known stale artifacts:** three stored schema-11 `final-evals` reports
(`clean-code-unscoped`, `junit-unscoped`, `typescript-unscoped`, generated
2026-12-16 before later runtime work) do not reproduce exactly under the
current runtime (clean-code 0.650/0.607 vs 0.650/0.606; JUnit 0.700/0.512 vs
0.700/0.474; TypeScript 0.900/0.792 vs 0.900/0.777). This is a pre-existing
stored-report discrepancy, not a WP0 code change; they are not claimed as
reproduced within 0.0005. Do not present the earlier unqualified claim that
"all 15 protected sets" were verified without this caveat.

## Documentation agreement and verification

`docs/SEARCH.md` and `docs/DEVELOPMENT.md` distinguish the frozen independent
160-question holdout (`questions-holdout-new.yaml`) from the overlapping
historical 240-question validation subset, and record the same metric
definitions and WP0 values. Guardrail checks:

```bash
bash scripts/answerability-gate.sh audit/implementation-next/wp0-evals/holdout-independent
bash scripts/check-holdout.sh
python3 scripts/holdout-independence-check.py
bash scripts/check-eval-fixtures.sh
bash scripts/check-docs.sh
bash scripts/check-anchors.sh
```

## Known limitations

- Independent holdout is one frozen 160-question evaluation; the WP0 result is
  a baseline, not a tuning target.
- Small-product document sets (`clean-code`, `db2-luw`, `zos`, `db2-zos`,
  `cics`, `cobol`, `hlasm`) are section/heading-disjoint only.
- Calibrated threshold rule remains opt-in and is not part of the default
  answerability gate.
- Other backlog limitations (snippet-only claim extraction, multi-sub conflict
  reporting, retention batch deletion, German uncovered aliases) are unchanged
  and out of WP0 scope.
