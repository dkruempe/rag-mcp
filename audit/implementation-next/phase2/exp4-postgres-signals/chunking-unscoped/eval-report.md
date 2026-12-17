# KB retrieval evaluation

- Generated: 2026-12-16T20:09:52.226277382Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-ibm-chunking.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 29 (valid 29, invalid 0)
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Schema: v11, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@10 | 0.862 |
| MRR@10 | 0.776 |
| Recall@10 (strict substring) | 0.862 |
| MRR@10 (strict substring) | 0.727 |
| p50 latency | 158 ms |
| p95 latency | 247 ms |
| warmup (excluded) | 5775 ms |
| Citation resolvable | 100.0% (25/25) |
| Expected terms found | 96.0% (24/25) |
| TableSectionTerm@10 | 3.4% (1/29) |
| TableSection@10 | 10.3% (3/29) |
| TableDocTerm@10 | 6.9% (2/29) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| table | 7 | 0.857 | 0.857 |
| code | 6 | 1.000 | 1.000 |
| error | 4 | 0.750 | 0.563 |
| multi-page | 5 | 0.800 | 0.800 |
| syntax | 6 | 0.833 | 0.625 |
| heading | 1 | 1.000 | 0.500 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | chunk-db2-lock-table-syntax | syntax | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 222 ms | What is the syntax of the Db2 LOCK TABLE statement? |
| 2 | chunk-db2-lock-modes | table | miss | db2_sql_reference_115.pdf | PostgreSQL: Documentation: 19: LOCK | 265 ms | Which lock modes can LOCK TABLE request and what do they mean? |
| 3 | chunk-db2-merge-syntax | syntax | 4 | db2_sql_reference_115.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 247 ms | How do I merge rows into a Db2 table with the MERGE statement? |
| 4 | chunk-db2-rename-table | syntax | 2 | db2_sql_reference_115.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 170 ms | How do I rename a Db2 table with the RENAME statement? |
| 5 | chunk-db2-explain-operator | table | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 166 ms | Which columns are in the EXPLAIN_OPERATOR table? |
| 6 | chunk-db2-explain-tables | table | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 175 ms | Which EXPLAIN tables does Db2 provide for access-plan analysis? |
| 7 | chunk-db2-truncate | syntax | miss | db2_sql_reference_115.pdf | PostgreSQL: Documentation: 19: TRUNCATE | 158 ms | How do I delete all rows from a table with TRUNCATE? |
| 8 | chunk-db2-restore-syntax | multi-page | 1 | db2_commands_115.pdf | IBM Db2 V11.5: Command Reference | 168 ms | What is the syntax and required options of RESTORE DATABASE? |
| 9 | chunk-db2-rollforward-syntax | multi-page | miss | db2_commands_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 123 ms | How do I roll forward transaction logs after a restore? |
| 10 | chunk-db2-reorg-syntax | multi-page | 1 | db2_commands_115.pdf | IBM Db2 V11.5: Command Reference | 137 ms | How do I reorganize a table and reclaim space with REORG TABLE? |
| 11 | chunk-cics-file-attributes | table | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 131 ms | Which attributes does a CICS FILE resource definition support? |
| 12 | chunk-cics-tdqueue-attributes | table | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 114 ms | Which attributes does a CICS TDQUEUE resource definition support? |
| 13 | chunk-cics-link-commarea | code | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 120 ms | How do I pass a COMMAREA with EXEC CICS LINK? |
| 14 | chunk-cics-return-commarea | code | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 115 ms | How do I return control with a COMMAREA using EXEC CICS RETURN? |
| 15 | chunk-cics-handle-abend | code | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 131 ms | How do I handle an abend and program-level abend exits in CICS? |
| 16 | chunk-cics-dpl | multi-page | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 122 ms | How does distributed program link (DPL) work in CICS? |
| 17 | chunk-cics-commarea-to-channels | code | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 225 ms | How do I migrate LINK commands that pass COMMAREAs to channels? |
| 18 | chunk-cobol-initialize | syntax | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 183 ms | What is the syntax of the COBOL INITIALIZE statement? |
| 19 | chunk-cobol-evaluate | syntax | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 136 ms | How does the COBOL EVALUATE statement choose among conditions? |
| 20 | chunk-cobol-picture | table | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 206 ms | Which PICTURE symbols can I use for numeric editing in COBOL? |
| 21 | chunk-cobol-move | table | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 129 ms | Which rules apply to elementary MOVE statements in COBOL? |
| 22 | chunk-cobol-json-parse | code | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 109 ms | How does the COBOL JSON PARSE statement work? |
| 23 | chunk-zos-lpa | heading | 2 | zos_abcs_vol1.pdf | Introduction to the New Mainframe: z/OS Basics | 136 ms | What is the link pack area (LPA) used for in z/OS? |
| 24 | chunk-zos-acl | code | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 165 ms | How do I create an access ACL for a file in z/OS UNIX? |
| 25 | chunk-zos-encryption | multi-page | 1 | zos_abcs_vol1.pdf | ABCs of z/OS System Programming Volume 1 | 128 ms | How does z/OS data set encryption protect data at rest? |
| 26 | chunk-cics-srt-abend-codes | error | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 138 ms | Which CICS abend codes does the SRT system recovery table define? |
| 27 | chunk-cics-abend-processing | error | 1 | cics_start_to_finish.pdf | Introduction to CICS Transaction Server and the Ecosystem | 168 ms | How does CICS abend processing and dump creation work? |
| 28 | chunk-cobol-file-status | error | 4 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 173 ms | What do COBOL file status codes mean and where are they documented? |
| 29 | chunk-zos-completion-codes | error | miss | zos_basics.pdf | ABCs of z/OS System Programming Volume 1 | 183 ms | Where are z/OS system and product completion codes explained? |
