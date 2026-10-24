# Plan: Lokale Wissensbibliothek (RAG) mit Spring Batch, Derby und MCP

**Version:** 1.0 · **Datum:** 2026-10-23 · **Status:** Entwurf
**Arbeitstitel:** `kb` (Knowledge Base)

---

## 1. Ziel und Scope

Eine vollständig lokal betreibbare Wissensbibliothek für technische Dokumentation. Ein
Ingestionsprozess (Spring Batch) holt, parst, chunked und indiziert Dokumente. Ein MCP-Server
stellt die Suche für LLM-Clients (Claude Desktop, OpenCode, IDE-Assistenten) bereit.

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
2. Jede Antwort enthält eine **prüfbare Stelle** (`doc_id` + Zeilenbereich), nicht nur eine Behauptung.
3. Gegenprobe: ohne KB antwortet das Modell allgemein/falsch, mit KB nachweislich laut Handbuch.
4. Messbar über 60–100 Fragen mit erwartetem Abschnitt (`Recall@10`, `MRR`) plus 10 manuelle
   OpenCode-Sessions mit Abnahme durch dich.

### Nicht-Ziele (v1)

- Kein Multi-Tenant, keine Benutzerverwaltung, keine Web-Oberfläche.
- Kein Betrieb als verteiltes System, keine Cloud-Abhängigkeit (keine externe Vektor-DB).
- Keine generative Antwort-Synthese im Server. Der MCP-Server liefert **Belege**, das LLM formuliert.

---

## 2. Zentrale Architekturentscheidungen

### ADR-1: Derby ist System of Record, Lucene ist der Suchindex

**Problem.** Derby hat **keine** Volltextsuche (kein `MATCH`/`CONTAINS`, keine Tokenizer, kein
Ranking) und keinen Vektortyp. `LIKE '%begriff%'` ist ein Full Table Scan über CLOBs – bei
Millionen Chunks nicht tragfähig. Der alte Derby-Lucene-VTI ist tot (Lucene-2.x-Ära).

**Entscheidung.** Derby speichert Dokumente, Chunks, Embeddings und Metadaten. Apache Lucene 10
liegt als **abgeleiteter** Index daneben und macht BM25 + HNSW-Vektorsuche in einem Index.

**Konsequenz.** Lucene ist jederzeit aus Derby **neu baubar**. Damit ist Derby allein das Backup.
Es gibt genau eine Schreibtransaktion (Derby), der Index wird nachgezogen (Watermark-Verfahren,
siehe §7.4).

**Verworfene Alternativen.**
| Option | Warum nicht |
|---|---|
| Nur Derby + `LIKE` | Kein Ranking, O(n) pro Suche, keine Snippets, keine Vektoren |
| H2/SQLite statt Derby | Verletzt M1 |
| Externe Vektor-DB (Qdrant, Milvus) | Verletzt M8 (lokaler Dienst, zusätzlicher Betrieb) |
| Embeddings in Derby-BLOB + Brute-Force-Scan | 1 M Chunks × 384 dim = 1,5 GB Scan pro Query |
| Elasticsearch/OpenSearch | JVM-Dienst mit eigenem Heap, Overkill für Single-User |

### ADR-2: Ein JVM-Prozess (embedded Derby verträgt nur einen)

Embedded Derby sperrt das Datenbankverzeichnis über `db.lck`. Ein zweiter Prozess scheitert mit
`XSDB6` („Another instance of Derby may have already booted the database“).

**Entscheidung.** Batch und MCP-Server laufen in **einem** Spring-Boot-Prozess (`kb-daemon`).
Ingestion wird als Batch-Job im laufenden Prozess gestartet (CLI-Argument, Scheduler oder
Admin-Tool), nicht als separater Prozess.

**Folgen.**
- Ingestion läuft, während der MCP-Server antwortet → kurze Batch-Transaktionen, Batch-Schreiblast
  gedrosselt (`kb.ingest.write-pause-ms`).
- Cron/getrennte Skripte entfallen; stattdessen `systemd`-Timer, der den Daemon startet (Ingest-Modus).
- Sonderfall „nur Ingest, Daemon aus“: startet mit `--kb.mode=batch` und beendet sich danach.
- Fremdzugriff (DBeaver, `ij`): optional **Derby Network Server** im selben JVM
  (`derby.drda.startNetworkServer=true`, `127.0.0.1:1527`), Clients mit `derbyclient`.
  Standardmäßig **aus** (Angriffsfläche, Locks).

> **Wenn Derby nur „die DB ist, die ich kenne“ und keine harte Vorgabe ist:** H2 im File-Modus
> mit `AUTO_SERVER=TRUE` erlaubt **mehrere lokale Prozesse** auf derselben DB-Datei. Damit
> entfällt die Ein-JVM-Kopplung: Batch-CLI und MCP-Daemon werden unabhängig startbar, Abstürze
> des einen killen den anderen nicht. Der JDBC-Code bleibt zu ~95 % identisch, Spring Batch hat
> `schema-h2.sql`, Derby-Wissen ist übertragbar (beides SQL-92-nah).
> Preis: kein echter Gewinn bei der Suche (H2-FTS ist ein ungepflegtes Experiment, Vektoren gibt
> es nicht) – Lucene bleibt in **beiden** Fällen nötig.
> **Bleibt Derby gesetzt, gilt ADR-2 unverändert.**

### ADR-3: Offizielles MCP Java SDK statt Spring-AI-Starter

Spring AI 2.0 koppelt an Spring Boot 4.1, wo Derby bereits als deprecated markiert ist. Das
offizielle `io.modelcontextprotocol.sdk:mcp:2.1.0` ist unabhängig, MIT-lizenziert und reicht für
vier Tools. Wir bleiben auf **Spring Boot 3.5.x + Spring Batch 5.2.x** (Derby-Integration dort
noch vollständig, inkl. `schema-derby.sql`).

### ADR-4: Hybride Suche mit Reciprocal Rank Fusion

Reine Vektorsuche verliert exakte Identifier (`SQLCODE -803`, `DFHENTER`, `EXEC CICS`, `DFHCOMMAREA`).
Reines BM25 verliert Paraphrasen und deutsche Fragen über englische IBM-Handbücher.
→ BM25-Top-50 + HNSW-Top-50, Fusion per RRF (k=60), danach regelbasiertes Reranking.

**Stufung:** v1 fährt nur den BM25-Zweig (siehe ADR-7), die Fusion ist vorbereitet und wird in v2
aktiviert. Der Suchpfad bleibt derselbe Code – ein zusätzlicher `Ranker` in der Kette.

### ADR-5: Mehrsprachige Embeddings (ab v2)

Interne Fragen sind deutsch, IBM-Handbücher englisch. Ein englisches Modell (MiniLM) scheitert
cross-lingual. Default: **multilingual-e5-small** (384 dim, int8, ~120 MB, ONNX). Upgrade-Pfad:
**bge-m3** (1024 dim, ~560 MB int8) bei zu schwacher Recall. Bis dahin übernimmt die
Glossar-Expansion (`term_alias`) einen Teil der Übersetzung.

### ADR-6: Lucene ist eine Library, kein Dienst

Häufiges Missverständnis: „Lucene ist doch eine zweite Datenbank.“ Ist es nicht. Lucene ist eine
Reihe von JARs auf dem Classpath; der Index ist ein Verzeichnis mit Dateien, das der **eigene
Prozess** per `mmap` liest. Kein Port, kein Daemon, kein Container, kein eigenes DBMS, keine
zusätzliche Administration. Wenn Derby erlaubt ist, ist Lucene es ebenfalls – es ist technisch
vergleichbar mit einem `InputStream`.

Der Unterschied zu Derby: Lucene hat **kein Transaktionslog, kein Recovery, kein SQL**. Es ist
ausschließlich ein Suchindex, weshalb Derby die Rolle „System of Record“ behält (ADR-1).

### ADR-7: BM25 zuerst, Vektoren additiv

Vektorsuche ist eine **Qualitätsstufe**, keine Voraussetzung. Für technische Handbücher ist BM25
erstaunlich stark, weil die entscheidenden Suchbegriffe exakte Bezeichner sind (`SQLCODE -803`,
`DFHENTER`, `EXEC CICS LINK`, `MERGE statement`). Diese finden sich per Keyword zuverlässig und
per Embedding oft gar nicht.

**Entscheidung.** v1 = Derby + Lucene mit BM25 und Identifier-Boost, **ohne** ONNX, HNSW und
Embedding-Cache. v2 ergänzt die Vektorsuche additiv. Das Datenmodell (`embedding`, `vec`) ist
bereits vorbereitet, es wird nichts umgebaut – nur eingeschaltet.

**Folgen.** Kein Modell-Download, kein 120-MB-ONNX-Stack, ~40 % weniger Code, Index ~5× kleiner,
Ingestion ~10× schneller. Erst messen (Evaluationsset), dann erweitern.

### Verworfene Alternativen (Übersicht)

| # | Architektur | Skala | p95 | RAM | Start | Urteil |
|---|---|---|---|---|---|---|
| **A** | Derby + **Lucene-Dateien** (gewählt) | 1 M+ Chunks | < 150 ms | 2–3 GB | 3 s | **gewählt** |
| B | Derby als **invertierter Index** (`term`/`posting`-Tabellen) | ~50 k Chunks | 50–300 ms | 1 GB | 3 s | Notlösung, wenn keine Zusatzdateien erlaubt sind |
| C | Derby + **In-Memory-Index** beim Start | ~200 k Chunks | < 100 ms | 2–3 GB | 30–60 s | bei 30 k+ Seiten unrealistisch (Startzeit, Heap) |
| D | Derby nur Metadaten + **Markdown-Dateien** | 10 k+ | 10–50 ms | klein | 1 s | gut für selbst gepflegte Notizen, nicht für fremde Handbücher |
| E | **Kein Server**: kuratierte Dateien + `AGENTS.md` | < 500 Seiten | 0 ms | – | – | für den Start sinnvoll, skaliert nicht auf IBM |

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
                       │  │ Derby (SoT)    │    │ Lucene 10 Index  │  │
                       │  │ data/derby     │    │ data/lucene      │  │
                       │  └────────────────┘    └──────────────────┘  │
                       └──────────────────────────────────────────────┘
                                  │
                                  ▼
                        data/raw  (content-addressed Blobs)
```

### Laufzeit-Topologie

| Modus | Start | Verhalten |
|---|---|---|
| `serve` (Default) | `java -jar kb.jar` | MCP auf `127.0.0.1:8080/mcp`, Scheduler aktiv, Admin-Tools aktiv |
| `batch` | `java -jar kb.jar --kb.mode=batch --kb.job=ingest --kb.source=confluence` | Job läuft, Prozess endet danach (Exit-Code = Job-Status) |
| `rebuild-index` | `java -jar kb.jar --kb.mode=rebuild-index` | Lucene-Index aus Derby neu bauen, atomarer Verzeichnis-Swap |
| `stdio` (Fallback) | `java -jar kb.jar --kb.mcp.transport=stdio` | MCP über stdin/stdout; **stdout bleibt JSON-RPC-rein**, Logs → Datei/stderr |

---

## 4. Technologie-Stack

| Baustein | Version | Artefakt | Zweck |
|---|---|---|---|
| JDK | 21 (LTS) | – | Sprachlevel, Virtual Threads |
| Spring Boot | 3.5.16 | `spring-boot-starter-parent` | Container, Config |
| Spring Batch | 5.2.6 | `spring-boot-starter-batch` | Ingestion-Pipeline |
| Apache Derby | 10.17.1.0 | `org.apache.derby:derby`, `derbyshared` | System of Record |
| Derby Network Server | 10.17.1.0 | `org.apache.derby:derbynet`, `derbyclient` | optional, Fremdzugriff |
| Apache Lucene | 10.5.2 | `lucene-core`, `lucene-analysis-common`, `lucene-queryparser`, `lucene-highlighter`, `lucene-sandbox` | BM25 + HNSW |
| MCP Java SDK | 2.1.0 | `io.modelcontextprotocol.sdk:mcp` | MCP-Server |
| ONNX Runtime | 1.31.0 | `com.microsoft.onnxruntime:onnxruntime` | Embedding-Inferenz (**nur v2**) |
| Tokenizer | 0.39.0 | `ai.djl.huggingface:tokenizers` | WordPiece für e5 (**nur v2**) |
| PDFBox | 3.0.7 | `org.apache.pdfbox:pdfbox` | PDF-Extraktion |
| jsoup | 1.21.1 | `org.jsoup:jsoup` | HTML-Extraktion |
| Jackson | via Boot | `jackson-databind` | JSON (Confluence, Config) |
| Caffeine | via Boot | `com.github.ben-manes.caffeine:caffeine` | Query-Cache |
| Micrometer | via Boot | `spring-boot-starter-actuator` | Metriken/Health |
| JUnit 5 + AssertJ | via Boot | `spring-boot-starter-test`, `spring-batch-test` | Tests |

**Bewusst nicht:** Spring AI (Versionskopplung), Tika (PDFBox+jsoup reichen, Tika zieht 100+ MB),
Tabula (pinnt PDFBox 2 → Klassenkonflikt; Tabellen stattdessen per Koordinaten-Clustering oder
separater Prozess), LangChain4j (nur für Modell-Download; ONNX direkt ist schlanker und
kontrollierbarer).

---

## 5. Datenmodell (Derby)

Konventionen: `BIGINT GENERATED ALWAYS AS IDENTITY` als PK, `CLOB` für Fließtext,
`CHAR(64)` für SHA-256-Hex, Zeitstempel in UTC, keine Derby-spezifischen Typen
(portabel für spätere Migration).

```sql
-- 1) Quelle (Web-Crawl, Confluence-Space, Dateiverzeichnis)
CREATE TABLE source (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  kind          VARCHAR(32)  NOT NULL,      -- PUBLIC_WEB | CONFLUENCE | PDF_DIR | HTML_DIR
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
  mime          VARCHAR(100),
  license_tag   VARCHAR(32)  NOT NULL,
  content_hash  CHAR(64)     NOT NULL,      -- SHA-256 des normalisierten Textes
  etag          VARCHAR(256),
  last_modified VARCHAR(64),
  raw_path      VARCHAR(1000),              -- Blob in data/raw/<sha256[0:2]>/<sha256>
  rev           BIGINT       NOT NULL,      -- monoton, Watermark für Lucene
  status        VARCHAR(16)  NOT NULL,      -- ACTIVE | DELETED | FAILED
  fetched_at    TIMESTAMP    NOT NULL,
  updated_at    TIMESTAMP    NOT NULL,
  CONSTRAINT uq_document UNIQUE (source_id, external_id)
);
CREATE INDEX ix_document_rev     ON document (rev);
CREATE INDEX ix_document_product ON document (product, product_ver);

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
  CONSTRAINT uq_chunk UNIQUE (doc_id, ordinal)
);
CREATE INDEX ix_chunk_doc ON chunk (doc_id);
CREATE INDEX ix_chunk_hash ON chunk (chunk_hash);

-- 5) Embedding-Cache (dedupliziert identische Chunks über Produkte hinweg)
CREATE TABLE embedding (
  chunk_hash    CHAR(64) NOT NULL,
  model         VARCHAR(64) NOT NULL,       -- 'multilingual-e5-small'
  dim           INT NOT NULL,
  vector        BLOB NOT NULL,              -- float32 little-endian, dim*4 Bytes
  created_at    TIMESTAMP NOT NULL,
  CONSTRAINT uq_embedding PRIMARY KEY (chunk_hash, model)
);

-- 6) Index-Watermark: Kopplung Derby ↔ Lucene
CREATE TABLE index_state (
  id            INT NOT NULL PRIMARY KEY,   -- immer 1
  derby_rev     BIGINT NOT NULL,            -- letzte in Lucene bestätigte document.rev
  lucene_gen    BIGINT NOT NULL,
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
  latency_ms    INT
);

-- 8) Domänen-Glossar für Query-Expansion (deutsch → englisch)
CREATE TABLE term_alias (
  term_de       VARCHAR(200) NOT NULL,
  term_en       VARCHAR(200) NOT NULL,
  product       VARCHAR(64),
  CONSTRAINT uq_term_alias UNIQUE (term_de, term_en, product)
);
```

**Warum Embeddings in Derby?** Lucene bleibt ein reiner Derived Index. Ein Rebuild kostet dann
keine erneute Inferenz (bei 500 k Chunks wären das ~1,5 h CPU). Speicherkosten: 384 × 4 B =
1,5 KB/Chunk → 1 M Chunks ≈ 1,5 GB. Derby-BLOBs dieser Größe sind unkritisch, solange sie
**nicht** gescannt werden (Zugriff nur per PK beim Index-Aufbau).

---

## 6. Ingestion: Spring Batch

### 6.1 Job-Struktur

```
ingestJob
 ├── discoverStep        (Tasklet)      Quellen enumerieren → doc_ref (MERGE, idempotent)
 ├── changedDecider      (Decider)      irgendwas geändert? sonst JobEnde
 ├── fetchStep           (Chunk 1–5)    HTTP/Datei lesen, Hash + ETag prüfen → raw blob
 ├── parseStep           (Chunk 5–20)   PDF/HTML/Confluence → normalisierter Text + sections
 ├── chunkStep           (Chunk 20–50)  struktur-basiertes Splitting → chunk-Zeilen
 ├── embedStep           (Chunk 16–32)  fehlende Embeddings berechnen (cache-first)
 └── indexStep           (Tasklet)      Lucene-Upserts + commit + Watermark setzen
```

**Idempotenz.** Jeder Schritt ist wiederholbar:
- `discover`: `MERGE` auf `(source_id, external_id)`.
- `fetch`: bedingtes GET (`If-None-Match`, `If-Modified-Since`) → 304 oder gleicher
  `content_hash` ⇒ Status `UNCHANGED`, alle Folgeschritte überspringen.
- `parse`: `doc_version` = `content_hash`. Sections/Chunks des Dokuments werden in **einer**
  Transaktion gelöscht und neu eingefügt.
- `embed`: `embedding` ist per `(chunk_hash, model)` dedupliziert; nur fehlende Zeilen werden
  berechnet.
- `index`: `updateDocument(Term("id", chunkId))` → Upsert. Löschen per `deleteDocuments(Term("doc_id", …))`.

**At-least-once.** Spring Batch garantiert Zustellung nur bis zum Commit. Ein Crash nach
DB-Write, aber vor Metadata-Commit, wiederholt den Chunk. Alle Writer sind daher Upserts,
abgesichert durch Unique-Constraints.

**Fehlertoleranz.**
```java
step.faultTolerant()
    .skipLimit(50).skip(MalformedDocumentException.class)
    .retryLimit(3).retry(IOException.class).retry(HttpServerErrorException.class)
    .backOffPolicy(new ExponentialBackOffPolicy(1000, 2.0, 10_000));
```
Retry nur bei 408/429/5xx. 4xx (außer 429) ⇒ Skip, nie Retry. Übersprungene Items landen in
`skipped_item` (eigene Tabelle) für manuelle Nacharbeit.

**Commit-Intervalle (Startwerte).** fetch 1–5, parse 5–20 (PDF > 10 MB: 1), chunk 20–50,
embed 16–32, Lucene-Commit alle 5 000 Chunks.

### 6.2 JobRepository auf Derby

Spring Batch liefert `org/springframework/batch/core/schema-derby.sql`; Boot erkennt die Plattform
`derby` automatisch. Derby braucht keine Sequences – die `BATCH_*_SEQ`-Tabellen nutzen
`DerbyMaxValueIncrementer`. `ExecutionContext` wird als `CLOB` serialisiert (unterstützt).

```yaml
spring:
  batch:
    jdbc:
      initialize-schema: always        # bei Derby zwingend (auch im Network-Server-Modus)
      isolation-level-for-create: READ_COMMITTED   # Default SERIALIZABLE → Lock-Timeouts
      max-varchar-length: 2500
    job:
      enabled: false                   # Jobs nur explizit starten
```

### 6.3 Quellen-Connectoren

| Quelle | Zugriff | Besonderheiten |
|---|---|---|
| **Spring Boot Docs** | Git-Clone der AsciiDoc-Quellen (`documentation/spring-boot-docs/src/docs/antora`), Nav-Datei als Reihenfolge | Beste Qualität: Struktur, Code-Blöcke, Apache-2.0. Fallback: HTML-Crawl über `sitemap.xml`, 1 req/s (`crawl-delay: 1`) |
| **IBM Docs (Db2, CICS, COBOL, z/OS)** | Pro Produkt `https://www.ibm.com/docs/en/{lib}/0/sitemap.xml`; bevorzugt **IBM Documentation Offline** (Login, EULA) als manueller Import | `ibm.com/docs` blockt Bots (403). **Nicht umgehen.** Keine offizielle API (`/docs/api` per robots.txt gesperrt). Alternative: IBM Redbooks (PDF/EPUB, frei, aber copyrighted) |
| **Confluence** | REST v2: `/wiki/api/v2/pages?space-id=…&body-format=storage&limit=250&cursor=…`; inkrementell per CQL `lastmodified >= "…"` | `body.storage` (kanonisch) statt `body.view`; Cursor aus `_links.next`; 429 + `Retry-After` respektieren; max. 2–4 parallel; PAT nur bei Data Center/Server |
| **Interne PDFs** | Verzeichnis-Manifest (`*.pdf` + `.meta.json` optional) | PDFBox 3 `Loader.loadPDF`, `setSortByPosition(true)`; **Outline/Bookmarks als Heading-Hierarchie**, Fallback `Page N` (§6.5); Scans (< 100 Zeichen/Seite) → OCR-Flag, nicht automatisch OCR |
| **Interne HTMLs** | Verzeichnis oder Intranet-URL + Sitemap | jsoup mit seitenspezifischem Selektor (`article`, `main`, `[role=main]`), Boilerplate entfernen |

**Änderungserkennung.** Priorität: `ETag` → `Last-Modified` → `content_hash`. Confluence
zusätzlich `version.number`; wöchentlicher ID-Sweep erkennt gelöschte Seiten (→ `status=DELETED`).

### 6.4 Normalisierung

Ein gemeinsames Zwischenformat entkoppelt Parser von Chunker:

```java
record NormDoc(String title, String product, String version, String lang,
               String licenseTag, List<NormSection> sections) {}

record NormSection(int level, String heading, String anchor,
                   Integer pageFrom, Integer pageTo, List<NormBlock> blocks) {}

sealed interface NormBlock permits Prose, Code, Table, ListBlock, Admonition {}
```

Regeln:
- Unicode NFKC, Ligaturen auflösen (`ﬁ` → `fi`), Silbentrennung am Zeilenende zusammenführen.
- Wiederkehrende Kopf-/Fußzeilen entfernen (Texte, die auf > 60 % der Seiten in gleicher
  y-Position auftreten).
- Code-Blöcke: `Element.wholeText()` (nicht `.text()` – das zerstört Einrückung), Sprache aus
  `class="language-*"` bzw. Confluence-Makro `ac:name="code"`.
- Tabellen: als Markdown mit Kopfzeile; Header bei Seitenumbruch wiederholen.
- Inhaltsverzeichnisse, Feedback-Formulare, Sprachwähler, Breadcrumbs verwerfen.

### 6.5 PDF-Outline/Bookmarks als Heading-Pfad

**Problem.** Der aktuelle PDF-Parser erzeugt pro Seite genau eine Level-1-Section
(`"Page N"`). Damit ist `heading_path` bei PDFs wertlos: Der Boost 2.0 aus §7.1 greift nie,
Snippets zeigen nur Seitenzahlen, `kb_get_document` kann nicht nach Kapiteln navigieren, und
das Evaluationsset kann keine Abschnittsziele prüfen. Gleichzeitig liefern die IBM-Handbücher
(Db2, CICS, COBOL, z/OS) und die meisten Redbooks eine vollständige PDF-Outline mit Kapitel-,
Abschnitts- und Unterabschnittstiteln.

**Entscheidung.** Die PDF-Outline ist die primäre Heading-Quelle. Nur wenn eine PDF keine
brauchbare Outline hat, bleibt es beim bisherigen `Page N`-Fallback. Das Datenmodell ändert
sich nicht: `NormSection.level`, `heading`, `anchor`, `pageFrom`, `pageTo` und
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
   tiefsten Outline-Eintrag, der auf dieser Seite beginnt; bei mehreren Einträgen auf
   derselben Seite (z. B. Kapitel und erster Abschnitt) gewinnt der letzte/detiefste.
3. Fehlende Vorfahren werden als **leere Sections** eingefügt (`blocks = []`). Sie erzeugen
   keine Chunks (`StructureAwareChunker` überspringt sie), halten aber den Heading-Stack von
   `HeadingPaths` intakt. Ohne sie würde ein Sprung von Level 1 auf Level 3 die Kapitelzeile
   verlieren.
4. Seiten ohne Outline-Treffer (Cover, Index, Lücken) bleiben `Page N` auf Level 1. Es werden
   keine Kapitel erfunden.
5. `page_from`/`page_to` werden erstmals wirklich gefüllt; die bestehende Section-Tabelle
   trägt sie bereits.

**Beispiel.** Outline `SQL Reference > Statements > LOCK TABLE` auf Seite 412 ergibt:

```
document.title = "IBM Db2 V11.5: SQL Reference"
section[..] level=2 heading="Statements"           blocks=[]      page 400..500
section[..] level=3 heading="LOCK TABLE"           blocks=[...]   page 412..412
heading_path = "IBM Db2 V11.5: SQL Reference > Statements > LOCK TABLE"
```

`SQL Reference` als Level-1-Outline-Titel wird unterdrückt, weil er den Dokumenttitel
wiederholt.

**Konsequenzen.**

- **Chunk-Hash ändert sich**, weil `chunk_hash = SHA-256(text + heading_path + product)`.
  Bestehende PDF-Embeddings werden zu Cache-Misses. Nach dem Rollout ist ein
  `--kb.full-rescan=true` für die PDF-Quellen plus `--kb.mode=rebuild-index` nötig;
  bei ~30 k IBM-Chunks sind das ca. 80 min auf 4 Kernen.
- **Kein Schema-Umbau.** `section`, `chunk`, Lucene-Felder bleiben unverändert.
- **Qualität ist PDF-abhängig.** Manche Handbücher haben nur Kapitel-Bookmarks, andere
  gar keine. Der Fallback bleibt Pflicht, kein harter Fehler.
- **Grenzen.** Outline-Titel sind Fremdtext (normalisieren, kein HTML); `heading_path`
  bleibt bei 2000 Zeichen gekappt; Seitenbereiche können bei kaputten Zielen falsch sein,
  dann greift der Seiten-Fallback.
- **Zitation.** Kurzfristig bleibt `[doc_id:Lx-Ly]`; die jetzt korrekten
  `page_from`/`page_to` ermöglichen später `[doc_id:S. 412]` bzw. Deep-Links.

**Akzeptanzkriterien.**

- [ ] Fixture-PDF mit 3-Ebenen-Outline liefert die erwarteten `heading_path`-Werte und
      Seitenbereiche; leere Vorfahren erzeugen keine Chunks.
- [ ] PDF ohne Outline, mit defekten Zielen und mit doppelten Titeln fällt sauber zurück
      bzw. disambiguiert über den Pfad.
- [ ] Zweiter Ingestion-Lauf ist idempotent (keine neuen Chunks/Revisionen).
- [ ] `questions-ibm.yaml` (Produktfilter, Hybrid) verbessert MRR@10 von 0,703 auf
      **≥ 0,80**, Recall@10 bleibt 1,000.
- [ ] Stichprobe pro Produkt (Db2, CICS, COBOL, z/OS): Heading-Pfad und Seitenbereich
      stimmen bei mindestens drei zufälligen Kapiteln.

**Test.** `PdfOutlineParserTest` erzeugt zur Laufzeit ein kleines PDF mit
`PDDocumentOutline`/`PDOutlineItem` (kein Binär-Fixture im Repo) und prüft Hierarchie,
Fallback, defekte Ziele und Seitengrenzen.

---

## 7. Suche und Index

### 7.1 Lucene-Schema pro Chunk

| Feld | Typ | Zweck |
|---|---|---|
| `id` | `StringField` (stored) | `chunkId`, stabiler Primary Key |
| `doc_id` | `LongPoint` + `NumericDocValues` | Filter, Gruppierung |
| `product`, `product_ver`, `source_kind`, `license_tag`, `lang` | `StringField` | Facetten/Filter |
| `title` | `TextField` (stored) | Boost 3.0 |
| `heading_path` | `TextField` (stored) | Boost 2.0 |
| `body` | `TextField` | Boost 1.0, `StandardAnalyzer` (kein Stemming → Identifier bleiben intakt) |
| `body_stemmed` | `TextField` | `EnglishAnalyzer`, Recall-Reserve, Boost 0.5 |
| `identifiers` | `StringField` (mehrfach) | exakte Treffer für `SQLCODE`, `DFH*`, `EXEC CICS` |
| `vec` | `KnnFloatVectorField(dim=384, COSINE)` | Vektorsuche |
| `rev` | `NumericDocValuesField` | Konsistenzprüfung gegen Derby |
| `ord` | `IntPoint` | Sortierung innerhalb Dokument |

Bei PDFs kommt `heading_path` aus der PDF-Outline (Kapitel > Abschnitt > Unterabschnitt,
§6.5). Nur ohne brauchbare Outline bleibt der bisherige `Page N`-Pfad. Damit greift der
`heading_path`-Boost 2.0 auch für Handbücher.

`MMapDirectory`, ein `IndexWriter` pro JVM (`write.lock` schützt zusätzlich), `SearcherManager`
mit `applyAllDeletes=true` für Near-Real-Time (Refresh nach jedem Batch, nicht pro Dokument).

### 7.2 Query-Pipeline

```
query
  ├─ Normalisieren (trim, NFKC, Länge ≤ 512)
  ├─ Identifier-Erkennung (Regex: SQLCODE -?\d+, [A-Z]{3,8}[0-9]{0,4}, EXEC CICS …)
  │    → exakter Boost 4.0 auf identifiers
  ├─ Glossar-Expansion (term_alias, deutsch → englisch, nur wenn Sprache ≠ Korpussprache)
  ├─ BM25-Teil:  MultiFieldQueryParser (title^3, heading_path^2, body^1, body_stemmed^0.5)
  │    + Filter (product, license_tag, lang) → Top 50
  ├─ Vektor-Teil: (v2) Embedding der Query ("query: " Präfix bei e5) → KnnFloatVectorQuery → Top 50
  ├─ Fusion:     (v2) RRF, score = Σ 1/(60 + rank_i)   |  v1: BM25-Score + Identifier-Boost
  ├─ Diversität: max. 2 Chunks pro Dokument, MMR (λ=0.7) gegen Redundanz
  └─ Snippet:    UnifiedHighlighter (BM25-Treffer) / Satzfenster (reine Vektortreffer)
```

### 7.3 Performance-Konzept

| Hebel | Maßnahme | Erwartung |
|---|---|---|
| Lesepfad | `MMapDirectory`, OS-Page-Cache, `-Xmx4g` | Index bis 4 GB ohne Heap-Druck |
| Vektorindex | HNSW `M=16`, `beamWidth=100`; optional int8-Skalarquantisierung | ~1,7 KB/Chunk float32, ~0,5 KB int8 |
| NRT | `SearcherManager.maybeRefreshBlocking()` nach Batch | Sichtbarkeit in ms, kein fsync pro Doc |
| Cache | Caffeine: 5 000 Queries, TTL 5 min, Invalidation bei Index-Commit | Wiederholungsfragen ~0 ms |
| Derby | 16-KB-Pages, `pageCacheSize=32768` (~512 MB), `PreparedStatement`, Read-Only-Pool | 5–15 ms pro Dokument-Lookup |
| Derby-Locks | kurze Transaktionen, `isolation=READ_COMMITTED`, Batch gedrosselt | keine Timeouts im Serve-Betrieb |
| Batch | 4–8 virtuelle Threads nur im Fetch (HTTP-gebunden), CPU-Schritte sequenziell begrenzt | Netzwerk wartet, CPU skaliert |
| Embedding | Batch 32, 4 Threads, ONNX `intra_op_num_threads=4` | ~40–80 Chunks/s auf 4 Kernen |
| Start | AppCDS (`-XX:SharedArchiveFile`), Lazy-Init, Index-Warmup | Serve-Start < 3 s |
| Payload | Snippets auf 300 Token begrenzt, `top_k` ≤ 20 | MCP-Antwort < 4 KB |

**Zielwerte (Akzeptanzkriterien):**

| Metrik | Ziel |
|---|---|
| p95 Latenz `kb_search` (1 M Chunks, warm) | < 150 ms |
| p95 Latenz `kb_get_document` | < 60 ms |
| Kaltstart bis erste erfolgreiche Suche | < 5 s |
| Speicher (RSS, Serve-Modus) | < 2,5 GB |
| Indexgröße pro 100 k Chunks | ~250–400 MB |
| Recall@10 auf goldenem Fragenset | ≥ 0,85 |
| MRR@10 | ≥ 0,70 |

### 7.4 Konsistenz Derby ↔ Lucene

Es gibt **kein XA** zwischen Derby und Lucene → bewusst eventual consistency mit klarer Regel:

1. Derby-Commit **zuerst** (Zeile + `rev`).
2. Lucene `updateDocument` danach; `commit()` im Batch-Intervall.
3. Bei Start: `SELECT … FROM document WHERE rev > :lastConfirmedRev` → Replay.
4. Nach jedem Lucene-Commit: `index_state` fortschreiben (`derby_rev`, `lucene_gen`).
5. Ghost-Dokumente sind ausgeschlossen, weil Lucene nie vor Derby committed.
6. Verwaiste Chunks (Dokument gelöscht): `deleteDocuments(Term("doc_id", id))`.

**Voll-Rebuild** (bei Verdacht auf Drift, Modellwechsel, Format-Upgrade):
`--kb.mode=rebuild-index` schreibt in `data/lucene.new`, committet, tauscht das Verzeichnis
atomar (Rename), startet Suche neu. Bei 1 M Chunks ca. 5–10 min (ohne Neu-Embedding).

---

## 8. MCP-Server

Transport: **Streamable HTTP** auf `127.0.0.1:8080/mcp` (ein langlebiger JVM, kein Start pro
Client-Session). Optional stdio.

### 8.1 Tool-Oberfläche

| Tool | Argumente | Zweck |
|---|---|---|
| `kb_search` | `query`*, `top_k`=8 (1–20), `mode`=`hybrid\|keyword\|vector`, `product?`, `lang?`, `max_snippet_tokens`=300 | Primäre Suche |
| `kb_get_document` | `doc_id`*, `section_ordinal?`, `max_tokens`=2000 | Treffer vertiefen, Zitatkontext |
| `kb_list_sources` | `limit`=50, `cursor?` | Verfügbare Quellen/Produkte entdecken |
| `kb_stats` | – | `docs`, `chunks`, `indexed_at`, `model`, `sources[]` |
| `kb_ingest` | `source`*, `full_rescan`=false | **Admin**, nur im `serve`-Modus mit `kb.admin.enabled=true`; startet Batch-Job asynchron, liefert `executionId` |

Bewusst **kein** `ask_kb`: Der Server liefert Belege, die Synthese macht der Client. Das hält
Latenz, Kosten und Zitierbarkeit unter Kontrolle.

### 8.2 Antwortformat

Textblock (menschenlesbar) **und** `structuredContent`:

```json
{
  "query": "Wie sperre ich eine Db2-Tabelle explizit?",
  "hits": [{
    "id": "db2:SSEPGG_11.5.0:sqlref-lock-table:3",
    "doc_id": 10422,
    "title": "LOCK TABLE statement",
    "uri": "https://www.ibm.com/docs/en/SSEPGG_11.5.0?topic=statements-lock-table",
    "product": "db2",
    "version": "11.5",
    "score": 0.0312,
    "snippet": "LOCK TABLE table-name IN EXCLUSIVE MODE acquires an exclusive lock ...",
    "highlight_spans": [[0, 10], [31, 40]],
    "heading_path": "Db2 11.5 > SQL Reference > Statements > LOCK TABLE",
    "lines": {"start": 42, "end": 58},
    "citation": "[db2/sqlref/lock-table:L42-L58]"
  }],
  "total_matches": 37,
  "returned": 1,
  "truncated": false,
  "next_cursor": null,
  "retrieved_at": "2026-10-23T18:04:11Z"
}
```

Regeln: `additionalProperties:false`; `readOnlyHint:true`, `idempotentHint:true`,
`openWorldHint:false`; Tool-Beschreibung enthält die Zitier-Anweisung
(„Cite every claim as `[doc_id:Lx-Ly]`“).

### 8.3 Client-Konfiguration

```jsonc
// OpenCode (opencode.json) – bevorzugt: langlebiger HTTP-Server
{ "mcp": { "kb": { "type": "remote", "url": "http://127.0.0.1:8080/mcp" } } }

// Claude Desktop (stdio-Fallback)
{
  "mcpServers": {
    "kb": {
      "command": "/usr/bin/java",
      "args": ["-jar", "/opt/kb/kb.jar", "--kb.mcp.transport=stdio"],
      "env": { "KB_HOME": "/var/lib/kb" }
    }
  }
}
```

Bei stdio: **stdout ausschließlich JSON-RPC.** Logback-Appender auf Datei/stderr umbiegen,
Spring-Banner aus. Ein einziger Log-Satz auf stdout bricht das Framing.

Sicherheit: Bindung an `127.0.0.1`, optional Bearer-Token (`kb.mcp.token`), `kb.admin.enabled`
default `false`.

---

## 9. Konfiguration

```yaml
kb:
  home: ${KB_HOME:./data}
  mode: serve                 # serve | batch | rebuild-index | stdio
  db:
    url: jdbc:derby:${kb.home}/derby/kb;create=true
    page-cache-pages: 32768   # 32768 * 16 KB ≈ 512 MB
    network-server:
      enabled: false
      port: 1527
  index:
    path: ${kb.home}/lucene
    commit-interval-docs: 5000
    refresh-interval-ms: 1000
  embedding:
    model: multilingual-e5-small
    dim: 384
    onnx-path: ${kb.home}/models/multilingual-e5-small.onnx
    tokenizer-path: ${kb.home}/models/tokenizer.json
    batch-size: 32
    threads: 4
    query-prefix: "query: "
    passage-prefix: "passage: "
  search:
    bm25-top-k: 50
    vector-top-k: 50
    rrf-k: 60
    max-chunks-per-doc: 2
    mmr-lambda: 0.7
  ingest:
    max-parallel-fetches: 6
    write-pause-ms: 20
    user-agent: "kb-ingest/1.0 (internal knowledge base; contact: ops@example.org)"
  mcp:
    transport: streamable-http
    host: 127.0.0.1
    port: 8080
    path: /mcp
    token: ${KB_MCP_TOKEN:}
  admin:
    enabled: false

spring:
  datasource:
    url: ${kb.db.url}
    driver-class-name: org.apache.derby.jdbc.EmbeddedDriver
    hikari:
      maximum-pool-size: 8
      minimum-idle: 2
  batch:
    job.enabled: false
    jdbc:
      initialize-schema: always
      isolation-level-for-create: READ_COMMITTED
  threads.virtual.enabled: true

server:
  address: 127.0.0.1
  port: 8080

management:
  endpoints.web.exposure.include: health,info,metrics
```

JVM-Start:
```
java -Xms2g -Xmx4g -XX:+UseG1GC \
     -XX:SharedArchiveFile=data/kb.jsa \
     -Dderby.storage.pageSize=16384 \
     -Dderby.storage.pageCacheSize=32768 \
     -Dderby.language.statementCacheSize=500 \
     -jar kb.jar
```

> **Reihenfolge beachten:** `derby.storage.pageSize` muss **vor** dem ersten `CREATE TABLE`
> gesetzt sein, es ist pro Conglomerate persistent. Ein späterer Wechsel erfordert einen
> Neuaufbau der Datenbank.

---

## 10. Projektstruktur

Ein Maven-Modul, Package-by-Feature. (Getrennte Deployables würden das Embedded-Derby-Limit
verletzen; eine spätere Aufteilung bleibt möglich, siehe ADR-2.)

```
kb/
├── pom.xml
├── PLAN.md
├── src/main/java/org/example/kb/
│   ├── KbApplication.java              # Mode-Switch: serve | batch | rebuild-index | stdio
│   ├── config/                         # Derby, Lucene, Embedding, MCP, Batch-Config
│   ├── domain/                         # Records: NormDoc, NormSection, NormBlock, Chunk, SearchHit
│   ├── store/                          # JDBC-Repositories (Document, Chunk, Embedding, IndexState)
│   ├── index/                          # LuceneIndexer, SearcherManager-Halter, HybridSearcher, RrfFusion
│   ├── embed/                          # OnnxEmbeddingModel, Tokenizer, VectorCodec
│   ├── ingest/
│   │   ├── discover/                   # Sitemap-, Confluence-, Filesystem-Discovery
│   │   ├── fetch/                      # HttpFetcher (ETag/304), FileFetcher, BlobStore
│   │   ├── parse/                      # PdfParser, HtmlParser, ConfluenceStorageParser, AsciiDocParser
│   │   ├── chunk/                      # StructureAwareChunker, TokenCounter
│   │   └── batch/                      # Job/Step-Definitionen, Policies
│   ├── mcp/                            # ToolSpecifications, Transport-Setup, Response-Mapping
│   └── ops/                            # Backup, Rebuild, Metrics, HealthIndicator
├── src/main/resources/
│   ├── application.yml
│   ├── db/schema.sql
│   └── db/seed-term-alias.sql
└── src/test/java/...                   # Unit, Batch-Job-Tests, MCP-Contract-Tests, Recall-Eval
```

### Datenverzeichnis

```
data/
├── derby/kb/                # System of Record
├── lucene/                  # abgeleiteter Index (jederzeit löschbar)
├── raw/ab/cd/<sha256>       # content-addressed Originale (optional, für Re-Parsing)
├── models/                  # ONNX + tokenizer.json
├── backup/                  # SYSCS_BACKUP_DATABASE-Ziele
└── logs/
```

---

## 11. Betrieb

### Kommandos

```bash
# Daemon starten (MCP + Scheduler)
java -jar kb.jar

# Einmal-Ingestion, Daemon gestoppt
java -jar kb.jar --kb.mode=batch --kb.job=ingestJob --kb.source=confluence

# Nur eine Quelle vollständig neu scannen
java -jar kb.jar --kb.mode=batch --kb.job=ingestJob --kb.source=ibm-db2 --kb.full-rescan=true

# Index aus Derby neu bauen (ohne Neu-Embedding)
java -jar kb.jar --kb.mode=rebuild-index

# Backup (bei laufendem Daemon, nicht blockierend)
java -jar kb.jar --kb.mode=backup --kb.backup-dir=/backup/kb-2026-10-23
```

### Backup-Strategie

1. `CALL SYSCS_UTIL.SYSCS_BACKUP_DATABASE('/backup/kb-YYYY-MM-DD')` – online, ohne Downtime.
2. Lucene **nicht** mitsichern. Nach Restore wird der Index aus Derby neu gebaut
   (`rebuild-index`), das eliminiert jede Cross-Store-Inkonsistenz.
3. Aufbewahrung: 7 täglich, 4 wöchentlich. Restore-Test monatlich (Automatisierung: Job starten,
   `kb_stats` gegen erwartete Zahlen prüfen).

### Scheduling

`systemd`-Timer (empfohlen, extern, sichtbar im Journal):
```
täglich 02:00  Confluence inkrementell
wöchentlich So 03:00  öffentliche Docs (ETag-basiert, meist No-Op)
monatlich  IBM-Offline-Import manuell
```
Bei laufendem Daemon stattdessen `@Scheduled` im Prozess + `JobExplorer.findRunningJobExecutions()`
als Überlappungsschutz.

### Monitoring

- `/actuator/health`: Derby erreichbar, Lucene `IndexReader` offen, `index_state.derby_rev` ==
  `MAX(document.rev)`.
- Metriken: `kb.search.latency`, `kb.search.hits`, `kb.index.docs`, `kb.ingest.duration`,
  `kb.embed.queue`.
- Alarm bei `derby_rev > lucene_rev` länger als 10 min (Index hängt).

---

## 12. Teststrategie

| Ebene | Inhalt |
|---|---|
| Unit | Chunker (Code-Blöcke nie zerteilt, Tabellen-Header wiederholt), Normalisierung (Ligaturen, Silbentrennung), RRF-Fusion, VectorCodec |
| PDF-Outline | 3-Ebenen-Outline, Seitenbereiche, leere Vorfahren, fehlende/defekte Ziele, doppelte Titel, Fallback `Page N` (§6.5) |
| Store | Derby **in-memory** (`jdbc:derby:memory:test;create=true`), CRUD + Upsert-Semantik + `rev`-Monotonie |
| Batch | `JobLauncherTestUtils` mit 10-Fixture-Korpus; zweiter Lauf muss 0 Änderungen erzeugen (Idempotenz-Test) |
| Index | Golden-Dokumente: 20 Seiten mit bekannten Antworten; Recall@10 ≥ 0,85, MRR ≥ 0,70 |
| MCP | SDK-Testclient: `tools/list`, `tools/call`, ungültige Argumente ⇒ `isError:true` (kein JSON-RPC-Fehler), `doc_id` aus jedem Hit via `kb_get_document` auflösbar |
| Contract | Golden-File der JSON-Antwort (Feldnamen, Cursor-Format, Token-Budget) |
| Last | 1 M synthetische Chunks, 200 Queries: p95 < 150 ms |

**Evaluationsset.** 60–100 echte Fragen (deutsch + englisch) mit erwartetem Dokument und
erwartetem Abschnitt, gepflegt in `src/test/resources/eval/questions.yaml`. Jede
Retrieval-Änderung wird dagegen gemessen, nicht nach Gefühl.

---

## 13. Risiken und Gegenmaßnahmen

| # | Risiko | Auswirkung | Gegenmaßnahme |
|---|---|---|---|
| R1 | **Derby ist retired** (letztes Release 10.17.1.0, keine CVE-Fixes mehr) | Sicherheitslücken bleiben offen | Version pinnen, `kb.store`-Interface strikt kapseln, SQL portabel halten (keine Derby-Extensions), Migrationspfad H2/PostgreSQL dokumentiert und mit einem Spike erprobt |
| R2 | Spring Batch 6.1 deprecated Derby, Entfall in 7.0 | Kein Upgrade-Pfad für Batch | Auf 5.2.6 pinnen, `JobRepository`-Schema eigenständig versionieren |
| R3 | IBM-Docs blocken Crawler (403) | Öffentliche IBM-Handbücher fehlen | IBM Documentation Offline (legal, Login) als primärer Weg; Redbooks als Ergänzung; kein Bot-Umgehen |
| R4 | PDF-Tabellen und zweispaltige Layouts | Falsche/garbled Chunks, schlechtere Recall | Layout-Heuristik (y-Bänder, Font-Mono-Erkennung), Tabellen nur übernehmen wenn rekonstruierbar, sonst Seitenreferenz + OCR-Flag; Stichproben-Review pro Quelle |
| R5 | Cross-linguale Suche (DE-Frage, EN-Korpus) | Recall-Einbruch | Mehrsprachiges Embedding, Glossar-Expansion, optional Query-Übersetzung im Client |
| R6 | Embedded Derby = ein Prozess | Betriebsfehler (`XSDB6`) | Ein-Daemon-Design, klare Fehlermeldung + Doku, Network-Server als dokumentierter Ausweg |
| R7 | Zwei Stores, kein XA | Drift Derby ↔ Lucene | Derby-first-Regel + `rev`-Watermark + Rebuild-Befehl |
| R8 | Lizenz/Weitergabe von IBM-Texten | Rechtliches Risiko | `license_tag` pro Quelle, IBM nur intern, keine Volltext-Exports, Takedown-Pfad (`status=DELETED` + Reindex) |
| R9 | Embedding-Modell zu langsam/schwach | Ingest dauert, Recall leidet | Benchmark im Spike: e5-small vs. bge-m3 auf Evaluationsset, dann entscheiden |
| R10 | Kontextfenster des Clients | Überlange Tool-Antworten | Snippet-Budget hart begrenzen, `truncated`-Flag, `get_document` für Details |
| R11 | PDF-Outline fehlt, ist unvollständig oder hat defekte Sprungziele | Kein Heading-Pfad, MRR bleibt niedrig | Fallback `Page N`, Outline-Einträge ohne `PDPageDestination` überspringen, Stichproben pro Produkt, Outline-Titel normalisieren (§6.5) |

---

## 14. Roadmap

**Leitidee:** Zuerst ein **durchgängiger, dünner Pfad** (eine Quelle → Suche → OpenCode), der
tatsächlich benutzt wird. Danach Breite. Kein Feature wird gebaut, bevor nicht eine echte Frage
aus OpenCode heraus beantwortet ist.

### MVK — Minimaler viabler Korpus (Woche 1–2)

Eine Quelle, ein Tool, kein Embedding: **Spring Boot Docs** (AsciiDoc aus GitHub, Apache-2.0,
saubere Struktur, kein Bot-Schutz) → Derby → Lucene BM25 → `kb_search` über HTTP → in OpenCode
eintragen → 10 echte Fragen stellen.

Das ist bewusst NICHT IBM: an Spring lässt sich die Pipeline in Tagen validieren, ohne gegen
403-Blocker, PDF-Layouts und 13 000 Topics gleichzeitig zu kämpfen. Erst wenn der Pfad steht,
kommen die harten Quellen.

| Phase | Inhalt | Ergebnis / DoD | Aufwand |
|---|---|---|---|
| **P0 – Spike** | Derby 10.17 + Batch 5.2 JobRepository + Lucene 10 + MCP-SDK 2.1 in einem JVM; 20 Seiten End-to-End | Alle vier Technologien nachweislich kompatibel; Startzeit und p95 gemessen | 2–3 T |
| **P1 – Fundament** | Schema, Repositories, BlobStore, Modus-Switch, Health | `kb_stats` liefert Zahlen, Derby-Restore getestet | 3–4 T |
| **P2 – Erster Pfad** | Spring-AsciiDoc-Connector, Normalisierung, Chunker, BM25-Index, `kb_search` | 10 echte Fragen in OpenCode korrekt beantwortet, Idempotenz-Test grün | 4–6 T |
| **P3 – IBM** | Import aus IBM Documentation Offline, PDF-Parser (Layout, Tabellen, Kopfzeilen), **PDF-Outline als Heading-Pfad (§6.5)**, Identifier-Boost | Db2 + CICS + COBOL + z/OS durchsuchbar, Heading-Pfade und Seitenbereiche stichprobenartig geprüft | 6–8 T |
| **P4 – Interne Quellen** | Confluence-Connector (inkrementell), PDF-/HTML-Verzeichnisse, Scheduler | Interne Handbücher aktiv, Löschungen propagiert | 4–6 T |
| **P5 – Qualität** | Evaluationsset (60–100 Fragen), Tuning, optional Embeddings + RRF; PDF-Set separat messen | Recall@10 ≥ 0,85, MRR ≥ 0,70, p95 < 150 ms; PDF-/IBM-Set nach Outline MRR ≥ 0,80 | 4–5 T |
| **P6 – Härtung** | Backup/Restore-Automatik, Rebuild, Metriken, Runbook | Ein-Tages-Restore-Probe erfolgreich | 3–4 T |

**Gesamt:** ca. 5–7 Wochen für eine Person. Nutzbar ab Ende P2 (~2 Wochen).

**Reihenfolge-Begründung:** P3 (IBM) vor P4 (intern), weil die IBM-Daten die schmutzigsten sind –
wer die überlebt, hat den Parser bereits für alles andere gehärtet. Umgekehrt würde man den
PDF-Parser zweimal bauen.

---

## 15. Offene Punkte (vor P1 zu klären)

1. **Embedding-Modell (erst ab P5 relevant):** e5-small (schnell, 384 dim) vs. bge-m3 (stärker,
   1024 dim, ~4× langsamer) – Entscheidung anhand des Evaluationssets, nur falls BM25 allein die
   Zielwerte nicht erreicht.
2. **Derby endgültig bestätigen:** Bleibt es bei Derby (Ein-JVM-Design, ADR-2) oder ist H2 mit
   `AUTO_SERVER=TRUE` die entspanntere Wahl, weil Batch-CLI und MCP-Daemon getrennt laufen dürfen?
   Einmal entscheiden, bevor das Schema entsteht – danach ist es teuer.
2. **IBM-Zugang:** Liegt eine IBMid mit EULA-Zustimmung für Documentation Offline vor? Sonst
   Scope auf Redbooks reduzieren.
3. **Confluence-Variante:** Cloud oder Data Center/Server? Bestimmt Auth (Basic+API-Token vs.
   PAT) und Pagination (Cursor vs. `start`).
4. **Volltextspeicherung:** Dürfen IBM-Texte im Original gespeichert werden, oder nur Chunks +
   Embeddings? Beeinflusst `raw_path` und `license_tag`-Handling.
5. **Client-Ziel:** Nur lokal (ein Rechner) oder mehrere Entwickler? Bei mehreren braucht es
   einen zentralen Host mit Network-Server statt Embedded.

---

## 16. Usability-Roadmap

Die detaillierte Usability-Planung liegt in
[docs/USABILITY-ROADMAP.md](docs/USABILITY-ROADMAP.md). Sie ergänzt diesen Plan, ersetzt ihn
nicht.

**Leitprinzip:** Erst Wahrheit und Selbsterklärung, dann Oberfläche. Jede Funktion soll
beantworten können: Was ist der Zustand? Warum ist das Ergebnis so? Was ist der nächste
Schritt?

**Zuerst zu behebende Usability-Bugs:**

1. `SourceRegistrar` überschreibt Laufzeit-Änderungen an Quellen bei jedem Start.
2. 0 Quellen/0 Kandidaten erzeugen einen grünen `COMPLETED`-Job ohne Index.
3. `DocumentStatus.FAILED` wird nie gesetzt; Skips bleiben `PENDING` und unsichtbar.
4. Unbekannter `--kb.mode` exitet mit 0 statt mit Fehler und Hilfe.
5. `KbHealthIndicator` meldet `UP` trotz `index_lag=true`.
6. `hybrid` fällt ohne Modell still auf `keyword` zurück.
7. `stdio` benötigt zwei Flags; sonst wartet der Prozess ohne MCP-Server.

**Priorisierte Reihenfolge:**

| Prio | Inhalt |
|---|---|
| P0 | Statusmodell (`kb status`/`doctor`, MCP `kb_health`), Silent-Success-Fixes, Quellen-Autorität, Schema-Versionierung, Single-Instance-Schutz |
| P1 | `kb init` + Demo-Korpus, `kb connect` + `kb probe` für OpenCode/Claude |
| P2 | Query-Transparenz, Zero-Hit-Recovery, Dokumentgruppierung, Outline, Zitat-Deep-Links |
| P3 | Source-Preflight/Preview, Ingest-Digest, Retry nur fehlgeschlagene Dokumente |
| P4 | Backup/Restore-Prüfung, Log-Rotation, Modell-Manager, Ressourcen-Leitplanken |
| P5 | Read-only-UI, danach Admin-UI, zuletzt `jpackage`-Paketierung |

**Nächster Schnitt:** zwei Wochen. Woche 1: Status/Doctor, Silent-Success-Fixes,
Single-Instance, Quellen-Autorität, `schema_version`. Woche 2: `kb init`, Demo-Korpus,
`kb connect`/`kb probe`, Query-Transparenz, Zero-Hit-Diagnose, Read-only-UI.
