# 05 — Retrieval experiments and results

All runs: same isolated corpus, fingerprint `97313:6243:24178:a20a…ff464a`,
`hybrid`, top-k 10, `ignore-product=true`, same eval fixtures.

## Experiments evaluated

| Experiment | What changed | Cross-product 8 (R/M) | Latency p95 | Decision |
|---|---|---:|---:|---|
| Baseline | existing auto-scope + evidence soft boost | 0.750 / 0.364 | 439 ms | reference |
| B — parallel product-scoped retrieval in SearchService + MultiQueryFusion | 3 retrieval passes (original + per product), RRF weights 1.0/0.8 | 0.750 / 0.437 | 1,284 ms | **Rejected**: no recall gain, ~2.9× latency, evidence/stages stayed from original list |
| C — in-index multi-product head coverage | after MMR, promote each named product absent from the window to fixed rank 3/4; top-1 untouched | **1.000 / 0.426** | 424 ms | **Adopted** (default on) |

Experiment C's scope-guard returns immediately unless the query names more than one
product and no explicit product filter is set. It reorders existing candidates only.

## Final comparison — evaluated sets

| Set | Baseline R/M | Final R/M | Delta R/M |
|---|---:|---:|---:|
| IBM scoped 162 | 0.969 / 0.852 | **0.969 / 0.852** | 0 / 0 (protected) |
| IBM unscoped 162 | 0.802 / 0.651 | 0.802 / 0.647 | 0 / −0.004 |
| Spring Boot 33 | 0.879 / 0.679 | **0.879 / 0.679** | 0 / 0 |
| Spring Batch 23 | 0.957 / 0.922 | **0.957 / 0.922** | 0 / 0 |
| Chunking 29 | 0.862 / 0.776 | **0.862 / 0.776** | 0 / 0 |
| German 35 | 0.657 / 0.507 | 0.657 / 0.507 | 0 / 0 |
| Cross-product 8 | 0.750 / 0.364 | **1.000 / 0.426** | **+0.250 / +0.062** |
| Unscoped 20 | 0.950 / 0.888 | **0.950 / 0.888** | 0 / 0 |
| **Holdout 240 (frozen, one confirmation)** | prior 0.767 / 0.618 | **0.771 / 0.634** | **+0.004 / +0.016** (vs prior recorded) |

Additional product sets affected by product recognition:

| Set | Baseline R/M | Final R/M | Delta |
|---|---:|---:|---:|
| Docker 20 | 0.950 / 0.727 | 0.950 / **0.790** | 0 / +0.062 |
| Maven 20 | 0.750 / 0.529 | **0.800 / 0.675** | +0.050 / +0.146 |
| Gradle 20 | 0.900 / 0.475 | **0.950 / 0.575** | +0.050 / +0.100 |
| Kubernetes 20 | 1.000 / 0.772 | 1.000 / 0.772 | 0 / 0 |
| JUnit 20 | 0.700 / 0.512 | 0.700 / 0.512 | 0 / 0 |
| TypeScript 20 | 0.900 / 0.792 | 0.900 / 0.792 | 0 / 0 |
| Clean Code 20 | 0.650 / 0.607 | 0.650 / 0.607 | 0 / 0 |
| PostgreSQL 20 | 0.350 / 0.241 | 0.350 / 0.241 | 0 / 0 (unresolved gap) |

### Regressions and trade-offs

1. **Spring Boot Testcontainers + JUnit question** initially dropped from rank 1 to
   miss (Spring Boot 0.879/0.679 → 0.848/0.649) because the new JUnit product signal
   auto-scoped a question whose target is the Spring Boot Testcontainers guide. Fixed
   by recognizing Testcontainers as a Spring Boot corpus signal, making the query
   multi-product and keeping the Spring Boot top hit. Re-run confirms **0.879/0.679**.
2. **IBM unscoped MRR −0.004** from two rank changes:
   - `cics-db2-attachment-tuning` 3 → 4 (multi-product head promotion);
   - `db2-sql-get-diagnostics` 1 → 2 (shared `SQLSTATE` no longer auto-scopes Db2).
   Both are intentional trade-offs; recall unchanged, scoped IBM unchanged. The
   PostgreSQL/SQLSTATE signal correctness is worth the small MRR delta; documented.
3. **PostgreSQL 0.350/0.241** is unchanged: all targets resolve, but many top-1 hits are
   the right PostgreSQL manual with the wrong section (generic database vocabulary).
   This remains open (FN-15), not hidden.
4. **German 0.657/0.507** unchanged (FN-14).
5. **IBM unscoped 0.90/0.75 target remains unreached** (0.802/0.647). No threshold was
   tuned on holdout.

## Answerability

Final negatives: **299/303 rejected (FPR 1.3 %)**, positives **143/162 answerable
(TPR@hit10 96.9 %)** — identical to baseline; gate thresholds unchanged. The product
mismatch rule is now offset-independent (unit-tested).
