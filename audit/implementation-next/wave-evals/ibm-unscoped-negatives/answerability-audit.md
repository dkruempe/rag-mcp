# Answerability audit

Probes: 303 (130 off-corpus, 170 near-miss, 0 ambiguous, 3 wrong-product, 0 insufficient-evidence, 40 German); paired positive rows: 146, paired negative rows: 303.

Positive denominators: all valid positives = 162 (answerable all = 144, TPR all = 88.9 %); positives with hit@10 = 146 (answerable with hit = 135, TPR@hit10 = 92.5 %).

Request contract (same for positive and negative rows): mode=hybrid, topK=10, snippetTokens=1000, ignoreProduct=true, productPolicy=null (ignoreProduct).

Model provenance: Calibrated metrics (calibrated row and five-fold CV) come from an out-of-fold refit on this run's paired rows (trained_at=2026-12-17T05:10:20.837105276Z, training_rows=449), not from the shipped classpath model eval/answerability-model.properties (trained_at=2026-10-30T18:02:12.599300943Z, training_rows=460). The shipped model is only exercised when the configured rule is calibrated.

Per-kind, per-language and per-product FPR with Wilson 95 % intervals are written to `answerability.json` (`byKind`, `byLang`, `byProduct`, `falsePositiveRateCI`).

Threshold from the pre-registered 10:1 cost ratio (FP:FN), p >= cFP/(cFP+cFN): 0.9091.

Negative rows come from the supplied 303-probe set; positives are the gold questions whose expected passage reached the top 10. Every row uses `term_coverage_v1`, `term_coverage_v2`, `term_coverage_mixed`, `term_coverage_strict` and the calibrated out-of-fold probability on the same search result.

## Paired decisions (same run, same queries)

| Gate | TP | FP | FN | TN | FPR | TPR | Precision | Risk-coverage AUC |
|---|---|---|---|---|---|---|---|---|
| v1 | 135 | 100 | 11 | 203 | 33.0 % | 92.5 % | 57.4 % | 0.3944 |
| v2 | 118 | 29 | 28 | 274 | 9.6 % | 80.8 % | 80.3 % | 0.3553 |
| mixed | 135 | 52 | 11 | 251 | 17.2 % | 92.5 % | 72.2 % | 0.3516 |
| strict | 135 | 9 | 11 | 294 | 3.0 % | 92.5 % | 93.8 % | 0.3286 |
| calibrated | 38 | 0 | 108 | 303 | 0.0 % | 26.0 % | 100.0 % | 0.3579 |

## Calibrated five-fold CV (out-of-fold)

| Gate | FPR mean +- sd | TPR mean +- sd | Risk-coverage AUC mean +- sd |
|---|---|---|---|
| v1 | 33.0 % +- 5.2 % | 92.6 % +- 7.6 % | 0.3950 +- 0.0240 |
| v2 | 9.6 % +- 5.0 % | 80.9 % +- 6.0 % | 0.3579 +- 0.0161 |
| mixed | 17.2 % +- 6.5 % | 92.6 % +- 7.6 % | 0.3543 +- 0.0178 |
| strict | 3.0 % +- 2.2 % | 92.6 % +- 7.6 % | 0.3312 +- 0.0115 |
| calibrated | 0.0 % +- 0.0 % | 26.1 % +- 15.6 % | 0.3609 +- 0.0138 |

v1, v2, mixed and strict are fixed rules, so their fold spread is sampling noise, not fitted variance. Only the calibrated row is a model estimate.

| Fold | Positives | Negatives | FPR | TPR | Risk-coverage AUC |
|---|---|---|---|---|---|
| 1 | 30 | 61 | 0.0 % | 13.3 % | 0.3839 |
| 2 | 29 | 61 | 0.0 % | 24.1 % | 0.3629 |
| 3 | 29 | 61 | 0.0 % | 48.3 % | 0.3512 |
| 4 | 29 | 60 | 0.0 % | 34.5 % | 0.3558 |
| 5 | 29 | 60 | 0.0 % | 10.3 % | 0.3507 |
| mean +- sd | 146 | 303 | 0.0 % +- 0.0 % | 26.1 % +- 15.6 % | 0.3609 +- 0.0138 |

Brier score (OOF): 0.0918; AUROC: 0.9349; PR-AUC: 0.8739; risk-coverage AUC: 0.3579.

Best operating point with FPR <= 5 %: threshold 0.7606, FPR 5.0 %, TPR 56.8 %, precision 84.7 %.

At the 10:1 cost threshold: FPR 0.0 %, TPR 26.0 %, precision 100.0 %.

Acceptance (FPR <= 5 % at TPR >= 90 %): not met.

## Reliability (out-of-fold)

| Bin | n | Mean predicted | Observed positive |
|---|---|---|---|
| 0.0000-0.1000 | 203 | 0.0271 | 2.5 % |
| 0.1000-0.2000 | 49 | 0.1395 | 16.3 % |
| 0.2000-0.3000 | 28 | 0.2396 | 14.3 % |
| 0.3000-0.4000 | 12 | 0.3502 | 25.0 % |
| 0.4000-0.5000 | 8 | 0.4278 | 62.5 % |
| 0.5000-0.6000 | 12 | 0.5536 | 75.0 % |
| 0.6000-0.7000 | 29 | 0.6600 | 75.9 % |
| 0.7000-0.8000 | 26 | 0.7628 | 65.4 % |
| 0.8000-0.9000 | 41 | 0.8478 | 82.9 % |
| 0.9000-1.0000 | 41 | 0.9490 | 95.1 % |
