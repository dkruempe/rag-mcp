# Answerability audit

Probes: 303 (130 off-corpus, 170 near-miss, 0 ambiguous, 3 wrong-product, 0 insufficient-evidence, 40 German); paired positive rows: 140, paired negative rows: 303.

Positive denominators: all valid positives = 160 (answerable all = 139, TPR all = 86.9 %); positives with hit@10 = 140 (answerable with hit = 126, TPR@hit10 = 90.0 %).

Request contract (same mode, topK and snippet budget for positive and negative rows): mode=hybrid, topK=10, snippetTokens=1000; ignoreProduct=false, positive product policy=gold question product; negative product policy=probe product when declared, else null.

Model provenance: Calibrated metrics (calibrated row and five-fold CV) come from an out-of-fold refit on this run's paired rows (trained_at=2026-12-18T19:12:52.490738895Z, training_rows=443), not from the shipped classpath model eval/answerability-model.properties (trained_at=2026-10-30T18:02:12.599300943Z, training_rows=460). The shipped model is only exercised when the configured rule is calibrated.

Per-kind, per-language and per-product FPR with Wilson 95 % intervals are written to `answerability.json` (`byKind`, `byLang`, `byProduct`, `falsePositiveRateCI`).

Threshold from the pre-registered 10:1 cost ratio (FP:FN), p >= cFP/(cFP+cFN): 0.9091.

Negative rows come from the supplied 303-probe set; positives are the gold questions whose expected passage reached the top 10. Every row uses `term_coverage_v1`, `term_coverage_v2`, `term_coverage_mixed`, `term_coverage_strict` and the calibrated out-of-fold probability on the same search result.

## Paired decisions (same run, same queries)

| Gate | TP | FP | FN | TN | FPR | TPR | Precision | Risk-coverage AUC |
|---|---|---|---|---|---|---|---|---|
| v1 | 137 | 102 | 3 | 201 | 33.7 % | 97.9 % | 57.3 % | 0.3700 |
| v2 | 130 | 28 | 10 | 275 | 9.2 % | 92.9 % | 82.3 % | 0.3405 |
| mixed | 137 | 55 | 3 | 248 | 18.2 % | 97.9 % | 71.4 % | 0.3425 |
| strict | 126 | 5 | 14 | 298 | 1.7 % | 90.0 % | 96.2 % | 0.3391 |
| calibrated | 61 | 2 | 79 | 301 | 0.7 % | 43.6 % | 96.8 % | 0.3429 |

## Calibrated five-fold CV (out-of-fold)

| Gate | FPR mean +- sd | TPR mean +- sd | Risk-coverage AUC mean +- sd |
|---|---|---|---|
| v1 | 33.7 % +- 3.7 % | 97.9 % +- 2.0 % | 0.3726 +- 0.0235 |
| v2 | 9.2 % +- 1.8 % | 92.9 % +- 6.7 % | 0.3431 +- 0.0113 |
| mixed | 18.2 % +- 3.8 % | 97.9 % +- 2.0 % | 0.3453 +- 0.0109 |
| strict | 1.7 % +- 1.7 % | 90.0 % +- 6.9 % | 0.3432 +- 0.0154 |
| calibrated | 0.7 % +- 1.5 % | 43.6 % +- 17.0 % | 0.3433 +- 0.0147 |

v1, v2, mixed and strict are fixed rules, so their fold spread is sampling noise, not fitted variance. Only the calibrated row is a model estimate.

| Fold | Positives | Negatives | FPR | TPR | Risk-coverage AUC |
|---|---|---|---|---|---|
| 1 | 28 | 61 | 0.0 % | 28.6 % | 0.3659 |
| 2 | 28 | 61 | 3.3 % | 71.4 % | 0.3399 |
| 3 | 28 | 61 | 0.0 % | 46.4 % | 0.3359 |
| 4 | 28 | 60 | 0.0 % | 39.3 % | 0.3271 |
| 5 | 28 | 60 | 0.0 % | 32.1 % | 0.3480 |
| mean +- sd | 140 | 303 | 0.7 % +- 1.5 % | 43.6 % +- 17.0 % | 0.3433 +- 0.0147 |

Brier score (OOF): 0.0595; AUROC: 0.9669; PR-AUC: 0.9390; risk-coverage AUC: 0.3429.

Best operating point with FPR <= 5 %: threshold 0.5504, FPR 4.3 %, TPR 86.4 %, precision 90.3 %.

At the 10:1 cost threshold: FPR 0.7 %, TPR 43.6 %, precision 96.8 %.

Acceptance (FPR <= 5 % at TPR >= 90 %): not met.

## Reliability (out-of-fold)

| Bin | n | Mean predicted | Observed positive |
|---|---|---|---|
| 0.0000-0.1000 | 236 | 0.0189 | 1.3 % |
| 0.1000-0.2000 | 32 | 0.1430 | 3.1 % |
| 0.2000-0.3000 | 21 | 0.2482 | 33.3 % |
| 0.3000-0.4000 | 4 | 0.3329 | 50.0 % |
| 0.4000-0.5000 | 13 | 0.4386 | 46.2 % |
| 0.5000-0.6000 | 8 | 0.5540 | 50.0 % |
| 0.6000-0.7000 | 14 | 0.6512 | 85.7 % |
| 0.7000-0.8000 | 18 | 0.7548 | 77.8 % |
| 0.8000-0.9000 | 29 | 0.8684 | 86.2 % |
| 0.9000-1.0000 | 68 | 0.9575 | 97.1 % |
