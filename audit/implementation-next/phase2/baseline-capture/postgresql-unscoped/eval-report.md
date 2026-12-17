# KB retrieval evaluation

- Generated: 2026-12-16T19:47:03.677976434Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-postgresql.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 20 (valid 20, invalid 0)
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Schema: v11, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@10 | 0.350 |
| MRR@10 | 0.241 |
| Recall@10 (strict substring) | 0.350 |
| MRR@10 (strict substring) | 0.241 |
| p50 latency | 115 ms |
| p95 latency | 198 ms |
| warmup (excluded) | 5876 ms |
| Citation resolvable | 100.0% (7/7) |
| Expected terms found | 28.6% (2/7) |
| TableSectionTerm@10 | 0.0% (0/6) |
| TableSection@10 | 0.0% (0/6) |
| TableDocTerm@10 | 0.0% (0/6) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 2 | 0.000 | 0.000 |
| en-natural | 15 | 0.400 | 0.255 |
| de-paraphrase | 2 | 0.500 | 0.500 |
| error | 1 | 0.000 | 0.000 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | pg-lock-exclusive | en-natural | 5 | docs/current/sql-lock.html | IBM Db2 V11.5: SQL Reference | 25 ms | How do I lock a table in exclusive mode so other sessions cannot write to it? |
| 2 | pg-lock-exclusive-de | de-paraphrase | 1 | docs/current/sql-lock.html | PostgreSQL: Documentation: 19: LOCK | 132 ms | Wie sperre ich eine Tabelle exklusiv, damit andere Sitzungen nicht schreiben können? |
| 3 | pg-explain-plan | en-natural | miss | docs/current/sql-explain.html | PostgreSQL: Documentation: 19: 51.1. The Path of a Query | 124 ms | How do I see the execution plan of a query? |
| 4 | pg-explain-plan-de | de-paraphrase | miss | docs/current/sql-explain.html | PostgreSQL: Documentation: 19: 19.7. Query Planning | 78 ms | Wie sehe ich den Ausführungsplan einer Abfrage? |
| 5 | pg-vacuum-full | en-natural | miss | docs/current/sql-vacuum.html | PostgreSQL: Documentation: 19: 24.1. Routine Vacuuming | 117 ms | How do I reclaim disk space from dead rows after many deletes? |
| 6 | pg-create-index-concurrently | en-natural | 2 | docs/current/sql-createindex.html | PostgreSQL: Documentation: 19: 5. Bug Reporting Guidelines | 82 ms | How do I create an index without blocking writes on the table? |
| 7 | pg-sqlstate-23505 | identifier | miss | docs/current/errcodes-appendix.html | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 72 ms | What does SQLSTATE 23505 mean? |
| 8 | pg-sqlstate-40p01 | error | miss | docs/current/errcodes-appendix.html | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 136 ms | Which error code reports a detected deadlock? |
| 9 | pg-set-session | en-natural | miss | docs/current/sql-set.html | IBM Db2 V11.5: Configuration Parameters | 181 ms | How do I change a configuration parameter for the current session only? |
| 10 | pg-stat-activity | en-natural | miss | docs/current/monitoring-stats.html | PostgreSQL: Documentation: 19: 51.2. How Connections Are Established | 128 ms | How can I list the queries that are currently running? |
| 11 | pg-pg-dump | en-natural | miss | docs/current/app-pgdump.html | How to Convert a Single-Project Build into a Multi-Project Build in Gradle | 108 ms | How do I back up a single database to a file? |
| 12 | pg-add-column-default | en-natural | 8 | docs/current/sql-altertable.html | Add to a value: add | 236 ms | How do I add a column with a default value without rewriting the whole table? |
| 13 | pg-mvcc | en-natural | miss | docs/current/mvcc-intro.html | XML Item Readers and Writers | 142 ms | How does MVCC keep readers from blocking writers? |
| 14 | pg-cte | en-natural | 1 | docs/current/queries-with.html | PostgreSQL: Documentation: 19: 7.8. WITH Queries (Common Table Expressions) | 135 ms | How do I write a common table expression with WITH? |
| 15 | pg-skip-locked | en-natural | 1 | docs/current/sql-select.html | PostgreSQL: Documentation: 19: SELECT | 198 ms | How do I select rows for update and skip the ones locked by other transactions? |
| 16 | pg-autovacuum | en-natural | miss | docs/current/runtime-config-vacuum.html | PostgreSQL: Documentation: 19: 24.1. Routine Vacuuming | 115 ms | How do I tune autovacuum thresholds for a busy table? |
| 17 | pg-relation-size | identifier | miss | docs/current/functions-admin.html | PostgreSQL: Documentation: 19: 27.6. Monitoring Disk Usage | 109 ms | How do I find the total disk size of a table including its indexes? |
| 18 | pg-log-statement | en-natural | miss | docs/current/runtime-config-logging.html | PostgreSQL: Documentation: 19: 24.3. Log File Maintenance | 98 ms | How do I log every SQL statement the server executes? |
| 19 | pg-isolation-serializable | en-natural | 1 | docs/current/transaction-iso.html | PostgreSQL: Documentation: 19: 13.2. Transaction Isolation | 93 ms | What is the difference between read committed and serializable isolation? |
| 20 | pg-create-database-4 | en-natural | miss | docs/current/sql-createdatabase.html | IBM Db2 V11.5: Command Reference | 90 ms | How do I create a new database with CREATE DATABASE? |
