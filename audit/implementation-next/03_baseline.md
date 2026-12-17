# 03 — Baseline and evaluation

## Reproducibility

| Item | Value |
|---|---|
| Build | `target/kb.jar` 0.3.0 from `aea408e` (plus baseline config) |
| Isolated home | `/home/dominik/kb-impl-baseline` (copied `derby`, `lucene`, `models`) |
| Corpus fingerprint | `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a` |
| Documents / chunks | 6,243 / 97,313 |
| Search mode | hybrid, top-k 10, snippet tokens default; `ignore-product=true` for unscoped sets |
| Evaluation sets | `src/main/resources/eval/*.yaml`; hashes stored in each `eval-report.json` |
| Holdout | `src/main/resources/eval/holdout/questions-holdout.yaml`, SHA-256 `a7b26905…27e57a`; not used for tuning |

The evaluation corpus was identical for baseline and final runs. `./data` was not touched;
the isolated home's Derby/Lucene files were copied read-only from the workspace's
historical, already-migrated corpus. No gold labels or holdout questions were changed.

## Baseline metrics (2026-12-16, before changes)

| Set | Questions | Recall@10 | MRR@10 | Strict R/M | Citation resolvable | p50/p95 ms |
|---|---:|---:|---:|---:|---:|---:|
| IBM scoped | 162 | 0.969 | 0.852 | 0.951 / 0.838 | 157/157 | 82 / 145 |
| IBM unscoped | 162 | 0.802 | 0.651 | 0.784 / 0.637 | 130/130 | 83 / 158 |
| Spring Boot (`questions.yaml`) | 33 | 0.879 | 0.679 | 0.879 / 0.679 | 29/29 | 75 / 127 |
| Spring Batch | 23 | 0.957 | 0.922 | 0.957 / 0.922 | 22/22 | 144 / 213 |
| IBM chunking | 29 | 0.862 | 0.776 | 0.862 / 0.727 | 25/25 | 102 / 342 |
| German free-form | 35 | 0.657 | 0.507 | 0.657 / 0.507 | 23/23 | 93 / 187 |
| Cross-product | 8 | 0.750 | 0.364 | 0.750 / 0.364 | 6/6 | 230 / 439 |
| Unscoped mixed (`questions-unscoped.yaml`) | 20 | 0.950 | 0.888 | 0.900 / 0.800 | 19/19 | 147 / 295 |

### Additional indexed product sets (baseline, unscoped)

| Set | Recall@10 | MRR@10 |
|---|---:|---:|
| PostgreSQL | 0.350 | 0.241 |
| Docker | 0.950 | 0.727 |
| Kubernetes | 1.000 | 0.772 |
| Maven | 0.750 | 0.529 |
| Gradle | 0.900 | 0.475 |
| JUnit | 0.700 | 0.512 |
| TypeScript | 0.900 | 0.792 |
| Clean Code | 0.650 | 0.607 |

### Answerability (IBM unscoped run, 303 negatives)

| Metric | Baseline |
|---|---:|
| Negatives rejected | 299/303 (FPR 1.3 %) |
| Positives answerable @hit10 | 143/162 (96.9 %) |

### Historical holdout reference (not re-tuned)

Prior recorded holdout after the ProductEvidence/soft-boost wave: **0.767 / 0.618** on the
same fingerprint and frozen SHA. It was not used to choose any parameter in this round.

### Token / resource measurements

- MCP JSON budgets are enforced by contract tests: default brief search ≤6,500 chars,
  `tools/list` ≤6,000 chars; both pass on the final code.
- RSS/heap soak and per-prompt MCP token distributions were **not measured** in this
  session (FN-22). One prior audit reported 2.6–3.1 GB working RSS on the large dev
  corpus; that number is historical and not a measurement of this change.

## Files

- Baseline reports: `audit/implementation-next/baseline-evals/*/eval-report.{json,md}`,
  `baseline-evals-extra/*/eval-report.{json,md}`.
- Final reports: `audit/implementation-next/final-evals/*/eval-report.{json,md}`.
