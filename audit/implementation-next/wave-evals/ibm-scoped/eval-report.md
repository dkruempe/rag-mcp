# KB retrieval evaluation

- Generated: 2026-12-17T05:06:40.485714164Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-ibm.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: scoped per question
- Questions: 162 (valid 162, invalid 0)
- Split: off (seed 42), selected 162/162
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Content SHA-256: a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a
- Schema: v12, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@1 | 0.809 |
| Recall@5 | 0.938 |
| Recall@10 | 0.981 |
| MRR@10 | 0.863 |
| Recall@1 (strict substring) | 0.796 |
| Recall@5 (strict substring) | 0.920 |
| Recall@10 (strict substring) | 0.963 |
| MRR@10 (strict substring) | 0.849 |
| p50 latency | 77 ms |
| p95 latency | 141 ms |
| warmup (excluded) | 5838 ms |
| Citation resolvable | 100.0% (159/159) |
| Expected terms found | 100.0% (12/12) |
| TableSectionTerm@10 | 0.0% (0/162) |
| TableSection@10 | 1.9% (3/162) |
| TableDocTerm@10 | 0.0% (0/162) |

## Scope provenance

| Metric | Value |
|---|---|
| Labelled questions (gold product present, valid) | 162 |
| Automatic scope false positives | 0/162 (0.0%) |
| Gold-null questions (excluded from FP denominator) | 0 |
| Gold-null with an automatic effective product | 0 |
| Explicitly scoped questions | 162 |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 50 | 1.000 | 0.931 |
| en-natural | 82 | 1.000 | 0.838 |
| de-paraphrase | 30 | 0.900 | 0.820 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | db2-lock-table | en-natural | 1 | title ~ /.*SQL Reference.*/ | IBM Db2 V11.5: SQL Reference | 229 ms | How do I lock a table explicitly? |
| 2 | db2-sqlcode-803 | identifier | 1 | title ~ /.*Codes.*/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 141 ms | What does SQLCODE -803 mean? |
| 3 | db2-sqlcode-911-luw | identifier | 1 | db2_perf_tune_115.pdf | IBM Db2 V11.5: Performance Tuning | 109 ms | What does SQLCODE -911 mean when a transaction waits for a lock? |
| 4 | db2-sqlcode-911-zos | identifier | 1 | db2z_12_codesbook.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 151 ms | What does SQLCODE -911 mean in Db2 for z/OS? |
| 5 | db2-merge | en-natural | 1 | title ~ /.*SQL Reference.*/ | IBM Db2 V11.5: SQL Reference | 163 ms | How do I merge rows into a table? |
| 6 | cics-link | identifier | 1 | title ~ /.*(Developing CICS Applications\|Intercommunication Guide).*/ | CICS TS for z/OS: Intercommunication Guide | 153 ms | How does EXEC CICS LINK work? |
| 7 | cics-return | en-natural | 1 | title ~ /.*Developing CICS Applications.*/ | CICS TS for z/OS: Developing CICS Applications | 129 ms | How do I return control from a CICS program? |
| 8 | cics-commarea | identifier | 1 | title ~ /.*Developing CICS Applications.*/ | CICS TS for z/OS: Developing CICS Applications | 89 ms | How do I pass data with DFHCOMMAREA? |
| 9 | cobol-initialize | en-natural | 1 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 137 ms | How do I initialize a COBOL data item? |
| 10 | cobol-evaluate | en-natural | 1 | title ~ /.*Language Reference.*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 107 ms | How does the EVALUATE statement work? |
| 11 | zos-program-management | en-natural | 1 | title ~ /.*(Program Management\|z/OS Basics).*/ | Introduction to the New Mainframe: z/OS Basics | 128 ms | How are load modules managed in z/OS? |
| 12 | zos-program-object | en-natural | 1 | title ~ /.*Program Management.*/ | z/OS: z/OS MVS Program Management: Advanced Facilities | 102 ms | What is a z/OS program object? |
| 13 | cics-channels-link-xctl | identifier | 3 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 119 ms | How do I pass a channel on an EXEC CICS LINK or XCTL command? |
| 14 | cics-getmain-shared | identifier | 2 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 115 ms | What is the EXEC CICS GETMAIN SHARED command for? |
| 15 | cics-return-immediate | identifier | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 95 ms | What does EXEC CICS RETURN IMMEDIATE do? |
| 16 | cics-resp-nohandle | identifier | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 97 ms | What is the difference between the RESP and NOHANDLE options? |
| 17 | cics-link-commarea-migrate | identifier | 2 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 117 ms | How do I migrate an EXEC CICS LINK command that passes a COMMAREA? |
| 18 | cics-dpl | identifier | 1 | title ~ /.*(Developing CICS Applications\|Intercommunication Guide).*/ | CICS TS for z/OS: Developing CICS Applications | 112 ms | How does distributed program link (DPL) work? |
| 19 | cics-ipconn | identifier | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 82 ms | What is an IPCONN resource definition? |
| 20 | cics-ceda-define | identifier | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 73 ms | How do I use the CEDA DEFINE command? |
| 21 | cics-dfhcsdup-upgrade | identifier | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 69 ms | What does the DFHCSDUP UPGRADE command do? |
| 22 | cics-akpfreq | identifier | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 88 ms | What is the activity keypoint frequency (AKPFREQ)? |
| 23 | cics-query-security | identifier | 1 | security-guide_pdf.pdf | CICS TS for z/OS: RACF Security Guide | 128 ms | How do I use the EXEC CICS QUERY SECURITY command to check resource access? |
| 24 | cics-eib-fields | identifier | 1 | cics_start_to_finish.pdf | Introduction to CICS Transaction Server and the Ecosystem | 165 ms | What information does the CICS execute interface block (EIB) contain? |
| 25 | cics-abend-handling | en-natural | 8 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 147 ms | How does CICS handle abends in an application program? |
| 26 | cics-commarea-to-channels | en-natural | 1 | title ~ /.*(Developing CICS Applications\|Introduction to CICS Transaction Server).*/ | Introduction to CICS Transaction Server and the Ecosystem | 130 ms | How do I migrate an application from COMMAREAs to channels? |
| 27 | cics-channel-best-practices | en-natural | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 103 ms | What are the best practices for designing a channel? |
| 28 | cics-ceci | en-natural | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 130 ms | What is the CICS command-level interpreter (CECI) used for? |
| 29 | cics-document-templates | en-natural | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 107 ms | How do I set up document templates in CICS? |
| 30 | cics-function-shipping | en-natural | 1 | intercommunication_pdf.pdf | CICS TS for z/OS: Intercommunication Guide | 85 ms | How does function shipping work in CICS? |
| 31 | cics-transaction-routing | en-natural | 1 | intercommunication_pdf.pdf | CICS TS for z/OS: Intercommunication Guide | 67 ms | How does transaction routing work in CICS? |
| 32 | cics-async-start-retrieve | en-natural | 1 | intercommunication_pdf.pdf | CICS TS for z/OS: Intercommunication Guide | 83 ms | How do I start a remote transaction asynchronously? |
| 33 | cics-define-file | en-natural | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 91 ms | How do I define a file to CICS? |
| 34 | cics-ceda-install | en-natural | 3 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 65 ms | How do I install a resource group with CEDA? |
| 35 | cics-tcpipservice | en-natural | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 71 ms | What is a TCPIPSERVICE resource definition used for? |
| 36 | cics-mxt | en-natural | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 90 ms | How do I set the maximum number of concurrent tasks in a CICS region? |
| 37 | cics-db2-attachment-tuning | en-natural | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 68 ms | How do I tune the CICS Db2 attachment facility? |
| 38 | cics-sos-dsa | en-natural | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 75 ms | What causes short-on-storage conditions in dynamic storage areas? |
| 39 | cics-monitor-response-time | en-natural | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 68 ms | How do I monitor response time in CICS? |
| 40 | cics-file-security-check | en-natural | 6 | security-guide_pdf.pdf | Architect's Guide to IBM CICS on System z | 73 ms | How does CICS check authority to access a file? |
| 41 | cics-racf-transaction-profiles | en-natural | 1 | security-guide_pdf.pdf | CICS TS for z/OS: RACF Security Guide | 76 ms | How do I define transaction profiles in RACF for CICS? |
| 42 | cics-default-user | en-natural | 1 | security-guide_pdf.pdf | CICS TS for z/OS: RACF Security Guide | 70 ms | What is the CICS default user ID? |
| 43 | cics-commarea-vs-channels | en-natural | 1 | cics_start_to_finish.pdf | Introduction to CICS Transaction Server and the Ecosystem | 72 ms | What is the difference between COMMAREA and channels and containers? |
| 44 | cics-pseudo-conversation | en-natural | 1 | cics_start_to_finish.pdf | Introduction to CICS Transaction Server and the Ecosystem | 65 ms | What is the CICS pseudo-conversational programming style? |
| 45 | cics-de-commarea | de-paraphrase | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 93 ms | Wie übergebe ich Daten mit einer COMMAREA zwischen CICS-Programmen? |
| 46 | cics-de-exception-conditions | de-paraphrase | 1 | application-programming_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 76 ms | Wie gehe ich in einem CICS-Programm mit Ausnahmebedingungen um? |
| 47 | cics-de-data-conversion | de-paraphrase | 5 | intercommunication_pdf.pdf | CICS TS for z/OS: Developing CICS Applications | 76 ms | Wie funktioniert die Datenkonvertierung zwischen CICS-Systemen? |
| 48 | cics-de-remote-connection | de-paraphrase | 1 | intercommunication_pdf.pdf | CICS TS for z/OS: Intercommunication Guide | 75 ms | Wie definiere ich eine Verbindung zu einem Remote-System in CICS? |
| 49 | cics-de-ceda-copy | de-paraphrase | 1 | resource-reference_pdf.pdf | CICS TS for z/OS: Resource Reference | 80 ms | Wie kopiere ich Ressourcendefinitionen mit dem CEDA-Befehl? |
| 50 | cics-de-tdqueue | de-paraphrase | 7 | resource-reference_pdf.pdf | CICS TS for z/OS: Configuring CICS | 63 ms | Wie definiere ich eine transient data queue in CICS? |
| 51 | cics-de-vsam-performance | de-paraphrase | 1 | performance_pdf.pdf | CICS TS for z/OS: Performance Guide | 75 ms | Wie optimiere ich die Leistung von VSAM-Dateien in CICS? |
| 52 | cics-de-racf | de-paraphrase | 4 | security-guide_pdf.pdf | CICS TS for z/OS: RACF Security Guide | 75 ms | Wie schütze ich CICS-Ressourcen mit RACF? |
| 53 | cobol-ident-initialize | identifier | 1 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 119 ms | How does INITIALIZE set selected data items to their initial values? |
| 54 | cobol-ident-evaluate | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 81 ms | How does EVALUATE choose between multiple alternative conditions? |
| 55 | cobol-ident-string | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 98 ms | How does STRING concatenate partial fields into one field? |
| 56 | cobol-ident-unstring | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 130 ms | How does UNSTRING split one field into multiple fields? |
| 57 | cobol-ident-inspect | identifier | 1 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 145 ms | How does INSPECT count or replace characters in a data item? |
| 58 | cobol-ident-perform | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 70 ms | How does PERFORM execute a paragraph or range repeatedly? |
| 59 | cobol-ident-json-parse | identifier | 1 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 107 ms | How does JSON PARSE convert JSON text into COBOL data items? |
| 60 | cobol-ident-sort | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 74 ms | How does SORT order records before they are processed? |
| 61 | cobol-ident-call | identifier | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 80 ms | How does CALL invoke another program or procedure? |
| 62 | cobol-nat-elementary-moves | en-natural | 4 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 100 ms | How are numeric and alphanumeric data items moved to one another? |
| 63 | cobol-nat-group-moves | en-natural | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 88 ms | What happens when a group item or alphanumeric literal is moved? |
| 64 | cobol-nat-nested-if | en-natural | 1 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 118 ms | How do I test several conditions in sequence without repeating the ELSE clause? |
| 65 | cobol-nat-binary-search | en-natural | 2 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 111 ms | How can I locate a table entry without scanning every element? |
| 66 | cobol-nat-copy-search-order | en-natural | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 71 ms | In what order does the compiler search for copy members? |
| 67 | cobol-nat-picture-editing | en-natural | 4 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 79 ms | Which PICTURE symbols insert currency signs, decimal points, and editing characters? |
| 68 | cobol-nat-figurative-constants | en-natural | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 110 ms | What values do figurative constants such as ZERO, SPACE, and HIGH-VALUE represent? |
| 69 | cobol-nat-declaratives | en-natural | 4 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 120 ms | Where do I put error-handling routines that run when a file operation fails? |
| 70 | cobol-nat-inline-perform | en-natural | 7 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 93 ms | Should I write the code a routine executes inside the loop or in a separate paragraph? |
| 71 | cobol-nat-changing-case | en-natural | 8 | title ~ /.*(Language Reference\|Programming Guide).*/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 90 ms | How can I convert alphanumeric text to uppercase or lowercase? |
| 72 | cobol-nat-relational-comparison | en-natural | 2 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 58 ms | How are numeric operands compared in relational conditions? |
| 73 | cobol-nat-vsam-close | en-natural | 3 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 67 ms | What happens when a VSAM file is closed? |
| 74 | cobol-nat-vsam-add-record | en-natural | 2 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 76 ms | How do I add a new record to a VSAM file? |
| 75 | cobol-nat-nested-programs | en-natural | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 99 ms | How does one program call another program that is linked into the same load module? |
| 76 | cobol-nat-external-clause | en-natural | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 115 ms | How can separate programs share the same working-storage data item? |
| 77 | cobol-de-redefines | de-paraphrase | miss | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 115 ms | Wie überlagere ich denselben Speicherbereich mit unterschiedlichen Datendefinitionen? |
| 78 | cobol-de-comments | de-paraphrase | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 83 ms | Wie kennzeichne ich Kommentare im COBOL-Quelltext? |
| 79 | cobol-de-move | de-paraphrase | 1 | cobol_language_reference.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 75 ms | Wie kopiere ich den Inhalt eines Datenelements in ein anderes? |
| 80 | cobol-de-changing-case | de-paraphrase | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 88 ms | Wie wandle ich Text in Groß- oder Kleinschreibung um? |
| 81 | cobol-de-nested-program | de-paraphrase | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 79 ms | Wie rufe ich ein verschachteltes COBOL-Programm auf? |
| 82 | cobol-de-share-data | de-paraphrase | 1 | cobol_programming_guide.pdf | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 79 ms | Wie übergebe ich Daten an ein anderes Programm? |
| 83 | db2-sql-truncate | en-natural | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 105 ms | How do I delete every row from a table without dropping the table definition? |
| 84 | db2-sql-create-index | en-natural | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 110 ms | How do I create an index on one or more columns of a table? |
| 85 | db2-sql-savepoint | en-natural | 2 | db2_sql_reference_115.pdf | IBM Db2 V11.5: APIs | 110 ms | How do I mark a point inside a transaction so that I can roll back to it later? |
| 86 | db2-sql-grant-table | identifier | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 110 ms | Which privileges can be granted on a table, view, or nickname with the GRANT statement? |
| 87 | db2-sql-get-diagnostics | identifier | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 109 ms | How do I retrieve SQLSTATE and message text after a statement with GET DIAGNOSTICS? |
| 88 | db2-sql-declare-global-temp-table | identifier | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 100 ms | How do I declare a global temporary table with DECLARE GLOBAL TEMPORARY TABLE? |
| 89 | db2-sql-explain | en-natural | 6 | db2_sql_reference_115.pdf | IBM Db2 V11.5: Performance Tuning | 102 ms | How do I capture the access plan that the optimizer chooses for a query with EXPLAIN? |
| 90 | db2-sql-create-sequence | en-natural | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 96 ms | How do I generate sequential numbers automatically with CREATE SEQUENCE? |
| 91 | db2-sql-json-value | en-natural | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 100 ms | How do I extract a scalar value from a JSON document with JSON_VALUE? |
| 92 | db2-sql-listagg | de-paraphrase | 1 | db2_sql_reference_115.pdf | IBM Db2 V11.5: SQL Reference | 96 ms | Wie verkette ich Werte aus mehreren Zeilen zu einer einzigen Liste? |
| 93 | db2-sql-rename | en-natural | 2 | db2_sql_reference_115.pdf | IBM Db2 V11.5: Performance Tuning | 84 ms | How do I rename an existing table or index? |
| 94 | db2-cfg-locktimeout | identifier | 5 | db2_config_param_115.pdf | IBM Db2 V11.5: Built-In Routines and Views | 58 ms | What does the locktimeout database configuration parameter control? |
| 95 | db2-cfg-self-tuning-mem | identifier | 1 | db2_config_param_115.pdf | IBM Db2 V11.5: Configuration Parameters | 66 ms | How does self_tuning_mem change the memory configuration of a database? |
| 96 | db2-cfg-applheapsz | en-natural | 1 | db2_config_param_115.pdf | IBM Db2 V11.5: Configuration Parameters | 66 ms | How do I size the application heap with applheapsz? |
| 97 | db2-cfg-pckcachesz | en-natural | 1 | db2_config_param_115.pdf | IBM Db2 V11.5: Configuration Parameters | 64 ms | What is the package cache and how is its size set with pckcachesz? |
| 98 | db2-cfg-sortheap | de-paraphrase | 1 | db2_config_param_115.pdf | IBM Db2 V11.5: Configuration Parameters | 71 ms | Wie beeinflusst sortheap die Größe des Sortier-Heaps? |
| 99 | db2-cfg-maxlocks | identifier | 1 | db2_config_param_115.pdf | IBM Db2 V11.5: Configuration Parameters | 72 ms | What percentage does maxlocks specify before lock escalation occurs? |
| 100 | db2-cfg-logprimary | de-paraphrase | 1 | db2_config_param_115.pdf | IBM Db2 V11.5: Configuration Parameters | 71 ms | Wie viele primäre Logdateien lege ich mit logprimary fest? |
| 101 | db2-cmd-backup | en-natural | 1 | db2_commands_115.pdf | IBM Db2 V11.5: Command Reference | 77 ms | How do I take an offline backup of a database? |
| 102 | db2-cmd-restore | en-natural | 3 | db2_commands_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 66 ms | How do I restore a database from a backup image? |
| 103 | db2-cmd-rollforward | identifier | 1 | db2_commands_115.pdf | IBM Db2 V11.5: Command Reference | 83 ms | How do I roll forward transaction logs after a restore with ROLLFORWARD DATABASE? |
| 104 | db2-cmd-reorg-table | en-natural | 7 | db2_commands_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 81 ms | How do I reorganize a table to reclaim space and rebuild its data? |
| 105 | db2-cmd-runstats | identifier | 2 | db2_commands_115.pdf | IBM Db2 V11.5: Performance Tuning | 73 ms | How do I collect table and index statistics with RUNSTATS? |
| 106 | db2-cmd-load | de-paraphrase | 1 | db2_commands_115.pdf | IBM Db2 V11.5: Command Reference | 68 ms | Wie lade ich Daten mit dem LOAD-Kommando in eine Tabelle? |
| 107 | db2-api-backup | identifier | 1 | db2_api_guide_115.pdf | IBM Db2 V11.5: APIs | 76 ms | Which Db2 API backs up a database or a table space? |
| 108 | db2-api-cfgset | identifier | 1 | db2_api_guide_115.pdf | IBM Db2 V11.5: APIs | 75 ms | How do I set database manager or database configuration parameters with db2CfgSet? |
| 109 | db2-api-snapshot | en-natural | 1 | db2_api_guide_115.pdf | IBM Db2 V11.5: APIs | 87 ms | How do I take a snapshot of the database manager operational status with db2GetSnapshot? |
| 110 | db2-api-load | en-natural | 1 | db2_api_guide_115.pdf | IBM Db2 V11.5: APIs | 66 ms | How do I load data into a table through the db2Load API? |
| 111 | db2-api-export | en-natural | 1 | db2_api_guide_115.pdf | IBM Db2 V11.5: APIs | 63 ms | How do I export data from a database with the db2Export API? |
| 112 | db2-api-ping | de-paraphrase | 1 | db2_api_guide_115.pdf | IBM Db2 V11.5: APIs | 66 ms | Wie prüfe ich die Netzwerkantwortzeit mit db2DatabasePing? |
| 113 | db2-routine-admin-cmd | identifier | 1 | db2_built-in_routines_and_views_115.pdf | IBM Db2 V11.5: Built-In Routines and Views | 158 ms | How do I run a Db2 command from SQL with the ADMIN_CMD procedure? |
| 114 | db2-routine-mon-get-activity | en-natural | 1 | db2_built-in_routines_and_views_115.pdf | IBM Db2 V11.5: Built-In Routines and Views | 119 ms | How do I list the activities that are currently running with MON_GET_ACTIVITY? |
| 115 | db2-routine-mon-get-locks | en-natural | 1 | db2_built-in_routines_and_views_115.pdf | IBM Db2 V11.5: Built-In Routines and Views | 129 ms | How do I list all locks in the currently connected database with MON_GET_LOCKS? |
| 116 | db2-routine-get-message | de-paraphrase | 1 | db2_built-in_routines_and_views_115.pdf | IBM Db2 V11.5: Built-In Routines and Views | 130 ms | Wie rufe ich den Text einer Db2-Meldung mit der GET_MESSAGE-Prozedur ab? |
| 117 | db2-ha-hadr | en-natural | 1 | db2_data_recov_ha_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 74 ms | How does HADR keep a standby database synchronized with the primary database? |
| 118 | db2-ha-redirected-restore | en-natural | 1 | db2_data_recov_ha_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 71 ms | How do I restore a backup into a different path with a redirected restore operation? |
| 119 | db2-ha-incremental | identifier | 1 | db2_data_recov_ha_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 59 ms | How do incremental backup and recovery work in Db2? |
| 120 | db2-ha-history-status | en-natural | 1 | db2_data_recov_ha_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 59 ms | What do the status values in the recovery history file mean? |
| 121 | db2-ha-hadr-reads | de-paraphrase | miss | db2_data_recov_ha_115.pdf | IBM Db2 V11.5: Data Recovery and High Availability | 61 ms | Wie kann ich von einer HADR-Standby-Datenbank lesen? |
| 122 | db2-perf-lock-management | en-natural | 1 | db2_perf_tune_115.pdf | IBM Db2 V11.5: Performance Tuning | 63 ms | How do I diagnose and reduce lock waits and lock timeouts? |
| 123 | db2-perf-db2pd | identifier | 1 | title ~ /.*(Performance Tuning\|Command Reference).*/ | IBM Db2 V11.5: Performance Tuning | 84 ms | How do I monitor Db2 with the db2pd tool? |
| 124 | db2-perf-design-advisor | en-natural | 1 | db2_perf_tune_115.pdf | IBM Db2 V11.5: Performance Tuning | 63 ms | How does the Design Advisor recommend indexes for a workload? |
| 125 | db2-perf-db2look | de-paraphrase | 1 | title ~ /.*(Performance Tuning\|Command Reference).*/ | IBM Db2 V11.5: Command Reference | 91 ms | Wie extrahiere ich die DDL-Definitionen einer Datenbank mit db2look? |
| 126 | db2-sec-rcac-rules | en-natural | 1 | db2_sec_guide_115.pdf | IBM Db2 11.5: Database Security Guide | 87 ms | How do row permissions and column masks work in row and column access control? |
| 127 | db2-sec-lbac-policies | identifier | 1 | db2_sec_guide_115.pdf | IBM Db2 11.5: Database Security Guide | 60 ms | How do I create and apply an LBAC security policy? |
| 128 | db2-sec-trusted-context | en-natural | 1 | db2_sec_guide_115.pdf | IBM Db2 11.5: Database Security Guide | 67 ms | How do trusted contexts allow a connection to switch to another user ID? |
| 129 | db2-sec-audit | de-paraphrase | 1 | db2_sec_guide_115.pdf | IBM Db2 11.5: Database Security Guide | 69 ms | Wie aktiviere ich die Auditierung von Datenbankaktivitäten in Db2? |
| 130 | db2-plsql-anonymous-block | identifier | 1 | db2_sql_procedural_lang_115.pdf | IBM Db2 V11.5: SQL Procedural Languages (PL/SQL) Support | 56 ms | How do I write an anonymous PL/SQL block in Db2? |
| 131 | db2-plsql-exception | de-paraphrase | 1 | db2_sql_procedural_lang_115.pdf | IBM Db2 V11.5: SQL Procedural Languages (PL/SQL) Support | 52 ms | Wie behandle ich Ausnahmen in einem PL/SQL-Block? |
| 132 | db2-plsql-cursor | en-natural | 4 | db2_sql_procedural_lang_115.pdf | IBM Db2 V11.5: SQL Procedural Languages (PL/SQL) Support | 59 ms | How do I open an explicit PL/SQL cursor and fetch rows from it? |
| 133 | zos-jcl-disp | identifier | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 66 ms | What does the DISP parameter on a DD statement control? |
| 134 | zos-jcl-dd-params | identifier | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 76 ms | Which parameters can be coded on a JCL DD statement? |
| 135 | zos-jcl-proc-override | identifier | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 77 ms | How do I override symbolic parameters when calling a cataloged PROC? |
| 136 | zos-lpa | identifier | 1 | title ~ /.*(ABCs of z/OS System Programming Volume 1\|z/OS Basics).*/ | Introduction to the New Mainframe: z/OS Basics | 66 ms | What is the link pack area (LPA) used for? |
| 137 | zos-zfs-grow | identifier | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 70 ms | How do I grow an existing zFS aggregate with the -grow option? |
| 138 | zos-uss-access-acl | identifier | 2 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 83 ms | How do I create an access ACL for a file in z/OS UNIX? |
| 139 | zos-zfs-sysplex-filesys | identifier | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 62 ms | What does the sysplex=filesys mount parameter do? |
| 140 | zos-iewbind-invoke | identifier | 1 | zos_program_management_advanced.pdf | z/OS: z/OS MVS Program Management: Advanced Facilities | 61 ms | How do I invoke the IEWBIND binder API? |
| 141 | zos-iew-reason-code | identifier | 1 | zos_program_management_advanced.pdf | z/OS: z/OS MVS Program Management: Advanced Facilities | 77 ms | How do I retrieve a reason code from a binder API context with __iew_get_reason_code? |
| 142 | zos-gdg | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 72 ms | What is a generation data group and how are its generations referenced? |
| 143 | zos-pdse | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 84 ms | What is a partitioned data set extended (PDSE) and how does it differ from a PDS? |
| 144 | zos-vsam | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 60 ms | What is VSAM and what is it used for? |
| 145 | zos-vtoc | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 61 ms | What is a volume table of contents? |
| 146 | zos-linkage-editor | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 64 ms | How is the linkage editor used to produce an executable program? |
| 147 | zos-load-library | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 60 ms | What is a load library and what does it contain? |
| 148 | zos-object-deck | en-natural | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 62 ms | What is an object deck and where does it come from? |
| 149 | zos-health-checker | en-natural | 1 | zos_abcs_vol1.pdf | ABCs of z/OS System Programming Volume 1 | 61 ms | How does IBM Health Checker for z/OS perform its checks? |
| 150 | zos-cf-encryption | en-natural | 1 | zos_abcs_vol1.pdf | ABCs of z/OS System Programming Volume 1 | 47 ms | What is coupling facility structure encryption? |
| 151 | zos-dataset-encryption | en-natural | 3 | zos_abcs_vol1.pdf | ABCs of z/OS System Programming Volume 1 | 61 ms | How does z/OS data set encryption protect data at rest? |
| 152 | zos-data-spaces | en-natural | 1 | zos_abcs_vol1.pdf | ABCs of z/OS System Programming Volume 1 | 58 ms | What are data spaces used for in a z/Architecture address space? |
| 153 | zos-automount | en-natural | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 70 ms | How does the automount facility work for z/OS UNIX file systems? |
| 154 | zos-binder-message-exit | en-natural | 1 | zos_program_management_advanced.pdf | z/OS: z/OS MVS Program Management: Advanced Facilities | 59 ms | What is the message exit in the binder used for? |
| 155 | zos-binder-exit-registers | en-natural | 1 | zos_program_management_advanced.pdf | z/OS: z/OS MVS Program Management: Advanced Facilities | 76 ms | Which registers are passed to a binder user exit routine at entry? |
| 156 | zos-bldl-pds-entry | en-natural | 1 | zos_program_management_advanced.pdf | z/OS: z/OS MVS Program Management: Advanced Facilities | 70 ms | What does a PDS directory entry look like when returned by BLDL? |
| 157 | zos-dataset-naming-de | de-paraphrase | miss | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 77 ms | Welche Regeln gelten für die Benennung eines z/OS-Datensets? |
| 158 | zos-pds-de | de-paraphrase | 1 | zos_basics.pdf | Introduction to the New Mainframe: z/OS Basics | 58 ms | Was ist ein Partitioned Data Set (PDS)? |
| 159 | zos-dat-de | de-paraphrase | 1 | zos_abcs_vol1.pdf | ABCs of z/OS System Programming Volume 1 | 71 ms | Wie funktioniert die dynamische Adressumsetzung (DAT) im virtuellen Speicher? |
| 160 | zos-zfs-mount-de | de-paraphrase | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 83 ms | Wie binde ich ein zFS-Dateisystem in z/OS UNIX ein? |
| 161 | zos-hardlink-de | de-paraphrase | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 77 ms | Was ist ein Hard Link im z/OS UNIX-Dateisystem? |
| 162 | zos-bpxbatch-de | de-paraphrase | 1 | zos_abcs_vol9.pdf | ABCs of z/OS System Programming Volume 9 | 75 ms | Wie starte ich Shell-Befehle im Batch mit dem BPXBATCH-Utility? |
