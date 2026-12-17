# KB retrieval evaluation

- Generated: 2026-12-17T05:30:51.310324877Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-spring-batch.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 23 (valid 23, invalid 0)
- Split: off (seed 42), selected 23/23
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Content SHA-256: a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a
- Schema: v12, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@1 | 0.957 |
| Recall@5 | 1.000 |
| Recall@10 | 1.000 |
| MRR@10 | 0.965 |
| Recall@1 (strict substring) | 0.957 |
| Recall@5 (strict substring) | 1.000 |
| Recall@10 (strict substring) | 1.000 |
| MRR@10 (strict substring) | 0.965 |
| p50 latency | 152 ms |
| p95 latency | 190 ms |
| warmup (excluded) | 6582 ms |
| Citation resolvable | 100.0% (23/23) |
| Expected terms found | 91.3% (21/23) |
| TableSectionTerm@10 | 0.0% (0/3) |
| TableSection@10 | 0.0% (0/3) |
| TableDocTerm@10 | 0.0% (0/3) |

## Scope provenance

| Metric | Value |
|---|---|
| Labelled questions (gold product present, valid) | 23 |
| Automatic scope false positives | 0/23 (0.0%) |
| Gold-null questions (excluded from FP denominator) | 0 |
| Gold-null with an automatic effective product | 0 |
| Explicitly scoped questions | 0 |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 10 | 1.000 | 1.000 |
| en-natural | 10 | 1.000 | 0.920 |
| de-paraphrase | 2 | 1.000 | 1.000 |
| code | 1 | 1.000 | 1.000 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | sb-chunk-model | en-natural | 1 | step/chunk-oriented-processing.adoc | Chunk-oriented Processing | 23 ms | How does chunk-oriented processing work in Spring Batch? |
| 2 | sb-chunk-model-de | de-paraphrase | 1 | step/chunk-oriented-processing.adoc | Chunk-oriented Processing | 119 ms | Wie funktioniert die chunk-orientierte Verarbeitung in Spring Batch? |
| 3 | sb-commit-interval | identifier | 1 | step/chunk-oriented-processing/commit-interval.adoc | The Commit Interval | 237 ms | How does the commit interval control chunk processing? |
| 4 | sb-job-execution | en-natural | 5 | domain.adoc | The Domain Language of Batch | 163 ms | What is the difference between a JobExecution and a StepExecution? |
| 5 | sb-execution-context | identifier | 1 | domain.adoc | The Domain Language of Batch | 139 ms | What is stored in the ExecutionContext? |
| 6 | sb-jdbc-cursor-reader | identifier | 1 | readers-and-writers/database.adoc | Database | 190 ms | How do I read database rows with JdbcCursorItemReader? |
| 7 | sb-flat-file-reader | identifier | 1 | readers-and-writers/flat-files/file-item-reader.adoc | FlatFileItemReader | 156 ms | How do I read a delimited flat file with FlatFileItemReader? |
| 8 | sb-flat-file-writer | identifier | 1 | readers-and-writers/flat-files/file-item-writer.adoc | FlatFileItemWriter | 163 ms | How do I write a flat file with FlatFileItemWriter? |
| 9 | sb-json-reader | identifier | 1 | readers-and-writers/json-reading-writing.adoc | JSON Item Readers And Writers | 152 ms | How do I read JSON records with JsonItemReader? |
| 10 | sb-skip | en-natural | 1 | step/chunk-oriented-processing/configuring-skip.adoc | Configuring Skip Logic | 134 ms | How do I skip failed items during a step? |
| 11 | sb-retry | en-natural | 1 | step/chunk-oriented-processing/retry-logic.adoc | Configuring Retry Logic | 171 ms | How do I configure retry logic for item processing? |
| 12 | sb-skip-listener | identifier | 1 | step/chunk-oriented-processing/intercepting-execution.adoc | Intercepting Step Execution | 159 ms | Which listener is called for skipped items? |
| 13 | sb-tasklet | code | 1 | step/tasklet.adoc | TaskletStep | 157 ms | What is a TaskletStep and how do I implement a custom Tasklet? |
| 14 | sb-conditional-flow | en-natural | 1 | step/controlling-flow.adoc | Controlling Step Flow | 121 ms | How do I branch to a step based on exit status? |
| 15 | sb-late-binding | identifier | 1 | step/late-binding.adoc | Late Binding of Job and Step Attributes | 154 ms | What is late binding with StepScope in Spring Batch? |
| 16 | sb-restart | en-natural | 1 | step/chunk-oriented-processing/restart.adoc | Configuring a Step for Restart | 147 ms | How do I configure a step to be restartable? |
| 17 | sb-jdbc-repository | identifier | 1 | job/configuring-repository.adoc | Configuring a JobRepository | 152 ms | How do I configure a JDBC JobRepository? |
| 18 | sb-job-operator | en-natural | 1 | job/configuring-operator.adoc | Configuring a JobOperator | 119 ms | What is the JobOperator responsible for? |
| 19 | sb-incrementer | identifier | 1 | job/advanced-meta-data.adoc | Advanced Metadata Usage | 138 ms | How do I increment JobParameters for a new job run? |
| 20 | sb-partitioning | en-natural | 1 | scalability.adoc | Scaling and Parallel Processing | 156 ms | How do I configure partitioning with PartitionHandler in Spring Batch? |
| 21 | sb-multithreaded-de | de-paraphrase | 1 | scalability.adoc | Scaling and Parallel Processing | 69 ms | Wie kann ich einen Step mit mehreren Threads ausführen? |
| 22 | sb-test-step | en-natural | 1 | testing.adoc | Unit Testing | 149 ms | How do I test an individual batch step? |
| 23 | sb-job-restartability-2 | en-natural | 1 | job/configuring-job.adoc | Configuring a Job | 135 ms | What does restartability mean for a Spring Batch job? |
