# KB retrieval evaluation

- Generated: 2026-12-17T05:09:01.301510731Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-cross-product.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 8 (valid 8, invalid 0)
- Split: off (seed 42), selected 8/8
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Content SHA-256: a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a
- Schema: v12, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@1 | 0.250 |
| Recall@5 | 0.875 |
| Recall@10 | 1.000 |
| MRR@10 | 0.443 |
| Recall@1 (strict substring) | 0.250 |
| Recall@5 (strict substring) | 0.875 |
| Recall@10 (strict substring) | 1.000 |
| MRR@10 (strict substring) | 0.443 |
| p50 latency | 209 ms |
| p95 latency | 495 ms |
| warmup (excluded) | 5737 ms |
| Citation resolvable | 100.0% (8/8) |
| TableSectionTerm@10 | 0.0% (0/6) |
| TableSection@10 | 0.0% (0/6) |
| TableDocTerm@10 | 0.0% (0/6) |

## Scope provenance

| Metric | Value |
|---|---|
| Labelled questions (gold product present, valid) | 0 |
| Automatic scope false positives | 0/0 (0.0%) |
| Gold-null questions (excluded from FP denominator) | 8 |
| Gold-null with an automatic effective product | 0 |
| Explicitly scoped questions | 0 |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| en-natural | 8 | 1.000 | 0.443 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | cross-cics-db2-commarea | en-natural | 1 | title ~ /.*(CICS\|Db2).*/ | CICS TS for z/OS: Developing CICS Applications | 298 ms | How do I use CICS COMMAREA from a Db2 stored procedure? |
| 2 | cross-cobol-cics-link | en-natural | 3 | title ~ /.*(CICS\|COBOL).*/ | CICS TS for z/OS: Developing CICS Applications | 239 ms | Can a COBOL program call a CICS transaction with EXEC CICS LINK? |
| 3 | cross-spring-batch-db2 | en-natural | 4 | title ~ /.*(Spring Batch\|Db2).*/ | Spring Batch | 132 ms | How does Spring Batch write to a Db2 table? |
| 4 | cross-zos-cobol-jcl | en-natural | 4 | title ~ /.*(z/OS\|COBOL).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 274 ms | How do I configure a z/OS JCL job that runs a COBOL program? |
| 5 | cross-cics-spring | en-natural | 3 | title ~ /.*(CICS\|Spring Boot).*/ | Spring Boot Application | 202 ms | How do I call a CICS program from Java using Spring Boot? |
| 6 | cross-db2-platforms | en-natural | 8 | title ~ /.*Db2.*/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 495 ms | How does Db2 for z/OS differ from Db2 LUW for locking? |
| 7 | cross-spring-zos | en-natural | 4 | title ~ /.*(Spring Boot\|z/OS).*/ | Spring Boot Application | 151 ms | How do I deploy a Spring Boot application on z/OS with JCL? |
| 8 | cross-mq-cics-cobol | en-natural | 1 | title ~ /.*(CICS\|COBOL\|MQ).*/ | Introduction to CICS Transaction Server and the Ecosystem | 209 ms | How do I use MQ from CICS and COBOL? |
