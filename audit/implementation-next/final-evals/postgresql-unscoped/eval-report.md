# KB retrieval evaluation

- Generated: 2026-12-17T05:30:02.331705871Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-postgresql.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 20 (valid 20, invalid 0)
- Split: off (seed 42), selected 20/20
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Content SHA-256: a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a
- Schema: v12, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@1 | 0.450 |
| Recall@5 | 0.800 |
| Recall@10 | 0.900 |
| MRR@10 | 0.604 |
| Recall@1 (strict substring) | 0.450 |
| Recall@5 (strict substring) | 0.800 |
| Recall@10 (strict substring) | 0.900 |
| MRR@10 (strict substring) | 0.604 |
| p50 latency | 151 ms |
| p95 latency | 240 ms |
| warmup (excluded) | 5822 ms |
| Citation resolvable | 100.0% (18/18) |
| Expected terms found | 66.7% (12/18) |
| TableSectionTerm@10 | 16.7% (1/6) |
| TableSection@10 | 16.7% (1/6) |
| TableDocTerm@10 | 16.7% (1/6) |

## Scope provenance

| Metric | Value |
|---|---|
| Labelled questions (gold product present, valid) | 20 |
| Automatic scope false positives | 0/20 (0.0%) |
| Gold-null questions (excluded from FP denominator) | 0 |
| Gold-null with an automatic effective product | 0 |
| Explicitly scoped questions | 0 |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 2 | 0.500 | 0.250 |
| en-natural | 15 | 0.933 | 0.650 |
| de-paraphrase | 2 | 1.000 | 0.750 |
| error | 1 | 1.000 | 0.333 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | pg-lock-exclusive | en-natural | 5 | docs/current/sql-lock.html | IBM Db2 V11.5: SQL Reference | 24 ms | How do I lock a table in exclusive mode so other sessions cannot write to it? |
| 2 | pg-lock-exclusive-de | de-paraphrase | 1 | docs/current/sql-lock.html | PostgreSQL: Documentation: 19: LOCK | 196 ms | Wie sperre ich eine Tabelle exklusiv, damit andere Sitzungen nicht schreiben können? |
| 3 | pg-explain-plan | en-natural | 1 | docs/current/sql-explain.html | PostgreSQL: Documentation: 19: EXPLAIN | 159 ms | How do I see the execution plan of a query? |
| 4 | pg-explain-plan-de | de-paraphrase | 2 | docs/current/sql-explain.html | PostgreSQL: Documentation: 19: 14.1. Using EXPLAIN | 177 ms | Wie sehe ich den Ausführungsplan einer Abfrage? |
| 5 | pg-vacuum-full | en-natural | 2 | docs/current/sql-vacuum.html | PostgreSQL: Documentation: 19: 24.1. Routine Vacuuming | 247 ms | How do I reclaim disk space from dead rows after many deletes? |
| 6 | pg-create-index-concurrently | en-natural | 1 | docs/current/sql-createindex.html | PostgreSQL: Documentation: 19: CREATE INDEX | 240 ms | How do I create an index without blocking writes on the table? |
| 7 | pg-sqlstate-23505 | identifier | miss | docs/current/errcodes-appendix.html | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 95 ms | What does SQLSTATE 23505 mean? |
| 8 | pg-sqlstate-40p01 | error | 3 | docs/current/errcodes-appendix.html | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 151 ms | Which error code reports a detected deadlock? |
| 9 | pg-set-session | en-natural | 9 | docs/current/sql-set.html | PostgreSQL: Documentation: 19: SET SESSION AUTHORIZATION | 153 ms | How do I change a configuration parameter for the current session only? |
| 10 | pg-stat-activity | en-natural | 1 | docs/current/monitoring-stats.html | PostgreSQL: Documentation: 19: 27.2. The Cumulative Statistics System | 125 ms | How can I list the queries that are currently running? |
| 11 | pg-pg-dump | en-natural | 3 | docs/current/app-pgdump.html | PostgreSQL: Documentation: 19: 14.4. Populating a Database | 155 ms | How do I back up a single database to a file? |
| 12 | pg-add-column-default | en-natural | 1 | docs/current/sql-altertable.html | PostgreSQL: Documentation: 19: ALTER TABLE | 168 ms | How do I add a column with a default value without rewriting the whole table? |
| 13 | pg-mvcc | en-natural | 1 | docs/current/mvcc-intro.html | PostgreSQL: Documentation: 19: 13.1. Introduction | 80 ms | How does MVCC keep readers from blocking writers? |
| 14 | pg-cte | en-natural | 1 | docs/current/queries-with.html | PostgreSQL: Documentation: 19: 7.8. WITH Queries (Common Table Expressions) | 189 ms | How do I write a common table expression with WITH? |
| 15 | pg-skip-locked | en-natural | 1 | docs/current/sql-select.html | PostgreSQL: Documentation: 19: SELECT | 162 ms | How do I select rows for update and skip the ones locked by other transactions? |
| 16 | pg-autovacuum | en-natural | 2 | docs/current/runtime-config-vacuum.html | PostgreSQL: Documentation: 19: 24.1. Routine Vacuuming | 112 ms | How do I tune autovacuum thresholds for a busy table? |
| 17 | pg-relation-size | identifier | 2 | docs/current/functions-admin.html | PostgreSQL: Documentation: 19: 27.6. Monitoring Disk Usage | 135 ms | How do I find the total disk size of a table including its indexes? |
| 18 | pg-log-statement | en-natural | miss | docs/current/runtime-config-logging.html | PostgreSQL: Documentation: 19: 24.3. Log File Maintenance | 90 ms | How do I log every SQL statement the server executes? |
| 19 | pg-isolation-serializable | en-natural | 1 | docs/current/transaction-iso.html | PostgreSQL: Documentation: 19: 13.2. Transaction Isolation | 60 ms | What is the difference between read committed and serializable isolation? |
| 20 | pg-create-database-4 | en-natural | 9 | docs/current/sql-createdatabase.html | Introduction to the New Mainframe: z/OS Basics | 61 ms | How do I create a new database with CREATE DATABASE? |
