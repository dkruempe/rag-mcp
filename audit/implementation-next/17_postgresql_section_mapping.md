# 17 — PostgreSQL section mapping (workstream 2)

Corpus: `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`.
Dataset: `src/main/resources/eval/questions-postgresql.yaml`, 20 questions, `hybrid`,
top-10, `--kb.eval.ignore-product=true`.

## Baseline

| n | R@1 | R@5 | R@10 | MRR@10 | p95 ms | scope FP |
|---:|---:|---:|---:|---:|---:|---:|
| 20 | 0.200 | 0.300 | 0.350 | 0.2413 | 180 | 0/20 |

Root causes (evidence in `phase2/baseline-capture/postgresql-unscoped`):

1. All 20 questions were unscoped; product-scoped `QueryExpander` canonical rules and
   `LuceneQueryFactory.addPostgresCodeBoosts` never ran. Terms such as `execution plan`,
   `reclaim disk space from dead rows`, `list queries currently running`, `back up a
   single database to a file`, `total disk size including indexes`, `log every SQL
   statement`, `configuration parameter current session`, `add column default value`
   were not mapped to `EXPLAIN`, `VACUUM`, `pg_stat_activity`, `pg_dump`,
   `pg_total_relation_size`, `log_statement`, `SET`, `ALTER TABLE`.
2. Several misses had the right PostgreSQL manual at top-1 but the wrong page/section
   (Query Planning vs EXPLAIN, Routine Vacuuming vs sql-vacuum/runtime-config-vacuum,
   Monitoring Disk Usage vs functions-admin, Log File Maintenance vs
   runtime-config-logging, Connections vs monitoring-stats).
3. `ProductEvidence` was `ambiguous`/`weak`/`none` for all 20 questions; its top scores
   were often noisy small-product signals (cics, clean-code, kubernetes, spring-batch),
   not PostgreSQL. Auto-scoping on those scores would have been a false product match.
4. `SQLSTATE 23505`/`deadlock` shared error vocabulary let Db2 Codes rank above the
   PostgreSQL error-codes appendix; IBM identifier rules were not PostgreSQL-specific
   when `product=null`.

## Experiments

### Experiment 4 — PostgreSQL technical product signals

**Code change:** `ProductScope` PostgreSQL pattern now recognizes `autovacuum`, `mvcc`
and `execution plan` in addition to `postgres*`, `psql`, `pg_*`. These are PostgreSQL
terminology, not shared SQL vocabulary; `SQLSTATE`/`CREATE INDEX`/`LOCK TABLE` remain
ambiguous and are deliberately not used for hard scoping.

| Set | R@1 | R@5 | R@10 | MRR@10 | scope FP | Decision |
|---|---:|---:|---:|---:|---:|---|
| PostgreSQL exp4 | 0.300 | 0.450 | **0.500** | **0.3663** | 0/20 | **Accept** |
| German | 0.514 | 0.714 | 0.743 | 0.5698 | 2/35 | unchanged |
| IBM unscoped/scoped | 0.580/0.802 | 0.741/0.926 | 0.802/0.969 | 0.6499/0.8554 | 0 | unchanged |
| Spring Boot/Batch/Chunking/mixed/cross | unchanged | unchanged | unchanged | unchanged | 0 | unchanged |

Fixes: `pg-explain-plan` (0→1), `pg-mvcc` (0→1), `pg-autovacuum` (0→2).

### Experiment 5 — unscoped heading-token rerank (PostgreSQL + IBM)

Initial combined exp5 showed PG R@10 0.500→0.550 but MB, MRR 0.366→0.364, because the
heading rerank was applied to scoped PostgreSQL and affected one German query through
IBM-side rerank. Refined in final code:
- `HeadingTokenRerank` accepts explicit `includeIbm`/`includePostgres` flags.
- PostgreSQL heading-token rerank is only applied to unscoped English queries
  (`kb.search.postgres-heading-token-rerank-enabled` default true); scoped PostgreSQL
  keeps its tuned behavior.
- IBM unscoped heading-token rerank is separate (`kb.search.unscoped-heading-token-rerank-enabled`,
  English only).

### Experiment 6 — unscoped canonical term append

**Code change:** `QueryExpander.expand` applies existing product-scoped canonical rules
when `product` is blank and `kb.search.unscoped-canonical-rules-enabled=true` (default
true). The term is append-only; no product filter is applied. Existing rules:
`EXPLAIN`, `pg_stat_activity`, `pg_dump`, `VACUUM`, `SQLSTATE`, `deadlock_detected`,
`autovacuum_vacuum_threshold`, `pg_total_relation_size`, `log_statement`, `SET`,
`ALTER TABLE`, `CONCURRENTLY`.

| Set | R@1 | R@5 | R@10 | MRR@10 | scope FP | Decision |
|---|---:|---:|---:|---:|---:|---|
| PostgreSQL exp6 | 0.450 | 0.800 | **0.800** | **0.5933** | 0/20 | **Accept** |
| German | 0.514 | 0.743 | 0.771 | 0.5756 | 2/35 | improved |
| IBM unscoped | 0.593 | 0.753 | 0.815 | 0.6622 | 0/162 | improved |
| IBM scoped | 0.802 | 0.926 | 0.969 | 0.8554 | 0 | unchanged |
| Spring Boot/Batch/Chunking/mixed/cross | unchanged | unchanged | 0.879/1.000/0.897/0.950/1.000 | 0.6793/0.9652/0.7816/0.8875/0.4262 | 0 | improved or unchanged |

PG fixes: `pg-explain-plan-de` (0→2), `pg-vacuum-full` (0→2), `pg-create-index-concurrently`
(2→1), `pg-sqlstate-40p01` (0→3), `pg-stat-activity` (0→1), `pg-pg-dump` (0→3),
`pg-add-column-default` (8→1), `pg-relation-size` (0→2).

### Experiment 12 — final combined configuration

Final PG results with exp4 + exp6 + refined heading rerank (and all accepted workstream
changes):

| Metric | Baseline | Final | Delta |
|---|---:|---:|---:|
| R@1 | 0.200 | **0.450** | +0.250 |
| R@5 | 0.300 | **0.800** | +0.500 |
| R@10 | 0.350 | **0.900** | +0.550 |
| MRR@10 | 0.2413 | **0.6044** | +0.363 |
| scope FP | 0/20 | **0/20** | 0 false product match |
| p95 latency | 180 ms | 154 ms | no regression |

Final PG fixes include additionally `pg-set-session` (0→9) and `pg-create-database-4`
(0→9, via unscoped heading rerank). Remaining PG non-rank-1 results are:
`pg-lock-exclusive` 5 (ambiguous lock-table question; Db2 top-1),
`pg-explain-plan-de` 2, `pg-vacuum-full` 2, `pg-sqlstate-23505` miss (shared SQLSTATE
code; deliberately not scoped to avoid false product match), `pg-sqlstate-40p01` 3,
`pg-set-session` 9, `pg-pg-dump` 3, `pg-autovacuum` 2, `pg-relation-size` 2,
`pg-log-statement` miss, `pg-create-database-4` 9.

## Product separation

- No PostgreSQL question received a false auto-scope; `scope FP = 0/20`.
- `SQLSTATE`, `CREATE INDEX`, `LOCK TABLE`, `CREATE DATABASE`, `MERGE`, etc. remain
  unscoped ambiguous vocabulary; they are not added as hard product signals.
- PostgreSQL-specific signals (`autovacuum`, `mvcc`, `execution plan`) are absent from
  IBM queries in the dev sets and did not change IBM/scoped results.
- Unscoped canonical rules append terms without filtering, so IBM documents remain
  retrievable for mixed/ambiguous questions; this is why `pg-lock-exclusive` still
  returns Db2 at top-1 and PostgreSQL at rank 5.

## Decision

**Accepted.** R@10 0.350→0.900, MRR 0.241→0.604, zero scope false positives, no
regression on the other evaluated sets. Remaining misses are shared-SQL ambiguity and
one ranking gap; further gains require contextual product evidence (phrase/heading
evidence or calibrated multi-product retrieval), not a blind PostgreSQL scope.
