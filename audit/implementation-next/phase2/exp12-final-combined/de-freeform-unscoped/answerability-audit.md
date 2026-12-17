# Answerability audit

Probes: 303 (130 off-corpus, 170 near-miss, 0 ambiguous, 3 wrong-product, 0 insufficient-evidence, 40 German); positive rows: 28, negative rows: 303.

Per-kind, per-language and per-product FPR with Wilson 95 % intervals are written to `answerability.json` (`byKind`, `byLang`, `byProduct`, `falsePositiveRateCI`).

Threshold from the pre-registered 10:1 cost ratio (FP:FN), p >= cFP/(cFP+cFN): 0.9091.

## Paired decisions (same run, same queries)

| Gate | TP | FP | FN | TN | FPR | TPR | Precision | Risk-coverage AUC |
|---|---|---|---|---|---|---|---|---|
| v1 | 23 | 105 | 5 | 198 | 34.7 % | 82.1 % | 18.0 % | 0.9086 |
| v2 | 3 | 29 | 25 | 274 | 9.6 % | 10.7 % | 9.4 % | 0.9081 |
| mixed | 23 | 55 | 5 | 248 | 18.2 % | 82.1 % | 29.5 % | 0.8619 |
| strict | 23 | 5 | 5 | 298 | 1.7 % | 82.1 % | 82.1 % | 0.7736 |
| calibrated | 10 | 0 | 18 | 303 | 0.0 % | 35.7 % | 100.0 % | 0.7145 |

## Calibrated five-fold CV (out-of-fold)

| Gate | FPR mean +- sd | TPR mean +- sd | Risk-coverage AUC mean +- sd |
|---|---|---|---|
| v1 | 34.7 % +- 5.1 % | 81.3 % +- 14.3 % | 0.9028 +- 0.0206 |
| v2 | 9.6 % +- 3.5 % | 10.7 % +- 15.3 % | 0.9078 +- 0.0126 |
| mixed | 18.2 % +- 4.1 % | 81.3 % +- 14.3 % | 0.8549 +- 0.0242 |
| strict | 1.6 % +- 1.2 % | 81.3 % +- 14.3 % | 0.7740 +- 0.0160 |
| calibrated | 0.0 % +- 0.0 % | 34.7 % +- 22.4 % | 0.7194 +- 0.0191 |

v1, v2, mixed and strict are fixed rules, so their fold spread is sampling noise, not fitted variance. Only the calibrated row is a model estimate.

| Fold | Positives | Negatives | FPR | TPR | Risk-coverage AUC |
|---|---|---|---|---|---|
| 1 | 6 | 61 | 0.0 % | 16.7 % | 0.7149 |
| 2 | 6 | 61 | 0.0 % | 50.0 % | 0.7010 |
| 3 | 6 | 61 | 0.0 % | 66.7 % | 0.7034 |
| 4 | 5 | 60 | 0.0 % | 20.0 % | 0.7326 |
| 5 | 5 | 60 | 0.0 % | 20.0 % | 0.7452 |
| mean +- sd | 28 | 303 | 0.0 % +- 0.0 % | 34.7 % +- 22.4 % | 0.7194 +- 0.0191 |

Brier score (OOF): 0.0181; AUROC: 0.9909; PR-AUC: 0.9378; risk-coverage AUC: 0.7145.

Best operating point with FPR <= 5 %: threshold 0.1869, FPR 4.0 %, TPR 96.4 %, precision 69.2 %.

At the 10:1 cost threshold: FPR 0.0 %, TPR 35.7 %, precision 100.0 %.

Acceptance (FPR <= 5 % at TPR >= 90 %): met.

## Reliability (out-of-fold)

| Bin | n | Mean predicted | Observed positive |
|---|---|---|---|
| 0.0000-0.1000 | 286 | 0.0079 | 0.3 % |
| 0.1000-0.2000 | 8 | 0.1391 | 12.5 % |
| 0.2000-0.3000 | 5 | 0.2335 | 20.0 % |
| 0.3000-0.4000 | 3 | 0.3645 | 0.0 % |
| 0.4000-0.5000 | 3 | 0.4331 | 66.7 % |
| 0.5000-0.6000 | 2 | 0.5573 | 50.0 % |
| 0.6000-0.7000 | 4 | 0.6361 | 75.0 % |
| 0.7000-0.8000 | 3 | 0.7508 | 66.7 % |
| 0.8000-0.9000 | 5 | 0.8337 | 100.0 % |
| 0.9000-1.0000 | 12 | 0.9549 | 100.0 % |

Negative probes are the 300-entry set; positives are the gold questions whose expected passage reached the top 10. Every row uses `term_coverage_v1`, `term_coverage_v2`, `term_coverage_mixed`, `term_coverage_strict` and the calibrated out-of-fold probability on the same search result.
