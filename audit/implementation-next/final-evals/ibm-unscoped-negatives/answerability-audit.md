# Answerability audit

Probes: 303 (130 off-corpus, 170 near-miss, 0 ambiguous, 3 wrong-product, 0 insufficient-evidence, 40 German); paired positive rows: 146, paired negative rows: 303.

Positive denominators: all valid positives = 162 (answerable all = 144, TPR all = 88.9 %); positives with hit@10 = 146 (answerable with hit = 135, TPR@hit10 = 92.5 %).

Request contract (same mode, topK and snippet budget for positive and negative rows): mode=hybrid, topK=10, snippetTokens=1000; ignoreProduct=true, positive product policy=null (ignoreProduct); negative product policy=probe product when declared, else null.

Model provenance: Calibrated metrics (calibrated row and five-fold CV) come from an out-of-fold refit on this run's paired rows (trained_at=2026-12-17T05:32:58.967236693Z, training_rows=449), not from the shipped classpath model eval/answerability-model.properties (trained_at=2026-10-30T18:02:12.599300943Z, training_rows=460). The shipped model is only exercised when the configured rule is calibrated.

Per-kind, per-language and per-product FPR with Wilson 95 % intervals are written to `answerability.json` (`byKind`, `byLang`, `byProduct`, `falsePositiveRateCI`).

Threshold from the pre-registered 10:1 cost ratio (FP:FN), p >= cFP/(cFP+cFN): 0.9091.

Negative rows come from the supplied 303-probe set; positives are the gold questions whose expected passage reached the top 10. Every row uses `term_coverage_v1`, `term_coverage_v2`, `term_coverage_mixed`, `term_coverage_strict` and the calibrated out-of-fold probability on the same search result.

## Paired decisions (same run, same queries)

| Gate | TP | FP | FN | TN | FPR | TPR | Precision | Risk-coverage AUC |
|---|---|---|---|---|---|---|---|---|
| v1 | 135 | 102 | 11 | 201 | 33.7 % | 92.5 % | 57.0 % | 0.3840 |
| v2 | 118 | 28 | 28 | 275 | 9.2 % | 80.8 % | 80.8 % | 0.3546 |
| mixed | 135 | 55 | 11 | 248 | 18.2 % | 92.5 % | 71.1 % | 0.3517 |
| strict | 135 | 5 | 11 | 298 | 1.7 % | 92.5 % | 96.4 % | 0.3238 |
| calibrated | 52 | 1 | 94 | 302 | 0.3 % | 35.6 % | 98.1 % | 0.3443 |

## Calibrated five-fold CV (out-of-fold)

| Gate | FPR mean +- sd | TPR mean +- sd | Risk-coverage AUC mean +- sd |
|---|---|---|---|
| v1 | 33.7 % +- 6.4 % | 92.6 % +- 7.6 % | 0.3854 +- 0.0219 |
| v2 | 9.2 % +- 5.8 % | 80.9 % +- 6.0 % | 0.3573 +- 0.0169 |
| mixed | 18.2 % +- 8.6 % | 92.6 % +- 7.6 % | 0.3542 +- 0.0207 |
| strict | 1.7 % +- 2.3 % | 92.6 % +- 7.6 % | 0.3258 +- 0.0068 |
| calibrated | 0.3 % +- 0.7 % | 35.7 % +- 15.1 % | 0.3474 +- 0.0118 |

v1, v2, mixed and strict are fixed rules, so their fold spread is sampling noise, not fitted variance. Only the calibrated row is a model estimate.

| Fold | Positives | Negatives | FPR | TPR | Risk-coverage AUC |
|---|---|---|---|---|---|
| 1 | 30 | 61 | 0.0 % | 20.0 % | 0.3627 |
| 2 | 29 | 61 | 0.0 % | 41.4 % | 0.3554 |
| 3 | 29 | 61 | 1.6 % | 55.2 % | 0.3353 |
| 4 | 29 | 60 | 0.0 % | 41.4 % | 0.3465 |
| 5 | 29 | 60 | 0.0 % | 20.7 % | 0.3370 |
| mean +- sd | 146 | 303 | 0.3 % +- 0.7 % | 35.7 % +- 15.1 % | 0.3474 +- 0.0118 |

Brier score (OOF): 0.0794; AUROC: 0.9488; PR-AUC: 0.9104; risk-coverage AUC: 0.3443.

Best operating point with FPR <= 5 %: threshold 0.6818, FPR 5.0 %, TPR 74.0 %, precision 87.8 %.

At the 10:1 cost threshold: FPR 0.3 %, TPR 35.6 %, precision 98.1 %.

Acceptance (FPR <= 5 % at TPR >= 90 %): not met.

## Reliability (out-of-fold)

| Bin | n | Mean predicted | Observed positive |
|---|---|---|---|
| 0.0000-0.1000 | 223 | 0.0280 | 3.1 % |
| 0.1000-0.2000 | 39 | 0.1395 | 15.4 % |
| 0.2000-0.3000 | 24 | 0.2411 | 20.8 % |
| 0.3000-0.4000 | 8 | 0.3422 | 12.5 % |
| 0.4000-0.5000 | 10 | 0.4482 | 30.0 % |
| 0.5000-0.6000 | 13 | 0.5473 | 69.2 % |
| 0.6000-0.7000 | 12 | 0.6649 | 66.7 % |
| 0.7000-0.8000 | 23 | 0.7505 | 82.6 % |
| 0.8000-0.9000 | 37 | 0.8609 | 78.4 % |
| 0.9000-1.0000 | 60 | 0.9531 | 98.3 % |
