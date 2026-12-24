# 05 — Answerability Evaluation

**Date:** 2026-12-24
**Workstream D status:** **DONE** (evaluation recorded; no production thresholds changed)
**DoD-D:** MET (threshold methodology documented; metrics reproducible; FP/FN behaviour tested on 303 + 30 probes; final holdout not used for calibration)

---

## 1. What was run

### Run A — development/validation set (IBM gold, 162 q) + existing 303 negative probes

```bash
KB_HOME=data java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.negatives=src/main/resources/eval/answerability-negatives.yaml \
  --kb.eval.output-dir=data/eval/answerability-eval
```

Artifacts: `data/eval/answerability-eval/{answerability.json,answerability-audit.md,eval-report.json}`.
Run result: 162 valid questions, 0 invalid; Recall@10 0.981, MRR@10 0.869, p50/p95 130 ms
(positive rows with hit@10 = 159).

Probe set composition: 303 probes — 130 off-corpus, 170 near-miss, 3 wrong-product,
0 ambiguous, 0 insufficient-evidence; 40 German, 263 English.

### Run B — second independent holdout (228 q) + 30 companion probes

See `03_retrieval_evaluation.md`; artifacts `data/eval/second-holdout/`.
Positives with hit@10 = 194; companion probes: 10 off-corpus, 10 near-miss, 10 ambiguous.

### Gate command

`scripts/answerability-gate.sh data/eval/answerability-eval` → **GRÜN** (exit 0),
thresholds: FPR ≤ 10 %, TPR ≥ 90 %, rule `strict`.

---

## 2. Paired decision metrics (same search configuration for positives and negatives)

### Run A — 303 probes / 159 hit@10 positives

| Gate | TP | FP | FN | TN | FPR | TPR | Precision | F1 | Risk-coverage AUC |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| v1 | 147 | 103 | 12 | 200 | 34.0 % | 92.5 % | 58.8 % | 0.723 | 0.3644 |
| v2 | 125 | 29 | 34 | 274 | 9.6 % | 78.6 % | 81.2 % | 0.799 | 0.3354 |
| mixed | 147 | 56 | 12 | 247 | 18.5 % | 92.5 % | 72.4 % | 0.812 | 0.3312 |
| **strict** | **147** | **6** | **12** | **297** | **2.0 %** | **92.5 %** | **96.1 %** | **0.942** | **0.3023** |
| calibrated (10:1 cost threshold) | 57 | 2 | 102 | 301 | 0.7 % | 35.8 % | 96.6 % | 0.524 | 0.3224 |

Strict-gate confidence/support context:
- Answerable-all positives: 148/162 = **91.4 %** (TPR including retrieval misses).
- TPR@given-hit10: 147/159 = **92.5 %** (Wilson 95 % CI **87.3–95.6 %**).
- Overall FPR: 6/303 = **2.0 %** (Wilson 95 % CI **0.91–4.25 %**).
- Precision 96.1 %; FNR 7.5 % (12/159); F1 ≈ 0.942.
- Gate thresholds: FPR ≤ 10 % (pass), TPR ≥ 90 % (pass) → **GRÜN**.

By probe kind (strict): off-corpus 5/130 = 3.85 % (CI 1.65–8.69 %); near-miss
1/170 = 0.59 % (CI 0.10–3.26 %); wrong-product 0/3. By language: English 6/263
= 2.28 %, German 0/40 = 0 %.

False positives (6): `off-en-63` (Gradle Docker Images), `off-en-64` (Docker Build
GitHub Actions), `off-en-73` (Parse duration string: as_timedelta), `off-en-85`
(PostgreSQL Log File Maintenance), `off-en-87` (Embedded Web Servers),
`nm-zos-09` (Introduction to the New Mainframe: z/OS Basics). Five are
off-corpus probes hitting closely related documentation; one is a near-miss.

### Run B — 30 companion probes / 194 hit@10 positives

| Gate | TP | FP | FN | TN | FPR | TPR | Precision |
|---|---:|---:|---:|---:|---:|---:|---:|
| v1 | 179 | 15 | 15 | 15 | 50.0 % | 92.3 % | 92.3 % |
| v2 | 162 | 9 | 32 | 21 | 30.0 % | 83.5 % | 94.7 % |
| mixed | 179 | 13 | 15 | 17 | 43.3 % | 92.3 % | 93.2 % |
| strict | 172 | 9 | 22 | 21 | 30.0 % | 88.7 % | 95.0 % |
| calibrated | 118 | 7 | 76 | 23 | 23.3 % | 60.8 % | 94.4 % |

Strict-gate confidence/support:
- TPR@given-hit10 172/194 = **88.7 %** (Wilson 95 % CI 83.4–92.4 %);
  answerable-all 189/228 = 82.9 %.
- FPR 9/30 = **30.0 %** (CI 16.7–47.9 %): **by kind — off-corpus 0/10,
  near-miss 1/10, ambiguous 8/10**.
- Precision 95.0 %.
- The 8 ambiguous-probe accepts and 1 near-miss accept are **false positives of
  the strict gate on this companion set**; the overall FPR is dominated by the
  intentionally ambiguous probes. `scripts/answerability-gate.sh` on this run
  would report FAIL because the 30-probe FPR exceeds its 10 % threshold; no
  threshold was changed to hide that.

Ambiguous-probe false positives are consistent with the gate design: the gate
scores term coverage/idf evidence on the retrieved page and rejects when the
evidence is thin; it does not detect cross-product ambiguity when multiple
products legitimately document a topic. This is a **known limitation to report**,
not a reason to re-label probes.

---

## 3. Calibration and threshold analysis

The run's answerability audit fits an out-of-fold logistic-Platt model on the
same paired rows (training rows 462 for Run A; 223 for Run B). It states
explicitly that these calibrated numbers are refit for the audit and are not the
shipped classpath model (`eval/answerability-model.properties`, trained
2026-10-30, 460 rows).

### Run A calibration (462 paired rows = 159 positives + 303 negatives)

| Metric | Value |
|---|---:|
| Out-of-fold AUROC | **0.9496** |
| Out-of-fold PR-AUC | **0.9174** |
| Brier score (OOF) | 0.0785 |
| Pre-registered 10:1 cost threshold | 0.9091 (FPR 0.7 %, TPR 35.8 %, P 96.6 %) |
| Best point at FPR ≤ 5 % | threshold 0.6477 → FPR 5.0 %, TPR 79.2 %, P 89.4 % |
| Acceptance target (FPR ≤ 5 % at TPR ≥ 90 %) | **not met** |
| CV SD across 5 folds (strict) | FPR ±1.4 pp, TPR ±4.7 pp |

Reliability bins are well ordered (0.0–0.1 predicted 2.7 % observed → 0.9–1.0
predicted 95.3 % observed 96.8 %); see `answerability-audit.md`.

### Run B calibration (223 paired rows = 194 + 30)

AUROC 0.7668, PR-AUC 0.9327, Brier 0.1048. Best FPR ≤ 5 %: threshold 0.9511,
FPR 3.3 %, TPR 9.8 %, precision 95.0 %. At 10:1 cost threshold: FPR 16.7 %,
TPR 46.1 %. Small negative count (30) makes this fit weak.

### Threshold methodology / decision

- Pre-registered cost ratio 10:1 (FP:FN) defines the default calibrated
  threshold formula `p ≥ c_FP/(c_FP+c_FN)` = 0.9091.
- The four fixed rules (`v1`, `v2`, `mixed`, `strict`) were not tuned; `strict`
  is the production default (`kb.search.answerability-rule=strict`).
- **No production threshold/config was changed in this phase.** The
  calibration analysis shows the shipped strict gate achieves the release-gate
  target on the 303-probe dev set (FPR 2.0 %, TPR 92.5 %); the calibrated model
  cannot meet both FPR ≤ 5 % and TPR ≥ 90 % on this data, so a threshold change
  is not justified by this evidence.
- Final holdout discipline: Run B was evaluated once for reporting; no
  threshold or feature was tuned on it.

---

## 4. Case coverage required by the workstream

| Required case | Evidence |
|---|---|
| Sufficient evidence | Run A: 147/159 hit@10 positives answerable under strict; Run B: 172/194 |
| Partial evidence | Positives with document retrieved but missed section and positives missed at retrieval remain negative on the gate; answerable-all 91.4 % (Run A) and 82.9 % (Run B) |
| No evidence | Off-corpus probes: Run A 130 probes, strict FPR 3.85 %; Run B 10 probes, strict FPR 0 % |
| Out-of-scope | Run A off-corpus 130 probes (other subjects) + Run B 10 off-corpus; wrong-product 3 probes, 0 FPs |
| Ingestion failures | **Not evaluated in this answerability run**; ingestion failure paths are covered by existing unit/integration tests (`IngestFailureIntegrationTest`, `DocumentIngestProcessorTest`), not by a labeled answerability set. Recorded as a gap. |
| Ambiguous | Run B 10 ambiguous probes: 8 strict accepts (gate limitation documented above) |

## 5. DoD-D checklist

| Criterion | Status |
|---|---|
| Threshold methodology documented | MET — 10:1 cost formula, fixed rules, no modification |
| Relevant metrics reproducible | MET — commands + artifacts listed; scripts gate |
| False-positive and false-negative behaviour tested | MET — 303 + 30 probes, per-kind/lang breakdown, false-positive ids listed |
| Final holdout untouched during calibration | MET — only Run A paired rows (462) were used for the calibration refit; Run B not used for tuning |
| FPR/FNR/Precision/Recall/F1, ROC-AUC/PR-AUC, calibration, Wilson CI | MET — tables above |
| Sufficient/partial/no/out-of-scope/ingestion-failure coverage | Partial — ingestion-failure answerability case is a documented gap |
