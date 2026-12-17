# Answerability audit

Probes: 303 (130 off-corpus, 170 near-miss, 0 ambiguous, 3 wrong-product, 0 insufficient-evidence, 40 German); positive rows: 130, negative rows: 303.

Per-kind, per-language and per-product FPR with Wilson 95 % intervals are written to `answerability.json` (`byKind`, `byLang`, `byProduct`, `falsePositiveRateCI`).

Threshold from the pre-registered 10:1 cost ratio (FP:FN), p >= cFP/(cFP+cFN): 0.9091.

## Paired decisions (same run, same queries)

| Gate | TP | FP | FN | TN | FPR | TPR | Precision | Risk-coverage AUC |
|---|---|---|---|---|---|---|---|---|
| v1 | 126 | 103 | 4 | 200 | 34.0 % | 96.9 % | 55.0 % | 0.4130 |
| v2 | 106 | 28 | 24 | 275 | 9.2 % | 81.5 % | 79.1 % | 0.3856 |
| mixed | 126 | 53 | 4 | 250 | 17.5 % | 96.9 % | 70.4 % | 0.3784 |
| strict | 126 | 4 | 4 | 299 | 1.3 % | 96.9 % | 96.9 % | 0.3502 |
| calibrated | 52 | 2 | 78 | 301 | 0.7 % | 40.0 % | 96.3 % | 0.3714 |

## Calibrated five-fold CV (out-of-fold)

| Gate | FPR mean +- sd | TPR mean +- sd | Risk-coverage AUC mean +- sd |
|---|---|---|---|
| v1 | 34.0 % +- 6.7 % | 96.9 % +- 3.2 % | 0.4163 +- 0.0223 |
| v2 | 9.2 % +- 3.2 % | 81.5 % +- 7.9 % | 0.3903 +- 0.0149 |
| mixed | 17.5 % +- 4.2 % | 96.9 % +- 3.2 % | 0.3832 +- 0.0139 |
| strict | 1.3 % +- 1.4 % | 96.9 % +- 3.2 % | 0.3536 +- 0.0026 |
| calibrated | 0.7 % +- 0.9 % | 40.0 % +- 7.5 % | 0.3737 +- 0.0190 |

v1, v2, mixed and strict are fixed rules, so their fold spread is sampling noise, not fitted variance. Only the calibrated row is a model estimate.

| Fold | Positives | Negatives | FPR | TPR | Risk-coverage AUC |
|---|---|---|---|---|---|
| 1 | 26 | 61 | 0.0 % | 42.3 % | 0.3597 |
| 2 | 26 | 61 | 0.0 % | 34.6 % | 0.3784 |
| 3 | 26 | 61 | 0.0 % | 30.8 % | 0.3658 |
| 4 | 26 | 60 | 1.7 % | 42.3 % | 0.4047 |
| 5 | 26 | 60 | 1.7 % | 50.0 % | 0.3597 |
| mean +- sd | 130 | 303 | 0.7 % +- 0.9 % | 40.0 % +- 7.5 % | 0.3737 +- 0.0190 |

Brier score (OOF): 0.0704; AUROC: 0.9495; PR-AUC: 0.9120; risk-coverage AUC: 0.3714.

Best operating point with FPR <= 5 %: threshold 0.6157, FPR 4.0 %, TPR 80.0 %, precision 89.7 %.

At the 10:1 cost threshold: FPR 0.7 %, TPR 40.0 %, precision 96.3 %.

Acceptance (FPR <= 5 % at TPR >= 90 %): not met.

## Reliability (out-of-fold)

| Bin | n | Mean predicted | Observed positive |
|---|---|---|---|
| 0.0000-0.1000 | 235 | 0.0273 | 3.4 % |
| 0.1000-0.2000 | 35 | 0.1504 | 5.7 % |
| 0.2000-0.3000 | 19 | 0.2342 | 21.1 % |
| 0.3000-0.4000 | 8 | 0.3478 | 50.0 % |
| 0.4000-0.5000 | 13 | 0.4535 | 46.2 % |
| 0.5000-0.6000 | 7 | 0.5366 | 28.6 % |
| 0.6000-0.7000 | 11 | 0.6496 | 63.6 % |
| 0.7000-0.8000 | 23 | 0.7541 | 87.0 % |
| 0.8000-0.9000 | 25 | 0.8703 | 92.0 % |
| 0.9000-1.0000 | 57 | 0.9553 | 94.7 % |

Negative probes are the 300-entry set; positives are the gold questions whose expected passage reached the top 10. Every row uses `term_coverage_v1`, `term_coverage_v2`, `term_coverage_mixed`, `term_coverage_strict` and the calibrated out-of-fold probability on the same search result.
