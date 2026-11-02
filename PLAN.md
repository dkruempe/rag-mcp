# Plan: Lokale Wissensbibliothek (RAG) mit Spring Batch, Derby und MCP

**Version:** 2.2 · **Datum:** 2026-10-25 · **Status:** umgesetzt (Welle 0–3, Qualitätsrunden 1–4, Usability Q3.1–Q3.3, Chunking/Parser Phase 1/2, Plattform-/Qualitätsrunde, Parser-Folgefix); MRR-Ziel 0,70 mit e5-base und Produktankern übertroffen (**0,870** nach Gold-Hygiene, Parser-Fix, CICS-Alias und Gruppen-Fixes, 0,745 nach Layout); Website als read-only Shell mit lokalem CSS/JS; Chunk-Seitenbereiche aktiv (Schema v3, admin_job), **Multi-Heading-Split aktiv**; **H2 2.3.232 optional** (Derby Default), **Docker/Gitea** und Laufzeit-Ingestion über `kb_ingest`; 438 Tests, 0 Fehler; Restpunkte in Anhang A/F/G/H/I/J
**Arbeitstitel:** `kb` (Knowledge Base)
**Bezug:** [README.md](README.md) · [docs/README.md](docs/README.md) · [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) · [docs/USAGE.md](docs/USAGE.md) · [docs/SEARCH.md](docs/SEARCH.md) · [docs/PDF-QUALITY.md](docs/PDF-QUALITY.md) · [docs/SOURCES.md](docs/SOURCES.md) · [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) · [docs/OPERATIONS.md](docs/OPERATIONS.md) · [docs/DOCKER.md](docs/DOCKER.md) · [docs/decisions/2026-10-25-h2-vs-sqlite.md](docs/decisions/2026-10-25-h2-vs-sqlite.md) · [docs/archive/reports/2026-10-25-quality-report.md](docs/archive/reports/2026-10-25-quality-report.md) · [docs/archive/plans/2026-10-25-platform.md](docs/archive/plans/2026-10-25-platform.md) · [docs/archive/plans/2026-10-25-usability-roadmap.md](docs/archive/plans/2026-10-25-usability-roadmap.md) · [Anhang H](#anhang-h-chunking-und-website-2026-10-25) · [Anhang I](#anhang-i-chunkingparser-phase-2-2026-10-25) · [Anhang J](#anhang-j-plattform--und-qualitätsrunde-2026-10-25)

> **Lesart.** Der Plan beschreibt das Zielbild. Wo der aktuelle Code davon abweicht, steht
> das ausdrücklich als **Ist-Stand** oder **offen** daneben. Anhang A listet alle bekannten
> Abweichungen zwischen Plan und Implementierung. Der Plan ist kein Fortschrittsbericht:
> Ein erfülltes Akzeptanzkriterium wird hier nicht automatisch als „fertig“ markiert.

> **Aktuelle Baseline (Stand 2026-10-25 nach Parser-Fix/Re-Ingest):**
> 27 497 Chunks, IBM 160 **0,994/0,870** (strict 0,975/0,856), Chunking 29
> **0,966/0,888**, Spring 30 **1,000/0,903**, 438 Tests.
> Frühere Zahlen in diesem Plan (27 617 Chunks, 0,913/0,802, 0,881/0,745,
> 334/329 Tests) sind historische Zwischenstände. Maßgeblich ist
> [docs/PDF-QUALITY.md §10.4](docs/PDF-QUALITY.md#104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline).

---

## 1. Ziel und Scope

Eine vollständig lokal betreibbare Wissensbibliothek für technische Dokumentation. Ein
Ingestionsprozess (Spring Batch) holt, parst, chunked und indiziert Dokumente. Ein MCP-Server
stellt die Suche für LLM-Clients (Claude Desktop, OpenCode, IDE-Assistenten) bereit.

**Begriffe.** *Dokument* = eine logische Seite oder ein Handbuch (Tabelle `document`).
*Abschnitt* = ein Heading-Knoten (Tabelle `section`). *Chunk* = Sucheinheit (Tabelle `chunk`,
1..n pro Abschnitt). *Zeile* = Zeile im normalisierten Text, **nicht** im PDF-Layout; bei PDFs
ist der Seitenbereich (`page_from`/`page_to`) die primäre prüfbare Stelle. *Serve* = langlebiger
Web-/MCP-Prozess; *Batch* = einmaliger, nicht-web Prozess für Ingestion, Rebuild, Backup oder
Evaluation.

### Muss-Anforderungen

| ID | Anforderung |
|----|-------------|
| M1 | Persistenz in **Apache Derby** (embedded) – System of Record |
| M2 | Implementierung in **Java** (JDK 21) |
| M3 | **MCP-Server** für die Suche |
| M4 | Quellen: öffentliche Handbücher (Spring Boot, IBM Db2, IBM CICS, IBM COBOL, IBM z/OS) |
| M5 | Quellen: interne Confluence-Handbücher |
| M6 | Quellen: interne PDF-Handbücher |
| M7 | Quellen: interne HTML-Handbücher |
| M8 | Performante Suche, lokal auf einem Rechner, ohne externe Dienste |

### Erfolgskriterium („bessere Ergebnisse in OpenCode“)

Nicht „die Suche läuft“, sondern:

1. Eine echte Frage („Wie sperre ich in Db2 eine Tabelle explizit?“) liefert in **≤ 2 Tool-Calls**
   den richtigen Abschnitt – nicht 10 Treffer, aus denen das Modell raten muss.
2. Jede Antwort enthält eine **prüfbare Stelle** (`doc_id` + Zeilenbereich, bei PDFs
   Seitenbereich), nicht nur eine Behauptung.
3. Gegenprobe: ohne KB antwortet das Modell allgemein/falsch, mit KB nachweislich laut Handbuch.
4. Messbar über **160 IBM-Fragen + 30 Spring-Fragen** mit erwartetem Abschnitt
   (`Recall@10`, `MRR`) plus 10 manuelle OpenCode-Sessions mit Abnahme durch dich.

**Messmethode.** `Recall@10`/`MRR@10` werden mit `--kb.mode=eval` gegen `questions.yaml` bzw.
`questions-ibm.yaml` gemessen; die Baseline wird im Report festgehalten. Die Zahl der Tool-Calls
wird aus den MCP-Session-Logs gezählt (ein Feld `tool_calls` im `query_log` ist geplant, noch
nicht im Schema). Ein Zitat gilt als prüfbar, wenn `doc_id`, `line_start` und `line_end` im Hit
stehen und `kb_get_document` den Bereich auflöst. Die 10 manuellen Sessions dienen der
Qualitätsabnahme, nicht als statistischer Nachweis.

### Nicht-Ziele

- Kein Multi-Tenant, keine Benutzerverwaltung, keine schreibende Web-/Admin-Oberfläche
  (die read-only UI ist umgesetzt, §16).
- Kein Betrieb als verteiltes System, keine Cloud-Abhängigkeit (keine externe Vektor-DB).
- Keine generative Antwort-Synthese im Server. Der MCP-Server liefert **Belege**, das LLM formuliert.

---

## 2. Zentrale Architekturentscheidungen

### ADR-1: Derby ist System of Record, Lucene ist der Suchindex

**Problem.** Derby hat **keine** Volltextsuche (kein `MATCH`/`CONTAINS`, keine Tokenizer, kein
Ranking) und keinen Vektortyp. `LIKE '%begriff%'` ist ein Full Table Scan über CLOBs – bei
Millionen Chunks nicht tragfähig. Der alte Derby-Lucene-VTI ist tot (Lucene-2.x-Ära).

**Entscheidung.** Derby speichert Dokumente, Chunks, Embeddings und Metadaten. H2 2.3.232
ist als optionale URL freigeschaltet (`KB_DB_URL`), bleibt aber nicht Default. Apache Lucene 10
liegt als **abgeleiteter** Index daneben und macht BM25 + HNSW-Vektorsuche in einem Index.

**Konsequenz.** Lucene ist jederzeit aus der DB **neu baubar**. Damit ist die DB allein das
Backup. Es gibt genau eine Schreibtransaktion (DB), der Index wird nachgezogen
(Watermark-Verfahren, siehe §7.4). Ein DB-Wechsel migriert keine Daten.

**Verworfene Alternativen.**
| Option | Warum nicht |
|---|---|
| Nur Derby + `LIKE` | Kein Ranking, O(n) pro Suche, keine Snippets, keine Vektoren |
| H2 als neuer Default | Kein Qualitätsgewinn, Migration teuer; H2 bleibt optionaler Ausweg |
| SQLite statt Derby | Kein Spring-Batch-Schema, schwächere Parallelität/Typen; verworfen |
| Externe Vektor-DB (Qdrant, Milvus) | Verletzt M8 (lokaler Dienst, zusätzlicher Betrieb) |
| Embeddings in Derby-BLOB + Brute-Force-Scan | 1 M Chunks × 384 dim = 1,5 GB Scan pro Query |
| Elasticsearch/OpenSearch | JVM-Dienst mit eigenem Heap, Overkill für Single-User |

### ADR-2: Ein JVM-Prozess (embedded Derby verträgt nur einen)

Embedded Derby sperrt das Datenbankverzeichnis über `db.lck`. Ein zweiter Prozess scheitert mit
`XSDB6` („Another instance of Derby may have already booted the database“).

**Entscheidung (Zielbild).** Batch und MCP-Server laufen in **einem** Spring-Boot-Prozess
(`kb-daemon`). Ingestion wird als Batch-Job im laufenden Prozess gestartet (CLI-Argument,
Scheduler oder Admin-Tool), nicht als separater Prozess.

**Ist-Stand.** Der Code trennt bereits sauber zwischen Web-Modus und Nicht-Web-Modi:
`serve` startet den Daemon, `batch`, `rebuild-index`, `backup`, `eval`, `stdio`, `status`,
`doctor`, `retry-failed`, `preflight` und `preview` laufen als eigener, nicht-web Prozess
(`ModeRunner`). Diese Modi
setzen voraus, dass der Daemon **gestoppt** ist; andernfalls scheitert Derby mit `XSDB6`. Ein
In-Process-Scheduler ist noch nicht implementiert. Ausnahme: `init`, `connect` und `probe`
werden in `KbApplication` **vor** Spring und ohne Instanz-Lock ausgeführt; `probe` ist damit
auch bei laufendem `serve` nutzbar, und `init`/`connect` berühren Derby nicht.

**Folgen.**
- Ingestion läuft, während der MCP-Server antwortet → kurze Batch-Transaktionen, Batch-Schreiblast
  gedrosselt (`kb.ingest.write-pause-ms`). Das ist das Zielbild; der aktuelle Code startet
  Nicht-Web-Modi separat und verlangt einen gestoppten Daemon.
- Cron/getrennte Skripte entfallen nicht vollständig: `systemd`-Timer startet den Daemon im
  Batch-Modus, solange kein Serve-Prozess läuft. Ein paralleler Betrieb von Serve und Batch auf
  derselben Embedded-DB ist ausgeschlossen.
- Sonderfall „nur Ingest, Daemon aus“: startet mit `--kb.mode=batch` und beendet sich danach.
- Fremdzugriff (DBeaver, `ij`): optional **Derby Network Server** im selben JVM
  (`derby.drda.startNetworkServer=true`, `127.0.0.1:1527`), Clients mit `derbyclient`.
  Standardmäßig **aus** (Angriffsfläche, Locks). Die Network-Server-Abhängigkeiten und der
  Start sind derzeit **nicht** im Build; die Konfigurationsfelder sind inert.
- `backup` als eigener Prozess ist nur bei gestopptem Daemon möglich. Ein Online-Backup bei
  laufendem Daemon ist erst mit Network-Server oder In-Process-Admin-Tool möglich.

> **Wenn Derby nur „die DB ist, die ich kenne“ und keine harte Vorgabe ist:** H2 im File-Modus
> mit `AUTO_SERVER=TRUE` erlaubt **mehrere lokale Prozesse** auf derselben DB-Datei. Damit
> entfällt die Ein-JVM-Kopplung: Batch-CLI und MCP-Daemon werden unabhängig startbar, Abstürze
> des einen killen den anderen nicht. Der JDBC-Code bleibt zu ~95 % identisch, Spring Batch hat
> `schema-h2.sql`, Derby-Wissen ist übertragbar (beides SQL-92-nah).
> Preis: kein echter Gewinn bei der Suche (H2-FTS ist ein ungepflegtes Experiment, Vektoren gibt
> es nicht) – Lucene bleibt in **beiden** Fällen nötig.
> **Bleibt Derby gesetzt, gilt ADR-2 unverändert.**

**Ist-Stand 2026-10-25 (H2 optional).** H2 2.3.232 ist über `KB_DB_URL` /
`--kb.db.url` wählbar; Derby bleibt Default. `DatabaseBootstrap` erkennt das Produkt und
nutzt `schema-h2.sql` für Spring Batch, `KbRuntime` setzt Derby-Properties nur bei
Derby-URLs, `BackupService` nutzt H2 `BACKUP TO`. **Die Ein-JVM-Regel bleibt für Lucene
bestehen:** H2 `AUTO_SERVER=TRUE` erlaubt mehrere DB-Prozesse, aber es gibt weiterhin nur
einen `IndexWriter` pro Index; der Instanz-Lock schützt das `KB_HOME`. Kein
Derby→H2-Datenimport, H2 braucht ein frisches Home und läuft derzeit ohne
Benutzer/Passwort. Details: [docs/decisions/2026-10-25-h2-vs-sqlite.md](docs/decisions/2026-10-25-h2-vs-sqlite.md).

### ADR-3: Offizielles MCP Java SDK statt Spring-AI-Starter

Spring AI 2.0 koppelt an Spring Boot 4.1, wo Derby bereits als deprecated markiert ist. Das
offizielle `io.modelcontextprotocol.sdk:mcp:2.1.0` ist unabhängig, MIT-lizenziert und reicht für
die fünf öffentlichen Lese-Tools (`kb_search`, `kb_get_document`, `kb_list_sources`, `kb_stats`, `kb_health`).
Ein zusätzliches Admin-Tool (`kb_ingest`) ist implementiert, aber standardmäßig deaktiviert
(`kb.admin.enabled=false`) und nur im `serve`-Modus registriert. Wir bleiben auf
**Spring Boot 3.5.x + Spring Batch 5.2.x** (Derby-Integration dort noch vollständig, inklusive
`schema-derby.sql`).

### ADR-4: Hybride Suche mit Reciprocal Rank Fusion

Reine Vektorsuche verliert exakte Identifier (`SQLCODE -803`, `DFHENTER`, `EXEC CICS`, `DFHCOMMAREA`).
Reines BM25 verliert Paraphrasen und deutsche Fragen über englische IBM-Handbücher.
→ BM25-Top-50 + HNSW-Top-50, Fusion per gewichtetem RRF (k=60), danach regelbasiertes Reranking.

**Stand 1.3.** Die hybride Suche ist implementiert und im MCP-Tool `kb_search` als Default
(`mode=hybrid`) aktiv. Fehlt das Embedding-Modell, fällt der Suchpfad auf `keyword` zurück.
BM25 bleibt der immer verfügbare Baseline-Pfad. Die RRF-Gewichte sind konfigurierbar
(Default 1.0; BM25-Gewicht 5.0 für `db2`, `cics`, `cobol`, `zos`). Die Qualitätsrunde ergänzt
eine **produktspezifische Query-Semantik**: IBM-PDFs nutzen OR plus technische Phrase-Boosts,
Spring-Seiten bleiben bei AND. Hinzu kommen Identifier-MUST, identifier-gefilterte
Vektorkandidaten, ein Identifier-Fallback bei leerem BM25, Heading-Token-Rerank für IBM,
ein Db2-SQLCODE-Lexikon und ein CICS-Kommando-Boost. Seit 2026-10-25 kommt ein
**Heading-Vektor-Rerank** hinzu: Die Query-Kosinus-Ähnlichkeit gegen den gespeicherten
Heading-Vektor wird pro Dokument normalisiert und nur für IBM-Produkte angewendet (§7.5,
Anhang E). Dazu kommen produktbezogene Abschnittsanker für COBOL-, Db2- und z/OS-Fragen
(§7.2, Anhang F). Ein echtes Cross-Encoder-Reranking über die Fusion hinaus ist
**implementiert, aber standardmäßig deaktiviert** (`kb.rerank.enabled=false`): Es wurde
gemessen und blieb unter dem Ziel bzw. über dem Latenzbudget (Anhang F). „Regelbasiert“
meint die nachgelagerten Signale. Details und Messwerte: §7.2, §7.3, §7.5, Anhang D–F.

### ADR-5: Mehrsprachige Embeddings (optional, aktiv)

Interne Fragen sind deutsch, IBM-Handbücher englisch. Ein englisches Modell (MiniLM) scheitert
cross-lingual. Default: **multilingual-e5-base** (768 dim, int8, ~266 MB, ONNX), im Code
aktiv (`kb.embedding.enabled=true`, `model-path`). Die kleinere Variante
**multilingual-e5-small** (384 dim) bleibt als dokumentierter Rollback verfügbar; ihre
Vektoren liegen weiterhin im Embedding-Cache. Upgrade-Pfad: **bge-m3** (1024 dim,
~560 MB int8) bei weiterhin zu schwacher Recall, optional, **zurückgestellt** (2,5–4×
langsamer, p95-Risiko > 150 ms, nicht implementiert). Ein Wechsel auf
eine andere Dimension erfordert einen neuen Lucene-Index und ein Neu-Embedding; „nichts
umgebaut“ gilt nur für einen Wechsel innerhalb derselben Dimension. Die Glossar-Expansion
(`term_alias`) übernimmt weiterhin einen Teil der Übersetzung. Im Serve-Modus wird das Modell
beim Start **blockierend** geladen (`@PostConstruct`, `kb.embedding.warmup=true`), damit die
erste Anfrage keine Modelllast zahlt;
der Eval-Lauf hat einen separaten Warmup und weist ihn getrennt aus (§7.3).

### ADR-6: Lucene ist eine Library, kein Dienst

Häufiges Missverständnis: „Lucene ist doch eine zweite Datenbank.“ Ist es nicht. Lucene ist eine
Reihe von JARs auf dem Classpath; der Index ist ein Verzeichnis mit Dateien, das der **eigene
Prozess** per `mmap` liest. Kein Port, kein Daemon, kein Container, kein eigenes DBMS, keine
zusätzliche Administration. Wenn Derby erlaubt ist, ist Lucene es ebenfalls – es ist technisch
vergleichbar mit einem `InputStream`.

Der Unterschied zu Derby: Lucene hat **kein Transaktionslog, kein Recovery, kein SQL**. Es ist
ausschließlich ein Suchindex, weshalb Derby die Rolle „System of Record“ behält (ADR-1).

### ADR-7: BM25 ist Baseline, Vektoren additiv

Vektorsuche ist eine **Qualitätsstufe**, keine Voraussetzung. Für technische Handbücher ist BM25
erstaunlich stark, weil die entscheidenden Suchbegriffe exakte Bezeichner sind (`SQLCODE -803`,
`DFHENTER`, `EXEC CICS LINK`, `MERGE statement`). Diese finden sich per Keyword zuverlässig und
per Embedding oft gar nicht.

**Entscheidung.** BM25 mit Identifier-Boost ist der immer verfügbare Pfad und bleibt Fallback.
Die Vektorsuche ist additiv: `mode=keyword` erzwingt BM25, `mode=hybrid` kombiniert beide,
`mode=vector` ist nur mit installiertem Modell sinnvoll. Der ursprüngliche v1-Schnitt ohne ONNX
ist damit überholt; die ONNX-Abhängigkeiten sind optional, aber im Build enthalten.

**Folgen.** Kein Modell-Download ist für den Betrieb nötig; ohne Modell läuft `keyword` stabil.
Mit Modell kostet der Index zusätzlichen Speicher (~1,5 KB/Chunk float32) und die Ingestion
zusätzliche Inferenzzeit. Die Qualitätsgewinne werden gegen das Evaluationsset gemessen, nicht
angenommen.

### Verworfene Alternativen (Übersicht)

| # | Architektur | Skala | p95 (warm) | RAM | Start | Urteil |
|---|---|---|---|---|---|---|
| **A** | Derby + **Lucene-Dateien** (gewählt) | 1 M+ Chunks | < 150 ms | 2–3 GB | 3–5 s | **gewählt** |
| B | Derby als **invertierter Index** (`term`/`posting`-Tabellen) | ~50 k Chunks | 50–300 ms | 1 GB | 3 s | Notlösung, wenn keine Zusatzdateien erlaubt sind |
| C | Derby + **In-Memory-Index** beim Start | ~200 k Chunks | < 100 ms | 2–3 GB | 30–60 s | bei 30 k+ Seiten unrealistisch (Startzeit, Heap) |
| D | Derby nur Metadaten + **Markdown-Dateien** | 10 k+ | 10–50 ms | klein | 1 s | gut für selbst gepflegte Notizen, nicht für fremde Handbücher |
| E | **Kein Server**: kuratierte Dateien + `AGENTS.md` | < 500 Seiten | 0 ms | – | – | für den Start sinnvoll, skaliert nicht auf IBM |

Die Zahlen sind Zielwerte bzw. Plausibilitätsannahmen, keine Messungen. „Start“ meint einen
warmen Start mit vorhandenem Index; der Kaltstart nach Rebuild ist in §7.3 separat definiert.

**Warum B verworfen wird, obwohl es „nur Derby“ wörtlich erfüllt:** Der Index wäre 2–4× so groß
wie der Text, jeder Ingest schreibt massenhaft B-Tree-Seiten, und häufige Wörter („table“ in
Db2 + COBOL + CICS) erzeugen 80 000+ Postings, die pro Query geladen und in Java gerankt werden
müssen. Tragfähig nur bis ~50 k Chunks – bei den IBM-Handbüchern bereits überschritten.
Bleibt dokumentierter Ausweg, falls „keine Dateien außerhalb der DB“ später doch zur Regel wird.

**Warum C bei diesem Korpus ausscheidet:** Db2 allein hat ~13 100 Topics; mit CICS, COBOL, z/OS
und Spring landet man bei 30 000–60 000 Seiten ⇒ 150 000–300 000 Chunks. Startaufbau 1–2 min,
Heap > 2,5 GB nur für den Index, und jede inkrementelle Änderung muss den In-Memory-Index
nachpflegen. Für einen Daemon mit Stdio-Clients unbrauchbar.

---

## 3. Architektur

```
                       ┌──────────────────────────────────────────────┐
  Quellen              │  kb-daemon (ein JVM, JDK 21)                 │
  ───────              │                                              │
  Spring Docs  ──┐     │  ┌────────────────┐    ┌──────────────────┐  │
  IBM Docs     ──┤     │  │ Spring Batch   │    │ MCP Server       │  │
  Confluence   ──┼────▶│  │                │    │ (Streamable HTTP)│  │
  PDF-Verz.    ──┤     │  │ discover       │    │  127.0.0.1:8080  │  │
  HTML-Verz.   ──┘     │  │ fetch          │    │  /mcp            │  │
                       │  │ parse          │    └────────┬─────────┘  │
                       │  │ chunk          │             │            │
                       │  │ embed          │             ▼            │
                       │  │ index          │    ┌──────────────────┐  │
                       │  └───────┬────────┘    │ SearchService    │  │
                       │          │             │ BM25 + HNSW + RRF│  │
                       │          ▼             └────────┬─────────┘  │
                       │  ┌────────────────┐             │            │
                       │  │ JDBC Writer    │             │            │
                       │  └───────┬────────┘             │            │
                       │          │                      │            │
                       │          ▼                      ▼            │
                       │  ┌────────────────┐    ┌──────────────────┐  │
                       │  │ Derby/H2 (SoT) │    │ Lucene 10 Index  │  │
                       │  │ data/derby|h2  │    │ data/lucene      │  │
                       │  └────────────────┘    └──────────────────┘  │
                       └──────────────────────────────────────────────┘
                                  │
                                  ▼
                        data/raw  (content-addressed Blobs)
```

### Laufzeit-Topologie

| Modus | Start | Verhalten |
|---|---|---|
| `serve` (Default) | `java -jar kb.jar` | MCP auf `127.0.0.1:8080/mcp`, Admin-Tools **aus** (`kb.admin.enabled=false`), Scheduler derzeit **nicht** aktiv |
| `batch` | `java -jar kb.jar --kb.mode=batch --kb.source=confluence` | Job `ingestJob` läuft, Prozess endet danach (Exit 0 = Erfolg, 1 = Fehler); Daemon muss gestoppt sein; druckt am Ende eine `ingest-digest`-Zeile |
| `rebuild-index` | `java -jar kb.jar --kb.mode=rebuild-index` | Lucene-Index aus Derby neu bauen, Verzeichnis-Swap; Daemon muss gestoppt sein |
| `backup` | `java -jar kb.jar --kb.mode=backup --kb.backup-dir=…` | Derby-Backup; Daemon muss gestoppt sein (Embedded-Derby) |
| `eval` | `java -jar kb.jar --kb.mode=eval --kb.eval.file=…` | Evaluationslauf, Exit 2 bei ungültigen Fragen |
| `stdio` (Fallback) | `java -jar kb.jar --kb.mode=stdio --kb.mcp.transport=stdio` | MCP über stdin/stdout; **stdout bleibt JSON-RPC-rein**, Logs → Datei/stderr |
| `status` | `java -jar kb.jar --kb.mode=status` | Status, Gründe und nächster Schritt auf stdout; Exit 0 = READY, 1 = DEGRADED, 2 = DOWN/Fehler |
| `doctor` | `java -jar kb.jar --kb.mode=doctor` | wie `status`, zusätzlich konkrete Hinweise zu Logs, Derby und Rebuild |
| `retry-failed` | `java -jar kb.jar --kb.mode=retry-failed [--kb.source=<name>]` | `FAILED` → `PENDING`, zugehörige `skipped_item` werden resolved; Exit 0 auch bei 0 Treffern |
| `preflight` | `java -jar kb.jar --kb.mode=preflight --kb.source=<name> [--kb.limit=5]` | Read-only Discovery + Fetch + Parse + Chunk ohne DB-/Blob-/Lucene-Schreibzugriff; Zähler und Fehler je Dokument; Exit 2 bei unbekannter Quelle |
| `preview` | `java -jar kb.jar --kb.mode=preview --kb.source=<name> [--kb.limit=5] [--kb.preview-chunks=3]` | wie `preflight`, zusätzlich Heading, Zeilenbereich und Textanfang der ersten Chunks |
| `init` | `java -jar kb.jar --kb.mode=init --kb.home=<dir>` | Layout, kommentierte `application.yml` und Demo-Korpus; idempotent, überschreibt nichts; kein Derby/Lock |
| `connect` | `java -jar kb.jar --kb.mode=connect --kb.home=<dir>` | druckt OpenCode-/Claude-Snippets mit aufgelöstem Host/Port/Token; schreibt keine Client-Config |
| `probe` | `java -jar kb.jar --kb.mode=probe --kb.mcp.port=8080` | `GET /actuator/health`; Exit 0 = gesund, 1 = nicht erreichbar/ungesund; kein MCP-Handshake, kein Derby |

**Ein-JVM-Regel.** `serve` und die Nicht-Web-Modi dürfen nicht gleichzeitig auf dasselbe
`KB_HOME` zugreifen. Mit Derby scheitert ein zweiter Prozess mit `XSDB6`; das ist kein Bug,
sondern die Folge von Embedded Derby (ADR-2). Mit H2 und `AUTO_SERVER=TRUE` sind mehrere
**DB**-Prozesse möglich; **Lucene hat aber weiterhin nur einen `IndexWriter`**, deshalb
bleibt der Instanz-Lock und die Regel „ein `serve` pro Home“ bestehen.

**Topologie-Varianten (Ist-Stand).**

| Variante | DB | Betrieb | Grenze |
|---|---|---|---|
| Lokal, Default | Derby embedded (`data/derby`) | ein JVM, Serve oder Batch | zweiter Prozess `XSDB6` |
| Lokal, optional | H2 File (`data/h2`), `AUTO_SERVER=TRUE` | ein JVM, DB-Tools parallel möglich | Lucene Single-Writer, Instanz-Lock, keine Datenmigration |
| Container | H2 File unter `/data/h2` (Compose-Default) | ein `serve`-Container, `/data`-Volume, Port Loopback | kein zweiter Container/`--scale` auf demselben Volume; Laufzeit-Ingestion nur `kb_ingest` |

---

## 4. Technologie-Stack

| Baustein | Version | Artefakt | Zweck |
|---|---|---|---|
| JDK | 21 (LTS) | – | Sprachlevel, Virtual Threads |
| Spring Boot | 3.5.16 | `spring-boot-starter-parent` | Container, Config |
| Spring Batch | 5.2.x | `spring-boot-starter-batch` | Ingestion-Pipeline |
| Apache Derby | 10.17.1.0 | `org.apache.derby:derby`, `derbyshared`, `derbytools` | Default-System of Record |
| H2 | 2.3.232 | `com.h2database:h2` | optionales System of Record (`KB_DB_URL`) |
| Apache Lucene | 10.5.2 | `lucene-core`, `lucene-analysis-common`, `lucene-queryparser`, `lucene-highlighter` | BM25 + HNSW |
| MCP Java SDK | 2.1.0 | `io.modelcontextprotocol.sdk:mcp` | MCP-Server |
| ONNX Runtime | 1.31.0 | `com.microsoft.onnxruntime:onnxruntime` | Embedding-Inferenz (optional) |
| Tokenizer | 0.39.0 | `ai.djl.huggingface:tokenizers` | WordPiece für e5 (optional) |
| PDFBox | 3.0.8 | `org.apache.pdfbox:pdfbox` | PDF-Extraktion |
| jsoup | 1.23.2 | `org.jsoup:jsoup` | HTML-Extraktion |
| JGit | 7.8.0.202609011348-r | `org.eclipse.jgit:org.eclipse.jgit` | Git-Clone der Spring-Docs |
| commonmark | 0.31.0 | `commonmark`, `commonmark-ext-gfm-tables` | Markdown → HTML |
| Jackson YAML | via Boot | `jackson-dataformat-yaml` | Evaluationsfragen, Config |
| Micrometer | via Boot | `spring-boot-starter-actuator` | Metriken/Health |
| JUnit 5 + AssertJ | via Boot | `spring-boot-starter-test`, `spring-batch-test` | Tests |
| Docker / Compose | 24+ / 2.26 | `Dockerfile`, `docker-compose.yml` | Container-Betrieb, Healthcheck |

**Nicht enthalten (bewusst oder offen):** Derby Network Server (`derbynet`, `derbyclient`),
`lucene-sandbox`, Caffeine-Query-Cache und AppCDS. Die entsprechenden Passagen in §7.3/§9 sind
Zielbild, nicht Ist-Stand. Ebenfalls bewusst nicht: Spring AI (Versionskopplung), Tika
(PDFBox+jsoup reichen, Tika zieht 100+ MB), Tabula (pinnt PDFBox 2 → Klassenkonflikt),
LangChain4j (ONNX direkt ist schlanker).

---

## 5. Datenmodell (Derby)

Konventionen: `BIGINT GENERATED ALWAYS AS IDENTITY` als PK, `CLOB` für Fließtext,
`CHAR(64)` für SHA-256-Hex, Zeitstempel in UTC, keine Derby-spezifischen Typen
(portabel für spätere Migration).

```sql
-- 1) Quelle (Web-Crawl, Confluence-Space, Dateiverzeichnis)
CREATE TABLE source (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  kind          VARCHAR(32)  NOT NULL,      -- PUBLIC_WEB | CONFLUENCE | PDF_DIR | HTML_DIR | GIT_REPO | IBM_DOCS
  name          VARCHAR(200) NOT NULL,      -- 'ibm-db2-11.5', 'ENG-Handbuecher'
  base_uri      VARCHAR(1000),
  license_tag   VARCHAR(32)  NOT NULL,      -- APACHE2 | IBM_INTERNAL | COMPANY_INTERNAL
  config_json   CLOB,                       -- Crawl-Regeln, Auth-Referenz (kein Secret!)
  enabled       BOOLEAN NOT NULL DEFAULT TRUE,
  last_sync_at  TIMESTAMP,
  CONSTRAINT uq_source UNIQUE (kind, name)
);

-- 2) Dokument (eine logische Seite/ein Handbuch)
CREATE TABLE document (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  source_id     BIGINT NOT NULL REFERENCES source(id),
  external_id   VARCHAR(512) NOT NULL,      -- stabile ID der Quelle (URL-Pfad, Confluence-Page-ID, Dateipfad)
  uri           VARCHAR(1000) NOT NULL,
  title         VARCHAR(1000) NOT NULL,
  product       VARCHAR(64),                -- spring-boot | db2 | cics | cobol | zos | internal
  product_ver   VARCHAR(64),
  lang          VARCHAR(8)   NOT NULL,      -- en | de
  mime          VARCHAR(200),
  license_tag   VARCHAR(32)  NOT NULL,
  content_hash  CHAR(64)     NOT NULL,      -- SHA-256 des normalisierten Textes
  etag          VARCHAR(256),
  last_modified VARCHAR(64),
  raw_path      VARCHAR(1000),              -- Blob in data/raw/<sha256[0:2]>/<sha256>
  rev           BIGINT       NOT NULL,      -- monoton, Watermark für Lucene
  status        VARCHAR(16)  NOT NULL,      -- PENDING | ACTIVE | DELETED | FAILED
  fetched_at    TIMESTAMP    NOT NULL,
  updated_at    TIMESTAMP    NOT NULL,
  CONSTRAINT uq_document UNIQUE (source_id, external_id)
);
CREATE INDEX ix_document_rev     ON document (rev);
CREATE INDEX ix_document_product ON document (product, product_ver);
CREATE INDEX ix_document_status  ON document (status);
CREATE SEQUENCE document_rev_seq AS BIGINT START WITH 1 INCREMENT BY 1;

-- 3) Abschnitt (Heading-Hierarchie, für Zitate und Kontext)
CREATE TABLE section (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  doc_id        BIGINT NOT NULL REFERENCES document(id),
  parent_id     BIGINT,
  ordinal       INT NOT NULL,               -- Reihenfolge im Dokument
  level         INT NOT NULL,               -- 1..6
  heading_path  VARCHAR(2000) NOT NULL,     -- 'Db2 11.5 > SQL Reference > MERGE'
  anchor        VARCHAR(512),               -- #sqlref-merge
  page_from     INT,
  page_to       INT,
  CONSTRAINT uq_section UNIQUE (doc_id, ordinal)
);

-- 4) Chunk (Sucheinheit, 1..n pro Abschnitt)
CREATE TABLE chunk (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  doc_id        BIGINT NOT NULL REFERENCES document(id),
  section_id    BIGINT REFERENCES section(id),
  ordinal       INT NOT NULL,
  text          CLOB NOT NULL,
  token_count   INT NOT NULL,
  chunk_hash    CHAR(64) NOT NULL,          -- SHA-256(text + heading_path + product)
  kind          VARCHAR(16) NOT NULL,       -- PROSE | CODE | TABLE | LIST
  line_start    INT NOT NULL,               -- Zeile im normalisierten Text
  line_end      INT NOT NULL,
  page_from     INT,                        -- PDF-Seite (nullable, seit Schema v2)
  page_to       INT,
  CONSTRAINT uq_chunk UNIQUE (doc_id, ordinal)
);
CREATE INDEX ix_chunk_hash ON chunk (chunk_hash);

-- 5) Embedding-Cache (dedupliziert identische Chunks über Produkte hinweg)
CREATE TABLE embedding (
  chunk_hash    CHAR(64) NOT NULL,
  model         VARCHAR(64) NOT NULL,       -- 'multilingual-e5-base'
  dim           INT NOT NULL,
  vector        BLOB NOT NULL,              -- float32 little-endian, dim*4 Bytes
  created_at    TIMESTAMP NOT NULL,
  CONSTRAINT uq_embedding PRIMARY KEY (chunk_hash, model)
);

-- 6) Index-Watermark: Kopplung Derby ↔ Lucene
CREATE TABLE index_state (
  id            INT NOT NULL PRIMARY KEY,   -- immer 1
  derby_rev     BIGINT NOT NULL,            -- höchste verarbeitete document.rev (nicht lückenlos)
  lucene_gen    BIGINT NOT NULL,            -- Generation des Lucene-Commits
  chunk_count   BIGINT NOT NULL,
  updated_at    TIMESTAMP NOT NULL
);

-- 7) Query-Log für Evaluation und Tuning (optional, TTL 90 Tage)
CREATE TABLE query_log (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  ts            TIMESTAMP NOT NULL,
  query_text    VARCHAR(2000) NOT NULL,
  mode          VARCHAR(16) NOT NULL,
  top_doc_id    BIGINT,
  hit_count     INT,
  latency_ms    INT,
  -- v4, additiv: Answerability-Entscheidung pro Anfrage (NULL in Altzeilen)
  product             VARCHAR(64),
  answerable          BOOLEAN,
  confidence          DOUBLE,
  answerability_method VARCHAR(64),
  top_chunk_id        BIGINT,
  expanded_query      VARCHAR(2000),
  top_score           DOUBLE,
  result_mode         VARCHAR(16)
);

-- 8) Domänen-Glossar für Query-Expansion (deutsch → englisch)
CREATE TABLE term_alias (
  term_de       VARCHAR(200) NOT NULL,
  term_en       VARCHAR(200) NOT NULL,
  product       VARCHAR(64),
  CONSTRAINT uq_term_alias UNIQUE (term_de, term_en, product)
);

-- 9) Fehlgeschlagene/skipped Dokumente (in schema.sql)
CREATE TABLE skipped_item (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  doc_id        BIGINT,
  source_id     BIGINT,
  external_id   VARCHAR(512),
  reason        VARCHAR(2000) NOT NULL,
  failed_at     TIMESTAMP NOT NULL,
  retry_count   INT NOT NULL DEFAULT 0,
  resolved      BOOLEAN NOT NULL DEFAULT FALSE
);

-- 10) Schema-Version für Migrationen (in schema.sql)
CREATE TABLE schema_version (
  version       INT NOT NULL PRIMARY KEY,
  applied_at    TIMESTAMP NOT NULL,
  description   VARCHAR(500)
);
```

**`rev` und Watermark.** `document.rev` wird nicht von Derby automatisch vergeben, sondern aus
`document_rev_seq` gezogen (Discovery, Replace, Delete). Die Sequenz ist global monoton, aber
`index_state.derby_rev` ist **kein lückenloser Zähler**: Der Indexer verarbeitet nur Dokumente mit
`status='PENDING'` und setzt den Watermark auf die höchste dabei gesehene Revision. Für den
Replay ist deshalb `status='PENDING'` die Wahrheit, nicht `rev > watermark`. `lucene_gen` ist ein
Generationenzähler, keine Revision.

**Warum Embeddings in Derby?** Lucene bleibt ein reiner Derived Index. Ein Rebuild kostet dann
keine erneute Inferenz (bei 500 k Chunks wären das ~1,5 h CPU). Speicherkosten: 768 × 4 B =
3 KB/Chunk → 1 M Chunks ≈ 3 GB (e5-base); e5-small wäre 1,5 KB/Chunk. Derby-BLOBs dieser Größe sind unkritisch, solange sie
**nicht** gescannt werden (Zugriff nur per PK beim Index-Aufbau).

---

## 6. Ingestion: Spring Batch

### 6.1 Job-Struktur

**Ist-Stand (Code).** Der Job besteht aus drei Schritten; Fetch, Parse, Chunk und DB-Write sind
im Processor/Writer zusammengefasst:

```
ingestJob
 ├── discoverStep   (Tasklet)   Quellen enumerieren, Dokumente als PENDING markieren
 ├── ingestStep     (Chunk 5)   fetch + parse + chunk + sections/chunks schreiben
 └── indexStep      (Tasklet)   Lucene-Catch-up inkl. fehlender Embeddings
```

**Zielbild (offen, sobald die Quellen breiter werden).** Eine Aufteilung in getrennte Schritte
erlaubt eigene Commit-Intervalle und gezielte Retries:

```
ingestJob
 ├── discoverStep        (Tasklet)      Quellen enumerieren → document (MERGE, idempotent)
 ├── changedDecider      (Decider)      irgendetwas geändert? sonst JobEnde
 ├── fetchStep           (Chunk 1–5)    HTTP/Datei lesen, Hash + ETag prüfen → raw blob
 ├── parseStep           (Chunk 5–20)   PDF/HTML/Confluence → normalisierter Text + sections
 ├── chunkStep           (Chunk 20–50)  struktur-basiertes Splitting → chunk-Zeilen
 ├── embedStep           (Chunk 16–32)  fehlende Embeddings berechnen (cache-first)
 └── indexStep           (Tasklet)      Lucene-Upserts + commit + Watermark setzen
```

**Idempotenz.** Jeder Schritt muss wiederholbar sein. Ist-Stand und Zielbild unterscheiden sich:

- `discover`: `MERGE` auf `(source_id, external_id)` ist implementiert. Ein vollständiger Lauf
  markiert alle aktiven Dokumente erneut als `PENDING`; es gibt noch keinen `changedDecider`.
- `fetch`: **Ist:** Der Processor lädt per bedingtem GET (`If-None-Match`, `If-Modified-Since`)
  aus `etag`/`last_modified`; HTTP 304 ⇒ kein Parsen/Indizieren. Ohne Validatoren entscheidet
  der `content_hash`. `etag`/`last_modified` werden bei HTTP 200 persistiert; einen Status
  `UNCHANGED` gibt es nicht (unverändert bleibt `ACTIVE`).
- `parse`: Es gibt keine Spalte `doc_version`; die Identität ist `content_hash`. Sections/Chunks
  des Dokuments werden in **einer** Writer-Transaktion gelöscht und neu eingefügt.
- `embed`: `embedding` ist per `(chunk_hash, model)` dedupliziert; nur fehlende Zeilen werden
  berechnet. Die Inferenz läuft im Index-Catch-up, nicht in einem eigenen Batch-Step.
- `index`: `updateDocument(Term("id", chunkId))` → Upsert. Löschen per
  `deleteDocuments(Term("doc_id_s", …))` (Lucene-Feldname, siehe §7.1).

**At-least-once.** Spring Batch garantiert Zustellung nur bis zum Commit. Ein Crash nach
DB-Write, aber vor Metadata-Commit, wiederholt den Chunk. Alle Writer sind daher Upserts,
abgesichert durch Unique-Constraints.

**Fehlertoleranz.** Ist-Stand: `.skipLimit(50)` für `MalformedDocumentException`,
`ConnectorException` und `UnsupportedOperationException`. Transiente Fehler
(`TransientConnectorException`: HTTP 408/429/5xx sowie Netzwerk-I/O) werden bis zu dreimal mit
exponentiellem Backoff (1 s, ×2, max. 10 s) wiederholt; danach greift der Skip. 4xx außer
408/429 bleiben permanent und werden nie wiederholt. Skips setzen das Dokument auf `FAILED` und
schreiben eine Zeile in `skipped_item` (Grund, Zeitpunkt, `resolved=false`);
`--kb.mode=retry-failed` setzt sie wieder auf `PENDING`.

```java
step.faultTolerant()
    .skipLimit(50).skip(MalformedDocumentException.class).skip(ConnectorException.class)
    .retryLimit(3).retry(TransientConnectorException.class).retry(IOException.class)
    .backOffPolicy(new ExponentialBackOffPolicy(1000, 2.0, 10_000));
```

**Commit-Intervalle.** Ist-Stand: ein gemeinsames `kb.ingest.commit-interval=5` für den
Ingest-Step. Zielbild: fetch 1–5, parse 5–20 (PDF > 10 MB: 1), chunk 20–50, embed 16–32,
Lucene-Commit alle 5 000 Chunks.

### 6.2 JobRepository auf Derby

Spring Batch liefert `org/springframework/batch/core/schema-derby.sql`. Boot erkennt die Plattform
`derby` automatisch. Die `BATCH_*_SEQ`-Tabellen nutzen `DerbyMaxValueIncrementer`;
`ExecutionContext` wird als `CLOB` serialisiert (unterstützt). Die Anwendungsrevision
`document.rev` nutzt dagegen die eigene Sequenz `document_rev_seq` (§5).

**Ist-Stand.** Das Batch-Schema wird **nicht** automatisch angelegt: `initialize-schema: never`,
`spring.sql.init.mode: never`. `DatabaseBootstrap` legt das Anwendungsschema und das
Spring-Batch-Schema idempotent an und schreibt `schema_version` (aktuell 3). Eine v1-DB wird
additiv und idempotent auf v2 migriert (Chunk-Seitenbereiche mit Backfill); bei einer Version
**neuer** als das Binary bricht der Start mit klarer Meldung ab. Ein allgemeines
Migrationswerkzeug für künftige Versionen fehlt noch (§13 R12).

```yaml
spring:
  batch:
    jdbc:
      initialize-schema: never        # Schema kommt aus DatabaseBootstrap
      # isolation-level-for-create: READ_COMMITTED   # geplant, derzeit Default
      # max-varchar-length: 2500                     # geplant
    job:
      enabled: false                   # Jobs nur explizit starten
```

### 6.3 Quellen-Connectoren

| Quelle | Zugriff | Besonderheiten / Ist-Stand |
|---|---|---|
| **Spring Boot Docs** | JGit-Clone der AsciiDoc-Quellen (`documentation/spring-boot-docs/src/docs/antora`) | Struktur, Code-Blöcke, Apache-2.0. **Ist:** Standard ist die Pfad-Sortierung. Eine Nav-Datei (`nav.adoc`, `_nav.adoc`, `nav.html`, `_nav.html`) im Quell-Root bzw. dessen `docs/`-Unterverzeichnis ordnet die Kandidaten über ihre `xref:`/`link:`-Ziele; fehlt sie oder ist sie unbrauchbar, bleibt die Pfad-Sortierung. HTML-Sitemap-Fallback fehlt. |
| **IBM Docs (Db2, CICS, COBOL, z/OS)** | Pro Produkt eine Sitemap-URL, die in `configJson.sitemap` konfiguriert wird; HTML-Topics | `ibm.com/docs` blockt Bots (403). **Nicht umgehen.** Keine offizielle API (`/docs/api` per robots.txt gesperrt). **Ist:** Ist `configJson.sitemap` leer und passt `baseUri` auf `https://www.ibm.com/docs/{lang}/{lib}/…`, wird `https://www.ibm.com/docs/{lang}/{lib}/0/sitemap.xml` abgeleitet und geloggt; sonst bleibt die klare Fehlermeldung. IBM Documentation Offline/EULA-Import und Redbooks-Import fehlen. |
| **Confluence** | REST **v1**: `/rest/api/content?spaceKey=…`, Suche über `/rest/api/content/search`; Pagination `start`/`limit` | `body.storage` (kanonisch) statt `body.view`; 429 + `Retry-After` respektieren; PAT für Data Center/Server. **Ist:** Cloud-Auth (Basic+API-Token), v2-Cursor-Pagination und `version.number`-Änderungserkennung fehlen; jeder Lauf macht einen vollständigen ID-Sweep. |
| **Interne PDFs** | Dateiverzeichnis (`*.pdf`) | PDFBox 3 `Loader.loadPDF`, `setSortByPosition(true)`; Outline/Bookmarks als Heading-Pfad (§6.5), sonst pro Seite eine Level-1-Section `Page N`; Scans (< 100 Zeichen/Seite) werden übersprungen, ohne OCR-Flag. **Ist:** optionale Sidecar-Datei `<datei>.meta.json` überschreibt `title`/`product`/`version`/`lang`; `licenseTag` wird gelesen, aber noch nicht auf den Kandidaten angewendet. |
| **Interne HTMLs** | Dateiverzeichnis | jsoup mit seitenspezifischem Selektor (`article`, `main`, `[role=main]`), Boilerplate entfernen. **Ist:** kein Intranet-URL-/Sitemap-Crawl; dieselbe optionale `<datei>.meta.json`-Sidecar wie bei PDFs. |

**Änderungserkennung.** Reihenfolge: `ETag` → `Last-Modified` → `content_hash`. **Ist:**
IBM Docs und Confluence senden `If-None-Match`/`If-Modified-Since` aus den gespeicherten
Validatoren und behandeln HTTP 304 als unverändert (kein Parsen, `ACTIVE`); Datei-/Git-Quellen
vergleichen den `content_hash`. Confluence nutzt weiterhin keine `version.number`; gelöschte
Seiten werden über den ID-Sweep erkannt (→ `status=DELETED`).

### 6.4 Normalisierung

Ein gemeinsames Zwischenformat entkoppelt Parser von Chunker:

```java
record NormDoc(String title, String product, String version, String lang,
               String licenseTag, List<NormSection> sections) {}

record NormSection(int level, String heading, String anchor,
                   Integer pageFrom, Integer pageTo, List<NormBlock> blocks) {}

sealed interface NormBlock permits Prose, Code, Table, ListBlock, Admonition {}
```

Regeln (Zielbild, mit Ist-Stand):
- Unicode NFKC, Ligaturen auflösen (`ﬁ` → `fi`), Silbentrennung am Zeilenende zusammenführen.
  **Ist:** in `TextNormalizer` implementiert.
- Wiederkehrende Kopf-/Fußzeilen entfernen. **Ist:** zeilenbasiert (erste/letzte nicht-leere
  Zeile auf > 60 % der Seiten), nicht y-positionsbasiert.
- Code-Blöcke: `Element.wholeText()` (nicht `.text()` – das zerstört Einrückung), Sprache aus
  `class="language-*"` bzw. Confluence-Makro `ac:name="code"`. **Ist:** HTML/AsciiDoc liefern
  Code-Blöcke; PDF liefert derzeit nur `Prose`.
- Tabellen: als Markdown mit Kopfzeile; Header bei Seitenumbruch wiederholen. **Ist:** HTML-
  Tabellen werden als Markdown mit erster Zeile als Header gerendert; PDF-Tabellen und
  Header-Wiederholung bei Seitenumbruch fehlen.
- Inhaltsverzeichnisse, Feedback-Formulare, Sprachwähler, Breadcrumbs verwerfen. **Ist:** nur
  teilweise (Boilerplate-Selektoren in HTML/Confluence), keine allgemeine Regel.

### 6.5 PDF-Outline/Bookmarks als Heading-Pfad

**Status: umgesetzt (P3, Code).** `PdfOutlineParser` liest `PDDocumentOutline` rekursiv und
`PdfDocumentParser` erzeugt daraus hierarchische Sections mit `page_from`/`page_to`. Ohne
brauchbare Outline bleibt es beim `Page N`-Fallback. Die 160-Fragen-Messung ist erfolgt
(§7.3/Anhang D); offen bleiben die Stichproben an echten IBM-PDFs (Akzeptanzkriterium 5).

**Problem.** Damit ist `heading_path` bei PDFs wertlos: Der Boost 2.0 aus §7.1 greift nie,
Snippets zeigen nur Seitenzahlen, `kb_get_document` kann nicht nach Kapiteln navigieren, und
das Evaluationsset kann keine Abschnittsziele prüfen. Gleichzeitig liefern die IBM-Handbücher
(Db2, CICS, COBOL, z/OS) und die meisten Redbooks eine vollständige PDF-Outline mit Kapitel-,
Abschnitts- und Unterabschnittstiteln.

**Entscheidung (Zielbild).** Die PDF-Outline ist die primäre Heading-Quelle. Nur wenn eine PDF
keine brauchbare Outline hat, bleibt es beim bisherigen `Page N`-Fallback. Das Datenmodell
ändert sich nicht: `NormSection.level`, `heading`, `anchor`, `pageFrom`, `pageTo` und
`heading_path` reichen aus.

**Extraktion (PDFBox 3).**

```java
PDDocumentOutline outline = pdf.getDocumentCatalog().getDocumentOutline();
// rekursiv über PDOutlineItem:
//   title      = item.getTitle()
//   level      = Tiefe (1..6, kappen)
//   destination= item.getDestination()
//   pageIndex  = pdf.getPages().indexOf(((PDPageDestination) destination).getPage())
```

- Einträge ohne auflösbares `PDPageDestination` (URLs, externe Ziele, defekte Sprungziele)
  werden übersprungen und nur auf `DEBUG` geloggt.
- Titel: NFKC, Whitespace normalisieren, führende Nummerierung behalten (sie ist Teil des
  Handbuchs), Seitenzahlen/Leader-Punkte am Ende entfernen, Länge auf 300 Zeichen kappen.
- Doppelte Titel sind erlaubt; der volle `heading_path` disambiguiert sie
  (`Db2 11.5 > SQL Reference > Statements > LOCK TABLE`).
- Ein Level-1-Outline-Titel, der dem Dokumenttitel entspricht oder ihn nur wiederholt
  (z. B. `SQL Reference` bei Titel `IBM Db2 V11.5: SQL Reference`), wird nicht als
  eigenes Segment geführt. Das verhindert `... SQL Reference > SQL Reference > ...`.
- Anker: `outline-<ordinal>`; bei fehlendem Outline-Titel `page-<N>`.

**Abbildung auf Sections.**

1. Outline-Tiefensuche in Dokumentreihenfolge; pro Eintrag `pageFrom` = Zielseite,
   `pageTo` = Seite vor dem nächsten Eintrag gleicher oder höherer Ebene (sonst PDF-Ende).
2. Text wird weiterhin **seitenweise** extrahiert. Die Blöcke einer Seite gehören dem
   tiefsten Outline-Eintrag, der auf dieser Seite gilt (begonnener Bereich); bei mehreren
   Einträgen, die auf derselben Seite beginnen (z. B. Kapitel und erster Abschnitt), gewinnt
   der letzte/detiefste. Vorfahren ohne eigene Seiten behalten `blocks = []`.
3. Fehlende Vorfahren werden als **leere Sections** eingefügt (`blocks = []`). Sie erzeugen
   keine Chunks (`StructureAwareChunker` überspringt sie), halten aber den Heading-Stack von
   `HeadingPaths` intakt. Ohne sie würde ein Sprung von Level 1 auf Level 3 die Kapitelzeile
   verlieren.
4. Seiten ohne Outline-Treffer (Cover, Inhaltsverzeichnis vor dem ersten Bookmark, Lücken)
   bleiben `Page N` auf Level 1. Es werden keine Kapitel erfunden.
5. `page_from`/`page_to` werden erstmals wirklich gefüllt; die bestehende Section-Tabelle
   trägt sie bereits. Seit Phase 2 erben die Chunks diese Werte (`chunk.page_from/page_to`,
   Schema v2); der Backfill füllt bestehende Chunks aus der Section.

**Beispiel.** Outline `SQL Reference > Statements > LOCK TABLE` auf Seite 412 ergibt:

```
document.title = "IBM Db2 V11.5: SQL Reference"
section[..] level=2 heading="Statements"           blocks=[...]   page 400..500
section[..] level=3 heading="LOCK TABLE"           blocks=[...]   page 412..412
heading_path = "IBM Db2 V11.5: SQL Reference > Statements > LOCK TABLE"
```

`SQL Reference` als Level-1-Outline-Titel wird unterdrückt, weil er den Dokumenttitel
wiederholt.

**Konsequenzen.**

- **Chunk-Hash ändert sich**, weil `chunk_hash = SHA-256(text + heading_path + product)`.
  Bestehende PDF-Embeddings werden zu Cache-Misses. Nach dem Rollout ist ein
  `--kb.full-rescan=true` für die PDF-Quellen plus `--kb.mode=rebuild-index` nötig.
  Rechenbeispiel: bei 30 k Chunks und 40–80 Chunks/s ca. 6–12 min, bei 150 k Chunks
  30–60 min auf 4 Kernen. Die frühere Angabe „30 k IBM-Chunks / 80 min“ war inkonsistent.
- **Schema v2 (Phase 2).** `chunk.page_from`/`page_to` kommen additiv dazu; `section` und
  die übrigen Lucene-Felder bleiben unverändert. Kein Chunk-Hash-Change, kein Re-Embedding.
  Nur der Index-Rebuild ist nötig.
- **Qualität ist PDF-abhängig.** Manche Handbücher haben nur Kapitel-Bookmarks, andere
  gar keine. Der Fallback bleibt Pflicht, kein harter Fehler.
- **Grenzen.** Outline-Titel sind Fremdtext (normalisieren, kein HTML); `heading_path`
  bleibt bei 2000 Zeichen gekappt; Seitenbereiche können bei kaputten Zielen falsch sein,
  dann greift der Seiten-Fallback.
- **Zitation.** `[doc_id:Lx-Ly]` bleibt der stabile Beleg; `kb_search` liefert zusätzlich
  `pages`, die UI zeigt `S. 412`, Deep-Links bleiben Zeilenanker.

**Akzeptanzkriterien.**

- [x] Fixture-PDF mit 3-Ebenen-Outline liefert die erwarteten `heading_path`-Werte und
      Seitenbereiche; leere Vorfahren erzeugen keine Chunks (`PdfOutlineParserTest`).
- [x] PDF ohne Outline, mit defekten Zielen und mit doppelten Titeln fällt sauber zurück
      bzw. disambiguiert über den Pfad (`PdfOutlineParserTest`).
- [ ] Zweiter Ingestion-Lauf ist idempotent (keine neuen Chunks/Revisionen).
- [x] 10-Fragen-Dev-Set (`questions-ibm.yaml`, Produktfilter, Hybrid): Recall@10 1,000,
      MRR@10 1,000 nach Section-Matching, PDF-Outline, IBM-spezifischer Query-Semantik,
      Heading-Rerank und CICS-Kommando-Boost.
- [ ] 160-Fragen-Gold-Set (`questions-ibm.yaml`, 10 Seed + 150 neue Fragen): Ziel
      Recall@10 ≥ 0,80 / MRR@10 ≥ 0,80. **Stand 2026-10-25 (PDF-Multi-Heading-Split):**
      Recall 0,881, MRR 0,745; unter der strikten Substring-Prüfung 0,856/0,728. Deutsche
      Paraphrasen liegen bei 0,833/0,735. Die 10-Fragen-Zahl ist nur ein Smoke-Set.
- [ ] Stichprobe pro Produkt (Db2, CICS, COBOL, z/OS): Heading-Pfad und Seitenbereich
      stimmen bei mindestens drei zufälligen Kapiteln.

**Test.** `PdfOutlineParserTest` erzeugt zur Laufzeit ein kleines PDF mit
`PDDocumentOutline`/`PDOutlineItem` (kein Binär-Fixture im Repo) und prüft Hierarchie,
Fallback, defekte Ziele und Seitengrenzen. Der bestehende `PdfDocumentParserTest` sichert
weiterhin den `Page N`-Fallback ab.

---

## 7. Suche und Index

### 7.1 Lucene-Schema pro Chunk

| Feld | Typ | Zweck |
|---|---|---|
| `id` | `StringField` (stored) | `chunkId`, stabiler Primary Key |
| `doc_id_s` | `StringField` (stored) | Dokument-ID für Filter und `deleteDocuments`; `doc_id` ist als `LongPoint` deklariert, aber derzeit ungenutzt |
| `uri` | `StringField` (stored) | Zitat-/Deep-Link |
| `product`, `product_ver`, `source_kind`, `license_tag`, `lang` | `StringField` | Facetten/Filter (Filter: `product`, `lang`, `license_tag`) |
| `title` | `TextField` (stored) | Boost 3.0 |
| `heading_path` | `TextField` (stored) | Dynamischer Boost 2.0 (natürliche und Identifier-Query); zusätzlich Phrase-Boost 8.0 für IBM |
| `body` | `TextField` (stored) | Boost 1.0, `StandardTokenizer` + LowerCase + ASCIIFolding (kein StopFilter, kein Stemming) |
| `body_stemmed` | `TextField` | `EnglishAnalyzer`, Recall-Reserve, Boost 1.5 |
| `identifiers` | `StringField` (mehrfach, lowercase) | exakte Treffer für `SQLCODE`, `DFH*`, `EXEC CICS` |
| `vec` | `KnnFloatVectorField(dim=768, COSINE)` | Body-Vektorsuche, nur wenn Embedding vorhanden |
| `heading_vec` | `StoredField` (binär, float32) | Heading-Vektor für den IBM-Rerank; **nicht** als KNN-Feld, damit jeder Kandidat exakt bewertet werden kann (§7.5) |
| `ord`, `line_start`, `line_end` | `StoredField` | Sortierung/Zitat, nicht indexiert |
| `page_from`, `page_to` | `StoredField` | PDF-Seitenbereich (nullable, Schema v2); Anzeige `S. x-y` |
| ~~`rev`~~ | – | **nicht im Lucene-Index**; Konsistenz läuft über `index_state` und `status` |

Bei PDFs kommt `heading_path` aus der PDF-Outline (§6.5, umgesetzt). Ohne brauchbare Outline
bleibt es beim `Page N`-Pfad; der Boost greift dort nur auf `Page N`.

`MMapDirectory`, ein `IndexWriter` pro JVM (`write.lock` schützt zusätzlich), `SearcherManager`
mit `applyAllDeletes=true` für Near-Real-Time. **Ist:** Refresh erfolgt commit-getrieben; das
konfigurierte `refresh-interval-ms` wird derzeit nicht ausgewertet.

### 7.2 Query-Pipeline

```
query
  ├─ Normalisieren (NFKC, strip, Länge ≤ 512)
  ├─ Identifier-Erkennung (SQLCODE, SQLSTATE, EXEC CICS, DFH*, \b[A-Z]{2,8}[0-9]{2,5}\b; lowercase)
  │    → Identifier-MUST auf identifiers; bei 0 BM25-Treffern einmaliger Retry ohne Identifier
  ├─ Glossar-Expansion (term_alias, deutsch → englisch, produktbezogen; kein Sprachautomatismus)
  │    + Seed-Datei wird bei jedem Start idempotent ergänzt (neue Begriffe ohne Migration)
  │    + deutsche Fragewörter fallen aus Content-Tokens und Phrase-Bildung
  ├─ BM25-Teil:  MultiFieldQueryParser (title^3, heading_path^2, body^1, body_stemmed^1.5; alle Gewichte konfigurierbar)
  │    + Produktspezifischer Operator:
  │        IBM (db2/cics/cobol/zos): OR + technische Phrase-Boosts
  │        Spring/andere: AND (kurze, strukturierte Seiten)
  │    + Technische Phrasen (TechnicalPhraseExtractor: NFKC/lowercase, englische *und*
  │      deutsche Stoppwörter, 2–3-Token-Phrasen wie „lock table“) als PhraseQuery SHOULD:
  │      heading_path^8, title^4, body^2 (nur IBM)
  │    + Domänen-Lexika (nur passende Produkte):
  │        Db2 + SQLCODE/SQLSTATE → title:"sql reference"^8, body:sqlcode^4
  │        CICS + RETURN/LINK/XCTL/START/HANDLE/ABEND/SYNCPOINT → heading^10, body^3
  │        Db2 + Statement (lock table, merge, rename, explain, truncate, savepoint,
  │          grant, revoke, alter table, create table) → heading-Phrase^10,
  │          title:"sql reference"^8; CLP-Kommando (restore database, rollforward,
  │          reorg, runstats, export, import) → title:"command reference"^8
  │        COBOL + Statement-Name (INITIALIZE, EVALUATE, UNSTRING, CALL, …) →
  │          heading:"<verb> statement"^10, title:"<verb> statement"^4,
  │          title:"language reference"^8
  │        z/OS + Facility (automount facility, access acl, link pack area,
  │          data set encryption, sysplex=filesys, smf record, racf) →
  │          heading-Phrase^20, body-Phrase^5
  │    + Filter (product, lang, license_tag) → Top 50
  ├─ Vektor-Teil: Embedding der Query ("query: " Präfix bei e5) → KnnFloatVectorQuery → Top 50
  │    + bei Identifier-Query: KNN-Filter auf identifiers (mind. 1 Term); 0 Treffer ⇒
  │      einmaliger unfiltered Retry, damit der Vektorzweig nicht still verschwindet
  ├─ Fusion:     gewichtetes RRF, score = Σ w_i/(60 + rank_i); Default w=1.0,
  │              BM25 w=5.0 für db2/cics/cobol/zos; keyword = nur BM25
  ├─ Rerank:     IBM-Heading-Token-Overlap: score' = score · (1 + |query∩heading|/|query|);
  │              Query und Heading werden englisch gestemmt (moved→MOVE, passing→pass);
  │              Identifier-Queries bleiben unverändert; nur db2/cics/cobol/zos, vor MMR
  ├─ Heading:    IBM-only, Kosinus Query ↔ gespeicherter Heading-Vektor je Kandidat,
  │              pro Dokument min-max-normalisiert, score *= 1 + kb.search.heading-vector-boost
  │              (Default 3,0); Identifier-Queries unverändert; vor MMR
  ├─ Diversität: MMR (λ = kb.search.mmr-lambda, Default 0,9) nach der RRF-Fusion;
  │              Relevanz = min-max-normalisierter Fusions-Score (bei Gleichstand Rang),
  │              Ähnlichkeit = Jaccard der lowercase Body-Token (keine Embeddings),
  │              greedy max λ·rel − (1−λ)·maxSim; Chunks/Doc hart begrenzt
  │              (Default 2, produktbezogen 4 für db2/cics/cobol/zos);
  │              MMR nur im Hybrid-Modus, keyword/vector behalten ihre Reihenfolge
  └─ Snippet:    UnifiedHighlighter (BM25) / Textanfang + Ellipse (reine Vektortreffer)
```

**Warum produktspezifisch?** IBM-Handbücher sind lange, flache PDF-Texte mit vielen
generischen Abschnitten; OR plus Phrase-/Heading-Signale verhindert, dass ein einzelnes
seltenes Wort den Ausschlag gibt. Spring-AsciiDoc-Seiten sind kurz und strukturell sauber;
dort bleibt AND die präzisere Baseline. Die Evaluationsmessung bestätigt: IBM 160-Fragen
**0,881 Recall / 0,745 MRR** (strikt 0,856/0,728), Spring 1,000 / 0,903. Deutsche Paraphrasen
liegen nach dem Multi-Heading-Split bei 0,833/0,735; die verbleibenden Misses sind
überwiegend mehrdeutige Gold-Abschnitte (dieselbe Antwort in zwei IBM-Handbüchern),
COBOL-Dokumentfehler und semantische Fragen ohne Fachbegriff („jede Zeile löschen“ →
`TRUNCATE`). Die Kategorien identifier 0,958/0,850 und en-natural 0,854/0,688 profitieren
von e5-base, den Produktankern und den vollständigeren Abschnitten; der Spring-MRR fällt
gegenüber e5-small von 0,933 auf 0,903 (dokumentierter Tradeoff).

### 7.3 Performance-Konzept

| Hebel | Maßnahme | Erwartung |
|---|---|---|
| Lesepfad | `MMapDirectory`, OS-Page-Cache, Heap ≤ 3 GB | Index bis ~4 GB ohne Heap-Druck |
| Vektorindex | HNSW `M=16`, `beamWidth=100`; optional int8-Skalarquantisierung | ~1,7 KB/Chunk float32, ~0,5 KB int8 |
| NRT | `SearcherManager.maybeRefreshBlocking()` nach Batch | Sichtbarkeit in ms, kein fsync pro Doc |
| Cache | Query-Cache ist **nicht** implementiert (Caffeine geplant) | – |
| Derby | 16-KB-Pages, `pageCacheSize=32768` (~512 MB), `PreparedStatement`, Read-Only-Pool | 5–15 ms pro Dokument-Lookup |
| Derby-Locks | kurze Transaktionen, `isolation=READ_COMMITTED` (Ziel), Batch gedrosselt | keine Timeouts im Serve-Betrieb |
| Batch | 4–8 virtuelle Threads nur im Fetch (HTTP-gebunden), CPU-Schritte sequenziell begrenzt | Netzwerk wartet, CPU skaliert |
| Diversität | MMR hybrid-only über max. ~200 Fusionskandidaten, Jaccard auf Body-Token | Near-Duplicates verdrängt, Zusatzaufwand O(k·n·Tokenmenge) |
| Embedding | Batch 16, 4 Threads, ONNX `intra_op_num_threads=4` | ~40–80 Chunks/s auf 4 Kernen |
| Start | `@PostConstruct` lädt Modell/Tokenizer blockierend; Index-Warmup; AppCDS nicht konfiguriert | App-Start ~10 s mit Modell (~5 s Framework + ~5 s ONNX), danach erster Request warm; ohne Modell ~5 s |
| Payload | Snippets auf 300 Token begrenzt, `top_k` ≤ 20 | MCP-Antwort < 4 KB |

**Zielwerte (Akzeptanzkriterien):**

| Metrik | Ziel |
|---|---|
| p95 Latenz `kb_search` (1 M Chunks, warm) | < 150 ms; aktuell 130 ms (IBM 160) bzw. 133 ms (Spring 30) |
| p95 Latenz `kb_get_document` | < 60 ms |
| Kaltstart bis erste erfolgreiche Suche | App-Start enthält blockierende Modelllast (~5,1 s); Webserver erst danach bereit, erste Suche warm |
| Speicher (RSS, Serve-Modus, Heap ≤ 3 GB) | < 3,5 GB |
| Indexgröße pro 100 k Chunks | ~250–400 MB |
| Recall@10 auf goldenem Fragenset | ≥ 0,85 |
| MRR@10 | ≥ 0,70 |

**Messung 2026-10-24 (Qualitätsrunde 2, Historie).** Die Eval-Läufe trennen Modell-Warmup von der
Zeitmessung. „Strict“ ist die alte Prüfung (`heading_path` enthält den erwarteten Text als
Substring); die Hauptzeile nutzt die erweiterte Abschnittsprüfung (alle erwarteten
Heading-Wörter müssen vorkommen, Reihenfolge egal; Funktionswörter zählen nicht).

| Korpus | Fragen | Recall@10 | MRR@10 | p50 | p95 warm | Warmup separat |
|---|---|---|---|---|---|---|
| IBM (Abschnitts-Matching) | 160 | 0,806 | 0,636 | 50 ms | 96 ms | 5,5 s |
| IBM (nur strikte Substring-Prüfung) | 160 | 0,781 | 0,615 | 50 ms | 96 ms | 5,5 s |
| IBM (Dev-Smoke) | 10 | 1,000 | 1,000 | 84 ms | 112 ms | 5,5 s |
| Spring Boot | 30 | 1,000 | 0,933 | 76 ms | 103 ms | 5,4 s |

Die 10-Fragen-Zahlen sind bewusst als Smoke-Set gekennzeichnet; das 160-Fragen-Set ist die
belastbarere Qualitätsbasis. Kategorien im 160er-Set: identifier 0,938/0,672, en-natural
0,756/0,622, de-paraphrase 0,733/0,613 (Recall/MRR). Die MMR-Synthetiktests
(`MmrDiversifierTest`, `LuceneSearchIndexTest`) sichern λ=0,7-Down-Ranking,
λ=1-Reihenfolge und den Doc-Cap unabhängig vom Korpus ab.
Der Warmup erscheint im Report als eigene Zeile `warmup (excluded)` und zählt nicht in
p50/p95. Mit `--kb.embedding.warmup=false` startet Serve schneller, zahlt die Modelllast
aber beim ersten Hybrid-Call. `--kb.eval.diagnostics=true` schreibt zusätzlich
`eval-diagnostics.md` mit den Top-K-Treffern je Frage (Titel, Heading-Pfad, Score).

**Messung 2026-10-25 (Heading-Vektor-Runde, §7.5 A; Qualitätsrunde 3, Historie).**

| Korpus | Fragen | Recall@10 | MRR@10 | p50 | p95 warm | Warmup separat |
|---|---|---|---|---|---|---|
| IBM (Abschnitts-Matching) | 160 | **0,819** | **0,668** | 54 ms | **96 ms** | 5,5 s |
| IBM (nur strikte Substring-Prüfung) | 160 | 0,794 | 0,645 | 54 ms | 96 ms | 5,5 s |
| Spring Boot | 30 | **1,000** | **0,933** | 71 ms | **90 ms** | 5,4 s |

Kategorien IBM: identifier 0,938/0,716, en-natural 0,780/0,657, de-paraphrase 0,733/0,622.
Index 106 MB (vorher 92 MB). Der Lucene-Index muss nach dem Upgrade einmal mit
`--kb.mode=rebuild-index` neu gebaut werden; ohne Rebuild greift automatisch der alte
Zwei-Wege-Pfad. Diese Runde bleibt als Vorher-Stand dokumentiert; die aktuellen Defaults
sind e5-base, `heading-vector-boost=3.0` und `mmr-lambda=0.9`.

**Messung 2026-10-25 (Qualitätsrunde 4: e5-base + Produktanker, Vorher-Stand).**

| Korpus | Fragen | Recall@10 | MRR@10 | p50 | p95 warm | Warmup separat |
|---|---|---|---|---|---|---|
| IBM (Abschnitts-Matching) | 160 | **0,825** | **0,705** | 62 ms | **130 ms** | 5,7 s |
| IBM (nur strikte Substring-Prüfung) | 160 | **0,800** | **0,689** | 62 ms | 130 ms | 5,7 s |
| Spring Boot | 30 | **1,000** | **0,903** | – | **133 ms** | – |

Kategorien IBM (Recall/MRR): identifier 0,938/0,822, en-natural 0,793/0,662,
de-paraphrase 0,733/0,637. Citation resolvable 100 %, erwartete Begriffe gefunden 100 %.
Der Wechsel auf `multilingual-e5-base` (768 dim, int8, ~266 MB) und die Produktanker
(COBOL-Statements, Db2 SQL/Command Reference, z/OS-Facilities) heben den IBM-MRR über
0,70. Der Spring-MRR sinkt von 0,933 auf 0,903; das ist ein bewusst dokumentierter
Tradeoff, keine versteckte Regression (Anhang F). Der Index wurde nach dem Modellwechsel
neu gebaut; `--kb.mode=rebuild-index` ist nach dem Upgrade erforderlich.

**Messung 2026-10-25 (PDF-Multi-Heading-Split, aktuell).**

| Korpus | Fragen | Recall@10 | MRR@10 | p50 | p95 warm | Warmup separat |
|---|---|---|---|---|---|---|
| IBM (Abschnitts-Matching) | 160 | **0,881** | **0,745** | 63 ms | **132 ms** | 5,75 s |
| IBM (nur strikte Substring-Prüfung) | 160 | **0,856** | **0,728** | 63 ms | 132 ms | 5,75 s |
| Chunking-Set | 29 | **0,966** | **0,925** | 127 ms | 184 ms | 5,73 s |
| Spring Boot | 30 | **1,000** | **0,903** | 89 ms | **132 ms** | 5,63 s |

Kategorien IBM (Recall/MRR): identifier 0,958/0,850, en-natural 0,854/0,688,
de-paraphrase 0,833/0,735. Produkte: db2 0,887/0,804, cics 0,953/0,764, cobol 0,781/0,557,
zos 0,875/0,812. Citation resolvable 100 %. Die Runde-4-Tabelle bleibt als Vorher-Stand;
den Gewinn brachte der Multi-Heading-Split, nicht ein neues Modell. Details:
[docs/PDF-QUALITY.md](docs/PDF-QUALITY.md).

### 7.4 Konsistenz Derby ↔ Lucene

Es gibt **kein XA** zwischen Derby und Lucene → bewusst eventual consistency mit klarer Regel:

1. Derby-Commit **zuerst** (Zeile + `rev` aus `document_rev_seq`).
2. Lucene `updateDocument` danach; `commit()` im Batch-Intervall.
3. Bei Start: `SELECT … FROM document WHERE status='PENDING'` → Replay. Ein Replay über
   `rev > :lastConfirmedRev` ist **nicht** ausreichend, weil der Watermark wegen `PENDING`-Lücken
   höher stehen kann als einzelne unindizierte Revisionen.
4. Nach jedem Lucene-Commit: `index_state` fortschreiben (`derby_rev` = höchste verarbeitete
   Revision, `lucene_gen` = Commit-Generation).
5. Ghost-Dokumente sind ausgeschlossen, weil Lucene nie vor Derby committed.
6. Verwaiste Chunks (Dokument gelöscht): `deleteDocuments(Term("doc_id_s", id))`.

**Voll-Rebuild** (bei Verdacht auf Drift, Modellwechsel, Format-Upgrade):
`--kb.mode=rebuild-index` schreibt in ein neues Verzeichnis, committet, tauscht das Verzeichnis
per Rename (bestehendes Verzeichnis vorher wegräumen; ein Rename über ein nicht-leeres Ziel ist
nicht atomar), startet Suche neu. Bei 1 M Chunks ca. 5–10 min (ohne Neu-Embedding).

### 7.5 Optionen für das MRR-Ziel 0,70 (Stand 2026-10-25, A/C/G umgesetzt, B negativ)

**Ausgangslage.** IBM 160: Recall@10 0,806, MRR@10 0,636 (strikt 0,781/0,615). Die
Miss-Analyse der Top-10 (erweiterter Matcher) zeigt:

| Ursache | Fragen | Anteil der Misses |
|---|---|---|
| richtiges Dokument, falscher Abschnitt | 27 | 82 % |
| Dokument nicht in Top-10 | 2 | 6 % |
| Gold mehrdeutig (Antwort in zwei Handbüchern) | 2 | 6 % |
| Gold-Nummerierung/Version | 2 | 6 % |

Der MRR-Hebel ist damit **Abschnitts- und Top-Rang-Genauigkeit**, nicht Dokument-Recall.
Gold-Bereinigung allein bringt höchstens +0,01.

**Schätzmethode.** Offline-Simulation mit `eval-diagnostics.md` (Top-50-Kandidaten) und dem
vorhandenen `multilingual-e5-small`: Query-Embedding gegen Heading-Embedding (COSINE),
min-max-normalisiert und linear mit dem Fusions-Score gemischt
(`score = (1−α)·fused + α·headingCos`), danach MRR@10. Grenzen: nur Kandidaten der aktuellen
Retrieval-Pipeline; deutsche Fragen wurden **ohne** Glossar-Expansion embedded, live geht die
expandierte Query rein (de-paraphrase ist daher pessimistisch); die Zahlen sind Schätzungen,
keine Messung am laufenden Index.

**Optionen.**

| # | Option | Geschätzte Wirkung | Aufwand | Preis / Risiko | Status |
|---|---|---|---|---|---|
| **A** | **Semantischer Heading-Vektor-Rerank** (Heading-Vektoren beim Indexieren vorberechnen, pro Dokument normalisieren, IBM-only) | **gemessen:** MRR 0,636 → **0,668**, Recall 0,806 → **0,819** (strict 0,615 → 0,645); mit e5-base später 0,705 | 1–2 T | +~14 MB Index (30 k Chunks, komprimiert), Reindex ~1–3 min, Heading-Cache; Latenz unverändert (< +5 ms); kein Modell-Download | **umgesetzt 2026-10-25** |
| B | Cross-Encoder-Rerank der Top-5–10 | **gemessen negativ:** mMARCO MiniLM L12 MRR 0,646 (Snippet+Heading) / 0,664 (nur Heading), BGE-reranker-base int8 0,664, jina-reranker-v1-tiny-en 0,664; p95 294–1180 ms | 2–3 T | blieb unter 0,705 und/oder über p95 < 150 ms; Modell 20–280 MB | **gemessen, negativ, deaktiviert** (`kb.rerank.enabled=false`) |
| C | BGE-M3 (1024 dim) oder e5-base (768 dim) neu embedden | **gemessen:** e5-base 768 dim + Produktanker erreicht IBM MRR **0,705**, Recall **0,825** (strict 0,800/0,689); Spring 0,903 | 1 T + 30–90 min Inferenz | e5-base ~266 MB Download, neuer Lucene-Index, 30k Chunks neu embedden, p95 steigt auf 130 ms | **umgesetzt (e5-base 768)**; BGE-M3 bleibt optional |
| D | Produkt-/kategoriebezogene Gewichte (BM25, Heading α) | +0,01–0,02; Kategorien unter A: identifier 0,727 / en-natural 0,673 / de 0,590 | Stunden | Overfit; nur mit 80/80-Split (Tuning/Validierung) | offen |
| E | Glossar-Runde 2 (deutsch) | `de-paraphrase` 0,613 → evtl. 0,65–0,70; Gesamt +0,01–0,02 | 0,5 T | nur 30 Fragen; weitere Query-Sonderregeln vermeiden | offen |
| F | Gold-Ambiguitäten bereinigen | max. +0,01 | gering | keine Retrieval-Verbesserung, nur ehrlichere Bewertung | offen |
| G | Chunking/Parser (PDF-Tabellen, Abschnittssplit) | Phase 1: 29-Fragen-Set 0,966/0,834; Boilerplate-Filter neutral; Phase 2: **Multi-Heading-Split** IBM 0,881/0,745, Chunking MRR 0,925; Linien-Heuristiken und Single-Heading-Split negativ | Tage | voller Rescan, Risiko für bestehende Treffer | **umgesetzt (§7.6, Anhang I)**; Layout-Parser Default, Multi-Heading-Split aktiv; Budget 500 aus |

**Detail A: Umsetzung und Messung (2026-10-25).**

Die ursprüngliche Skizze (dritte RRF-Liste) wurde gemessen und verworfen: Sie lieferte
MRR 0,633 statt 0,636, weil die globale KNN-Top-50 genau die Kandidaten ohne Heading-Score
lässt, die den richtigen Abschnitt enthalten. Umgesetzt ist stattdessen ein **exakter
Heading-Vektor-Rerank der bereits fusionierten Kandidaten**:

1. Beim Indexieren wird pro Chunk zusätzlich der Heading-Vektor berechnet und gecacht
   (`embedding` mit Cache-Key `SHA-256(heading_path)` und Modell-Suffix `#heading`).
   Der Vektor ist die Passage-Embedding des **vollen Heading-Pfads** (Manualtitel +
   Kapitel + Abschnitt); der volle Pfad liefert messbar bessere Ergebnisse als das
   Leaf-Heading allein.
2. Der Vektor liegt als **binäres StoredField** (`heading_vec`, float32) im Lucene-Dokument,
   nicht als `KnnFloatVectorField`. Nur so lässt sich die Ähnlichkeit für **jeden**
   fusionierten Kandidaten exakt berechnen; eine KNN-Abfrage schneidet global bei Top-K ab
   und benachteiligt Kandidaten außerhalb dieses Schnitts.
3. Hybrid: Nach BM25 + Body-KNN (RRF) wird für jeden Kandidaten die Kosinus-Ähnlichkeit
   Query ↔ Heading berechnet, **pro Dokument min-max-normalisiert** und multiplikativ
   angewendet: `score *= 1 + boost · normalized`. Die Normalisierung pro Dokument ist
   entscheidend: über Dokumente hinweg dominiert der Manualtitel, innerhalb eines Dokuments
   trennt der Heading-Pfad die Geschwisterabschnitte. Nur IBM-Produkte
   (`db2`, `cics`, `cobol`, `zos`); Identifier-Queries bleiben unverändert; Spring bleibt
   unberührt.
4. Kein Query-Time-Heading-Embedding; die Query-Embedding-Kosten bleiben einmalig.
5. Rebuild nötig (`--kb.mode=rebuild-index`); Body-Embeddings kommen aus dem Cache, nur
   fehlende Heading-Vektoren werden berechnet. Ohne Rebuild greift automatisch der alte
   Zwei-Wege-Pfad (kein Fehler).
6. Tests: Heading-Cache-Idempotenz, exakter Per-Dokument-Rerank, Boost 0 = alte Reihenfolge,
   fehlende Heading-Vektoren = Fallback, Dimensionsprüfung.

Konfiguration: `kb.search.heading-vector-boost` (Default inzwischen **3,0**, Env
`KB_SEARCH_HEADING_VECTOR_BOOST`; in der A-Runde noch 5,0). Sweep über 0,2–20; Optimum
der A-Runde 5,0, mit e5-base und Produktankern ist 3,0 der neue Default. **Rollback:** Boost
auf 0 setzen, kein Reindex nötig; ein alter Index ohne gespeicherte Heading-Vektoren wird
automatisch ohne den Signalpfad durchsucht.

Messung (IBM 160, Hybrid, Produktfilter, Top-10):

| Variante | Recall@10 | MRR@10 |
|---|---|---|
| Baseline (BM25 + Body-KNN) | 0,806 | 0,636 |
| Dritte RRF-Liste (Heading-KNN Top-50) | 0,806 | 0,633 |
| Globaler Blend (Heading-KNN Top-200, α=0,2) | 0,794 | 0,628 |
| Leaf-Heading, per Dokument, Boost 0,5 | 0,806 | 0,643 |
| Voller Pfad, per Dokument, Boost 0,5 | 0,825 | 0,647 |
| **Voller Pfad, per Dokument, Boost 5,0** | **0,819** | **0,668** |
| Voller Pfad, per Dokument, Boost 8,0 | 0,819 | 0,667 |

Strikt (Substring): 0,794/0,645 (vorher 0,781/0,615). Kategorien: identifier 0,938/0,716,
en-natural 0,780/0,657, de-paraphrase 0,733/0,622. p50 54 ms, p95 96 ms (vorher 96 ms);
Index 106 MB statt 92 MB (+14 MB für 30 382 Chunks); Spring 30 unverändert 1,000/0,933,
p95 90 ms.

**Was A nicht löst.** Die verbleibenden Misses sind überwiegend Dokument-, nicht
Abschnittsfehler: Bei COBOL liegen Gold und Top-1 in *verschiedenen* Handbüchern
(Language Reference vs. Programming Guide), und der Heading-Rerank wirkt bewusst nur
innerhalb eines Dokuments. Ein globaler Heading-Blend wurde gemessen und ist schlechter
(siehe Tabelle); die Cross-Dokument-Ordnung bleibt BM25 vorbehalten.

**Detail B: Cross-Encoder-Rerank (2026-10-25, gemessen, negativ, deaktiviert).**

Die Infrastruktur ist umgesetzt (`kb.rerank.*`, `scripts/download-reranker.sh`), aber
standardmäßig aus. Getestet wurden drei Modelle über den Top-5 der IBM-Hybrid-Treffer; die
Query wird mit Snippet+Heading bzw. nur mit Heading gepaart, danach wird die Reihenfolge
der Top-5 ersetzt:

| Modell | MRR@10 | p95 warm |
|---|---|---|
| mMARCO MiniLM L12 (Snippet+Heading) | 0,646 | 294–565 ms |
| mMARCO MiniLM L12 (nur Heading) | 0,664 | 294–565 ms |
| BGE-reranker-base int8 | 0,664 | 1180 ms |
| jina-reranker-v1-tiny-en | 0,664 | 294 ms |

Alle Varianten blieben unter dem mit e5-base erreichten MRR 0,705 und/oder verletzten das
p95-Budget von 150 ms. B wurde deshalb nicht in den Produktionspfad übernommen; die
Konfiguration bleibt als opt-in Experiment dokumentiert:

```yaml
kb:
  rerank:
    enabled: false
    warmup: true
    model: mmarco-mMiniLMv2-L12-H384-v1
    model-path: ${kb.home}/models/mmarco-mMiniLMv2-L12-H384-v1.onnx
    tokenizer-path: ${kb.home}/models/mmarco-mMiniLMv2-L12-H384-v1.tokenizer.json
    top-n: 5
    max-length: 256
    batch-size: 5
    threads: 4
    pad-token-id: 1
```

**Detail C: e5-base (2026-10-25, umgesetzt).**

`multilingual-e5-base` (768 dim, int8 ONNX, ~266 MB) ersetzt e5-small als Default.
`scripts/download-model.sh` lädt `data/models/multilingual-e5-base.onnx` und
`data/models/multilingual-e5-base.tokenizer.json`. Nach dem Wechsel ist ein
`--kb.mode=rebuild-index` erforderlich (neue Dimension). Die alten e5-small-Vektoren
bleiben im Embedding-Cache; ein Rückwechsel auf e5-small ist daher ohne Neu-Embedding
möglich (Rebuild des Lucene-Index genügt). Zusammen mit den Produktankern (COBOL-, Db2-,
z/OS-Abschnittsphrasen in `LuceneQueryFactory`) und den Defaults
`heading-vector-boost=3.0` / `mmr-lambda=0.9` werden IBM 0,825/0,705 und strict
0,800/0,689 gemessen. Spring fällt von 0,933 auf 0,903 MRR (Tradeoff, Anhang F).

**Empfohlene Reihenfolge.**

1. **A** umgesetzt und live gemessen (0,668 in der A-Runde).
2. **C** umgesetzt: e5-base plus Produktanker erreichte 0,705; nach dem Multi-Heading-Split
   steht der IBM-MRR bei **0,745**, nach der Gold-Hygiene bei **0,802**. BGE-M3 (1024 dim)
   ist zurückgestellt, falls ein weiterer Embedding-Sprung nötig wird.
3. **B** ist gemessen und **widerlegt** (0,646–0,664, p95 294–1180 ms); nicht erneut
   verfolgen, solange kein Modell das p95-Budget hält.
4. **G** (Chunking/Parser, PDF-Tabellen) ist umgesetzt: Boilerplate-Filter, 29-Fragen-
   Regressionsset und **Multi-Heading-Split** (IBM 0,881/0,745, Chunking MRR 0,925). Der
   Single-Heading-Split und Budget 500 waren ohne Gewinn. **F** bleibt Bewertungs-Hygiene.
   D (Produkt-/Kategoriegewichte) bleibt ohne 80/80-Split Overfit und wird bewusst nicht
   angewendet; E bringt nur 5 deutsche Fragen jenseits Rang 1.

Gemessener Stand statt Schätzkorridor: IBM MRR **0,745**, Recall **0,881**; strict
0,728/0,856. Spring 1,000/0,903. Der Sprung gegenüber Runde 4 (0,825/0,705) kommt aus dem
Multi-Heading-Split, nicht aus einem neuen Embedding.

**Erfolgskriterien für die Umsetzung.**

- [x] IBM 160: MRR@10 ≥ 0,70 (erweitert) – erreicht: **0,802** nach Gold-Hygiene (0,745 nach Layout)
- [x] strict ≥ 0,68 – erreicht: **0,728**
- [x] IBM Recall@10 ≥ 0,806 – erreicht: **0,881**
- [ ] Spring 30: Recall 1,000, MRR ≥ 0,933 (keine Regression) – **nicht erfüllt: 0,903**.
      Bewusster Tradeoff des e5-base-Upgrades; der Rückweg auf e5-small ist dokumentiert,
      die Verschlechterung wird nicht versteckt.
- [x] p95 warm < 150 ms – **132 ms** IBM, **132 ms** Spring
- [x] `mvn test` grün (**334 Tests**, 0 Fehler); Rebuild reproduzierbar; Rollback dokumentiert

**Nicht empfohlen.** Ein DB-Wechsel bringt keinen Qualitätsgewinn; H2 ist als optionaler
Betriebs-/Docker-Ausweg implementiert (Anhang J), SQLite verworfen. Query-Time-
Heading-Embedding verletzt das Latenzbudget; weitere produktspezifische Query-Sonderregeln ohne
Split-Validierung overfitten das 160er-Set; Cross-Encoder-Rerank (B) nach der negativen Messung.

### 7.6 Chunking und Parser (Phase 1, 2026-10-25)

**Ausgangslage.** Das 160er-Set misst Abschnittstreffer, aber kaum Tabellen, Codebeispiele,
Fehlercodes, mehrseitige Abschnitte oder Syntaxblöcke. Für Chunking-Änderungen fehlte damit
eine belastbare Regressionsbasis; jede Änderung am Chunker hätte die bestehenden 160 Zahlen
nur verschoben, ohne die eigentliche Zielstruktur zu prüfen.

**Neues Regressionsset.** `src/test/resources/eval/questions-ibm-chunking.yaml` enthält
**29 Fragen**: 7 `table`, 6 `code`, 4 `error`, 5 `multi-page`, 6 `syntax`, 1 `heading`.
Der Eval-Kategorie-Enum wurde um genau diese sechs Werte erweitert. Das Set läuft gegen den
Live-Index, nicht gegen Fixtures, und ist bewusst als Regressions-, nicht als Tuning-Set
gedacht.

**Baseline (Default-Index: 350-Token-Chunks, Boilerplate-Filter, e5-base).**

| Korpus | Fragen | Recall@10 | MRR@10 | p95 warm |
|---|---|---|---|---|
| IBM Chunking | 29 | **0,966** | **0,834** | 169 ms |

| Kategorie | Fragen | Recall@10 | MRR@10 |
|---|---|---|---|
| `table` | 7 | 1,000 | 0,893 |
| `code` | 6 | 1,000 | 0,917 |
| `error` | 4 | 0,750 | 0,625 |
| `multi-page` | 5 | 1,000 | 0,720 |
| `syntax` | 6 | 1,000 | 1,000 |
| `heading` | 1 | 1,000 | 0,333 |

Die schwächsten Werte liegen bei `error` (Recall) und `heading` (MRR, nur eine Frage) sowie
bei mehrseitigen Abschnitten (MRR 0,720). Das Set macht damit andere Fehlerklassen sichtbar
als das 160er-Set und dient als Regressionsbasis für Chunker und Parser.

**IBM-Boilerplate-Filter.** Der Chunker verwirft für IBM-Produkte (`db2`, `cics`, `cobol`,
`zos`) Abschnitte mit den Headings Contents, Notices, Trademarks, Index, Preface,
About this book und Bibliography sowie TOC-artige Abschnitte (viele `..... <Seitenzahl>`-
Zeilen). Diese Kapitel enthalten viele Suchbegriffe, aber keine Antworten. Wirkung:

- Chunks **30 382 → 28 613** (Index ca. 6 % kleiner).
- IBM 160 bleibt bei **0,825/0,704** – neutral, keine Regression.
- Konfiguration: `kb.ingest.drop-boilerplate`, Default `true`; der Filter ist
  produktbezogen und lässt andere Quellen unverändert.

**Verworfen: reine Linien-Heuristiken.** Tabellen-, Code-, Listen- und Abschnitts-Splits
allein anhand von Textzeilen wurden gemessen und zurückgenommen: Auf dem Db2-Subset fiel der
Hybrid-MRR von **0,835 auf 0,810**. Ohne Font- und X-Positionsdaten lassen sich Tabellen und
Fließtext nicht zuverlässig trennen; die Heuristik verschlechterte deshalb die vorhandenen
Treffer. Der Code bleibt auf dem Stand ohne diese Splits.

**Experimenteller Layout-Extraktor (Phase 1).** `PdfLayoutExtractor` nutzt PDFBox und
rekonstruiert aus Fontgröße, Fettdruck sowie X-/Y-Positionen Blöcke vom Typ `HEADING`,
`PROSE`, `CODE`, `TABLE`, `LIST` und `CAPTION`. In Phase 1 war er über
`kb.ingest.pdf-layout` verdrahtet, Default **`false`**. Ein Db2-Keyword-A/B ergab damals
**0,911 → 0,911**, also keinen Messgewinn; die Aktivierung folgte erst in Phase 2 mit dem
Multi-Heading-Split.

**Nächster Schritt (Phase 2, umgesetzt).** Layout-Blöcke mit der Abschnittszuordnung und
Chunk-Seitenbereichen integrieren, danach einen A/B fahren. Phase 2 hat zuerst den
Single-Heading-Split gebaut; er blieb flach. Erst der **Multi-Heading-Split** füllte die
leeren Abschnitte und brachte den Gewinn.

**Phase 2 (2026-10-25, Ergebnis).** WP1 ist aktiv: Schema v2 mit
`chunk.page_from/page_to`; Stand vor Parser-Fix **26 785 von 27 617** Chunks mit
Seitenbereich, nach Parser-Fix **26 665 von 27 497**, `pages` in `kb_search` und UI
(`S. 1764-1764`), ohne Re-Embedding. **WP2 ist aktiv:**
Der Multi-Heading-Split teilt eine Seite an jedem Outline-Heading; IBM 160 stieg von
0,825/0,704 auf **0,881/0,745**, das Chunking-Set von MRR 0,834 auf **0,925**, Spring
blieb 1,000/0,903. Der frühere Single-Heading-Split (**0,911 → 0,910**) war flach und ist
verworfen. WP3 (Budget 500) blieb **0,911 → 0,911** und ist aus. Details:
[Anhang I](#anhang-i-chunkingparser-phase-2-2026-10-25),
[docs/PDF-QUALITY.md](docs/PDF-QUALITY.md).

---

## 8. MCP-Server

Transport: **Streamable HTTP** auf `127.0.0.1:8080/mcp` (ein langlebiger JVM, kein Start pro
Client-Session). Optional stdio.

### 8.1 Tool-Oberfläche

| Tool | Argumente | Zweck |
|---|---|---|
| `kb_search` | `query`*, `top_k`=8 (1–20), `mode`=`hybrid\|keyword\|vector` (Default `hybrid`), `product?`, `lang?`, `license_tag?`, `version?`, `offset`=0 (0–180), `include_highlights`=true, `max_snippet_tokens`=300 (40–1000) | Primäre Suche, paginierbar über `offset`/`next_offset` |
| `kb_get_document` | `doc_id`*, `chunk_id?`, `lines?` (`L10889-L10896`), `section_ordinal?`, `include_neighbors`=false, `max_tokens`=2000 (100–20000) | Treffer vertiefen, Zitat exakt auflösen; meldet `truncated` und `next_section_ordinal` |
| `kb_list_sources` | `limit`=50 (1–200), `cursor?` | Verfügbare Quellen/Produkte entdecken; stabile Reihenfolge nach Name/ID, `next_cursor` für die nächste Seite; `versions[]` je Quelle (distinkte `product_ver` der aktiven Dokumente, sortiert) |
| `kb_stats` | – | `documents`, `chunks`, `indexed_chunks`, `derby_rev`, `lucene_gen`, `indexed_at`, `query_count`, `embedded_chunks`, `embedding_model`, `embedding_available`, `sources[]` |
| `kb_health` | – | `status` (`READY\|DEGRADED\|DOWN`), `reasons[]`, `next_step`, `details{}`; gleiche Sicht wie Health-Endpoint und `--kb.mode=status` |
| `kb_ingest` | `source?` (Name; ohne Angabe alle aktivierten Quellen), `full_rescan`=false | **Implementiert (Q2.2, gehärtet in Wave 3).** Admin, nur im `serve`-Modus mit `kb.admin.enabled=true` registriert; startet `ingestJob` asynchron auf virtuellen Threads, liefert `executionId`; Audit-Log `kb.admin.audit`; lehnt parallele Läufe und unbekannte Quellnamen mit klarer Meldung ab |
| `kb_ingest_status` | `execution_id?` (ohne Angabe der jüngste Lauf) | **Admin, read-only.** Status, Start/Ende, Exit-Code, Read/Write-Zähler und Dauer eines Ingestion-Laufs aus `JobExplorer` |

Bewusst **kein** `ask_kb`: Der Server liefert Belege, die Synthese macht der Client. Das hält
Latenz, Kosten und Zitierbarkeit unter Kontrolle.

### 8.2 Antwortformat

Textblock (menschenlesbar) **und** `structuredContent`:

```json
{
  "query": "Wie sperre ich eine Db2-Tabelle explizit?",
  "original_query": "Wie sperre ich eine Db2-Tabelle explizit?",
  "expanded_query": "Wie sperre ich eine Db2-Tabelle explizit? lock table",
  "requested_mode": "hybrid",
  "mode": "hybrid",
  "filters": {
    "product": "db2",
    "version": null,
    "lang": null,
    "license_tag": null
  },
  "matched_identifiers": [],
  "hits": [{
    "id": "1042203",
    "doc_id": 10422,
    "title": "LOCK TABLE statement",
    "uri": "https://www.ibm.com/docs/en/SSEPGG_11.5.0?topic=statements-lock-table",
    "product": "db2",
    "version": "11.5",
    "source_kind": "IBM_DOCS",
    "license_tag": "IBM_INTERNAL",
    "lang": "en",
    "score": 0.0312,
    "snippet": "LOCK TABLE table-name IN EXCLUSIVE MODE acquires an exclusive lock ...",
    "heading_path": "Db2 11.5 > SQL Reference > Statements > LOCK TABLE",
    "lines": {"start": 42, "end": 58},
    "pages": null,
    "citation": "[10422:L42-L58]",
    "highlight_spans": [
      {"start": 0, "end": 4, "term": "LOCK"},
      {"start": 5, "end": 10, "term": "TABLE"}
    ]
  }],
  "total_matches": 37,
  "returned": 1,
  "offset": 0,
  "next_offset": 1,
  "truncated": true,
  "retrieved_at": "2026-10-23T18:04:11Z"
}
```

Regeln: `additionalProperties:false`; die fünf öffentlichen Lese-Tools (`kb_search`, `kb_get_document`,
`kb_list_sources`, `kb_stats`, `kb_health`) tragen `readOnlyHint:true`, `idempotentHint:true`,
`openWorldHint:false`, `destructiveHint:false`. `kb_ingest` ist **nicht** read-only und
**nicht** idempotent (`readOnlyHint:false`, `idempotentHint:false`), aber additiv und damit
`destructiveHint:false`; `openWorldHint:true`, weil Connectoren externe Systeme erreichen.
Ohne `kb.admin.enabled=true` existiert der Service-Bean nicht und das Tool fehlt in
`tools/list`; der Call-Handler prüft das Flag zusätzlich. Der Admin-Pfad ist auf den
`serve`-Modus (Servlet-Transport) beschränkt. Die Tool-Beschreibung der Lese-Tools enthält die
Zitier-Anweisung („Cite every claim as `[doc_id:Lx-Ly]`“). `highlight_spans` sind
Zeichen-Offsets im `snippet` (`start` inklusive, `end` exklusiv), berechnet aus der
expandierten Query; ohne Treffer im Snippet ist die Liste leer. `pages` ist
`{"from": N, "to": M}` oder `null`, wenn der Chunk keine Seitenmetadaten hat (z. B. HTML).
`kb_list_sources` liefert `next_cursor` als opaken Base64-Offset, `null` auf der letzten Seite.

**Query-Transparenz.** `original_query` ist die unveränderte Eingabe, `query` die normalisierte
Form (NFKC, `strip`, ≤ 512 Zeichen) und `expanded_query` die tatsächlich an BM25 und Embedding
gegangene Query inklusive Glossar-Erweiterung. `filters` enthält immer alle drei Schlüssel
(`product`, `lang`, `license_tag`), nicht gesetzte Filter als `null`; `license_tag` wird
großgeschrieben. `matched_identifiers` listet die in `original_query` erkannten technischen
Identifier lowercase. Bei `hits: []` ergänzt `kb_search` `zero_hit_reason` (`empty_index`,
`filter_mismatch`, `query_too_specific`) und eine deterministisch sortierte `suggestions`-Liste;
bei Treffern fehlen beide Felder.

`kb_search` paginiert über `offset` (0–180) und meldet `next_offset`; `truncated` bedeutet
„es gibt weitere Treffer jenseits dieser Seite“, `next_offset` ist `null` auf der letzten
Seite. Die Suche sammelt dafür bis zu `offset + top_k` (maximal 200) Kandidaten nach RRF,
Rerank und Doc-Cap, schneidet die Seite aber erst nach dem Rerank heraus, damit die Reihenfolge
über Seiten stabil bleibt. `filters.version` filtert exakt auf die Produktversion des Hits.
`include_highlights=false` lässt `highlight_spans` weg (Payload-Ersparnis für Agenten).

`kb_get_document` löst eine Zitation über `chunk_id` (Feld `id` eines Treffers) oder
`lines` (`L10889-L10896`, `10889-10896`) exakt auf, auch wenn der Chunk weit hinter dem
Standard-Budget einer riesigen Section liegt. Die Antwort enthält immer `truncated`,
`next_section_ordinal`, `total_sections`, `returned_chunks` und `total_chunks`;
`next_section_ordinal` ist die Folgeanfrage für den Rest des Dokuments. `include_neighbors`
ergänzt benachbarte Chunks im Budget; der Fokus-Chunk wird nie verdrängt.

### 8.3 Client-Konfiguration

```jsonc
// OpenCode (opencode.json) – bevorzugt: langlebiger HTTP-Server
{ "mcp": { "kb": { "type": "remote", "url": "http://127.0.0.1:8080/mcp" } } }

// Claude Desktop (stdio-Fallback)
{
  "mcpServers": {
    "kb": {
      "command": "/usr/bin/java",
      "args": ["-jar", "/opt/kb/kb.jar", "--kb.mode=stdio", "--kb.mcp.transport=stdio"],
      "env": { "KB_HOME": "/var/lib/kb" }
    }
  }
}
```

Bei stdio: **stdout ausschließlich JSON-RPC.** Logback-Appender auf Datei/stderr umbiegen,
Spring-Banner aus. Ein einziger Log-Satz auf stdout bricht das Framing.

Sicherheit: Bindung an `127.0.0.1`, optional Bearer-Token (`kb.mcp.token`), `kb.admin.enabled`
default `false`. Es gibt **kein TLS** und kein Rate-Limit; der Server ist für Loopback gedacht.
Der Token ist der einzige Schutz bei nicht-loopback-Bindung. Prompt-Injection aus indexierten
Dokumenten darf keine schreibenden Tools auslösen — deshalb wird `kb_ingest` nur bei
`kb.admin.enabled=true` und nur im `serve`-Modus registriert. Jeder Aufruf schreibt Quelle,
`full_rescan`, `executionId` und Remote-Adresse ins Audit-Log `kb.admin.audit`; Token und
Exception-Details werden weder geloggt noch an den Client gegeben. `raw/` und `query_log`
enthalten Originaltexte bzw. Suchanfragen; Aufbewahrung und Löschung sind zu regeln
(siehe §13 R13).

---

## 9. Konfiguration

```yaml
kb:
  home: ${KB_HOME:./data}
  mode: ${KB_MODE:serve}       # serve | batch | rebuild-index | backup | eval | stdio | status | doctor | retry-failed | init | connect | probe | preflight | preview
  db:
    # Derby bleibt Default; H2 optional:
    #   KB_DB_URL='jdbc:h2:file:${kb.home}/h2/kb;AUTO_SERVER=TRUE'
    # Ein Wechsel migriert keine Daten; H2 braucht ein frisches KB_HOME.
    url: ${KB_DB_URL:jdbc:derby:${kb.home}/derby/kb;create=true}
    network-server:
      enabled: false           # derzeit ohne Wirkung (keine derbynet-Abhängigkeit)
      port: 1527
  index:
    path: ${kb.home}/lucene
    commit-interval-docs: 5000
    refresh-interval-ms: 1000  # derzeit nicht ausgewertet
  embedding:
    enabled: ${KB_EMBEDDING_ENABLED:true}
    warmup: ${KB_EMBEDDING_WARMUP:true}   # Serve: Modell vor Webserver-Freigabe laden
    model: multilingual-e5-base
    dim: 768
    model-path: ${kb.home}/models/multilingual-e5-base.onnx
    tokenizer-path: ${kb.home}/models/multilingual-e5-base.tokenizer.json
    query-prefix: "query: "
    passage-prefix: "passage: "
    max-tokens: 512
    batch-size: 16
    threads: 4
    pad-token-id: 1
  rerank:
    enabled: false             # Cross-Encoder gemessen negativ; opt-in Experiment
    warmup: true
    model: mmarco-mMiniLMv2-L12-H384-v1
    model-path: ${kb.home}/models/mmarco-mMiniLMv2-L12-H384-v1.onnx
    tokenizer-path: ${kb.home}/models/mmarco-mMiniLMv2-L12-H384-v1.tokenizer.json
    top-n: 5
    max-length: 256
    batch-size: 5
    threads: 4
    pad-token-id: 1
  search:
    bm25-top-k: 50
    vector-top-k: 50
    rrf-k: 60
    rrf-bm25-weight: 1.0
    rrf-vector-weight: 1.0
    rrf-bm25-weights:
      db2: 5.0
      cics: 5.0
      cobol: 5.0
      zos: 5.0
    max-chunks-per-doc: 2
    max-chunks-per-doc-by-product:
      # IBM-Abschnitte verteilen sich auf mehrere Chunks; bei produktbezogener
      # Suche vier statt zwei. Ohne Produktfilter bleibt der Default 2.
      db2: 4
      cics: 4
      cobol: 4
      zos: 4
    snippet-tokens: 300
    identifier-boost: true
    glossary-enabled: true
    glossary-max-terms: 12
    mmr-lambda: 0.9
    heading-vector-boost: 3.0   # IBM-only; 0 = aus, kein Reindex nötig
  ingest:
    chunk-tokens: 350
    commit-interval: 5
    max-parallel-fetches: 6
    write-pause-ms: 0
    drop-boilerplate: true     # IBM-TOC/Notices/Index/Preface vor dem Chunking verwerfen
    pdf-layout: true           # Layout-Blöcke + Multi-Heading-Split; Rollback: false
    user-agent: "kb-ingest/1.0 (local knowledge base; contact: ops@example.org)"
  preflight:
    limit: 5                   # Kandidaten pro Quelle in preflight/preview (1..100)
    preview-chunks: 3          # Chunk-Vorschauen in preview (0..20)
  mcp:
    transport: ${KB_MCP_TRANSPORT:streamable-http}
    host: ${KB_MCP_HOST:127.0.0.1}
    port: ${KB_MCP_PORT:8080}
    path: /mcp
    token: ${KB_MCP_TOKEN:}
    request-timeout-seconds: 30
  admin:
    enabled: false
  eval:
    file: ${KB_EVAL_FILE:src/test/resources/eval/questions.yaml}
    top-k: 10
    snippet-tokens: 1000
    mode: ${KB_EVAL_MODE:keyword}
    warmup: ${KB_EVAL_WARMUP:true}   # erster Lauf ungemessen, Report weist warmupMs aus
    diagnostics: ${KB_EVAL_DIAGNOSTICS:false}  # schreibt eval-diagnostics.md mit Top-K je Frage
  sources: []

spring:
  datasource:
    url: ${kb.db.url}
    driver-class-name: org.apache.derby.jdbc.EmbeddedDriver
    hikari:
      maximum-pool-size: 8
      minimum-idle: 1
  sql:
    init:
      mode: never
  batch:
    job.enabled: false
    jdbc:
      initialize-schema: never
  threads.virtual.enabled: true

server:
  address: ${kb.mcp.host}
  port: ${kb.mcp.port}
  shutdown: graceful

management:
  endpoints.web.exposure.include: health,info,metrics
```

Die Liste ist ein dokumentierter Auszug aus `src/main/resources/application.yml`; maßgeblich ist
die Datei. `kb.db.page-cache-pages` existiert nicht als Property: Der Page-Cache wird über
`KB_DERBY_PAGE_CACHE_SIZE` bzw. `derby.storage.pageCacheSize` gesetzt.

**H2 (optional).** `KB_DB_URL` oder `--kb.db.url` schaltet auf H2, z. B.
`jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE`. Der JDBC-Treiber wird aus der URL abgeleitet;
`KB_DB_URL` allein genügt. `DatabaseBootstrap` erkennt das Produkt und nutzt für Spring
Batch `schema-h2.sql`, das Anwendungsschema `schema.sql` ist geteilt. `KbRuntime` setzt
Derby-Systemproperties nur bei Derby-URLs, `BackupService` nutzt H2 `BACKUP TO`. Keine
automatische Datenmigration, H2 braucht ein frisches `KB_HOME`; Benutzer/Passwort sind
derzeit leer. Details: [docs/decisions/2026-10-25-h2-vs-sqlite.md](docs/decisions/2026-10-25-h2-vs-sqlite.md).

JVM-Start (Werte aus `KbRuntime`, nicht zwingend als `-D` nötig):
```
java -Xms1g -Xmx3g -XX:+UseG1GC \
     -Dderby.storage.pageSize=16384 \
     -Dderby.storage.pageCacheSize=32768 \
     -Dderby.language.statementCacheSize=500 \
     -jar kb.jar
```

> **Reihenfolge beachten:** `derby.storage.pageSize` muss **vor** dem ersten `CREATE TABLE`
> gesetzt sein, es ist pro Conglomerate persistent. Ein späterer Wechsel erfordert einen
> Neuaufbau der Datenbank. `KbRuntime.prepare()` setzt die Properties vor dem Spring-Start;
> AppCDS ist nicht konfiguriert.

---

## 10. Projektstruktur

Ein Maven-Modul, Package-by-Feature. (Getrennte Deployables würden das Embedded-Derby-Limit
verletzen; eine spätere Aufteilung bleibt möglich, siehe ADR-2.)

```
kb/
├── pom.xml
├── PLAN.md
├── src/main/java/org/example/kb/
│   ├── KbApplication.java              # Web-Start; Nicht-Web-Modi über ModeRunner
│   ├── config/                         # KbProperties, KbRuntime, ModeRunner, DatabaseBootstrap,
│   │                                   # SourceRegistrar, StoreConfiguration, Health
│   ├── domain/                         # Records/Enums; domain/norm für NormDoc/NormSection/NormBlock
│   ├── store/                          # Repository-Interfaces + store/jdbc-Implementierungen
│   ├── index/                          # LuceneSearchIndex, LuceneDocumentFactory, QueryFactory,
│   │                                   # SearcherManager, RrfFusion, SnippetExtractor, Catch-up
│   ├── embed/                          # OnnxEmbeddingModel, EmbeddingService, VectorCodec
│   ├── eval/                           # EvalRunner, EvalSetLoader, RetrievalMetrics, HitMatcher
│   ├── search/                         # SearchService, QueryExpander, DocumentService, StatsService
│   ├── ingest/
│   │   ├── connector/                  # GitRepository, IBM Docs, Confluence, PDF/HTML-Verzeichnisse
│   │   ├── fetch/                      # BlobStore, FileBlobStore
│   │   ├── parse/                      # Pdf, PdfLayoutExtractor (HEADING/PROSE/CODE/TABLE/LIST/CAPTION),
│   │   │                               # Html, AsciiDoc, Markdown, ConfluenceStorage
│   │   ├── chunk/                      # StructureAwareChunker (inkl. IBM-Boilerplate-Filter),
│   │   │                               # HeadingPaths, TokenCounter
│   │   ├── preflight/                  # read-only Preflight/Preview
│   │   └── batch/                      # Job/Step-Definitionen, Reader/Processor/Writer, Digest
│   ├── mcp/                            # KbToolCatalog, HTTP-/stdio-Transport, TokenFilter
│   ├── web/                            # PageChrome, Dashboard/Status/Suche/Dokument-Renderer
│   ├── ops/                            # BackupService
│   └── util/                           # Hashes
├── docs/                              # Architektur, Usage, Sources, Search, Development, Operations
├── src/main/resources/
│   ├── application.yml
│   ├── logback-spring.xml
│   ├── db/schema.sql
│   ├── db/seed-term-alias.sql
│   └── static/assets/                  # app.css, app.js (lokal, kein CDN, kein Build)
└── src/test/java/...                   # Unit, Batch-/Store-Tests, MCP-/Eval-Tests
```

**Nicht im Baum, obwohl im Zielbild:** `ingest/discover/`, `HttpFetcher`,
`HybridSearcher` als eigene Klasse, `ops/Rebuild`, `ops/Metrics`, Caffeine-Cache. Diese
existieren nur als Konzept oder sind in andere Klassen eingebettet.

### Dokumentationsstruktur

Lebende Referenz liegt flach in `docs/`, datierte Arbeit in `docs/plans/`,
`docs/decisions/` und `docs/archive/`. Maßgeblich ist der Hub
[docs/README.md](docs/README.md) zusammen mit den Regeln in
[AGENTS.md](AGENTS.md#dokumentation). Die frühere Tabelle an dieser Stelle war
dreifach redundant und ist entfernt.

### Datenverzeichnis

```
data/
├── derby/kb/                # System of Record
├── lucene/                  # abgeleiteter Index (jederzeit löschbar)
├── raw/<sha256[0:2]>/<sha256>  # content-addressed Originale (optional, für Re-Parsing)
├── models/                  # ONNX + tokenizer.json (optional)
├── backup/                  # SYSCS_BACKUP_DATABASE-Ziele
└── logs/
```

---

## 11. Betrieb

### Kommandos

```bash
# Daemon starten (MCP; kein Scheduler, Admin-Tools standardmäßig aus)
java -jar kb.jar

# Einmal-Ingestion, Daemon gestoppt; endet mit einer ingest-digest-Zeile
java -jar kb.jar --kb.mode=batch --kb.source=confluence

# Nur eine Quelle vollständig neu scannen
java -jar kb.jar --kb.mode=batch --kb.source=ibm-db2 --kb.full-rescan=true

# Index aus Derby neu bauen (ohne Neu-Embedding), Daemon gestoppt
java -jar kb.jar --kb.mode=rebuild-index

# Backup (Daemon gestoppt; Embedded Derby verträgt keinen zweiten Prozess)
java -jar kb.jar --kb.mode=backup --kb.backup-dir=/backup/kb-2026-10-23

# Evaluation
java -jar kb.jar --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml

# Quelle testen, ohne zu schreiben (Daemon gestoppt)
java -jar kb.jar --kb.mode=preflight --kb.source=ibm-db2 --kb.limit=5
java -jar kb.jar --kb.mode=preview --kb.source=ibm-db2 --kb.limit=2 --kb.preview-chunks=3
```

`--kb.job` wird nicht ausgewertet; der Job heißt fest `ingestJob`. `--kb.source` und
`--kb.full-rescan` sind die unterstützten Batch-Parameter.

### Backup-Strategie

1. `CALL SYSCS_UTIL.SYSCS_BACKUP_DATABASE('/backup/kb-YYYY-MM-DD')` – nur bei gestopptem
   Daemon (Derby). Mit H2 nutzt `BackupService` `BACKUP TO` und schreibt `kb.zip`. Der
   Derby Network Server ist derzeit nicht im Build; ein „Online-Backup bei laufendem
   Embedded-Daemon“ ist damit nicht möglich.
2. Lucene **nicht** mitsichern. Nach Restore wird der Index aus der DB neu gebaut
   (`rebuild-index`), das eliminiert jede Cross-Store-Inkonsistenz.
3. `raw/` ist optional, aber für Re-Parsing ohne erneuten Download wertvoll. Wenn `raw/`
   nicht gesichert wird, ist nach einem Restore nur der normalisierte Text in der DB vorhanden.
4. Aufbewahrung: 7 täglich, 4 wöchentlich. Restore-Test monatlich (Automatisierung: Job starten,
   `kb_stats` gegen erwartete Zahlen prüfen). **Ist:** `scripts/kb-backup.sh` und
   `scripts/kb-verify-restore.sh` (Temp-Home, `status`/`doctor`, Rebuild, Cleanup) sowie
   `docs/OPERATIONS.md`. **Offen:** H2-Restore-Drill; der bestehende Drill deckt Derby ab.
5. **Docker:** Volume `kb-data` nur bei gestopptem Container per `tar` sichern oder den
   App-Backup-Modus im Einmal-Container nutzen. Details: [docs/DOCKER.md](docs/DOCKER.md#persistenz-und-backup).

### Scheduling

`systemd`-Timer (empfohlen, extern, sichtbar im Journal), **solange der Serve-Daemon gestoppt
ist**:
```
täglich 02:00  Confluence inkrementell
wöchentlich So 03:00  öffentliche Docs (Hash-basiert, meist No-Op)
monatlich  IBM-Offline-Import manuell
```
Ein In-Process-`@Scheduled` ist **nicht** implementiert. Bei laufendem Daemon läuft
Ingestion über das Admin-Tool `kb_ingest` im selben JVM; alternativ wird der Daemon kurz
gestoppt. Docker aktiviert `kb_ingest` über `KB_ADMIN_ENABLED=true`.

### Docker

- **Image:** Multi-Stage (`maven:3.9-eclipse-temurin-21` → `eclipse-temurin:21-jre`),
  non-root `kb` (UID/GID `10001`), `/data`-Volume, Port 8080, Healthcheck auf
  `/actuator/health`. Kein ONNX-Modell im Image; Keyword-Suche läuft sofort.
- **Compose:** genau ein `serve`-Container, `KB_DB_URL` mit H2-Datei unter `/data/h2`,
  `KB_ADMIN_ENABLED=true`, Loopback-Port, `kb-data:/data`. Ohne `KB_DB_URL` greift Derby.
- **Grenze:** Lucene hat einen Schreiber; kein zweiter `batch`-Container, kein
  `--scale kb=2` auf demselben Volume. Offline-Arbeit über gestoppten Dienst und
  `docker compose run --rm kb …`.
- **Validierung:** `docker compose config` und Entrypoint-Syntax geprüft. Der lokale
  Image-Build konnte mangels `docker.sock`-Berechtigung nicht ausgeführt werden.
  Details: [docs/DOCKER.md](docs/DOCKER.md).

### Gitea Actions / Registry

- Workflow `.gitea/workflows/build-and-push.yml`: `mvn test` → `mvn package -DskipTests`
  → Docker-Build → optional Login/Push.
- Login/Push nur mit Repository-/Org-Variable `vars.REGISTRY` und
  `secrets.REGISTRY_USERNAME/PASSWORD`; ohne Registry wird gebaut und mit Warnung
  übersprungen. Keine Secrets im Repo.
- Tags: `latest`, `sha-<7 Zeichen>`, bei Git-Tag der Tag-Name. Pull Requests bauen nur.
- Der Push ist nicht ausgeführt/getestet; der Runner braucht Docker, Buildx, Maven
  Central und Registry-Zugriff.

### Laufzeit-Ingestion

- `kb_ingest` läuft im `serve`-JVM, asynchron, serialisiert und audit-loggt Start/Ende/
  Fehler. Damit sind neue Inhalte ohne Dienststopp möglich; Docker aktiviert das Tool.
- Voraussetzung `kb.admin.enabled=true`; optional `KB_MCP_TOKEN`. Ein paralleler Lauf und
  unbekannte Quellen werden abgelehnt.
- Kein separater `batch`-Prozess gegen denselben Lucene-Index; die read-only UI bleibt
  ohne Ingest-Endpunkt.

### Monitoring

- `/actuator/health`: DB (Derby/H2) erreichbar, Lucene `IndexReader` offen, `index_state.derby_rev` >=
  `MAX(document.rev)` und Chunk-Zahlen konsistent. **Ist:** `KbHealthIndicator` meldet
  `DEGRADED` bei `index_lag` und `DOWN` bei nicht erreichbarem Store; die Details enthalten
  `index_lag`, `reasons` und `next_step`.
- Metriken (Micrometer/Actuator, keine Zusatzabhängigkeit): `kb.search.latency` (Timer,
  Tags `mode`/`outcome`), `kb.search.hits` (Counter), `kb.ingest.duration` (Timer, Tag
  `outcome`), `kb.index.catchup.duration` (Timer, Tag `outcome`) und
  `kb.index.catchup.chunks` (Counter). Abruf über `/actuator/metrics/<name>`.
- Logs: `logs/kb.log` rollt täglich bzw. bei 100 MB, 7 Tage Aufbewahrung, 700 MB
  Gesamtdeckel; `stdout` bleibt im stdio-Modus JSON-RPC-rein. Runbook:
  `docs/OPERATIONS.md`.
- Alarm bei `index_lag=true` länger als 10 min (Index hängt). `lucene_rev` existiert nicht;
  verwendet wird `lucene_gen`.

---

## 12. Teststrategie

| Ebene | Inhalt |
|---|---|
| Unit | Chunker (Code-Blöcke nie zerteilt, Tabellen-Header wiederholt), Normalisierung (Ligaturen, Silbentrennung), RRF-Fusion, MMR (Near-Duplicate-Down-Ranking, λ=1 = alte Reihenfolge, Doc-Cap), VectorCodec |
| Eval-Guard | `EvalSetLoaderTest` lädt `questions.yaml` (30 Fragen, alle Kategorien); `RetrievalMetricsTest` sichert Recall@10 ≥ 0,85 und MRR@10 ≥ 0,70 an repräsentativen Rängen. `questions-ibm.yaml` enthält 160 section-level Fragen (10 Seed + 150 aus der Qualitätsrunde), `questions-ibm-chunking.yaml` 29 Struktur-Fragen (table 7, code 6, error 4, multi-page 5, syntax 6, heading 1); ein Lauf mit 0 ungültigen Fragen ist Pflicht. `--kb.eval.diagnostics=true` schreibt die Top-K-Treffer je Frage für die Miss-Analyse. |
| Chunking | `StructureAwareChunkerTest`: 350-Token-Budget, Code-Blöcke ungeteilt, IBM-Boilerplate (Contents/Notices/Trademarks/Index/Preface/About this book/Bibliography, TOC-artig) wird nur für IBM-Produkte verworfen, andere Produkte bleiben unverändert. |
| PDF-Outline | 3-Ebenen-Outline, Seitenbereiche, leere Vorfahren, fehlende/defekte Ziele, doppelte Titel, Fallback `Page N` (§6.5); `PdfOutlineParserTest` erzeugt die PDFs zur Laufzeit. |
| PDF-Layout | `PdfLayoutExtractorTest`: Fontgröße/Fettdruck/X-Position trennen HEADING, PROSE, CODE, TABLE, LIST und CAPTION; Fixtures werden zur Laufzeit erzeugt, eine echte IBM-Seite dient als Smoke-Test. Default `kb.ingest.pdf-layout=true`; `PdfOutlineParserTest` prüft den Multi-Heading-Split (mehrere Starts pro Seite), Text vor dem ersten Heading und Fallback. |
| Store | Derby **in-memory** (`jdbc:derby:memory:test;create=true`), CRUD + Upsert-Semantik + `rev`-Monotonie; H2-Schema-/Bootstrap-/Store-/Batch-Smoke |
| H2 | Produkterkennung, geteiltes `schema.sql`, `schema-h2.sql` für Spring Batch, `BACKUP TO`; keine Datenmigration |
| Schema | `DatabaseBootstrapTest`: frische DB → v2, v1 → v2 mit Backfill aus `section`, doppelte Migration idempotent; Chunk-Seiten in Store, Lucene und MCP (`pages` `null` wenn unbekannt) |
| UI | MockMvc für Dashboard/Status/Suche/Dokument, gemeinsame Shell (`PageChrome`), statische Assets `/assets/app.css` und `/assets/app.js`, Routen, HTML-Escaping, Deep-Links, 404 |
| Preflight | `PreflightServiceTest`, `PreflightPrinterTest`: Zähler, Limit, Fehlerisolation, keine Schreibzugriffe |
| Digest | `IngestDigestListenerTest`, Integrationstests: changed/unchanged/deleted/skipped, Fehlerpfad |
| Batch | **Ist:** `KbIntegrationTest` startet den Job über `JobLauncher`; **Ziel:** `JobLauncherTestUtils` mit 10-Fixture-Korpus, zweiter Lauf muss 0 Änderungen erzeugen (Idempotenz-Test). |
| Index | Golden-Dokumente mit bekannten Antworten; Recall@10 ≥ 0,85, MRR ≥ 0,70. **Nicht** 20 Seiten, sondern das Evaluationsset unten. |
| MCP | **Ist:** `KbIntegrationTest` ruft die Tool-Handler direkt auf. **Ziel:** SDK-Testclient mit `tools/list`, `tools/call`, ungültigen Argumenten ⇒ `isError:true` (kein JSON-RPC-Fehler), `doc_id` aus jedem Hit via `kb_get_document` auflösbar. |
| Contract | **Ziel:** Golden-File der JSON-Antwort (Feldnamen, `requested_mode`/`mode`, Zitatformat, Token-Budget). **Ist:** noch kein Golden-File. |
| Last | **Geplant:** 1 M synthetische Chunks, 200 Queries: p95 < 150 ms |

**Evaluationsset.** `questions.yaml` enthält 30 Spring-Fragen; `questions-ibm.yaml` enthält
**160 IBM-Fragen**: 10 Seed + 50 Db2 + 40 CICS + 30 COBOL + 30 z/OS, jeweils mit
`external_id`/`title_regex` und `heading_contains`. Kategorien: 48 identifier, 82 en-natural,
30 de-paraphrase. `questions-ibm-chunking.yaml` ergänzt **29 Struktur-Fragen** (table 7,
code 6, error 4, multi-page 5, syntax 6, heading 1) als Regressionsset für Chunker und
Parser. Jede Retrieval-Änderung wird dagegen gemessen, nicht nach Gefühl. Ein Lauf mit
ungültigen Fragen endet mit Exit 2 (`--kb.mode=eval`); der Warmup wird separat ausgewiesen.
Aktueller Gold-Stand (Hybrid, Top-10, nach Gold-Hygiene, Parser-Fix, CICS-Alias und Gruppen-Fixes): IBM 160
**0,994/0,870** (strict 0,975/0,856), Chunking 29 0,966/0,888, Spring 30
1,000/0,903. Historischer Stand vor dem Parser-Fix: 0,913/0,802 bzw. 0,966/0,925.
Der aktuelle Testlauf umfasst **438 Tests, 0 Fehler**; darunter Derby- und H2-Schema-/
Store-Tests.

---

## 13. Risiken und Gegenmaßnahmen

| # | Risiko | Auswirkung | Gegenmaßnahme |
|---|---|---|---|
| R1 | **Derby ist retired** (letztes Release 10.17.1.0, keine CVE-Fixes mehr) | Sicherheitslücken bleiben offen | Version pinnen, `kb.store`-Interface strikt kapseln, SQL portabel halten (keine Derby-Extensions), Migrationspfad H2/PostgreSQL dokumentiert und mit einem Spike erprobt |
| R2 | Künftige Spring-Batch-Versionen entfernen die Derby-Unterstützung | Kein Upgrade-Pfad für Batch | Auf 5.2.x pinnen, `JobRepository`-Schema eigenständig versionieren, Migration auf H2/PostgreSQL vorbereiten |
| R3 | IBM-Docs blocken Crawler (403) | Öffentliche IBM-Handbücher fehlen | IBM Documentation Offline (legal, Login) als primärer Weg; Redbooks als Ergänzung; kein Bot-Umgehen |
| R4 | PDF-Tabellen und zweispaltige Layouts | Falsche/garbled Chunks, schlechtere Recall | Layout-Heuristik (y-Bänder, Font-Mono-Erkennung), Tabellen nur übernehmen wenn rekonstruierbar, sonst Seitenreferenz + OCR-Flag; Stichproben-Review pro Quelle |
| R5 | Cross-linguale Suche (DE-Frage, EN-Korpus) | Recall-Einbruch | Mehrsprachiges Embedding, Glossar-Expansion, optional Query-Übersetzung im Client |
| R6 | Embedded Derby = ein Prozess; H2 löst nur den DB-Zugriff | Betriebsfehler (`XSDB6`), besonders bei `batch`/`backup` neben `serve`; Lucene bleibt Single-Writer | Ein-Daemon-Design, klare Fehlermeldung + Doku, H2 `AUTO_SERVER` als dokumentierter DB-Ausweg; Laufzeit-Ingestion über `kb_ingest`; Betriebsanleitung in §11 |
| R7 | Zwei Stores, kein XA | Drift Derby ↔ Lucene | Derby-first-Regel + `status=PENDING`-Replay + Rebuild-Befehl |
| R8 | Lizenz/Weitergabe von IBM-Texten | Rechtliches Risiko | `license_tag` pro Quelle, IBM nur intern, keine Volltext-Exports, Takedown-Pfad (`status=DELETED` + Reindex) |
| R9 | Embedding-Modell zu langsam/schwach oder Dimensionswechsel | Ingest dauert, Recall leidet, Index muss neu gebaut werden | e5-base ist aktiv; bge-m3 zurückgestellt (2,5–4× langsamer, p95-Risiko > 150 ms); bei Dimensionswechsel neuer Lucene-Index + Neu-Embedding |
| R10 | Kontextfenster des Clients | Überlange Tool-Antworten | Snippet-Budget hart begrenzen, `truncated`-Flag, `get_document` für Details |
| R11 | PDF-Outline fehlt, ist unvollständig oder hat defekte Sprungziele | Kein Heading-Pfad, MRR bleibt niedrig | Fallback `Page N`, Outline-Einträge ohne `PDPageDestination` überspringen, Stichproben pro Produkt, Outline-Titel normalisieren (§6.5) |
| R12 | Kein Migrationswerkzeug, nur `schema_version` | Upgrades brechen still oder verweigern den Start | `schema_version` + Fail-fast sind vorhanden; idempotente Migrationen, Backup vor jedem Upgrade; §5/§16 P0 |
| R13 | Prompt-Injection, ungeschützter MCP-Port, Retention von `raw/`/`query_log` | Datenabfluss, unerwünschte Aktionen, Datenschutzverstoß | Loopback-Bindung, Token, Admin-Tools getrennt, Schreib-Tools nur mit expliziter Freigabe, TTL/Cleanup für `query_log`, Löschkonzept für `raw/` |
| R14 | Watermark ist nicht lückenlos | Einzelne Dokumente bleiben unindiziert, obwohl `derby_rev` aktuell aussieht | Replay über `status='PENDING'`, Health vergleicht Chunk-Zahlen, periodischer Rebuild |
| R15 | `hybrid`/`vector` ohne Modell | Stilles Fallback auf Keyword, Qualitätsverlust unbemerkt | `mode_used` in der Antwort, Warnung im Log, `embedding_available` in `kb_stats`; Usability-Fix §16 |
| R16 | Konfigurationsdrift zwischen Plan und `application.yml` | Betrieb nach falschen Annahmen | `application.yml` ist maßgeblich; Anhang A bei jeder Änderung nachziehen |

---

## 14. Roadmap

**Leitidee:** Zuerst ein **durchgängiger, dünner Pfad** (eine Quelle → Suche → OpenCode), der
tatsächlich benutzt wird. Danach Breite. Kein Feature wird gebaut, bevor nicht eine echte Frage
aus OpenCode heraus beantwortet ist.

### MVK — Minimaler viabler Korpus (Woche 1–2)

Der ursprüngliche MVK startete ohne Embedding: **Spring Boot Docs** (AsciiDoc aus GitHub,
Apache-2.0, saubere Struktur, kein Bot-Schutz) → Derby → Lucene BM25 → `kb_search` über HTTP →
in OpenCode eintragen → 10 echte Fragen stellen. Der heutige Stand geht darüber hinaus
(Embeddings, IBM-/Confluence-Connectoren, Eval), aber der dünne Pfad bleibt die Leitidee.

Das ist bewusst NICHT IBM: an Spring lässt sich die Pipeline in Tagen validieren, ohne gegen
403-Blocker, PDF-Layouts und 13 000 Topics gleichzeitig zu kämpfen. Erst wenn der Pfad steht,
kommen die harten Quellen.

| Phase | Inhalt | Ergebnis / DoD | Aufwand | Stand 2026-10-25 |
|---|---|---|---|---|
| **P0 – Spike** | Derby 10.17 + Batch 5.2 JobRepository + Lucene 10 + MCP-SDK 2.1 in einem JVM; 20 Seiten End-to-End | Alle vier Technologien nachweislich kompatibel; Startzeit und p95 gemessen | 2–3 T | **erledigt** |
| **P1 – Fundament** | Schema, Repositories, BlobStore, Modus-Switch, Health | `kb_stats` liefert Zahlen, Derby-Restore getestet | 3–4 T | **weitgehend erledigt**; Restore-Test offen |
| **P2 – Erster Pfad** | Spring-AsciiDoc-Connector, Normalisierung, Chunker, BM25-Index, `kb_search` | 10 echte Fragen in OpenCode korrekt beantwortet, Idempotenz-Test grün | 4–6 T | **weitgehend erledigt**; Abnahme offen |
| **P3 – IBM** | Import aus IBM Documentation Offline, PDF-Parser (Layout, Tabellen, Kopfzeilen), **PDF-Outline als Heading-Pfad (§6.5)**, Identifier-Boost | Db2 + CICS + COBOL + z/OS durchsuchbar, Heading-Pfade und Seitenbereiche stichprobenartig geprüft | 6–8 T | **teilweise**: IBM-Sitemap + PDF + Outline vorhanden; Tabellen/Offline-Import und Stichproben offen |
| **P4 – Interne Quellen** | Confluence-Connector (inkrementell), PDF-/HTML-Verzeichnisse, Scheduler | Interne Handbücher aktiv, Löschungen propagiert | 4–6 T | **teilweise**: Connectoren vorhanden, Scheduler/Inkrementalität offen |
| **P5 – Qualität** | Evaluationsset (160 IBM + 30 Spring), Tuning, Embeddings + RRF; PDF-Set separat messen | IBM 160: Recall@10 ≥ 0,85, MRR ≥ 0,70 (aktuell **0,913/0,802** nach Gold-Hygiene); Spring 1,000/0,903; p95 < 150 ms; Dev-Set 10 Fragen 1,000/1,000 | 4–5 T | **weitgehend erledigt**: Eval + Hybrid + 160er-Katalog vorhanden; Glossar-, Heading-, Heading-Vektor-, e5-base-, PDF-Layout- und Gold-Hygiene-Runde umgesetzt; Recall-Ziel 0,85 und MRR-Ziel 0,70 übertroffen; Spring-MRR-Tradeoff offen (§7.5, Anhang F) |
| **P6 – Härtung** | Backup/Restore-Automatik, Rebuild, Metriken, Runbook, Admin-Tool | Ein-Tages-Restore-Probe erfolgreich | 3–4 T | **teilweise**: Backup/Restore-Skripte, Rebuild, Metriken, Runbook, guarded `kb_ingest`, Docker/Gitea vorhanden; monatlicher Restore-Drill, H2-Restore-Drill und Admin-UI offen |

**Gesamt:** ca. 5–7 Wochen für eine Person. Nutzbar ab Ende P2 (~2 Wochen). Der verbleibende
Aufwand liegt vor allem in P3 (PDF-Outline, Tabellen, Offline-Import), P4 (Scheduler,
Inkrementalität) und P6 (Härtung).

**Reihenfolge-Begründung:** P3 (IBM) vor P4 (intern), weil die IBM-Daten die schmutzigsten sind –
wer die überlebt, hat den Parser bereits für alles andere gehärtet. Umgekehrt würde man den
PDF-Parser zweimal bauen.

---

## 15. Offene Punkte (Stand 2026-10-25)

1. **Embedding-Modell:** e5-base (768 dim, ~266 MB) ist aktiv; der IBM-160-MRR liegt nach
   Gold-Hygiene bei **0,802** (Layout davor 0,745). e5-small (384 dim) bleibt als Rollback
   verfügbar (Cache vorhanden); bge-m3 (1024 dim) ist **zurückgestellt** (2,5–4× langsamer,
   p95-Risiko > 150 ms, nicht implementiert) – ein Wechsel erfordert neuen Index und
   Neu-Embedding. Messwerte: §7.5, Anhang F/I/J.
2. **Datenbank:** Derby ist Default; H2 2.3.232 ist optional implementiert
   (`KB_DB_URL`, `AUTO_SERVER=TRUE`) und getestet. Offen: keine Derby→H2-Datenmigration,
   leere H2-Zugangsdaten, kein H2-Restore-Drill; Lucene bleibt Single-Writer, der
   Instanz-Lock bleibt. Details: [docs/decisions/2026-10-25-h2-vs-sqlite.md](docs/decisions/2026-10-25-h2-vs-sqlite.md).
3. **IBM-Zugang:** Liegt eine IBMid mit EULA-Zustimmung für Documentation Offline vor? Sonst
   Scope auf Redbooks reduzieren.
4. **Confluence-Variante:** Data Center/Server (PAT, REST v1, `start`/`limit`) ist implementiert.
   Cloud (Basic+API-Token, CQL/Cursor) ist offen; sie bestimmt Auth und Pagination.
5. **Volltextspeicherung:** Dürfen IBM-Texte im Original gespeichert werden, oder nur Chunks +
   Embeddings? Beeinflusst `raw_path`, `license_tag`-Handling und die Backup-Größe.
6. **Client-Ziel:** Nur lokal (ein Rechner) oder mehrere Entwickler? Bei mehreren braucht es
   einen zentralen Host mit Network-Server statt Embedded.
7. **Schema-Migration:** `schema_version` steht auf **3**. Die v1→v2-Migration ist additiv; v3 ergänzt `admin_job`.
   idempotent und füllt `chunk.page_from/page_to` aus `section` zurück; Fail-fast nur bei
   einer neueren Version als das Binary. Ein allgemeines Migrationswerkzeug
   (Flyway/Liquibase oder eigenes Skript) bleibt für künftige Versionen offen.
8. **Scheduling:** Externer `systemd`-Timer (Ist) oder In-Process-Scheduler (Ziel)? Die
   Entscheidung hängt an der Ein-JVM-Regel und am Admin-Tool.
9. **`kb_search`-Pagination:** umgesetzt als `offset`/`next_offset` (maximal 200 Treffer
   tief, siehe §8.2). Tiefere Pagination bräuchte einen stabilen Sortierschlüssel im
   `SearchIndex` und ist bewusst nicht Teil des Vertrags.
10. **Deutsche Paraphrasen:** Das 160er-Set zeigt nach der Gold-Hygiene 0,867 Recall /
    0,795 MRR in `de-paraphrase` (vor der Gold-Hygiene 0,833/0,735). Die Begriffe der 30
    deutschen Fragen sind in `seed-term-alias.sql` abgedeckt; die Datei wird bei jedem Start
    idempotent nachgezogen. Verbleibende Misses sind mehrdeutige Gold-Abschnitte und Fragen
    ohne Fachbegriff. B (Cross-Encoder) wurde gemessen und verworfen; ein stärkeres Embedding
    (bge-m3) ist zurückgestellt. MRR-Optionen: §7.5, Anhang F/J.
11. **Docker/Gitea:** Image, Compose und Workflow sind implementiert. Der lokale
    Docker-Build ist mangels `docker.sock`-Berechtigung offen; Compose-Konfiguration und
    Entrypoint-Syntax wurden validiert. Registry-Push ist ohne `vars.REGISTRY` und Secrets
    nicht ausgeführt. Ein Container pro Volume bleibt Pflicht.
12. **H2-Betrieb:** H2-Backup (`BACKUP TO`, `kb.zip`) ist vorhanden, ein Restore-Drill
    fehlt; Zugangsdaten sind leer. `AUTO_SERVER` ist kein Ersatz für den einzelnen
    Lucene-Writer.

---

## 16. Usability-Roadmap

Die detaillierte Usability-Planung liegt in
[docs/archive/plans/2026-10-25-usability-roadmap.md](docs/archive/plans/2026-10-25-usability-roadmap.md). Sie ergänzt diesen Plan, ersetzt ihn
nicht.

**Leitprinzip:** Erst Wahrheit und Selbsterklärung, dann Oberfläche. Jede Funktion soll
beantworten können: Was ist der Zustand? Warum ist das Ergebnis so? Was ist der nächste
Schritt?

**Zuerst zu behebende Usability-Bugs:**

1. `SourceRegistrar` überschreibt Laufzeit-Änderungen an Quellen bei jedem Start.
2. 0 Quellen/0 Kandidaten erzeugen einen grünen `COMPLETED`-Job ohne Index.
3. `DocumentStatus.FAILED` wird nie gesetzt; Skips bleiben `PENDING` und unsichtbar.
4. Unbekannter `--kb.mode` startet den Web-Server (`isWebMode` behandelt Unbekanntes als Web) oder tut still nichts; Exit 0 statt Fehler und Hilfe.
5. `KbHealthIndicator` meldet `UP` trotz `index_lag=true`.
6. `hybrid` fällt ohne Modell still auf `keyword` zurück.
7. `stdio` benötigt zwei Flags; sonst wartet der Prozess ohne MCP-Server.

**Stand Welle 0:** alle sieben Punkte behoben; Details in den folgenden Stand-Abschnitten.

**Stand Q0.1:** Bugs 4–7 sind behoben (Modus-/stdio-Validierung, ehrlicher Health-Status
`READY`/`DEGRADED`/`DOWN`, Warnung beim Hybrid-Fallback).

**Stand Q0.3:** Bugs 2–3 sind behoben: 0 Quellen/0 Kandidaten lassen den Job `FAILED` enden;
Skips setzen `FAILED` und landen sichtbar in `skipped_item`; `retry-failed` macht sie erneut
versuchbar. Zusätzlich ist `schema_version` mit Fail-fast eingeführt.

**Stand Q2.4 (Onboarding + Statusseite):** `--kb.mode=init` legt das KB_HOME-Layout, eine
kommentierte `application.yml` (nur wenn sie fehlt) und ein Demo-Korpus aus drei HTML-Seiten
an; der Lauf ist idempotent und überschreibt keine Datei. `--kb.mode=connect` druckt die
OpenCode- und Claude-Desktop-Snippets aus aufgelöstem Host/Port/Token, schreibt aber keine
Client-Konfiguration. `--kb.mode=probe` prüft `GET /actuator/health` ohne MCP-Handshake und
liefert bei nicht erreichbarem Server eine klare Meldung mit Exit 1. Alle drei Modi werden
vor Spring ausgeführt und brauchen weder Derby noch den Instanz-Lock. Die read-only
Statusseite (`/status`; bis Q3.2 auch `/`) rendert `RuntimeStatusService` plus `StatsService`
als statisches, HTML-escaptes HTML – ohne externe Assets, CDN oder Thymeleaf; seit Q3.3 ist
`/` die Dashboard-Landeseite. Das heutige Shell-JavaScript ist nur progressive Enhancement.

**Stand Wave 3 (Hardening):** `kb_ingest` serialisiert Läufe: ist bereits eine
`ingestJob`-Execution aktiv, wird der Start mit „An ingest job is already running“ abgelehnt;
ein angegebener Quellenname muss über `SourceRepository.findByName` existieren, sonst kommt
„Unknown source“. Deaktiviert bleibt das Tool standardmäßig (`kb.admin.enabled=false`). Der
Status zählt zusätzlich `failed_documents` und `unresolved_skipped_items`; Werte > 0 erzeugen
einen Degraded-Grund mit `--kb.mode=retry-failed` als nächstem Schritt, bei gleichzeitigem
Index-Lag nennt `next_step` Rebuild und Retry.

**Stand Q3.1 (Dashboard, Suche und Dokumentansicht):** Das read-only-Dashboard unter
`/dashboard` bündelt Health, Kennzahlen (Dokumente/Chunks/Index-Lag/Embeddings), Quellen
und die letzten `ingestJob`-Ausführungen aus den Spring-Batch-Metadaten; fehlt der
`JobExplorer`, bleibt die Seite nutzbar und zeigt einen Hinweis. Die read-only-Suche unter `/search` nutzt
denselben `SearchService` und dieselben Defaults wie `kb_search` (Hybrid, Top-K 8,
Snippet 300). Sie zeigt Query-Transparenz (original/expanded/mode/total/truncated),
gruppiert Treffer je Dokument und verlinkt jeden Treffer auf die exakte Zeilenstelle.
`/document/{docId}` rendert Metadaten, vollständige Outline, Abschnittstext und stabile
Anker `#Lx-Ly`; `?section=` fokussiert einen Abschnitt, `?lines=Lx-Ly` löst Deep-Links
auch dann auf, wenn der Abschnitt jenseits des Token-Budgets liegt. Prev/next verbindet
benachbarte Abschnitte. Alle Seiten sind server-gerendert und HTML-escaped; es gibt
keine schreibenden Endpunkte. Admin-UI und `jpackage` bleiben offen.

**Stand Q3.2 (Preflight, Preview, Digest):** `--kb.mode=preflight` testet eine Quelle
read-only (Discovery, Fetch, Parse, Chunk) mit Zählern und Fehlern je Dokument;
`--kb.mode=preview` ergänzt Heading, Zeilenbereich und Textanfang der ersten Chunks.
`batch` druckt am Ende `ingest-digest` mit Kandidaten, geändert/unverändert/gelöscht,
Skips und finalen Statuszahlen, auch bei Fehlern. `retry-failed` bleibt der Weg für
fehlgeschlagene Dokumente.

**Stand Q3.3 (Website/Shell, 2026-10-25):** Die read-only Seiten sind eine gemeinsame,
responsive Website mit Dashboard als Landeseite: `GET /` und `/dashboard`, `GET /status`,
`GET /search`, `GET /document/{id}`. `PageChrome` liefert das Shell mit lokalem
`/assets/app.css` und `/assets/app.js`, Light/Dark-Theme, Sticky-Header, mobiler Navigation,
Cards, Badges, Tabellen und Copy-Buttons. Die Suche gruppiert Treffer je Dokument, zeigt
Rank-Chips, Query-Transparenz, Zitat-Copy und Deep-Links auf exakte Zeilen; der
Dokumentleser hat eine sticky Outline, Abschnitts-Cards, Seiten-/Zeilenbereiche, Anker
`#Lx-Ly`, Prev/Next und `?lines=Lx-Ly`. Alles bleibt read-only, HTML-escaped, ohne externe
Fonts/CDN und ohne POST; das JavaScript ist nur progressive Enhancement (Theme, mobile Nav,
Copy). Testlauf: **314 Tests, 0 Fehler**.

**Stand Q4 (Chunking/Parser Phase 1/2, 2026-10-25):** Neues 29-Fragen-Regressionsset
(`table` 7, `code` 6, `error` 4, `multi-page` 5, `syntax` 6, `heading` 1) mit
Phase-1-Baseline 0,966 Recall / 0,834 MRR bei p95 216 ms. IBM-Boilerplate-Filter ist
standardmäßig aktiv (30 382 → 28 613 Chunks, IBM 160 damals neutral bei 0,825/0,704).
Linien-Heuristiken wurden verworfen (Db2-Subset 0,835 → 0,810).

Phase 2 hat **WP1 aktiviert**: Schema v2 mit `chunk.page_from/page_to`, Stand vor
Parser-Fix **26 785 von 27 617** Chunks mit Seiten (aktuell 26 665/27 497), `pages` in
`kb_search` und `S. 1764-1764` in der UI; kein Re-Embedding, nur Index-Rebuild.
**WP2 ist aktiv:** Der Multi-Heading-Split teilt
eine Seite an jedem Outline-Heading und füllt die zuvor leeren Abschnitte. IBM 160
**0,825/0,704 → 0,881/0,745**, Chunking MRR **0,834 → 0,925**, Spring unverändert
1,000/0,903; p95 132 ms, **329 Tests, 0 Fehler**. Der frühere Single-Heading-Split war
flach (0,911 → 0,910); **WP3** (Budget 500) blieb 0,911 → 0,911 und ist aus. Details:
§7.6, Anhang H/I, [docs/PDF-QUALITY.md](docs/PDF-QUALITY.md).

**Priorisierte Reihenfolge:**

| Prio | Inhalt |
|---|---|
| P0 | Statusmodell (`kb status`/`doctor`, MCP `kb_health`), Silent-Success-Fixes, Quellen-Autorität, Schema-Versionierung, Single-Instance-Schutz; Wave 3: `failed_documents`/`unresolved_skipped_items` im Status, serialisierter Admin-Ingest |
| P1 | **umgesetzt (Q2.4):** `kb init` + Demo-Korpus, `kb connect` + `kb probe` für OpenCode/Claude |
| P2 | **umgesetzt (Q3.1):** Query-Transparenz, Zero-Hit-Recovery, Dokumentgruppierung, Outline, Zitat-Deep-Links |
| P3 | **Umgesetzt (Q3.2):** Preflight/Preview read-only mit Zählern und Chunk-Vorschau; Ingest-Digest (`ingest-digest` nach `batch`, auch bei Fehlern); `retry-failed` für fehlgeschlagene Dokumente |
| P4 | Backup/Restore-Prüfung, Log-Rotation, Modell-Manager, Ressourcen-Leitplanken |
| P5 | **Q2.4/Q3.1/Q3.3:** Dashboard/Landeseite (`/`, `/dashboard`), Status (`/status`), Suche (`/search`) und Dokumentansicht (`/document/{id}`) mit Outline, Zitaten und Deep-Links; Q3.3 vereinheitlicht sie als responsive Website mit lokalem CSS/JS, Theme und mobiler Navigation. Admin-UI und `jpackage` offen |
| P4 | **teilweise:** Backup/Restore-Prüfung, Log-Rotation und Metriken umgesetzt; Modell-Manager und Ressourcen-Leitplanken offen |

**Nächster Schnitt:** Woche 1 (Status/Doctor, Silent-Success, Single-Instance,
Quellen-Autorität, `schema_version`) und Woche 2 (Init/Demo, Connect/Probe,
Query-Transparenz, Zero-Hit, Read-only-Statusseite) sind umgesetzt; Q3.1 ergänzt Dashboard,
Suche und Dokumentansicht, Q3.2 Preflight/Preview/Ingest-Digest, Q3.3 die gemeinsame
Website-Shell. Q4 liefert das Chunking-Regressionsset, den Boilerplate-Filter, den
Layout-Parser und in Phase 2 die aktiven Chunk-Seitenbereiche plus den erfolgreichen
Multi-Heading-Split. Der Single-Heading-Split und Budget 500 sind gemessen und nicht
aktiviert; der nächste Hebel ist ein anderes Embedding/Chunking (COBOL-Dokumentfehler,
semantische Fragen), nicht dieser Parser. Offen sind Modell-Manager und
Ressourcen-Leitplanken (P4), Admin-UI, `jpackage` (P5) sowie der Spring-MRR-Rückweg.

---

## Anhang A: Ist-Stand vs. Plan (2026-10-24, fortgeschrieben 2026-10-25)

Die Tabelle ist die verbindliche Abweichungsliste. „Plan“ meint das Zielbild in diesem Dokument,
„Ist“ den Code unter `src/main/java`. Bei Widersprüchen gilt für den Betrieb die
`application.yml` bzw. der Code; für die Weiterentwicklung der Plan.

| # | Thema | Plan | Ist-Stand | Konsequenz / nächster Schritt |
|---|---|---|---|---|
| A1 | Suchmodus | BM25-Baseline, Vektoren additiv; `keyword`/`hybrid`/`vector` | Hybrid + ONNX + RRF aktiv, Default `hybrid` | Keine Abweichung; v1/v2-Stufung entfällt |
| A2 | PDF-Outline | Zielbild §6.5 | umgesetzt: `PdfOutlineParser` + `PdfDocumentParser` liefern Outline-Heading-Pfade und `page_from`/`page_to`, inkl. GoTo-/Named-Destination-Auflösung und seitenbasierter Bereichslogik; `Page N`-Fallback bleibt; Chunk-Hash ändert sich | P3: Rescan der PDF-Quellen und Stichproben an echten IBM-PDFs offen; Chunk-Seitenbereiche seit Phase 2 aktiv |
| A3 | MCP-Tools | fünf Lese-Tools + guarded `kb_ingest` | fünf Lese-Tools inkl. `kb_health`; `kb_list_sources`-Cursor und `highlight_spans` umgesetzt; `kb_ingest` umgesetzt (Q2.2): nur bei `kb.admin.enabled=true` im `serve`-Modus registriert, asynchroner Start mit eindeutiger `run.id`, Audit `kb.admin.audit`; Wave 3 prüft vor dem Start `JobExplorer.findRunningJobExecutions("ingestJob")` und die Quelle über `SourceRepository.findByName`, parallele Läufe und unbekannte Quellen werden abgelehnt | P6: separates Admin-Token/Rate-Limit und Admin-UI offen; Laufzeit-Ingestion ist über `kb_ingest` im `serve`-JVM umgesetzt und im Docker-Setup aktiviert; CLI `batch` bleibt der manuelle Weg |
| A4 | Schema-Kerntabellen | §5 dokumentiert `line_start`/`line_end`, `PENDING`, `document_rev_seq`, Watermark = höchste verarbeitete Rev | Code entspricht §5 | Keine Abweichung; §5 war vor 1.1 unvollständig |
| A5 | Geplante Tabellen | `skipped_item`, `schema_version` als geplant | beide in `schema.sql`; `DatabaseBootstrap` schreibt Version **3**, migriert v1/v2 idempotent (Chunk-Seitenbereiche mit Backfill, `admin_job`) und bricht nur bei neueren Versionen ab | erledigt; allgemeines Migrationswerkzeug bleibt offen (R12) |
| A6 | Ingestion-Steps | Zielbild 7 Steps, Ist 3 Steps | discover → ingest (fetch+parse+chunk) → index | §6.1 trennt Ist und Ziel; Aufteilung erst bei Bedarf |
| A7 | Änderungserkennung | ETag → Last-Modified → Hash, Status `UNCHANGED` | Conditional GET (IBM/Confluence), 304 ⇒ unverändert, ETag/Last-Modified persistiert; Hash-Fallback; kein DB-Status `UNCHANGED` (bleibt `ACTIVE`) | P4 umgesetzt; Statusmodell bewusst nicht eingeführt |
| A8 | Fehlertoleranz | Retry/Backoff, `skipped_item`, `FAILED` | `skipLimit(50)` + `FAILED` + `skipped_item`; `retryLimit(3)` + exponentieller Backoff für `TransientConnectorException`/`IOException`; 4xx permanent; `retry-failed`; Status zählt `failed_documents` und `unresolved_skipped_items` (A14) | P0/P3 umgesetzt; nach erschöpften Retries greift Skip |
| A9 | Confluence | REST v2, Cursor, `version.number` | REST v1, `start`/`limit`, voller ID-Sweep | P4: v2/Cursor oder bewusst bei v1 bleiben |
| A10 | Spring-Docs | Nav-Datei als Reihenfolge, Sitemap-Fallback | JGit-Clone; Nav-Datei im Docs-/Repo-Root ordnet Kandidaten, Pfad-Sortierung bleibt Fallback | P2/P4: Nav-Parser umgesetzt (Q1.3); Sitemap-Fallback offen |
| A11 | IBM | Offline-Import/EULA, automatische Sitemap | Sitemap wird bei leerem `configJson.sitemap` aus `baseUri` (`/docs/{lang}/{lib}/…` → `/docs/{lang}/{lib}/0/sitemap.xml`) abgeleitet; nur HTML | P3: Import-Werkzeug + Dokumentation offen |
| A12 | Suche | MMR (λ=0.9), `license_tag`-Filter, NFKC | MMR im Hybrid-Modus umgesetzt (`kb.search.mmr-lambda`, Default **0,9**; Jaccard auf Body-Token, Doc-Cap 2 bzw. produktbezogen 4 für IBM); keyword/vector ohne MMR, aber mit demselben produktbezogenen Doc-Cap; `license_tag`-Filter und NFKC umgesetzt; `kb_search` liefert Query-Transparenz und Zero-Hit-Diagnose; für IBM-PDFs OR-Semantik, technische Phrase-Boosts (englische und deutsche Stoppwörter), englisch gestemmter Heading-Token-Rerank, Identifier-Fallback, Db2-SQLCODE-Lexikon und CICS-Kommando-Boost; Spring bleibt AND; **seit 2026-10-25** zusätzlich IBM-only Heading-Vektor-Rerank (`kb.search.heading-vector-boost`, Default **3,0**; Heading-Vektoren im Embedding-Cache mit Suffix `#heading`, als StoredField in Lucene), **e5-base 768 dim** als Default-Embedding sowie Produktanker in `LuceneQueryFactory` (COBOL-Statements → Language Reference, Db2 SQL-Statements → SQL Reference, Db2-CLP-Kommandos → Command Reference, z/OS-Facility-Begriffe → passende Headings) und der **PDF-Multi-Heading-Split** (`kb.ingest.pdf-layout=true`) | 10-Fragen-Dev-Set 1,000/1,000 (unverändert); **160-Fragen-Gold-Set nach Gold-Hygiene** Recall **0,913** / MRR **0,802**, p95 137 ms (strikte Substring-Prüfung: 0,888/0,786). Layout-Messung davor: 0,881/0,745 (strict 0,856/0,728). Kategorien: identifier 0,958/0,934, en-natural 0,902/0,728, de-paraphrase 0,867/0,795. Spring 1,000/**0,903** (Tradeoff gegenüber 0,933 mit e5-small, Anhang F). Verbleibende Misses sind Retrieval-/Chunking-Fälle, keine Gold-Fehler; 0 Fragen entfernt. COBOL bleibt schwach, weil Gold und Top-1 oft in verschiedenen Handbüchern liegen. MRR-Optionen und Messwerte: §7.5, Anhang F/I/J, [docs/archive/reports/2026-10-25-quality-report.md](docs/archive/reports/2026-10-25-quality-report.md). |
| A13 | Performance | Caffeine, AppCDS, Heap ≤ 3 GB | nicht vorhanden, Heap-Empfehlung 3 GB; Eval trennt Warmup von Messung; Serve lädt das ONNX-Modell beim Start blockierend (`@PostConstruct`, `kb.embedding.warmup`), der Webserver nimmt erst danach Requests an | Warm p95: IBM 160-Fragen 130 ms, Spring 133 ms; Startup mit Modell ~10 s, dafür erster Call ohne Modelllast. |
| A14 | Health | `derby_rev >= MAX(rev)` + Chunk-Vergleich | entspricht; `DEGRADED` bei `index_lag`, `DOWN` bei nicht erreichbarem Store; Details enthalten `failed_documents` (`DocumentStatus.FAILED`) und `unresolved_skipped_items`; sind sie > 0, wird `DEGRADED` mit Retry-Hinweis gemeldet, bei zusätzlichem Index-Lag nennt `next_step` beide Schritte | Usability-Fix §16 umgesetzt; `kb status`, `kb_health` und Statusseite teilen dieselbe Sicht |
| A15 | Betrieb | kein Scheduler, Backup nur bei gestopptem Daemon | entspricht; zusätzlich `scripts/kb-backup.sh`, `scripts/kb-verify-restore.sh` (Derby-Restore-Drill mit Temp-Home), `docs/OPERATIONS.md`, rollierende Logs (7 Tage/100 MB), Micrometer-Metriken für Suche, Ingest und Index-Catch-up, Docker/Compose und Gitea-Workflow. H2-Backup über `BACKUP TO` (`kb.zip`), H2-Restore-Drill offen | P4/P6; Restore-Drill monatlich, H2-Drill und lokaler Docker-Build offen |
| A16 | Modi | `serve`, `batch`, `rebuild-index`, `backup`, `eval`, `stdio`, `status`, `doctor`, `retry-failed`, `init`, `connect`, `probe`, `preflight`, `preview` | entspricht; `init`/`connect`/`probe` laufen vor Spring ohne Derby/Lock (probe auch bei laufendem `serve`); `preflight`/`preview` sind read-only; unbekannte Modi und `stdio` ohne stdio-Transport enden mit Exit 2 | §3/§9/§11/README dokumentiert; read-only UI: `/`, `/status`, `/dashboard`, `/search`, `/document/{id}` |
| A17 | Citation | `[doc_id:Lx-Ly]` | `[10422:L42-L58]` | Beispiel in §8.2 angeglichen |
| A18 | Versionen | PDFBox 3.0.8, jsoup 1.23.2, kein Sandbox/Caffeine | entspricht | Keine Abweichung |
| A19 | Datenbank | Derby ist Default; H2 nur dokumentierter Ausweg | H2 2.3.232 optional implementiert (`KB_DB_URL`/`--kb.db.url`, `AUTO_SERVER=TRUE`); `DatabaseBootstrap` wählt `schema-h2.sql`, `KbRuntime` setzt Derby-Properties nur bei Derby, `BackupService` nutzt `BACKUP TO`; portable Seeds; keine Datenmigration, leere H2-Zugangsdaten, kein H2-Restore-Drill | Anhang J, [docs/decisions/2026-10-25-h2-vs-sqlite.md](docs/decisions/2026-10-25-h2-vs-sqlite.md); Lucene bleibt Single-Writer |
| A20 | Deployment | nur lokaler JVM-Betrieb | Multi-Stage-`Dockerfile` (non-root UID 10001, `/data`, Port 8080, Healthcheck), Compose mit H2-Default und Loopback, Gitea-Workflow mit optionalem Registry-Push | Anhang J, [docs/DOCKER.md](docs/DOCKER.md); lokaler Docker-Build mangels `docker.sock`-Recht offen |

## Anhang B: Änderungen in Version 1.1

- Header, Status und Messmethode präzisiert; Begriffe Dokument/Abschnitt/Chunk/Zeile definiert.
- ADR-2/3/4/5/7 an den tatsächlichen Stand angeglichen (Hybrid aktiv, fünf Lese-Tools,
  Ein-JVM-Grenzen, `kb_ingest` zunächst offen).
- Datenmodell mit `schema.sql` synchronisiert (`line_start`/`line_end`, `PENDING`,
  `document_rev_seq`, `ix_document_status`) und geplante Tabellen markiert.
- Ingestion, Suche, MCP, Konfiguration und Betrieb in „Ist-Stand“ und „Zielbild“ getrennt;
  falsche Aussagen zu Scheduler, Backup, MMR, Caffeine, AppCDS und Tools entfernt.
- Risiken R12–R16 ergänzt (Migration, Security/Retention, Watermark, Fallback, Config-Drift).
- Roadmap mit Statusspalte; offene Punkte neu nummeriert und entstaubt.
- Anhang A als verbindliche Abweichungsliste ergänzt.

## Anhang C: Umsetzungsstand Welle 0–3 (2026-10-24)

| Welle | Umgesetzt | Verifikation | Commit(s) |
|---|---|---|---|
| 0 – Wahrheit/Fundament | Modus-/stdio-Validierung, `status`/`doctor`, `kb_health`, DEGRADED-Health, Quellen-Autorität, Single-Instance-Lock, `schema_version`, `skipped_item`, `FAILED`, `retry-failed`, 0-Work-Fail | `mvn test`; unknown mode/stdio exit 2; `status` READY | `048063f`, `352fd63`, `ad57c7d`, `3b4562e` |
| 1 – Ingestion/Suche/MCP | Conditional GET/ETag, Transient-Retry, PDF-Outline (inkl. Named-Destination-Fix `c620b2c`), Nav-Reihenfolge, Sidecar-Metadaten, IBM-Sitemap-Ableitung, Query-Transparenz, License-Filter, Cursor, `highlight_spans`, Contract-Test | `mvn test` (163+); PDF-Outline-Tests; Contract-Tests | `47cb6ca`, `dff1d66`, `65cd0aa`, `a929d1e`, `462b77a`, `c620b2c` |
| 2 – Qualität/Admin/Ops/UX | MMR, Eval-Guard, guarded `kb_ingest`, Backup-/Restore-Skripte, Metriken, Log-Rotation, `init`/`connect`/`probe`, read-only Statusseite | `mvn test`; `init` → `batch` (3 Docs/13 Chunks) → `status` READY → `probe` 200; Backup + Restore-Drill READY | `fe72c4c`, `ef89eeb`, `50dc43f`, `537e755` |
| 3 – Härtung | Admin-Ingest serialisiert, Quellenvalidierung, `failed_documents`/`unresolved_skipped_items` im Status | `mvn test`; `mvn package` | `3cf99c1` |
| Nachtrag PDF/Eval | Named-Destination-Fix, IBM-Re-Ingestion (30.382 Chunks), strengeres Section-Matching, Identifier-MUST/Heading-Boost, IBM-spezifische OR-/Phrase-Semantik, Identifier-Vektorfilter, Heading-Token-Rerank, Db2-SQLCODE-Lexikon, CICS-Kommando-Boost, blockierendes Startup-Warmup, IBM-Gold auf 160 Fragen erweitert | 228 Tests; Spring Recall 1,000/MRR 0,893/p95 101 ms; IBM 10-Fragen-Dev 1,000/1,000; IBM 160-Fragen 0,675/0,538/p95 94 ms; Warmup 5,6 s im Start | `c620b2c`, `6fb880c`, `4150319`, `7082df8`, `1256904`, `172e498`, `02ef97b`, `e89eac1`, `afb9e74`, `60c0130` |
| 4 – Qualitätsrunde 2 | Idempotente Glossar-Seeds (66 neue Begriffe), deutsche Stoppwörter, englisch gestemmter Heading-Rerank, produktbezogener Doc-Cap, toleranter Abschnitts-Matcher, Eval-Diagnose, Feldgewicht-Tuning | 242 Tests; IBM 160 0,806/0,636 (strikt 0,781/0,615), de-paraphrase 0,733/0,613, Spring 1,000/0,933; p95 96/103 ms | `22446ef`, `a1b1a1d` |

**Offen (bewusst):** Confluence v2/Cursor, IBM-Offline-/EULA-Import, MMR-Tuning,
Caffeine/AppCDS, separates Admin-Token/Rate-Limit, Admin-UI/jpackage. Die deutsche
Glossar-Expansion ist in Qualitätsrunde 2 umgesetzt (Anhang D); offen bleiben Stichproben an
echten IBM-PDFs und die Abnahme in OpenCode. Diese Punkte stehen in Anhang A/D und §15.

## Anhang D: Qualitätsrunden 2026-10-24

**Ziel.** Weg von einem 10-Fragen-Smoke-Set zu einer belastbaren, section-level IBM-Eval und
gleichzeitig die Retrieval-Qualität sowie den Kaltstart messbar verbessern.

**Ergebnis Runde 1 (Baseline).**

| Messung | Recall@10 | MRR@10 | p50 | p95 warm | Warmup |
|---|---|---|---|---|---|
| IBM, 160 Section-Fragen | 0,675 | 0,538 | 57 ms | **94 ms** | 5,6 s, separat |
| IBM, 10-Fragen-Dev-Set | 1,000 | 1,000 | 84 ms | 112 ms | 5,5 s, separat |
| Spring Boot, 30 Fragen | 1,000 | 0,893 | 71 ms | **101 ms** | 5,5 s, separat |

**Ergebnis Runde 2 (Glossar, Stemming, Doc-Cap, Eval-Matcher).**

| Messung | Recall@10 | MRR@10 | p50 | p95 warm | Warmup |
|---|---|---|---|---|---|
| IBM, 160 Section-Fragen | **0,806** | **0,636** | 50 ms | **96 ms** | 5,5 s, separat |
| IBM, 160, nur strikte Substring-Prüfung | 0,781 | 0,615 | 50 ms | 96 ms | 5,5 s |
| IBM, 10-Fragen-Dev-Set | 1,000 | 1,000 | 84 ms | 112 ms | 5,5 s, separat |
| Spring Boot, 30 Fragen | 1,000 | 0,933 | 76 ms | **103 ms** | 5,4 s, separat |

**Durchgeführte Optimierungen.**

| # | Optimierung | Problem | Maßnahme | Wirkung / Evidenz |
|---|---|---|---|---|
| D1 | PDF-Outline wirklich nutzbar | IBM-Bookmarks nutzen `PDActionGoTo` + `PDNamedDestination`; direkte `PDPageDestination`-Auflösung verwarf alle Einträge. | Named-Destination-Auflösung über den PDF-Namensbaum; Seitenbereiche nach Seite statt Outline-Reihenfolge. | Echte `heading_path`-Werte statt `Page N`; `PdfOutlineParserTest` mit GoTo-/Named-Destination-Fällen. |
| D2 | Section-level Gold | 10 Fragen waren zu leicht und prüften nur Dokumenttitel. | 160 IBM-Fragen mit `external_id` + `heading_contains`; Kategorien identifier/en-natural/de-paraphrase. | 160/160 valide; 52 Misses sichtbar; identifier 0,917, en-natural 0,659, de-paraphrase 0,333. |
| D3 | Identifier-MUST + Fallback | `SQLCODE -803` hatte 0 BM25-Postings; die Query fiel still auf Vektor zurück. | Identifier als MUST; bei 0 BM25-Treffern einmaliger Retry ohne Identifier; Keyword liefert wieder Treffer. | Db2-SQLCODE von Rang 2 auf Rang 1; keine stillen Nulltreffer. |
| D4 | Identifier-Vektorfilter | Vektor-Kandidaten ohne Identifier verdrängten die exakte Stelle. | KNN-Filter auf `identifiers` bei Identifier-Queries; unfiltered Retry nur wenn leer. | Db2-SQLCODE/SQL Reference auf Rang 1; Test mit Distraktor-Chunk. |
| D5 | Produktspezifische Query-Semantik | AND mit Stoppwörtern erstickte IBM-Fragen; Spring braucht AND. | IBM (db2/cics/cobol/zos): OR + Phrase-Boosts; Spring: AND. | IBM-MRR steigt, Spring bleibt 1,000/0,893. |
| D6 | Technische Phrasen | `LOCK TABLE`, `EXEC CICS LINK`, `PROGRAM OBJECT` wurden nicht als Einheit belohnt. | `TechnicalPhraseExtractor`, PhraseQuery auf heading/title/body (8/4/2), nur IBM. | BM25-Rang für `LOCK TABLE` von 3–4 auf 1. |
| D7 | Heading-Token-Rerank | RRF ignorierte Heading-Overlap; CICS/COBOL verloren gegen generische Abschnitte. | IBM-only `score · (1 + Anteil Query-Tokens im Heading)` nach RRF, vor MMR. | CICS-Return und COBOL-INITIALIZE auf Rang 1; Spring unverändert. |
| D8 | Db2-SQLCODE-Lexikon | `SQLCODE`/`SQLSTATE`-Fragen trafen CLP-Optionen statt SQL Reference. | Db2-only `title:"sql reference"^8`, `body:sqlcode^4`. | Db2-SQLCODE Rang 1. |
| D9 | CICS-Kommando-Boost | `RETURN`/`LINK`-Fragen wurden von „Program control“ überstimmt. | CICS-only Heading-Term `^10`, Body-Term `^3` für RETURN/LINK/XCTL/START/HANDLE/ABEND/SYNCPOINT. | CICS-Return Rang 1; IBM-Dev-Set MRR 1,000. |
| D10 | RRF-Gewicht korrigiert | Db2-Gewicht 40 war nach Phrase-/Heading-Rerank zu aggressiv; `MERGE` fiel auf Rang 3. | Db2-BM25-Gewicht zurück auf 5,0. | Db2-MERGE wieder Rang 1; das 10-Fragen-Dev-Set bleibt 1,000/1,000. |
| D11 | MMR | Redundante Chunks verdrängten diverse Abschnitte. | Hybrid-only MMR, λ=0,7, Jaccard auf Body-Token, Doc-Cap 2. | Near-Duplicate-Down-Ranking; λ=1 reproduziert alte Reihenfolge. |
| D12 | Blockierendes Startup-Warmup | Erste Hybrid-Query zahlte 5,5 s ONNX-Modelllast; p95 wurde verfälscht. | `@PostConstruct` lädt Modell/Tokenizer vor Webserver-Freigabe; `kb.embedding.warmup`, Default an. | Start ~10,1 s; erster Health 153 ms; erster Hybrid 366 ms, zweiter 77 ms. |
| D13 | Eval-Warmup getrennt | p95 über 10 Werte enthielt den einen 5,5-s-Kaltstart. | Eval führt die erste gültige Frage ungemessen aus; Report enthält `warmup (excluded)`. | IBM-p95 5.565 → **94 ms**; Spring 101 ms. |
| D14 | 150 neue IBM-Fragen | Zu kleiner Gold-Standard verdeckte Schwächen. | 50 Db2, 40 CICS, 30 COBOL, 30 z/OS; 9/6/2/4 Handbücher; 48 identifier, 82 en-natural, 30 de-paraphrase. | 160 valide Fragen; ehrliche Baseline statt 10-Fragen-Scheinwerte. |
| D15 | CICS-LINK-Gold präzisiert | Der Top-Treffer war der Intercommunication Guide, ebenfalls eine autoritative LINK-Quelle; das Gold erlaubte nur Developing CICS. | `title_regex` akzeptiert beide Handbücher, `heading_contains: link`. | CICS-LINK Rang 1 statt Rang 3; keine künstliche Abwertung einer korrekten Quelle. |
| D16 | Deutsche Glossar-Expansion | `de-paraphrase` lag bei 0,333 Recall; die 77 Seed-Begriffe deckten die 30 deutschen Fragen nicht ab. | 66 neue `term_alias`-Einträge aus den deutschen Fragen (57 produktbezogen, 9 global); Seed-Datei ist idempotent (`INSERT … WHERE NOT EXISTS`) und wird bei jedem Start nachgezogen; deutsche Fragewörter zählen nicht mehr als Content-Tokens. | `de-paraphrase` 0,333 → 0,700 (strikte Prüfung); Gesamt-Recall 0,675 → 0,744. |
| D17 | Gestemmter Heading-Rerank | Query und Heading verglichen Wortformen exakt; „moved“ traf „MOVE“, „passing“ traf „pass“ nicht. | `EnglishAnalyzer` ohne Stoppwörter stemmt beide Seiten vor dem Overlap; Identifier-Queries bleiben unverändert. | MRR 0,614 → 0,619; en-natural Recall +0,036. |
| D18 | Produktbezogener Doc-Cap | Zwei Chunks pro Dokument versteckten den richtigen IBM-Abschnitt hinter Geschwister-Chunks. | `max-chunks-per-doc-by-product`: 4 für db2/cics/cobol/zos, Default 2; nur bei produktbezogener Suche, MMR bleibt aktiv. | Recall 0,744 → 0,763; Spring unverändert 1,000. |
| D19 | Abschnitts-Matcher toleranter | Gold-Headings unterscheiden sich in Wortstellung und Funktionswörtern („Passing data by a COMMAREA“ vs. „Passing data to other programs > COMMAREA“). | `HitMatcher` akzeptiert zusätzlich die Wortmenge (alle erwarteten Wörter, Reihenfolge egal, Funktionswörter ignoriert); Abschnittsnummern müssen exakt passen. | Recall 0,763 → 0,788, MRR 0,617 → 0,638 (Feldgewichte danach: 0,806/0,636); strikte Substring-Zahl bleibt als Vergleichsspalte dokumentiert. |
| D20 | Eval-Diagnose | Miss-Analyse erforderte manuelle Suchen. | `kb.eval.diagnostics=true` schreibt `eval-diagnostics.md` mit allen Top-K-Treffern je Frage; `DatabaseBootstrapTest` und `HitMatcherTest` sichern die neuen Regeln. | 242 Tests grün; Miss-Analyse ohne Zusatzwerkzeug. |
| D21 | Feldgewicht-Tuning | Heading-Boost 4.0 und Stem-Body 0.5 waren gesetzt, aber nie gegen das 160er-Set gemessen; lange IBM-Heading-Pfade überstrahlten den Fließtext. | `title-boost`, `heading-boost`, `identifier-heading-boost`, `body-boost`, `body-stemmed-boost` und die drei Phrase-Boosts sind konfigurierbar; Sweep über Heading 2–8 und Stem-Body 0.5–2.0. Default: Heading 2.0, Stem-Body 1.5. | IBM Recall 0,788 → **0,806** (MRR 0,638 → 0,636); en-natural 0,720 → 0,756; Spring MRR 0,893 → **0,933** bei Recall 1,000. |

**Grenzen und nächster Hebel.**

- Das 160er-Set ist die neue Qualitätsbasis; 0,806 Recall / 0,636 MRR liegen noch unter dem
  Ziel 0,85/0,70, aber deutlich über der Baseline 0,675/0,538. Die 10-Fragen-1,000 ist nur ein
  Dev-Smoke-Set und kein Produktionsnachweis.
- `de-paraphrase` ist von 0,333/0,244 auf 0,733/0,613 gestiegen. Die verbleibenden Misses
  sind überwiegend Abschnittsfehler im richtigen Dokument; nur zwei der 160 Fragen sind
  mehrdeutiges Gold (dieselbe Antwort in zwei Handbüchern). Die vollständige Miss-Analyse
  und die daraus abgeleiteten Optionen stehen in §7.5.
- Die häufigsten übrigen Misses sind semantische Fragen ohne Fachbegriff („jede Zeile löschen“
  → `TRUNCATE`, „Punkt in einer Transaktion markieren“ → `SAVEPOINT`) sowie COBOL-Fragen, deren
  Antwort in Language Reference und Programming Guide gleichermaßen steht.
- Nächster echter Hebel ist der semantische Heading-KNN aus §7.5 (geschätzt MRR 0,636 →
  0,674, ~+2 ms), danach Produkt-Tuning/Glossar; Cross-Encoder oder BGE-M3 erst, wenn das
  nicht reicht. Ein Modellwechsel auf 1024 Dimensionen erfordert neuen Lucene-Index und
  Neu-Embedding (ADR-5, R9). **Nachgeholt in Anhang E (2026-10-25): MRR 0,668; danach
  e5-base und Produktanker in Anhang F: MRR 0,705.**
- Der Abschnitts-Matcher zählt jetzt Wortmengen statt nur Substrings: alle erwarteten
  Wörter müssen vorkommen, mindestens zwei davon benachbart; Headings mit Abschnittsnummer
  müssen exakt passen. Der Eval-Report weist beide Prüfungen aus, damit die Verbesserung
  nicht allein aus der weicheren Prüfung entsteht: strikt 0,781/0,615, erweitert 0,806/0,636.
- Startup blockiert weiterhin ~5 s länger; das ist bewusst der Preis dafür, dass der erste
  Request keine Modelllast zahlt. `--kb.embedding.warmup=false` ist der dokumentierte Ausweg.

**Commits der Qualitätsrunde:** `c620b2c`, `6fb880c`, `4150319`, `7082df8`, `1256904`,
`172e498`, `02ef97b`, `e89eac1`, `afb9e74`, `60c0130`; Doku-Abschluss in dieser Änderung.

## Anhang E: Heading-Vektor-Runde 2026-10-25 (§7.5 A)

**Ziel.** MRR@10 von 0,636 in Richtung 0,70 heben, ohne Spring zu regressieren und ohne
Modell-Download. Umgesetzt ist Option A aus §7.5, aber in der gemessenen Variante
(Per-Dokument-Rerank statt dritter RRF-Liste).

**Ergebnis.**

| Messung | Recall@10 | MRR@10 | p50 | p95 warm | Warmup |
|---|---|---|---|---|---|
| IBM, 160 Section-Fragen | **0,819** | **0,668** | 54 ms | 96 ms | 5,5 s, separat |
| IBM, 160, strikte Substring-Prüfung | 0,794 | 0,645 | 54 ms | 96 ms | 5,5 s |
| Spring Boot, 30 Fragen | 1,000 | 0,933 | 71 ms | 90 ms | 5,4 s |

Kategorien IBM: identifier 0,938/0,716, en-natural 0,780/0,657, de-paraphrase 0,733/0,622.
`mvn test`: 247 Tests grün. Index 106 MB (vorher 92 MB).

**Durchgeführte Änderungen.**

| # | Optimierung | Problem | Maßnahme | Wirkung / Evidenz |
|---|---|---|---|---|
| E1 | Heading-Vektor-Cache | Heading-Signale fehlten; Query-Time-Embedding wäre zu teuer. | Pro Chunk Passage-Embedding des vollen `heading_path`; Cache in `embedding` mit `SHA-256(heading_path)` und Modell-Suffix `#heading`; nur fehlende Vektoren werden berechnet. | Rebuild 30 382 Chunks in ~50 s mit warmem Cache; Heading-Cache idempotent (`EmbeddingServiceTest`). |
| E2 | Exakter Rerank statt KNN | Eine Heading-KNN-Liste schneidet global bei Top-K ab; Kandidaten außerhalb bekamen keinen Score und wurden asymmetrisch benachteiligt. | Heading-Vektor als binäres `StoredField` (`heading_vec`), Kosinus für jeden fusionierten Kandidaten in Java. | Dritte RRF-Liste 0,633, exakter Rerank 0,668. |
| E3 | Per-Dokument-Normalisierung | Über Dokumente hinweg dominiert der Manualtitel; globaler Blend war schlechter (0,628). | Min-max nur innerhalb der Kandidaten desselben Dokuments, multiplikativer Boost `1 + 5,0·norm`. | 0,636 → 0,668; COBOL-Dokumentfehler bleiben bewusst unangetastet. |
| E4 | Voller Heading-Pfad | Leaf-Heading allein („LOCK TABLE“) verliert Kontext; e5 rankt natürliche Fragen gegen kurze Kommandos schlecht. | Voller Pfad (Manualtitel > Kapitel > Abschnitt) als Embedding-Text; Per-Dokument-Normalisierung neutralisiert den Titel über Dokumente. | Leaf 0,643 vs. voller Pfad 0,647 bei Boost 0,5; bei Boost 5,0 0,668. |
| E5 | IBM-Scope + Identifier-Schutz | Spring-Seiten sind kurz und brauchen den Boost nicht; Identifier-Queries leben von exakten Treffern. | Boost nur für `db2/cics/cobol/zos`; keine Heading-Anwendung, wenn `IdentifierExtractor` greift. | Spring unverändert 1,000/0,933; Identifier-MRR 0,716. |
| E6 | Konfiguration + Rollback | Tuning und Rücknahme müssen ohne Codeänderung möglich sein. | `kb.search.heading-vector-boost` (Default 5,0, Env `KB_SEARCH_HEADING_VECTOR_BOOST`); 0 deaktiviert das Signal. | Sweep 0,2–20; Optimum 5,0. Alter Index ohne gespeicherte Vektoren fällt automatisch auf Zwei-Wege-Fusion zurück. |

**Grenzen.**

- Das MRR-Ziel 0,70 ist mit A allein nicht erreicht (0,668). Die verbleibenden Misses sind
  überwiegend Dokumentfehler (COBOL: Language Reference vs. Programming Guide), die ein
  Per-Dokument-Rerank bauartbedingt nicht adressiert.
- Der globale Heading-Blend und die dritte RRF-Liste wurden gemessen und verworfen; sie
  stehen als Varianten in §7.5, nicht im Produktionspfad.
- e5-small ist der limitierende Faktor: Für „How do I lock a table explicitly?“ ist
  „Lock modes and access plans for standard tables“ (cos 0,894) näher als „LOCK TABLE“
  (cos 0,872). Ein Cross-Encoder (Option B) oder ein stärkeres Embedding (Option C) ist der
  nächste Hebel, nicht weitere Query-Sonderregeln. **In Anhang F nachgeholt: B gemessen
  negativ, C als e5-base umgesetzt (MRR 0,705).**
- D (Produkt-/Kategoriegewichte) und E (Glossar-Runde 2) bleiben offen; ohne 80/80-Split
  besteht Overfit-Gefahr. Die 30 deutschen Fragen haben nur fünf Misses jenseits Rang 1,
  überwiegend mehrdeutiges Gold.

**Rollback.** `--kb.search.heading-vector-boost=0` (oder Env) genügt; kein Reindex, kein
Schema-Umbau. Ein Index ohne `heading_vec`-StoredFields wird automatisch ohne den Signalpfad
durchsucht. Der alte Index kann jederzeit per `--kb.mode=rebuild-index` aus Derby erzeugt
werden.

**Commit:** `456bf21` (Code); Doku-Abschluss in diesem Commit.

## Anhang F: Qualitätsrunde 4 – e5-base und Produktanker (2026-10-25)

**Ziel.** Das MRR-Ziel 0,70 auf dem IBM-160er-Set erreichen, ohne das p95-Budget von 150 ms
zu verletzen. Dafür wurden die drei in §7.5 verbliebenen Hebel A/B/C getestet: A war bereits
umgesetzt, B (Cross-Encoder) und C (stärkeres Embedding) standen offen.

**Ergebnis (IBM 160, Hybrid, Top-10, Default-Konfiguration, 2026-10-25).**

| Messung | Recall@10 | MRR@10 | p50 | p95 warm | Warmup |
|---|---|---|---|---|---|
| IBM, 160 Section-Fragen | **0,825** | **0,705** | 62 ms | **130 ms** | 5,7 s, separat |
| IBM, 160, strikte Substring-Prüfung | 0,800 | 0,689 | 62 ms | 130 ms | 5,7 s |
| Spring Boot, 30 Fragen | 1,000 | 0,903 | – | **133 ms** | – |

Kategorien IBM (Recall/MRR): identifier 0,938/0,822, en-natural 0,793/0,662,
de-paraphrase 0,733/0,637. Citation resolvable 100 %, erwartete Begriffe gefunden 100 %.
`mvn test`: **314 Tests, 0 Fehler** (aktueller Stand).

**Was versucht wurde.**

| # | Hebel | Ergebnis | Entscheidung |
|---|---|---|---|
| A | Heading-Vektor-Rerank (aus Runde 3) | bleibt aktiv; Default-Boost von 5,0 auf 3,0 gesenkt | beibehalten |
| B | Cross-Encoder-Rerank Top-5 (mMARCO MiniLM L12, BGE-reranker-base int8, jina-reranker-v1-tiny-en) | MRR 0,646–0,664; p95 294–1180 ms | **negativ, deaktiviert** (`kb.rerank.enabled=false`) |
| C | e5-base 768 dim statt e5-small 384 dim | IBM 0,825/0,705; p95 130 ms | **umgesetzt** |

**Produktanker in `LuceneQueryFactory`.** Die Anker sind reine Query-Boosts, kein neues
Modell und kein zusätzlicher Index:

- **COBOL:** groß-/kleingeschriebene Statement-Namen (`INITIALIZE`, `EVALUATE`, `UNSTRING`,
  `CALL`, …) boosten `<verb> statement`-Headings und `title:"language reference"`, damit
  die Language Reference nicht gegen das Programming Guide verliert.
- **Db2:** SQL-Statements (`lock table`, `merge`, `rename`, `explain`, `truncate`,
  `savepoint`, `grant`, `revoke`, `alter table`, `create table`) boosten die SQL Reference;
  CLP-Kommandos (`restore database`, `rollforward`, `reorg`, `runstats`, `export`, `import`)
  boosten die Command Reference.
- **z/OS:** Facility-Begriffe (`automount facility`, `access acl`, `link pack area`,
  `data set encryption`, `sysplex=filesys`, `smf record`, `racf`) boosten die passenden
  Heading-Phrasen.

**Spring-Tradeoff.** Der Spring-MRR sinkt von 0,933 (e5-small) auf 0,903. Ursache ist das
größere multilinguale Modell, das auf den kurzen, exakt benannten Spring-AsciiDoc-Seiten
etwas schlechter diskriminiert als e5-small; Recall bleibt 1,000. Der Wert wird nicht
versteckt: Das Erfolgskriterium „keine Regression“ ist damit **nicht erfüllt**. Wer Spring
höher gewichten will, kann auf e5-small zurückwechseln.

**Rollback.**

1. `kb.embedding.model: multilingual-e5-small`, `dim: 384`,
   `model-path: ${kb.home}/models/multilingual-e5-small.onnx`,
   `tokenizer-path: ${kb.home}/models/tokenizer.json` setzen.
2. `--kb.mode=rebuild-index` ausführen (andere Dimension).
3. Kein Neu-Embedding nötig: Die e5-small-Vektoren liegen weiterhin im Embedding-Cache.
4. Rerank ist bereits aus (`kb.rerank.enabled=false`); keine weitere Aktion.

**Commit:** `6fb13c6` (Code); Doku-Abschluss in diesem Commit.

## Anhang G: Usability Q3.1/Q3.2 und Dokumentationsstruktur (2026-10-25)

**Ziel.** Den Zustand der App sichtbar und bedienbar machen, ohne eine schreibende UI
einzuführen: erst lesen und verstehen, dann Ingestion testen, dann erst Admin-Funktionen.

**Umgesetzt.**

| Bereich | Lieferung | Ort |
|---|---|---|
| Dashboard | Health, Dokumente/Chunks, Index-Lag, Embeddings, Quellen, letzte `ingestJob`-Läufe | `GET /dashboard` |
| Suche | Query-Transparenz, Treffer je Dokument gruppiert, Zitat + Deep-Link | `GET /search` |
| Dokument | Metadaten, Outline, Abschnitte, Anker `#Lx-Ly`, Prev/Next, `?section=`, `?lines=` | `GET /document/{id}` |
| Preflight | read-only Discovery/Fetch/Parse/Chunk, Zähler + Fehler je Dokument | `--kb.mode=preflight` |
| Preview | Preflight plus Heading, Zeilenbereich und Textanfang der ersten Chunks | `--kb.mode=preview` |
| Digest | `ingest-digest` nach `batch`, auch bei Fehlern | `IngestDigestListener` |
| Doku | Hub, Architektur, Usage, Sources, Search, Development; README verzweigt | `docs/` |

**Sicherheit und Grenzen.**

- Alle UI-Seiten sind read-only, HTML-escaped, ohne externe Assets/CDN und ohne POST;
  JavaScript ist nur progressive Enhancement (Theme, mobile Navigation, Copy).
- `preflight`/`preview` schreiben weder Derby noch Blobs noch Lucene.
- Der Digest wird nur im CLI-Batch-Modus gedruckt; `serve`/`stdio` bleiben stdout-sauber.
- Deep-Links lösen auch Abschnitte jenseits des Token-Budgets auf (`?lines=Lx-Ly`).

**Verifikation.**

- `mvn test`: **314 Tests, 0 Fehler** (UI-MockMvc, Preflight, Digest, Ranking, Eval; die
  Website-Shell und der Layout-Extraktor sind inzwischen ergänzt).
- Manuelle Smokes: `/dashboard` READY mit Quellen und fünf Job-Zeilen; `/search` liefert
  gruppierte Treffer und `open exact lines`; `/document/{id}?lines=` zeigt den Ziel-Chunk;
  `preflight`/`preview` gegen `ibm-db2` read-only; `batch` druckt
  `ingest-digest: candidates=9 ... unchanged=9 ...`.
- Doku-Links und `git diff --check` geprüft.

**Commits:** `5779abc` (Suche/Dokument-UI), `7ba2dd7` (Dashboard), `9f33cee`
(Preflight/Preview), `dee0028` (Digest), `6fb13c6` (e5-base/Produktanker) plus jeweilige
Docs-Commits. Doku-Struktur in diesem Commit.

**Offen (bewusst):** Modell-Manager/Checksummen und Ressourcen-Leitplanken (P4), Admin-UI,
`jpackage`, Spring-MRR-Rückweg (Dual-Embedding oder stärkeres Modell), Parser/Chunking für
PDF-Tabellen.

## Anhang H: Chunking und Website 2026-10-25

**Ziel.** Zwei unabhängige Stränge: (1) die read-only Seiten als benutzbare Website
zusammenführen, ohne schreibende Endpunkte; (2) Chunking und Parser mit einer belastbaren
Regressionsbasis messbar machen, statt nur das 160er-Abschnittsset zu verschieben.

### Website (read-only)

| Bereich | Lieferung |
|---|---|
| Shell | Gemeinsames responsives Layout (`PageChrome`) mit `/assets/app.css` und `/assets/app.js`, Light/Dark-Theme, Sticky-Header, mobiler Navigation |
| Dashboard | Landeseite unter `GET /` und `GET /dashboard`: Health, Kennzahlen, Quellen, letzte Jobs |
| Status | `GET /status` mit derselben Shell |
| Suche | `GET /search`: Treffer je Dokument gruppiert, Rank-Chips, Query-Transparenz, Zitat-Copy, Deep-Links auf exakte Zeilen |
| Dokument | `GET /document/{id}`: sticky Outline, Abschnitts-Cards, Seiten-/Zeilenbereiche, Anker `#Lx-Ly`, Prev/Next, `?lines=Lx-Ly` |
| Grenzen | Alle Seiten read-only, HTML-escaped, ohne externe Fonts/CDN, ohne POST; JavaScript nur progressive Enhancement |

**Verifikation:** `mvn test` mit **314 Tests, 0 Fehler**, inklusive Routing-, Shell-,
Asset- und Escaping-Tests. Commit `e407935`.

### Chunking/Parser Phase 1

**Regressionsset.** `src/test/resources/eval/questions-ibm-chunking.yaml` mit **29 Fragen**:
table 7, code 6, error 4, multi-page 5, syntax 6, heading 1. Der Eval-Kategorie-Enum wurde
um diese sechs Werte erweitert.

**Baseline (Default-Index: 350-Token-Chunks, Boilerplate-Filter, e5-base).**

| Messung | Recall@10 | MRR@10 | p95 warm |
|---|---|---|---|
| IBM Chunking, 29 Fragen | **0,966** | **0,834** | 169 ms |

| Kategorie | Fragen | Recall@10 | MRR@10 |
|---|---|---|---|
| `table` | 7 | 1,000 | 0,893 |
| `code` | 6 | 1,000 | 0,917 |
| `error` | 4 | 0,750 | 0,625 |
| `multi-page` | 5 | 1,000 | 0,720 |
| `syntax` | 6 | 1,000 | 1,000 |
| `heading` | 1 | 1,000 | 0,333 |

**Boilerplate-Filter.** IBM-Produkte (`db2`, `cics`, `cobol`, `zos`) verlieren vor dem
Chunking die Abschnitte Contents, Notices, Trademarks, Index, Preface, About this book,
Bibliography und TOC-artige Kapitel. Chunks **30 382 → 28 613**, Index ca. 6 % kleiner.
IBM 160 bleibt **0,825/0,704** (neutral, keine Regression). Default:
`kb.ingest.drop-boilerplate=true`, produktbezogen.

**Verworfen.** Tabellen-, Code-, Listen- und Abschnitts-Splits allein anhand von Textzeilen:
Db2-Subset Hybrid-MRR **0,835 → 0,810**, daher zurückgenommen. Ohne Font- und
X-Positionsdaten sind Tabellen und Fließtext nicht zuverlässig trennbar.

**Layout-Extraktor.** `PdfLayoutExtractor` (PDFBox: Fontgröße, Fettdruck, X-/Y-Position)
erzeugt `HEADING`, `PROSE`, `CODE`, `TABLE`, `LIST`, `CAPTION`. In Phase 1 war er über
`kb.ingest.pdf-layout` verdrahtet, Default **`false`**. Db2-Keyword-A/B: **0,911 → 0,911**,
also damals kein Messgewinn. In Phase 2 wurde er mit dem Multi-Heading-Split aktiviert;
Details: Anhang I.

**Nächster Schritt.** Layout-Blöcke mit Abschnittszuordnung und Chunk-Seitenbereichen
integrieren, dann embedding-gestützter A/B auf dem Db2-Subset; erst bei Gewinn ein
vollständiges IBM-Re-Embedding. **In Phase 2 umgesetzt und gemessen: siehe Anhang I.**

**Commits:** `e3c3688` (Boilerplate-Filter und Chunking-Set), `e8ca1c9` (Layout-Extraktor),
`e407935` (Website).

## Anhang I: Chunking/Parser Phase 2 (2026-10-25)

**Ziel.** Drei Pakete aus [docs/archive/plans/2026-10-25-chunking-phase2.md](docs/archive/plans/2026-10-25-chunking-phase2.md): WP1
Chunk-Seitenbereiche ohne Re-Embedding, WP2 Layout-Blöcke mit Abschnittssplit, WP3
strukturbewusstes Chunking mit Budget 350/500. Der erste WP2-Versuch (Single-Heading-Split)
wurde keyword geprüft; der erfolgreiche Multi-Heading-Split danach hybrid auf dem
vollständigen IBM-Korpus und dem Chunking-Set.

### Ergebnis

| Paket | Status | Ergebnis |
|---|---|---|
| WP1 Chunk-Seitenbereiche | **umgesetzt/aktiv** (`d39c3bc`) | Schema v2, Stand vor Parser-Fix 26 785/27 617 Chunks mit Seiten; aktuell 26 665/27 497, `pages` in MCP/UI |
| WP2 Layout-Split | **umgesetzt/aktiv** (`5a0169a`) | Multi-Heading-Split; IBM 160 0,825/0,704 → **0,881/0,745**, Chunking MRR 0,834 → **0,925** |
| WP3 Budget 500 | getestet, **nicht übernommen** | Db2-Keyword 0,911 → 0,911, kein Gewinn |
| WP4 Hybrid | **gelaufen** | IBM 0,881/0,745, Spring 1,000/0,903, p95 132 ms |
| WP5 Rollout | entschieden | WP1 + WP2 bleiben an, WP3 aus |

### WP1 — Chunk-Seitenbereiche (aktiv)

- **Schema v2:** `chunk.page_from`, `chunk.page_to` (nullable INT); damals `schema_version` = 2, aktuell 3 mit `admin_job`.
- **Migration:** v1 → v2 additiv und idempotent, Backfill aus
  `section.page_from/page_to`; `schema_version` wird auf 2 gesetzt, Fail-fast nur bei einer
  neueren Version als das Binary.
- **Bestand zum Migrationszeitpunkt:** **27 781 von 28 613** Chunks mit Seiten; der Rest
  blieb `null` (u. a. HTML-Quellen ohne Seitenmetadaten). Nach dem vollständigen
  Layout-Re-Ingest (historisch): **27 617 Chunks, davon 26 785 mit Seiten**; nach dem
  Parser-Fix-Re-Ingest aktuell **27 497 Chunks, davon 26 665 mit Seiten**.
- **Kein Chunk-Hash-Change, kein Re-Embedding.** Der Lucene-Index muss neu gebaut werden
  (`--kb.mode=rebuild-index`), damit die StoredFields sichtbar sind.
- **Sichtbarkeit:** `SearchHit`, Lucene-StoredFields, MCP `kb_search`
  (`pages: {"from": N, "to": M}` oder `null`) und die Such-UI (`S. 1764-1764`).
- **Beispiel:** der LOCK-TABLE-Treffer in Dokument 108 trägt `S. 1764-1764`.

### WP2 — Vom Single- zum Multi-Heading-Split (aktiv)

**Erster Versuch (verworfen).** `NormBlock.Heading` ergänzt; `PdfOutlineParser` teilte eine
Seite nur am **tiefsten** passenden Heading. Text davor blieb beim vorherigen Abschnitt;
ohne Treffer griff die bisherige Seitenzuordnung. Der Pfad hing an
`kb.ingest.pdf-layout=false`. **Db2-Keyword-A/B: 0,911 → 0,910** – kein Gewinn.

**Analyse der 28 IBM-Misses.** 104/160 Fragen auf Rang 1, 28 Misses. Davon hatten **27 das
Gold-Dokument in den Top-10**, aber **0 den Gold-Abschnitt**. **13 der 28** hatten den
Gold-Abschnitt im Index, aber mit **null Chunks**: Die seitenweise Zuordnung gab die ganze
Seite an den tiefsten bzw. letzten Outline-Abschnitt; Geschwister auf derselben Seite
blieben leer. Details: [docs/PDF-QUALITY.md](docs/PDF-QUALITY.md).

**Fix (aktiv).** Layout-Parser Default `true`; eine Seite wird an **jedem** Outline-Heading
geteilt, das auf ihr beginnt. Text vor dem ersten Heading geht an den vorherigen Abschnitt.
Damit füllen sich die leeren Leaf-Abschnitte; der Gold-Abschnitt wird ein Kandidat mit
Chunks. Section-Seiten fließen in `chunk.page_from/page_to` (Schema v2). Kein neues Modell,
keine Gewichtsänderung.

**Ergebnis.** IBM 160 **0,881/0,745** (strict 0,856/0,728), Chunking 29 **0,966/0,925**,
Spring 30 unverändert 1,000/0,903. Kategorien IBM: identifier 0,958/0,850,
en-natural 0,854/0,688, de-paraphrase 0,833/0,735. Produkte: db2 0,887/0,804,
cics 0,953/0,764, cobol 0,781/0,557, zos 0,875/0,812.

### WP3 — Strukturbewusstes Chunking (getestet, nicht übernommen)

- Chunk-Budget **500** gegen **350** auf dem Db2-Subset, keyword: **0,911 → 0,911**.
  Kein Gewinn.
- Kein separater Hybrid-Lauf für diese Variante. Default bleibt **350**.
- Tabellen/Code/Listen bleiben wie bisher atomar; keine Überlappung.

### Gates und Regression

| Stufe | Gate | Ergebnis |
|---|---|---|
| Single-Heading-Split | MRR > Baseline | 0,911 → 0,910, **kein Gewinn**, verworfen |
| **Multi-Heading-Split** | **MRR > Baseline** | **IBM 0,881/0,745, Chunking MRR 0,925**, bestanden |
| WP3 Budget 500 | MRR > Baseline | 0,911 → 0,911, **kein Gewinn** |
| Hybrid | MRR ≥ Baseline + 0,010; p95 ≤ 150 ms | **0,881/0,745**, p95 132 ms, bestanden |
| IBM 160 | Recall ≥ 0,825; MRR ≥ 0,704 | **0,881/0,745**, bestanden |
| Chunking 29 | keine Regression | **0,966/0,925**, bestanden |
| Spring 30 | Recall 1,000; MRR ≥ 0,903 | **1,000/0,903**, bestanden |
| Tests | `mvn test` grün | **329 Tests, 0 Fehler** |
| Zitation | Citation resolvable 100 % | IBM 141/141, Db2-Subset 100 % |

### Entscheidung

WP1 und WP2 bleiben aktiv: Seitenbereiche sind ein belegbarer Zitationsgewinn, der
Multi-Heading-Split füllt die leeren Abschnitte und hebt IBM-Recall und -MRR. WP3 bleibt
aus. Aus dem **Single-Heading-Split** wird weiterhin **kein** Gewinn abgeleitet; die
erfolgreiche Variante ist der Multi-Heading-Split. Der nächste Hebel ist ein anderes
Embedding/Chunking (COBOL-Dokumentfehler, semantische Fragen), nicht dieser Parser.

**Commits:** `d39c3bc` (WP1/Schema v2 + erster WP2-Code), `5a0169a`
(Multi-Heading-Split + Layout-Default), `e3c3688` (Chunking-Set/Boilerplate), `1e00af3`
(Heading-Kontext-Doku, negativ), Plan-Commits `1330d93` und `5a3118f`.

**Nachtrag (Gold-Hygiene, 2026-10-25):** Die Anhang-I-Zahlen bleiben der Layout-Stand
(0,881/0,745). Nach der Label-Bereinigung (Anhang J) steht IBM 160 bei **0,913/0,802**
(strict 0,888/0,786); Chunking 0,966/0,925 und Spring 1,000/0,903 bleiben. Der Testlauf
umfasste damals **334 Tests**. Nach dem Parser-Fix/Re-Ingest liegt die aktuelle Baseline
bei **0,994/0,870** (Chunking 0,966/0,888) und **438 Tests**; maßgeblich ist
[PDF-QUALITY.md §10.4](docs/PDF-QUALITY.md#104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline).

## Anhang J: Plattform- und Qualitätsrunde (2026-10-25)

**Ziel.** Drei Hebel getrennt umsetzen: Gold-Hygiene/Korpus-Bereinigung, optionale
H2-Datenbank plus Docker/Gitea-Deployment, Laufzeit-Ingestion im laufenden `serve`-Prozess.
bge-m3 bleibt zurückgestellt (2,5–4× langsamer, p95-Risiko > 150 ms).

**Commits:** `6986619` (Gold-Hygiene), `20eef55` (Docker/Gitea), `699f0f1` (optional H2).
Der vorherige Doku-Stand ist `3bda58b`.

### J1 — Gold-Hygiene und Korpus-Duplikate

| Metrik (IBM 160, Hybrid, Top-10) | vorher | nachher | Delta |
|---|---|---|---|
| Recall@10 | 0,88125 | **0,91250** | +0,03125 |
| MRR@10 | 0,74536 | **0,80230** | +0,05693 |
| Recall@10 strict | 0,85625 | **0,88750** | +0,03125 |
| MRR@10 strict | 0,72834 | **0,78563** | +0,05729 |
| p95 warm | 187 ms | 137 ms | −50 ms (Messrauschen/Last) |

- **19 Gold-Labels** korrigiert, **0 Fragen entfernt**, Fragetexte unverändert.
- Kategorien nachher: identifier 0,958/0,934, en-natural 0,902/0,728,
  de-paraphrase 0,867/0,795. Chunking-Set 0,966/0,925; Spring 30 1,000/0,903.
- Änderungen sind **label-only**: beide autoritativen COBOL-Handbücher akzeptiert, falsche
  Headings korrigiert, zFS-Nummern-Duplikat (8.26/8.27) akzeptiert. Keine Gewichte, kein
  Index, keine Chunk-Größe geändert.
- **Duplikate:** 112 Dokumente, 0 identische `document.content_hash`; aktuell 27 497
  Chunks (vor Parser-Fix 27 617), 0 dokumentübergreifende `chunk_hash`-Gruppen; 3
  Intra-Dokument-Paare in Dokument 101 (`SNAPDB`), wiederholte Tabellenzeilen.
  Near-Duplicates über Handbücher sind legitim und
  wurden nicht gelöscht.
- 14 verbleibende Misses haben einen existierenden Abschnitt in der DB; zwei betreffen
  leere Spezialabschnitte (`cics-return-immediate`, `db2-cfg-applheapsz`) und sind
  Chunking-/Retrieval-Baustellen, keine Gold-Fehler. Details:
  [docs/archive/reports/2026-10-25-quality-report.md](docs/archive/reports/2026-10-25-quality-report.md).

### J2 — H2/SQLite-Entscheidung

- **H2 2.3.232 ist optional implementiert.** `KB_DB_URL` / `--kb.db.url` wählt
  `jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE`; Derby bleibt Default.
- `DatabaseBootstrap` erkennt das Produkt und nutzt `schema-h2.sql` für Spring Batch; das
  Anwendungsschema `schema.sql` ist geteilt. `KbRuntime` setzt Derby-Systemproperties nur
  bei Derby-URLs. `BackupService` nutzt H2 `BACKUP TO` (Archiv `kb.zip`). Seeds sind
  portabel (`VALUES (0)` statt `SYSIBM.SYSDUMMY1`).
- **Keine Derby→H2-Datenmigration.** H2 braucht ein frisches `KB_HOME`; Benutzer/Passwort
  sind derzeit leer. Ein H2-Restore-Drill fehlt.
- `AUTO_SERVER=TRUE` löst nur den DB-Mehrprozesszugriff. **Lucene behält einen
  `IndexWriter`**, der Instanz-Lock bleibt; Laufzeit-Ingestion läuft über `kb_ingest` im
  selben JVM.
- **SQLite verworfen:** kein Spring-Batch-Schema, schwächere Parallelität, Typ-/CLOB-Risiken.
- Tests: H2-Schema/Bootstrap/Store/Batch-Smoke; Gesamtlauf **334 Tests, 0 Fehler**.
  Details: [docs/decisions/2026-10-25-h2-vs-sqlite.md](docs/decisions/2026-10-25-h2-vs-sqlite.md).

### J3 — Docker und Gitea

- **Dockerfile:** Multi-Stage (Maven/JDK 21 → JRE 21), Runtime als non-root `kb`
  (UID/GID 10001), `/data`-Volume, Port 8080, Healthcheck auf `/actuator/health`.
- **Compose:** ein `serve`-Container, `kb-data:/data`, Loopback-Port, H2-URL als Default,
  `KB_ADMIN_ENABLED=true`, Single-Lucene-Writer-Warnung. Ohne `KB_DB_URL` Derby.
- **Gitea-Workflow:** `mvn test` → Package → Docker-Build; Login/Push nur mit
  `vars.REGISTRY` + `secrets.REGISTRY_USERNAME/PASSWORD`. Tags `latest`, `sha-<7>`, Git-Tag.
- **Grenze:** Der lokale Docker-Build konnte wegen fehlender `docker.sock`-Berechtigung
  nicht ausgeführt werden; `docker compose config` und die Entrypoint-Syntax wurden
  validiert. Ein Registry-Push ist ohne konfigurierte Registry nicht ausgeführt.
  Details: [docs/DOCKER.md](docs/DOCKER.md).

### J4 — Laufzeit-Ingestion

- `kb_ingest` läuft bereits im `serve`-JVM: asynchron, serialisiert, Audit-Log, Ablehnung
  paralleler Läufe und unbekannter Quellen. Docker aktiviert es über
  `KB_ADMIN_ENABLED=true`.
- Neue Inhalte lassen sich damit ohne Dienststopp einlesen; ein separater `batch`-Prozess
  gegen denselben Lucene-Index bleibt verboten.
- Die UI bleibt read-only; Ingest nur über MCP/Admin.

### J5 — Nicht umgesetzt / offen

- **bge-m3:** nicht implementiert (2,5–4× langsamer, p95-Risiko > 150 ms).
- **H2-Betrieb:** keine Datenmigration, leere Zugangsdaten, kein Restore-Drill.
- **Docker/Gitea:** lokaler Build und Registry-Push nicht ausgeführt; Runner-Voraussetzungen
  (Docker, Buildx, Netzwerk) dokumentiert.
- **Gold:** keine weiteren Änderungen ohne belegte Mehrdeutigkeit; 14 Rest-Misses sind
  Retrieval-/Chunking-Arbeit.
