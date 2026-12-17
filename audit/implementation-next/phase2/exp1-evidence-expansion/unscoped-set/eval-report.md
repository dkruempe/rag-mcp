# KB retrieval evaluation

- Generated: 2026-12-16T19:53:46.915335419Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-unscoped.yaml`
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
| Recall@10 | 0.950 |
| MRR@10 | 0.888 |
| Recall@10 (strict substring) | 0.900 |
| MRR@10 (strict substring) | 0.800 |
| p50 latency | 148 ms |
| p95 latency | 246 ms |
| warmup (excluded) | 5675 ms |
| Citation resolvable | 100.0% (19/19) |
| Expected terms found | 82.4% (14/17) |
| TableSectionTerm@10 | 0.0% (0/12) |
| TableSection@10 | 8.3% (1/12) |
| TableDocTerm@10 | 0.0% (0/12) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 6 | 1.000 | 0.917 |
| en-natural | 5 | 0.800 | 0.800 |
| de-paraphrase | 4 | 1.000 | 1.000 |
| table | 1 | 1.000 | 1.000 |
| code | 1 | 1.000 | 1.000 |
| syntax | 3 | 1.000 | 0.750 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | unscoped-db2-lock-table | en-natural | miss | title ~ /.*SQL Reference.*/ | PostgreSQL: Documentation: 19: LOCK | 246 ms | How do I lock a table explicitly? |
| 2 | unscoped-db2-sqlcode-803 | identifier | 1 | title ~ /.*Codes.*/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 160 ms | What does SQLCODE -803 mean? |
| 3 | unscoped-cics-return | en-natural | 1 | title ~ /.*Developing CICS Applications.*/ | CICS TS for z/OS: Developing CICS Applications | 182 ms | How do I return control from a CICS program? |
| 4 | unscoped-cics-commarea | identifier | 1 | title ~ /.*Developing CICS Applications.*/ | CICS TS for z/OS: Developing CICS Applications | 66 ms | How do I pass data with DFHCOMMAREA? |
| 5 | unscoped-cics-de-commarea | de-paraphrase | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 129 ms | Wie übergebe ich Daten mit einer COMMAREA zwischen CICS-Programmen? |
| 6 | unscoped-chunk-db2-lock-table-syntax | syntax | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 199 ms | What is the syntax of the Db2 LOCK TABLE statement? |
| 7 | unscoped-chunk-db2-merge-syntax | syntax | 4 | db2_sql_reference_115.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 175 ms | How do I merge rows into a Db2 table with the MERGE statement? |
| 8 | unscoped-chunk-cics-file-attributes | table | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 102 ms | Which attributes does a CICS FILE resource definition support? |
| 9 | unscoped-chunk-cics-link-commarea | code | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 96 ms | How do I pass a COMMAREA with EXEC CICS LINK? |
| 10 | unscoped-chunk-cobol-initialize | syntax | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 100 ms | What is the syntax of the COBOL INITIALIZE statement? |
| 11 | unscoped-config-import | identifier | 1 | features/external-config.adoc | Externalized Configuration | 162 ms | How do I load an extra configuration file with spring.config.import? |
| 12 | unscoped-lazy-init | identifier | 2 | features/spring-application.adoc | Database Initialization | 100 ms | What does spring.main.lazy-initialization do? |
| 13 | unscoped-structured-logging | en-natural | 1 | features/logging.adoc | Logging | 224 ms | How do I enable JSON structured logging in the Elastic Common Schema format? |
| 14 | unscoped-de-placeholders | de-paraphrase | 1 | features/external-config.adoc | Externalized Configuration | 142 ms | Wie funktionieren Platzhalter wie ${...} in Konfigurationswerten? |
| 15 | unscoped-de-log-rotation | de-paraphrase | 1 | features/logging.adoc | Logging | 101 ms | Wie konfiguriere ich die Rotation von Logdateien mit Logback? |
| 16 | unscoped-sb-chunk-model | en-natural | 1 | step/chunk-oriented-processing.adoc | Chunk-oriented Processing | 1148 ms | How does chunk-oriented processing work in Spring Batch? |
| 17 | unscoped-sb-chunk-model-de | de-paraphrase | 1 | step/chunk-oriented-processing.adoc | Chunk-oriented Processing | 73 ms | Wie funktioniert die chunk-orientierte Verarbeitung in Spring Batch? |
| 18 | unscoped-sb-commit-interval | identifier | 1 | step/chunk-oriented-processing/commit-interval.adoc | The Commit Interval | 224 ms | How does the commit interval control chunk processing? |
| 19 | unscoped-sb-skip | en-natural | 1 | step/chunk-oriented-processing/configuring-skip.adoc | Configuring Skip Logic | 148 ms | How do I skip failed items during a step? |
| 20 | unscoped-sb-jdbc-repository | identifier | 1 | job/configuring-repository.adoc | Configuring a JobRepository | 177 ms | How do I configure a JDBC JobRepository? |
