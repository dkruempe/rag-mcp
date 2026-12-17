# 15 — Retrieval failure analysis (phase 2)

Date: 2026-12-16 (UTC). Repository `/home/dominik/rag-mcp`, branch
`release-v0.3.0` plus the uncommitted phase-1 + phase-2 working tree.

## Evaluation protocol

- Isolated home `/home/dominik/kb-impl-baseline` (copy of `derby/`, `lucene/`,
  `models/`); production `./data` untouched.
- Corpus fingerprint:
  `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`
  (6,243 documents / 97,313 chunks).
- Mode `hybrid`, top-10, `--kb.eval.ignore-product=true` for unscoped sets, explicit
  question product for `ibm-scoped`; capture enabled (`effectiveProduct`,
  `scopeStrategy`, `scopeReason`, `expandedQuery`, `productEvidence`, top hits).
- Metrics computed from the per-question `results[].rank` in `eval-report.json`:
  Recall@1/5/10 and MRR@10. `EvalReport` now serializes R@1/R@5 as `recallAt1`/`recallAt5`
  (plus strict variants) and the per-question scope fields, and computes the scope
  summary in Java; the tables below were already derived from the same per-question
  ranks and scope fields.
- **Automatic scope false-positive rate (scope FP)** = fraction of valid questions
  where an automatic `effectiveProduct` was applied and it does not cover the gold
  product (`db2` alias covers `db2-luw`/`db2-zos`). A false scope can remove the gold
  document from retrieval entirely, so it is tracked separately from ranking recall.
  The explicit denominator is valid questions with a gold product (`labelledQuestions`);
  null-gold questions are excluded from the denominator and reported separately. Explicit
  product requests are not automatic and count as zero scope FPs.
- The 240-question frozen validation subset (`a7b26905…27e57a`) is an **overlapping
  internal validation subset, not an independent holdout**: all 240 IDs also occur in
  the top-level development sets (265 overlapping entries across 20 files). It was not
  used to tune the phase-2 defaults, but it cannot serve as an independent estimate; a
  disjoint holdout is backlog (`scripts/check-eval-overlap.sh` reports the overlap).

## Baseline (reproduced in this phase)

| Set | n | R@1 | R@5 | R@10 | MRR@10 | p95 ms | scope FP |
|---|---:|---:|---:|---:|---:|---:|---:|
| German free-form (`questions-de-freeform.yaml`) | 35 | 0.457 | 0.629 | 0.657 | 0.5070 | 204 | 3/35 = 8.6 % |
| PostgreSQL (`questions-postgresql.yaml`) | 20 | 0.200 | 0.300 | 0.350 | 0.2413 | 180 | 0/20 |
| IBM unscoped (`questions-ibm.yaml`) | 162 | 0.574 | 0.741 | 0.802 | 0.6473 | 170 | 0/162 |
| IBM scoped | 162 | 0.796 | 0.926 | 0.969 | 0.8523 | 142 | n/a explicit |
| Spring Boot (`questions.yaml`) | 33 | 0.545 | 0.879 | 0.879 | 0.6793 | 119 | 1/33 (pre-existing Spring Batch mention) |
| Spring Batch | 23 | 0.913 | 0.957 | 0.957 | 0.9217 | 207 | 0/23 |
| IBM chunking | 29 | 0.724 | 0.862 | 0.862 | 0.7759 | 270 | 0/29 |
| Unscoped mixed (`questions-unscoped.yaml`) | 20 | 0.850 | 0.950 | 0.950 | 0.8875 | 274 | 0/20 |
| Cross-product | 8 | 0.250 | 0.500 | 0.750 | 0.3637 | 439 | 0/8 |

Baseline reports: `audit/implementation-next/phase2/baseline/` and the
phase-1 final reports for cross-product. Baseline scope-FP capture:
`phase2/baseline-capture/` (German, PostgreSQL, IBM unscoped).

## Workstream 1 — German failures

Baseline: 12 misses (rank 0), 7 hits at rank > 1, 16 rank-1 hits. All 35 are
correctly detected as German by `ZeroHitDiagnosis.looksGerman` (function word/umlaut/
noun markers). Failure taxonomy from capture and source:

1. **Scope evidence saw raw German tokens (12 misses).** `SearchService.resolveScope`
   called `ProductEvidence` on `Answerability.contentTokens(rawQuery)`; German content
   tokens have no English postings (`df = 0`), so decisions became
   `product_evidence_no_informative_terms` or weak/ambiguous.
2. **Product-scoped aliases skipped for evidence.** Normal expansion intentionally skips
   product-scoped aliases when `product == null`; for evidence this hid decisive
   translations (`sortierbereich → sort heap [db2]`, `integrationstest → integration
   test [spring-boot]`, `eingebetteter server → embedded server [spring-boot]`,
   `kopiere → move [cobol]`, `dateifehler → file error [cobol]`).
3. **Inflection/compounds not matched.** Whole-word alias regex missed `eingebetteten
   Servers` vs `eingebetteter Server`, `kopierte` vs `kopiere`, `lese` vs `lesen`,
   `Datenbankverbindung` (compound of `datenbank`/`verbindung`), `Konfigurationswerte`.
4. **False-positive hard scopes (3/35).** `INSPECT` alone made Docker clear; `file` /
   `file data` made PostgreSQL clear for two Spring Boot/Spring Batch questions.
5. **Remaining ranking/section issues:** 7 low-rank hits are already product-scoped,
   e.g. `pufferpool` rank 5 (wrong IBM manual), `cics-perf` rank 5 (RACF guide above
   Performance Guide), `perform-varying` rank 5 (Language Reference preferred over
   Programming Guide by the COBOL statement boost).
6. **Product-neutral German misses:** `lock`, `copy`, `port`, `testing`, `properties`,
   `flatfile`, `sortheap` need semantic/product evidence that does not exist for
   generic terms; they are not fixable by more synonyms without false scoping.

Responsible classes: `QueryExpander`, `SearchService.resolveScope/productEvidence`,
`ProductEvidence`, `ProductScope`, `LuceneSearchIndex` heading/soft-boost.

## Workstream 2 — PostgreSQL failures

Baseline: 7/20 hits, R@1 0.20, R@5 0.30, MRR 0.241. All 20 questions run with
`product=null`; zero false scopes. Taxonomy:

1. **Product-gated terminology and anchors.** `QueryExpander.CANONICAL_RULES`
   (EXPLAIN, VACUUM, pg_dump, pg_stat_activity, autovacuum_vacuum_threshold,
   pg_total_relation_size, log_statement, SET, ALTER TABLE, CONCURRENTLY,
   deadlock_detected) and `LuceneQueryFactory.addPostgresCodeBoosts` only run when
   `product=postgresql`. `ProductScope` only recognized explicit `postgres/psql/pg_*`.
   Result: the right page term was never added/anchored for generic questions.
2. **Right manual, wrong page/section.** `pg-explain-plan` top-5 in `Query Planning`
   instead of `EXPLAIN`; `pg-vacuum-full` in Routine Vacuuming instead of `sql-vacuum`;
   `pg-autovacuum` in Routine Vacuuming instead of `runtime-config-vacuum`;
   `pg-relation-size` in Monitoring Disk Usage instead of `functions-admin`;
   `pg-log-statement` in Log File Maintenance instead of `runtime-config-logging`;
   `pg-stat-activity` in Connections instead of `monitoring-stats`.
3. **Shared SQL/error vocabulary at top-1.** `pg-lock-exclusive` top-1 Db2 SQL
   Reference; `pg-sqlstate-23505` / `pg-sqlstate-40p01` top-1 Db2 Codes; `pg-set-session`
   top-1 Db2 Configuration Parameters; `pg-create-database-4` top-1 Db2 Command
   Reference. Product separation must not be solved by blindly scoping generic words.
4. **Identifier rule asymmetry.** `SQLSTATE 23505` triggers the IBM identifier MUST clause
   unless product is PostgreSQL, and PostgreSQL code-table/error anchors are gated.
5. **Evidence statistics are noisy on generic vocabulary.** ProductEvidence frequently
   ranks small corpora/topics (cics, clean-code, kubernetes, spring-batch, db2 etc.)
   above PostgreSQL for generic database terms; top-2 soft boosts can boost the wrong
   product. Auto-scoping from those decisions would create false product matches.

Responsible classes: `ProductScope`, `QueryExpander`, `LuceneQueryFactory`,
`ProductEvidence`, `LuceneSearchIndex` (heading rerank, BM25/vector fusion, table branch).

## Workstream 3 — IBM unscoped failures

Baseline: 32 misses + 37 rank>1 = 69 non-optimal (R@10 0.802, MRR 0.647).

| Category | Count | Notes |
|---|---:|---|
| Product signal absent (unscoped) | 36 | 13 Db2, 12 COBOL, 3 z/OS misses + 20 rank>1; 35/36 name no product |
| Same-manual section mapping | 19 | right manual, wrong section / cap/MMR/heading rerank; CICS/COBOL/zOS/Db2 |
| Within-product wrong manual | 14 | SQL Reference vs Performance Tuning/APIs, Command Reference vs Data Recovery/Performance Tuning, Resource Reference vs Configuring CICS, Programming Guide vs Language Reference |
| Query expansion / German paraphrase | cross-cutting | canonical rules product-gated; shared `SQLSTATE`/generic SQL terms; German morphology |

Concrete root causes:

- `ProductScope` lacked technical vocabulary for uppercase COBOL statements
  (INSPECT/EVALUATE/SORT/CALL/INITIALIZE/PICTURE), Db2 terms (LBAC, PL/SQL,
  access plan, RESTORE DATABASE, REORG/REORGANIZE), z/OS terms (VTOC, LPA, link pack
  area, load library, object deck, binder, coupling facility, data spaces, DD statement,
  Z/Architecture) and COBOL phrases (`VSAM file`, `figurative constants`, `else clause`).
- `QueryExpander` canonical rules (`truncate table`, `savepoint`, `listagg`, nested
  COBOL programs) were skipped when `product=null`.
- `HeadingTokenRerank` was disabled for unscoped results (`unscoped-heading-rerank`
  false) and for identifier queries (CICS `EXEC CICS ...` queries skipped it).
- Product-scoped anchors were missing for HADR, PL/SQL cursor and CICS FILE resources,
  leaving scoped misses even with the right manual document at top-1.

Responsible classes: `ProductScope`, `QueryExpander`, `LuceneQueryFactory`,
`LuceneSearchIndex` (heading token/vector rerank, MMR, cap), `SearchService.resolveScope`.

## Experiment inventory and decisions

| Exp | Hypothesis | Decision |
|---|---|---|
| 1 | Evidence-only expansion includes product-scoped glossary aliases as scope hints | **Accepted** (German +1 hit, FP 3→2; no other set change) |
| 2 / 2b | German inflection/compound matching against existing aliases (symmetric stemmer) | **Accepted** (German R@10 .743, MRR .570; initial over-stemming bug fixed with stopword/compound guard, Spring Batch 1.000/.965) |
| 3 | Head diversity for WEAK/AMBIGUOUS ProductEvidence top-2 products | **Rejected default** (IBM +0.012 R@10, but small MRR drops on German/PG/Spring Boot and normal rank shifts; opt-in flag remains false) |
| 4 | PostgreSQL technical ProductScope signals (`autovacuum`, `mvcc`, `execution plan`) | **Accepted** (PG R@10 .350→.500, MRR .241→.366; 0 false scope) |
| 5 | Unscoped heading-token rerank for IBM/PG candidates | **Accepted after refinement** (IBM MRR +.021; PG R@10 +.05; initial German rank regression removed by English-only unscoped gate/clean include flags) |
| 6 | Unscoped canonical term append (product-scoped rules without filter) | **Accepted** (PG .50→.80 R@10; IBM +2 recall; German +1; no regression) |
| 7 | CICS identifier heading rerank | **Rejected default** (IBM CICS 3 rank-1 gains, but chunking −2 rank-1 and mixed −1 rank-1: net cross-set negative; opt-in flag false) |
| 8 | Technical product vocabulary signals (COBOL uppercase, Db2/z/OS terms) | **Accepted** (IBM R@10 .802→.840, MRR .650→.722; German +1 miss fixed; no regression) |
| 9 | Combined all flags incl. CICS identifier rerank | **Interim** (identified chunking/unscoped MRR regression from Exp 7; led to final config without it) |
| 10 | Combined accepted flags without CICS identifier rerank | **Accepted baseline for final** (IBM .852/.757, PG .900/.604, German .800/.576, chunking restored .897/.780) |
| 11 | Additional technical signals (`vsam file`, `access plan`, `restore database`, `reorganize`, `figurative constants`, `else clause`) | **Accepted** (IBM .852/.757 → .883/.773) |
| 12 | Final: Exp 11 + product-scoped anchors (HADR, PL/SQL cursor, CICS FILE resources) + RESTORE regex + final defaults | **Accepted** (IBM unscoped .901/.783; IBM scoped .981/.863; overlapping validation subset .850/.694; no regressions) |

Detailed per-workstream results are in `16_german_retrieval.md`,
`17_postgresql_section_mapping.md`, `18_ibm_unscoped.md`; overall metrics and
acceptance in `19_next_phase_assessment.md`.
