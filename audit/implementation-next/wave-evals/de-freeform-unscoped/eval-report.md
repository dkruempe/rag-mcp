# KB retrieval evaluation

- Generated: 2026-12-17T05:07:40.818614347Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-de-freeform.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 35 (valid 35, invalid 0)
- Split: off (seed 42), selected 35/35
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Content SHA-256: a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a
- Schema: v12, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@1 | 0.486 |
| Recall@5 | 0.771 |
| Recall@10 | 0.800 |
| MRR@10 | 0.576 |
| Recall@1 (strict substring) | 0.486 |
| Recall@5 (strict substring) | 0.771 |
| Recall@10 (strict substring) | 0.800 |
| MRR@10 (strict substring) | 0.576 |
| p50 latency | 90 ms |
| p95 latency | 185 ms |
| warmup (excluded) | 5667 ms |
| Citation resolvable | 100.0% (28/28) |
| TableSectionTerm@10 | 0.0% (0/25) |
| TableSection@10 | 0.0% (0/25) |
| TableDocTerm@10 | 0.0% (0/25) |

## Scope provenance

| Metric | Value |
|---|---|
| Labelled questions (gold product present, valid) | 35 |
| Automatic scope false positives | 2/35 (5.7%) |
| Gold-null questions (excluded from FP denominator) | 0 |
| Gold-null with an automatic effective product | 0 |
| Explicitly scoped questions | 0 |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| de-paraphrase | 35 | 0.800 | 0.576 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | de-free-pufferpool | de-paraphrase | 5 | title ~ /Configuration Parameters/ | IBM Db2 V11.5: Performance Tuning | 41 ms | Was ist der Pufferpool in Db2? |
| 2 | de-free-jcl-pgm | de-paraphrase | 2 | title ~ /z/OS Basics\|MVS Program Management/ | ABCs of z/OS System Programming Volume 1 | 185 ms | Wie rufe ich ein Programm in JCL auf? |
| 3 | de-free-chunk | de-paraphrase | 1 | title ~ /Chunk-oriented Processing/ | Chunk-oriented Processing | 125 ms | Wie funktioniert die chunk-orientierte Verarbeitung in Spring Batch? |
| 4 | de-free-tdqueue | de-paraphrase | 1 | title ~ /Configuring CICS/ | CICS TS for z/OS: Configuring CICS | 151 ms | Wie definiere ich eine transiente Datenqueue in CICS? |
| 5 | de-free-lock | de-paraphrase | miss | title ~ /SQL Reference/ | PostgreSQL: Documentation: 19: 13.3. Explicit Locking | 234 ms | Wie sperre ich eine Tabelle explizit? |
| 6 | de-free-cobol-move | de-paraphrase | 5 | title ~ /Programming Guide/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 176 ms | Wie kopiere ich ein Datenelement in ein anderes? |
| 7 | de-free-profiles | de-paraphrase | 1 | title ~ /Profiles/ | Profiles | 105 ms | Wie setze ich aktive Profile programmatisch? |
| 8 | de-free-hadr | de-paraphrase | 1 | title ~ /Data Recovery/ | IBM Db2 V11.5: Data Recovery and High Availability | 108 ms | Wie lese ich von einer HADR-Standby-Datenbank? |
| 9 | de-free-sortheap | de-paraphrase | miss | title ~ /Configuration Parameters/ | Swap memory management | 78 ms | Wie erhöhe ich den Speicher für den Sortierbereich? |
| 10 | de-free-explain | de-paraphrase | 5 | title ~ /Performance Tuning/ | PostgreSQL: Documentation: 19: 14.1. Using EXPLAIN | 133 ms | Wie lese ich den Ausführungsplan einer Abfrage? |
| 11 | de-free-restore | de-paraphrase | 1 | title ~ /Data Recovery/ | IBM Db2 V11.5: Data Recovery and High Availability | 89 ms | Wie stelle ich eine Datenbank aus einer Sicherung wieder her? |
| 12 | de-free-commarea | de-paraphrase | 1 | title ~ /Developing CICS Applications/ | CICS TS for z/OS: Developing CICS Applications | 121 ms | Wie übergebe ich Daten zwischen CICS-Programmen? |
| 13 | de-free-cics-file | de-paraphrase | 1 | title ~ /Configuring CICS/ | CICS TS for z/OS: Configuring CICS | 139 ms | Wie definiere ich eine Datei in CICS? |
| 14 | de-free-isc | de-paraphrase | 9 | title ~ /Intercommunication/ | CICS TS for z/OS: Developing CICS Applications | 74 ms | Wie funktioniert die Kommunikation zwischen zwei CICS-Regionen? |
| 15 | de-free-racf | de-paraphrase | 1 | title ~ /RACF/ | CICS TS for z/OS: RACF Security Guide | 95 ms | Wie sichere ich CICS-Ressourcen mit RACF? |
| 16 | de-free-cics-perf | de-paraphrase | 5 | title ~ /Performance/ | CICS TS for z/OS: RACF Security Guide | 132 ms | Wie verbessere ich die Leistung einer CICS-Region? |
| 17 | de-free-perform-varying | de-paraphrase | 5 | title ~ /Programming Guide/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 124 ms | Wie durchlaufe ich eine Tabelle mit PERFORM VARYING? |
| 18 | de-free-inspect | de-paraphrase | 2 | title ~ /Programming Guide/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Language Reference | 91 ms | Wie prüfe ich den Inhalt eines Feldes mit INSPECT? |
| 19 | de-free-copy | de-paraphrase | miss | title ~ /Programming Guide\|Language Reference/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 111 ms | Wie binde ich eine kopierte Datenstruktur ein? |
| 20 | de-free-file-error | de-paraphrase | 1 | title ~ /Programming Guide/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 98 ms | Wie behandle ich Dateifehler in COBOL? |
| 21 | de-free-call-sub | de-paraphrase | 1 | title ~ /Programming Guide/ | Enterprise COBOL for z/OS: Enterprise COBOL for z/OS 6.4 Programming Guide | 90 ms | Wie rufe ich ein COBOL-Unterprogramm auf? |
| 22 | de-free-iebgener | de-paraphrase | 1 | title ~ /z/OS Basics/ | Introduction to the New Mainframe: z/OS Basics | 73 ms | Wie kopiere ich ein Dataset mit IEBGENER? |
| 23 | de-free-disp | de-paraphrase | 1 | title ~ /z/OS Basics/ | Introduction to the New Mainframe: z/OS Basics | 101 ms | Was bedeutet der Parameter DISP in einem DD-Statement? |
| 24 | de-free-catalog | de-paraphrase | 2 | title ~ /z/OS Basics/ | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 84 ms | Wie katalogisiere ich ein Dataset? |
| 25 | de-free-job | de-paraphrase | 5 | title ~ /z/OS Basics/ | z/OS: z/OS MVS Assembler Services Guide | 76 ms | Wie läuft ein Job in z/OS ab? |
| 26 | de-free-sdsf | de-paraphrase | 1 | title ~ /z/OS Basics/ | Introduction to the New Mainframe: z/OS Basics | 72 ms | Wie prüfe ich den Status eines Jobs mit SDSF? |
| 27 | de-free-datasource | de-paraphrase | 1 | title ~ /Data\|SQL Databases/ | SQL Databases | 59 ms | Wie konfiguriere ich eine Datenbankverbindung? |
| 28 | de-free-port | de-paraphrase | miss | title ~ /Web\|Servlet Web Applications/ | Port publishing and mapping \| Docker Docs | 75 ms | Wie ändere ich den Port des eingebetteten Servers? |
| 29 | de-free-logging | de-paraphrase | 1 | title ~ /Logging/ | Logging | 63 ms | Wie aktiviere ich das Logging für ein Paket? |
| 30 | de-free-testing | de-paraphrase | miss | title ~ /Testing/ | PostgreSQL: Documentation: 19: 19.5. Write Ahead Log | 54 ms | Wie schreibe ich einen Integrationstest? |
| 31 | de-free-properties | de-paraphrase | miss | title ~ /Externalized Configuration/ | PostgreSQL: Documentation: 19: 19.1. Setting Parameters | 62 ms | Wie lese ich Konfigurationswerte aus einer Datei? |
| 32 | de-free-step | de-paraphrase | 1 | title ~ /Configuring a Step/ | Configuring a Step | 52 ms | Wie definiere ich einen Step? |
| 33 | de-free-jobstart | de-paraphrase | 3 | title ~ /Configuring a Job\|Running/ | The Domain Language of Batch | 70 ms | Wie starte ich einen Batch-Job? |
| 34 | de-free-flatfile | de-paraphrase | miss | title ~ /Item processing\|FlatFile/ | PostgreSQL: Documentation: 19: 19.5. Write Ahead Log | 48 ms | Wie schreibe ich Daten in eine Datei? |
| 35 | de-free-rerun | de-paraphrase | 1 | title ~ /Configuring a Job\|JobRepository/ | Configuring a Job | 49 ms | Wie verhindere ich, dass ein Job erneut läuft? |
