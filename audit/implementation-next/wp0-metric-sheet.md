# WP0 Metric Sheet — Independent Holdout Evaluation (2026-12-18)

## Scope and isolation

- **Scope:** WP0 only — frozen independent holdout, guardrails, isolated evaluation.
  No WP1 ranking, retrieval, answerability, ingestion, or production-code changes
  (`src/main/java/**` and `frontend/**` untouched).
- **Isolated home:** `/home/dominik/kb-wp0-home` (copy of the frozen corpus; the
  production baseline `/home/dominik/kb-impl-baseline` was never modified).
- **Runtime:** `target/kb.jar` 0.3.0, jar commit `85973af`, schema **12**, Java 21.
- **Frozen corpus:** content SHA-256
  `a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`
  (fingerprint `97313:6243:24178:a20a203e…ff464a`), 6,243 documents,
  97,313 chunks, 63,798 sections, Derby rev 24,178, Lucene generation 549.
- **Models:** `multilingual-e5-base`; `mmarco-mMiniLMv2-L12-H384-v1` rerank
  (`rerankProducts=[spring-batch]`); ONNX guardrails active (`threads=2`,
  `batch-size=8`).
- **Run contract:** `hybrid`, top-k 10, snippet tokens 1000, explicit per-question
  gold product (`ignoreProduct=false`), answerability rule `strict`.

## Frozen independent holdout

| Item | Value |
|---|---|
| File | `src/main/resources/eval/holdout/questions-holdout-new.yaml` |
| SHA-256 (YAML bytes) | `292701a76b4a3da4d2c9f509ec1447441f9b5f276303f835d6fb3878a6033203` |
| Manifest | `holdout.sha256` lists old `a7b26905…27e57a` and new `292701a7…6033203` |
| Questions | 160 unique (160 valid, 0 invalid), 17 product quotas |
| Categories | 110 `identifier`, 40 `en-natural`, 10 `de-paraphrase` (150 English, 10 German) |
| Independence | 0 ID/text overlap with 846 development IDs in 78 mirrored files (1,942 entries) and the historical 240-question holdout; all targets section/heading-disjoint; document-disjoint where the product has document-free docs |
| Small-source caveat | `clean-code`, `db2-luw`, `zos`, `db2-zos`, `cics`, `cobol`, `hlasm` are section/heading-disjoint only (every document is touched by dev) — never claim document-disjointness there |
| Historical holdout | `questions-holdout.yaml` (240 questions, `a7b26905…27e57a`) retained unchanged as overlapping validation subset, not independent |

## Retrieval metrics (independent holdout, 160 questions)

| Metric | Value |
|---|---:|
| Recall@1 / Recall@5 / Recall@10 | 0.700 / 0.856 / **0.875** |
| MRR@10 | **0.765** (0.764556) |
| Strict substring Recall@1 / @5 / @10 | 0.713 / 0.863 / 0.881 |
| Strict substring MRR@10 | 0.774 (0.773931) |
| Citations resolvable | 140/140 (100.0 %) |
| Expected terms found | 140/140 (100.0 %) |
| p50 / p95 latency | 83 ms / 291 ms (warmup 5,858 ms excluded) |
| Scope false positives | 0/160 explicit-scoped questions |

| Category | Q | Recall@10 | MRR@10 |
|---|---:|---:|---:|
| `identifier` | 110 | 0.918 | 0.823 |
| `en-natural` | 40 | 0.825 | 0.675 |
| `de-paraphrase` | 10 | 0.600 | 0.483 |

| Product (quota) | R@10 | MRR@10 | Product (quota) | R@10 | MRR@10 |
|---|---:|---:|---|---:|---:|
| spring-boot (15) | 0.800 | 0.656 | clean-code (5) | 0.800 | 0.350 |
| spring-batch (10) | 0.700 | 0.514 | db2-luw (13) | 1.000 | 1.000 |
| postgresql (13) | 0.846 | 0.615 | zos (8) | 0.875 | 0.875 |
| docker (10) | 0.900 | 0.744 | db2-zos (4) | 1.000 | 1.000 |
| kubernetes (10) | 1.000 | 0.950 | cics (11) | 1.000 | 1.000 |
| maven (8) | 0.875 | 0.812 | cobol (10) | 1.000 | 1.000 |
| gradle (8) | 0.875 | 0.609 | hlasm (6) | 1.000 | 1.000 |
| junit (8) | 0.750 | 0.625 | home-assistant (13) | 0.769 | 0.560 |
| typescript (8) | 0.750 | 0.750 | | | |

## Answerability gate (303 negative probes + 160 positives)

| Population / gate | Result |
|---|---|
| Negative probes rejected | 298/303, FPR **1.65 %** (Wilson 95 % CI 0.71–3.80 %) |
| End-to-end positives (`tprAll`) | 139/160 = **86.9 %** |
| Retrieval-conditioned (`tprGivenHit10`) | 126/140 = **90.0 %** (140 positives with target in top-10) |
| Strict row (TP/FP/FN/TN) | 126 / 5 / 14 / 298; FPR 1.65 %, TPR 90.0 %, precision 96.2 % |
| `scripts/answerability-gate.sh` | **GRÜN** (exit 0; FPR ≤ 10 %, TPR ≥ 90 %) |
| Deprecated aliases | `supportAt1` = `tprAll`; `supportAt5` = `tprGivenHit10` |

Answerability stratifications (`byKind`, `byLang`, `byProduct`) are in
`answerability.json`; the paired-rule table and CV/model provenance are in
`answerability-audit.md`. Calibrated row is opt-in and not the default gate.

## Protected baselines (fresh rerun on the same isolated corpus)

Fresh WP0 runs reproduced 14 protected positive sets plus the 303-probe answerability
set with **Δ = 0.000000** (threshold ≤ 0.0005): German 0.800/0.576; PostgreSQL
0.900/0.604; IBM unscoped 0.901/0.783; IBM scoped 0.981/0.863; Spring Batch
1.000/0.965; chunking 0.897/0.780; unscoped/mixed 0.950/0.888; cross-product
1.000/0.443; historical holdout 0.850/0.694 (overlapping subset); Spring Boot
0.879/0.679; Docker 0.950/0.790; Gradle 0.950/0.575; Kubernetes 1.000/0.772;
Maven 0.800/0.675. The historical IBM unscoped answerability set reproduced
at strict FPR 1.65 % (5/303), TPR@hit10 92.47 % (135/146).

**Stale stored-report caveat:** three schema-11 `final-evals` reports generated
2026-12-16 (`clean-code-unscoped`, `junit-unscoped`, `typescript-unscoped`) do
not reproduce exactly under the current runtime (clean-code 0.650/0.607 → fresh
0.650/0.606; JUnit 0.700/0.512 → fresh 0.700/0.474; TypeScript 0.900/0.792 →
fresh 0.900/0.777). These are pre-existing stale artifacts, not WP0 changes
(no runtime code changed); they are not claimed as preserved within ≤0.0005.

## Evidence and guardrails

- Eval artifacts: `wp0-evals/holdout-independent/{eval-report.json,eval-report.md,answerability.json,answerability-audit.md,run.log,command.txt}`.
- Protected rerun evidence: `wp0-evals/protected-baselines/{protected-rerun.tsv,command.txt}` (fresh R/M vs stored final reports; three stale schema-11 rows flagged).
- Guardrails: `scripts/check-holdout.sh` (SHA manifest),
  `python3 scripts/holdout-independence-check.py` (schema, quotas, uniqueness,
  manifest/mirror bytes, zero ID/text overlap), `scripts/check-eval-fixtures.sh`,
  `scripts/check-docs.sh`, `scripts/check-anchors.sh`, `scripts/check-test-count.sh`.
- Test: `HoldoutFreezeTest` (5 tests) validates both manifests, byte-identical mirror,
  schema/quotas/categories, and zero dev ID/text overlap without needing a corpus.
- CI: `.github/workflows/ci.yml` docs job runs `scripts/check-holdout.sh` and
  `python3 scripts/holdout-independence-check.py`.
