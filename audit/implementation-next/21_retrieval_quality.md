# 21 — Retrieval quality failure analysis (reliability phase)

Read-only audit of the current working tree and phase-2 exp12 final artifacts. Corpus
fingerprint `97313:6243:24178:a20a203e…dff464a` (6,243 docs / 97,313 chunks / 63,798
sections). `HitMatcher.firstMatchingRank` requires both doc id and `heading_contains`,
so several "misses" are section failures where the gold document is already top-1.

## Current scores

| Set (exp12 report) | n | R@10 | MRR@10 | Miss | Rank>1 | Scope FP |
|---|---:|---:|---:|---:|---:|---:|
| `de-freeform-unscoped` | 35 | 0.800 | 0.576 | 7 | 11 | 2/35 |
| `postgresql-unscoped` | 20 | 0.900 | 0.604 | 2 | 9 | 0/20 |
| `ibm-unscoped` | 162 | 0.901 | 0.783 | 16 | 27 | 0/162 |
| `ibm-scoped` | 162 | 0.981 | 0.863 | 3 | 28 | explicit |
| `spring-boot-unscoped` | 33 | 0.879 | 0.679 | 4 | 11 | 1/33 |
| `spring-batch-unscoped` | 23 | 1.000 | 0.965 | 0 | 1 | 0/23 |
| `chunking-unscoped` | 29 | 0.897 | 0.780 | 3 | 5 | 0/29 |
| `unscoped-set` | 20 | 0.950 | 0.888 | 1 | 2 | 0/20 |
| `cross-product-unscoped` | 8 | 1.000 | 0.443 | 0 | 6 | 0/8 |
| `holdout-unscoped` | 240 | 0.850 | 0.694 | — | — | — (see 24 for overlap) |

## German free-form

### 7 misses

| ID | Evidence | Classification |
|---|---|---|
| `de-free-lock` | Ambiguous evidence (`db2-luw` 1.126 vs PG 0.942, margin 1.195 < 1.25); expanded query correct; PG “Explicit Locking” top-1 | Evidence/scope + cross-product ranking |
| `de-free-sortheap` | Product-scoped `sortierbereich→sort heap` skipped for unscoped retrieval; evidence ambiguous (db2-luw 1.137 vs cobol 1.017) | Query understanding (alias suppression) + ambiguous evidence |
| `de-free-copy` | No mapping to COBOL `COPY`/copybook; retrieval leaves German text; evidence ambiguous docker/zos/cobol | Query understanding/concept gap |
| `de-free-port` | `embedded server` product-scoped alias skipped in retrieval; evidence spring-boot 1.130 vs db2-luw 0.927 = 1.219 < 1.25 | Query understanding + near-threshold evidence |
| `de-free-testing` | Retrieval expands only to `write`; `integration test` missing; evidence ambiguous | Query understanding |
| `de-free-properties` | **False scope** → postgresql: expanded `configuration files read`, PG raw 1.322 vs spring-batch 0.711 | Evidence false hard scope |
| `de-free-flatfile` | **False scope** → postgresql: expanded `write files data`, PG raw 1.582 vs cobol 0.454 | Evidence false hard scope |

### 11 rank>1

- Ranking/section: `pufferpool` 5 (Performance Tuning prose vs Configuration
  Parameters), `jcl-pgm` 2, `cics-perf` 5 (RACF/Configuring above Performance Guide),
  `catalog` 2, `job` 5, `jobstart` 3.
- COBOL statement-boost interaction: `cobol-move` 5, `perform-varying` 5, `inspect` 2 —
  `addCobolStatementBoosts` fires on lowercase lowercased/expanded tokens and adds
  title `language reference` 8.0, preferring Language Reference over Programming Guide.
- Translation gaps: `isc` 9 (untranslated `Kommunikation`/`Regionen`), `catalog`/`job`.
- `explain` 5: unscoped canonical `EXPLAIN` is PG-specific and fills top-4 with PG
  before Db2 Performance Tuning.
- German unscoped queries are excluded from heading-token rerank; re-enabling broadly
  previously regressed `de-free-catalog`.

## PostgreSQL

- **2 misses:** `pg-sqlstate-23505` (ambiguous evidence; PostgreSQL SQLSTATE anchors
  gated; top-1 Db2 Codes; PG Error Handling rank 4-5) and `pg-log-statement`
  (unscoped weak evidence; canonical `log_statement` appended, PG logging title boost
  gated; top-1 Log File Maintenance, target absent).
- **9 rank>1:** cross-product/shared SQL (`lock-exclusive` 5, `sqlstate-40p01` 3,
  `create-database-4` 9) and within-PG section mismatches (`explain-plan-de` 2 because
  German disables heading rerank, `vacuum-full` 2, `autovacuum` 2, `set-session` 9,
  `pg-dump` 3, `relation-size` 2 table chunk).
- `TableSection@10` is 1/6; `TableIntent.NOT_LOOKUP_SHAPE` excludes "How do I…" queries
  from table branch, likely blocking `relation-size`.

## IBM unscoped (16 misses) and scoped (3 misses)

Unscoped misses:
- **Top-1 gold doc, wrong heading (3):** `cics-de-racf` (missing `resource protect` in
  unscoped expansion; scoped rank 4), `db2-ha-hadr-reads` (target "HADR reads on
  standby feature" absent), `zos-dataset-naming-de` (target "How data sets are named"
  absent).
- **Generic shared SQL (6):** `db2-lock-table`, `db2-merge`, `db2-sql-truncate`,
  `db2-sql-create-index`, `db2-sql-savepoint`, `db2-sql-rename`; Db2 SQL anchors gated
  by `isDb2`, PostgreSQL wins. Scope separation/evidence + ranking.
- **COBOL product-neutral paraphrases (6):** `binary-search`, `declaratives`,
  `inline-perform`, `redefines`, `changing-case`, `share-data`; concept-to-terminology
  gap. `redefines` also misses scoped.
- **z/OS (1):** `zos-vsam`; only `vsam file` recognized as COBOL signal; scoped z/OS
  recovers rank 1.
- Scoped misses: `db2-ha-hadr` / `db2-plsql-cursor` / `cics-define-file` were fixed in
  exp12; remaining 3 are `cics-de-racf`, `db2-ha-hadr-reads`, `zos-dataset-naming-de`
  section/manual ranking.
- Unscoped rank>1: within-document/within-product section ranking dominates
  (`cics-abend-handling` 8, `cics-file-security-check` 6, `db2-cfg-locktimeout` 5,
  `db2-cmd-restore` 3, `db2-cmd-reorg-table` 7, `db2-cmd-runstats` 2, `db2-plsql-cursor`
  4, etc.); platform-aware `db2-sqlcode-911-luw` 4 (generic db2 alias boosts z/OS Codes
  above LUW Performance Tuning); generic SQL (`db2-cmd-load` 5, `create-sequence` 5,
  `get-diagnostics` 2, `picture-editing` 4, `relational-comparison` 3).

## Cross-product

All 8 hit within top-10 (R@10 1.000), only 2 rank-1 (MRR 0.443). Eval target resolves
within question source, so another named product's plausible hit does not count:
- `cross-db2-platforms`: top-1 z/OS Codes, target LUW SQL Reference rank 8; both
  products present so `ensureMultiProductHead` does nothing.
- `cross-spring-batch-db2`: top-1/2 Spring Batch pages tagged `spring-boot`; target
  Spring Batch Integration rank 4 (product-taxonomy overlap).
- Other cross questions rank 3-4; promotion only fills missing products at slots 3/4,
  never rebalances present products; `QueryPlanner.subQuestions` unused with multi-query
  disabled.

## False scope assignments

- **German 2/35:** `de-free-properties` → postgresql (gold spring-boot),
  `de-free-flatfile` → postgresql (gold spring-batch): expanded generic English terms
  are body-concentrated in PostgreSQL with body-only evidence (`heading-weight 0.0`,
  clear margin 1.60).
- **Spring Boot 1/33:** `batch-startup` → spring-batch (`named_product`) while gold is
  `io/spring-batch.adoc` tagged `spring-boot` — taxonomy boundary, not regex error.
  Auto-scope fallback only triggers when hits are empty, so wrong-product hits prevent
  recovery.

## Evidence-backed hypotheses (no blind keyword/synonym additions)

1. Section-bound misses with top-1 gold doc are a separate class (section/heading
   evidence; German excluded from heading rerank; CICS identifier rerank opt-in false
   because of chunking/mixed regression).
2. COBOL statement boost over-prefers Language Reference and fires on expanded tokens;
   consider intent-aware manual choice or exclude glossary-injected tokens.
3. PostgreSQL-specific boosts are product-gated while canonical terms are not; test
   query-shape-scoped anchors without hard-scoping shared SQL; decouple German
   exclusion for PG heading rerank carefully.
4. Product-scoped aliases visible to evidence but not unscoped retrieval explains
   `port`, `testing`, `sortheap`, partly `copy`/`isc`; test ambiguity-controlled
   append-only retrieval expansion.
5. False CLEAR scopes need evidence gating (product-specific/technical evidence or
   heading support), not lower thresholds.
6. Spring Batch/Boot taxonomy overlap: consider family/ownership handling or
   fallback when named-product hits are weak-answerability; protect Spring Boot 33.
7. Generic SQL/COBOL/z/OS queries need contextual/phrase evidence, not single generic
   words.
8. Cross-product diversity needs real top-slot rebalance only if it preserves all hits
   and mixed/unscoped MRR.
9. Evidence soft-boost uses expanded request tokens while capture uses
   `expandForEvidence`; ablate/isolate before changes.
10. `TableIntent.NOT_LOOKUP_SHAPE` excludes "How do I…" from table branch; test narrow
    intent expansion.

## Sets to protect

`questions-de-freeform.yaml` (35), `questions-postgresql.yaml` (20),
`questions-ibm.yaml` (162, both unscoped and scoped), `questions-ibm-chunking.yaml`
(29), `questions.yaml` (33), `questions-spring-batch.yaml` (23),
`questions-unscoped.yaml` (20), `questions-cross-product.yaml` (8),
`holdout/questions-holdout.yaml` (240, validation-only per finding QA-01),
`answerability-negatives.yaml` (303), table sets.

No retrieval code change is proposed in this reliability phase without running all
protected sets; the priority is trust, correctness, and measurable reliability work.
