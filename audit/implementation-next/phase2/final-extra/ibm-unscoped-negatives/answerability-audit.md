# Answerability audit

Probes: 303 (130 off-corpus, 170 near-miss, 0 ambiguous, 3 wrong-product, 0 insufficient-evidence, 40 German); positive rows: 146, negative rows: 303.

Per-kind, per-language and per-product FPR with Wilson 95 % intervals are written to `answerability.json` (`byKind`, `byLang`, `byProduct`, `falsePositiveRateCI`).

Threshold from the pre-registered 10:1 cost ratio (FP:FN), p >= cFP/(cFP+cFN): 0.9091.

## Paired decisions (same run, same queries)

| Gate | TP | FP | FN | TN | FPR | TPR | Precision | Risk-coverage AUC |
|---|---|---|---|---|---|---|---|---|
| v1 | 135 | 105 | 11 | 198 | 34.7 % | 92.5 % | 56.3 % | 0.3886 |
| v2 | 118 | 29 | 28 | 274 | 9.6 % | 80.8 % | 80.3 % | 0.3561 |
| mixed | 135 | 55 | 11 | 248 | 18.2 % | 92.5 % | 71.1 % | 0.3528 |
| strict | 135 | 5 | 11 | 298 | 1.7 % | 92.5 % | 96.4 % | 0.3238 |
| calibrated | 59 | 0 | 87 | 303 | 0.0 % | 40.4 % | 100.0 % | 0.3401 |

## Calibrated five-fold CV (out-of-fold)

| Gate | FPR mean +- sd | TPR mean +- sd | Risk-coverage AUC mean +- sd |
|---|---|---|---|
| v1 | 34.7 % +- 5.6 % | 92.6 % +- 7.6 % | 0.3897 +- 0.0201 |
| v2 | 9.6 % +- 5.3 % | 80.9 % +- 6.0 % | 0.3587 +- 0.0194 |
| mixed | 18.2 % +- 8.6 % | 92.6 % +- 7.6 % | 0.3555 +- 0.0216 |
| strict | 1.7 % +- 2.3 % | 92.6 % +- 7.6 % | 0.3258 +- 0.0068 |
| calibrated | 0.0 % +- 0.0 % | 40.5 % +- 12.2 % | 0.3406 +- 0.0102 |

v1, v2, mixed and strict are fixed rules, so their fold spread is sampling noise, not fitted variance. Only the calibrated row is a model estimate.

| Fold | Positives | Negatives | FPR | TPR | Risk-coverage AUC |
|---|---|---|---|---|---|
| 1 | 30 | 61 | 0.0 % | 33.3 % | 0.3494 |
| 2 | 29 | 61 | 0.0 % | 48.3 % | 0.3512 |
| 3 | 29 | 61 | 0.0 % | 55.2 % | 0.3314 |
| 4 | 29 | 60 | 0.0 % | 41.4 % | 0.3419 |
| 5 | 29 | 60 | 0.0 % | 24.1 % | 0.3289 |
| mean +- sd | 146 | 303 | 0.0 % +- 0.0 % | 40.5 % +- 12.2 % | 0.3406 +- 0.0102 |

Brier score (OOF): 0.0758; AUROC: 0.9526; PR-AUC: 0.9226; risk-coverage AUC: 0.3401.

Best operating point with FPR <= 5 %: threshold 0.6282, FPR 5.0 %, TPR 78.8 %, precision 88.5 %.

At the 10:1 cost threshold: FPR 0.0 %, TPR 40.4 %, precision 100.0 %.

Acceptance (FPR <= 5 % at TPR >= 90 %): not met.

## Reliability (out-of-fold)

| Bin | n | Mean predicted | Observed positive |
|---|---|---|---|
| 0.0000-0.1000 | 223 | 0.0275 | 2.7 % |
| 0.1000-0.2000 | 46 | 0.1377 | 15.2 % |
| 0.2000-0.3000 | 19 | 0.2474 | 26.3 % |
| 0.3000-0.4000 | 5 | 0.3543 | 20.0 % |
| 0.4000-0.5000 | 9 | 0.4466 | 11.1 % |
| 0.5000-0.6000 | 12 | 0.5308 | 75.0 % |
| 0.6000-0.7000 | 10 | 0.6350 | 40.0 % |
| 0.7000-0.8000 | 25 | 0.7502 | 84.0 % |
| 0.8000-0.9000 | 38 | 0.8663 | 81.6 % |
| 0.9000-1.0000 | 62 | 0.9563 | 98.4 % |

Negative probes are the 300-entry set; positives are the gold questions whose expected passage reached the top 10. Every row uses `term_coverage_v1`, `term_coverage_v2`, `term_coverage_mixed`, `term_coverage_strict` and the calibrated out-of-fold probability on the same search result.
