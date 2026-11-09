---
status: active
updated: 2026-11-04
supersedes: []
---

# Architektur

**Bezug:** [PLAN.md](../PLAN.md) · [README.md](../README.md) · [Dokumentations-Hub](README.md) · [PDF-QUALITY.md](PDF-QUALITY.md)

## 1. Systembild

```
Quellen                    kb-daemon (ein JVM, JDK 21)
────────                   ──────────────────────────────────────────────
Spring Docs   ─┐           ┌─────────────────┐      ┌──────────────────┐
IBM Docs      ─┤           │ Spring Batch    │      │ MCP-Server       │
Confluence    ─┼──────────▶│ discover        │      │ Streamable HTTP  │
PDF-Verzeichnis┤           │ fetch/parse     │      │ 127.0.0.1:8080   │
HTML-Verzeichnis┘          │ chunk           │      │ /mcp             │
                           │ embed/index     │      └────────┬─────────┘
                           └────────┬────────┘               │
                                    │                        ▼
                           ┌────────▼────────┐      ┌──────────────────┐
                           │ JDBC Writer     │      │ SearchService    │
                           └────────┬────────┘      │ BM25 + HNSW + RRF│
                                    │               └────────┬─────────┘
                                    ▼                        ▼
                           ┌─────────────────┐      ┌──────────────────┐
                           │ Derby/H2 (SoT)  │      │ Lucene-Index     │
                           │ data/derby|h2   │      │ data/lucene      │
                           └─────────────────┘      └──────────────────┘
                                    │
                                    ▼
                           data/raw (content-addressed Blobs)
```

Ein Prozess, zwei Stores: **Derby ist das Default-System of Record**, **H2 2.3.232 ist
optional** (`KB_DB_URL`/`--kb.db.url`), **Lucene ist ein jederzeit neu baubarer Suchindex**.
Es gibt keine externe Vektor-DB, keinen zweiten Dienst und keine Cloud-Abhängigkeit. Der
DB-Wechsel migriert keine Daten; H2 braucht ein frisches `KB_HOME`.

## 2. Komponenten

| Paket | Aufgabe |
|---|---|
| `config` | Properties, Runtime-Bootstrap, Derby-Systemproperties (nur bei Derby-URL), H2-Erkennung/Schema-Bootstrap, Modus-Dispatch, Health, Instanz-Lock |
| `domain` | Records/Enums für Dokumente, Chunks, Abschnitte, Treffer und das normalisierte Zwischenformat |
| `store` | Repository-Ports und JDBC-Adapter (`JdbcClient`) für Derby/H2 |
| `index` | Lucene-Adapter, Query-Factory, RRF, MMR, Snippets, Heading-Rerank, Index-Catch-up |
| `embed` | ONNX-Modell, Tokenizer, Embedding-Cache, Vektor-Codec |
| `rerank` | optionaler Cross-Encoder (Default: nur `spring-batch`, Top-N) |
| `ingest` | Connectoren, BlobStore, Parser (inkl. Layout-Extraktor), Chunker, Batch-Steps, Preflight/Preview, Digest |
| `search` | `SearchService`, `QueryExpander`, `DocumentService`, `StatsService` |
| `eval` | Golden-Set-Loader, Treffer-Matching, Metriken, Report |
| `mcp` | Tool-Katalog, HTTP-/stdio-Transport, Token-Filter, guarded Admin-Ingest |
| `web` | read-only Website: gemeinsame Shell (`PageChrome`), Dashboard, Status, Suche, Dokument; lokale Assets |
| `ops` | Backup (Derby `SYSCS_BACKUP_DATABASE`, H2 `BACKUP TO`), Metriken, Log-Rotation |

## 3. Ingestion

```
discoverStep → ingestStep (fetch → hash → parse → chunk → persist) → indexStep
```

- **discover** enumeriert Kandidaten der Quelle, legt/aktualisiert `document`-Zeilen und
  markiert aktive Dokumente als `PENDING`. Ein vollständiger ID-Sweep erkennt Löschungen
  und setzt sie auf `DELETED`.
- **ingest** holt das Dokument (HTTP mit `If-None-Match`/`If-Modified-Since`, Dateien über
  den Content-Hash), parst, chunkt und schreibt Dokument, Abschnitte und Chunks in einer
  Transaktion. Jeder Chunk trägt `page_from`/`page_to` aus den Seiten seiner Blöcke;
  fehlen die Blockseiten, fällt er auf den Abschnittsbereich zurück. Unverändert
  ⇒ kein `rev`-Bump.
- **Chunking:** `StructureAwareChunker` schneidet in 350-Token-Chunks, ohne Code-Blöcke zu
  zerteilen. Jeder `NormBlock.CatalogEntry` (SQLCODE-Katalogtitel wie `-917 BIND PACKAGE
  FAILED`) beginnt einen neuen Chunk; der folgende Body bleibt beim Titel, und ein
  Überlauf-Chunk wiederholt den Titel als Breadcrumb (sektionslokal). Steht der Titel noch
  allein, bleibt der erste Body-Teil auch bei leichtem Budget-Überlauf bei ihm, damit kein
  titel-only Chunk entsteht; Entry-Chunks werden außerdem nie in benachbarte Prosa
  gemerged. Nur ein Caps-Heading **unmittelbar** nach dem Titel gilt als umbrochene
  Titelzeile; `SQLSTATE`/`SQLCODE` und andere Body-Labels bleiben im Body. Ein
  Layout-`NormBlock.Heading`, das **nicht** dem Outline-Titel seiner Sektion entspricht
  (z. B. `ROUNDED phrase`), bleibt als eigener, fett gerenderter Absatz im Chunk-Text;
  nur die Dublette des Sektions-Headings wird verworfen. Ein Heading wird nie vom
  folgenden Body getrennt. Eine sehr
  kurze, headerlose Tabelle (≤ 12 Tokens, ≤ 3 Zeilen) innerhalb eines Eintrags ist ein
  Keyword-Listen-Fragment und bleibt in der Entry-Prosa; echte IBM-Tabellen bleiben
  atomar. End-Headings wie `Related reference`/`Related links` flushen den
  Entry-Chunk; die Link-Prosa bekommt einen eigenen Chunk ohne Titel-Breadcrumb.
  Für IBM-Produkte verwirft `kb.ingest.drop-boilerplate` (Default an) vorher
  Contents, Notices, Trademarks, Index, Preface, About this book, Bibliography und TOC-artige
  Abschnitte; in Phase 1 sanken die Chunks dadurch von 30 382 auf 28 613, ohne die
  IBM-160-Messung zu verändern. Nach dem Parser-Fix-Re-Ingest sind es **27 497
  Chunks, davon 26 665 mit Seitenbereich**; der Rest bleibt `NULL` (u. a. HTML ohne
  Seitenmetadaten).
- **PDF-Layout (Default an):** `PdfLayoutExtractor` rekonstruiert aus PDFBox-Fontgröße,
  Fettdruck und X-/Y-Position Blöcke (`HEADING`, `CATALOG_ENTRY`, `PROSE`, `CODE`, `TABLE`,
  `LIST`, `CAPTION`). Ein `CATALOG_ENTRY` ist ein SQLCODE-Katalogtitel (ein- oder
  mehrzeilig), erkannt als fett, höchstens Body-Größe (+ 0,75 pt), nicht monospaced,
  `^[−-]\d{3,5}\b`; Folgezeilen nur bei gleicher Schriftgröße (± 0,3 pt) und
  Zeilenabstand ≤ 1,6 × Median. Der Titel ist auf
  12 Zeilen/400 Zeichen begrenzt; mehrzeilig darf er Sentence Case sein, einzeilig braucht
  er ≥ 25 % Großbuchstaben. Über Seiten-/Spaltenumbrüche laufende Caps-Titelzeilen werden
  zusammengeführt. Echte Tabellenblöcke werden zuerst erkannt; bei zweizelligen fetten
  Codetabellen verhindert ein eigener Guard die Entry-Erkennung. Danach greift die
  Entry-Erkennung vor der Bold-Body-Heuristik. Laufende IBM-Footer der Form
  `<page> <title> (Last updated: YYYY-MM-DD)` entfernt der `PdfDocumentParser`
  als Seitenfurniture. Nach der Sektionszuordnung splittet er Kapitel an
  `NormBlock.CatalogEntry`-Grenzen in Entry-Sektionen; `section_ordinal` und
  `heading_path` werden dadurch eintragsgenau. Der Titel bleibt ein Block, damit
  Titel und Erklärung nicht getrennt werden. Zweispaltige Seiten erkennt er an einer wiederkehrenden mittigen
  Zeilenkante und liest sie spaltenweise (links vollständig, dann rechts), damit
  SQLCODE-Kataloge nicht zeilenweise verschränkt werden. `kb.ingest.pdf-layout=true`
  ist seit `5a0169a` Default. `NormBlock.Heading`
  und `PdfOutlineParser` teilen eine Seite an **jedem** Outline-Heading, das auf ihr
  beginnt; Text vor dem ersten Heading bleibt beim vorherigen Abschnitt. Der frühere
  Single-Heading-Split (nur tiefster Treffer) war flach (**0,911 → 0,910**); die
  Multi-Heading-Variante füllt die zuvor leeren Geschwister-Abschnitte und hebt IBM 160
  auf **0,881/0,745**. Ursache der leeren Abschnitte: Die alte seitenweise Zuordnung gab
  die ganze Seite an den tiefsten bzw. letzten Outline-Abschnitt. Der Parser-Folgefix
  entfernt laufende Kopf-/Fußzeilen auch im Layout-Pfad und nutzt absolute
  PDFBox-Seitennummern; der produktbezogene CICS-Alias `concurrent tasks → MXT`
  schließt die letzte Vokabularlücke. Nach Re-Ingest steht IBM 160 bei **0,994/0,870**.
  Details:
  [PDF-QUALITY.md](PDF-QUALITY.md).
- **Textquellen (AsciiDoc):** `AsciiDocParser` merkt sich pro Block die 1-basierte
  Originalzeile; der `StructureAwareChunker` übernimmt Minimum/Maximum als
  `source_line_start`/`source_line_end`. `AsciiDocPresentationRenderer` erzeugt daraus beim
  Ingest ein sicheres HTML-Fragment (`presentation`); `SourceAssetService` kopiert lokale
  `image::…[]`-Bilder in den BlobStore und verzeichnet sie in `document_asset`. Chunk-Text,
  Hash, Embeddings und Lucene-Analyse bleiben unverändert.
- **index** zieht Lucene nach: Upserts, Löschungen, fehlende Embeddings, Commit und
  Watermark.

Fehler werden skip-tolerant behandelt: `FAILED` + `skipped_item`, `retry-failed` setzt sie
zurück. Am Ende druckt `--kb.mode=batch` eine `ingest-digest`-Zeile mit Kandidaten,
geänderten/unveränderten/gelöschten Dokumenten, Skips und Statuszahlen.

Details: [SOURCES.md](SOURCES.md), [PLAN.md §6](../PLAN.md#6-ingestion-spring-batch).

## 4. Derby ↔ Lucene

Die Kopplung gilt für beide DB-Backends. Es gibt **kein XA** zwischen Datenbank und
Suchindex. Die Regel ist bewusst einfach:

1. Die DB committet zuerst (inklusive `document.rev` aus `document_rev_seq`).
2. Lucene wird danach per Upsert/Delete nachgezogen; Commit im Batch-Intervall.
3. Beim Start replayt `IndexCatchUpRunner` alle `PENDING`-Dokumente.
4. `index_state` hält `derby_rev`, `lucene_gen` und `chunk_count`.
5. Ein Voll-Rebuild (`--kb.mode=rebuild-index`) schreibt in ein neues Verzeichnis und
   tauscht es per Rename aus.

`DatabaseBootstrap` erkennt das Produkt: Das Anwendungsschema ist geteilt, für Spring Batch
wählt es `schema-derby.sql` oder `schema-h2.sql`. `KbRuntime` setzt Derby-Systemproperties
nur bei Derby-URLs. `BackupService` nutzt `SYSCS_BACKUP_DATABASE` bzw. H2 `BACKUP TO`.

Der Watermark ist **nicht lückenlos**; die Wahrheit für den Replay ist `status='PENDING'`,
nicht `rev > watermark`. Details: [PLAN.md §7.4](../PLAN.md#74-konsistenz-derby--lucene).

## 5. Datenmodell

| Tabelle | Zweck |
|---|---|
| `source` | Quelle (Git, Confluence, PDF/HTML-Verzeichnis, IBM Docs), Lizenz, Konfiguration |
| `document` | Eine logische Seite/ein Handbuch, Content-Hash, `rev`, Status |
| `section` | Heading-Hierarchie, `heading_path`, Seitenbereich |
| `chunk` | Sucheinheit mit Text, normalisiertem Zeilenbereich, Seitenbereich (`page_from`/`page_to`), optionalem Originalzeilenbereich (`source_line_start`/`source_line_end`), vorgerendertem Anzeige-HTML (`presentation`), Typ und Hash |
| `document_asset` | Lokal erfasste Bilder textbasierter Quellen, extrahierte PDF-Rastergrafiken und erkannte Vektordiagramme (`doc_id`, `logical_path` im `raw/`-BlobStore, `mime`, `size`); der logische Pfad ist nur ein Lookup-Schlüssel. Diagramme liegen unter `pdf/diagram/page-<n>/<ordinal>.png` |
| `embedding` | Deduplizierter Vektor-Cache `(chunk_hash, model)`; Heading-Vektoren mit Suffix `#heading` |
| `index_state` | Kopplung Derby ↔ Lucene |
| `query_log` | Suchanfragen, Modus, Top-Dokument, Latenz, Answerability-Entscheidung (`answerable`, `confidence`, `answerability_method`, `product`, `top_chunk_id`, `expanded_query`, `top_score`, `result_mode`) sowie seit v8 Stage-Timings (`resolve_ms`, `embedding_ms`, `lucene_ms`, `passage_rerank_ms`, `cross_encoder_ms`, `answerability_ms`, `cache_hit`, `coalesced`, `attempts`); alte Zeilen bleiben `NULL` |
| `term_alias` | Glossar Deutsch → Englisch |
| `skipped_item` | Fehlgeschlagene Dokumente mit Grund und Retry-Zähler |
| `admin_job` | Web-getriggerte Admin-Jobs, Status, Fortschritt und Historie |
| `metric_snapshot` | Persistierte Status-/Metrikwerte (`source`, `scope`, `metric`, `value`, `text_value`, `attributes`); Dashboard/Status lesen den letzten Lauf, künftige Quellen (JUnit, HomeAssistant) schreiben dasselbe Modell |
| `schema_version` | Schema-Version (aktuell 8), idempotente v1→v8-Migration mit Backfill, additiven `query_log`-Spalten (inkl. Stage-Timings), v5-Quellzeilen/`presentation`/`document_asset`, v6-`metric_snapshot` und v7-Diagrammtexten (`document_asset.description`), Fail-fast nur bei neuerer Version |

Vollständiges Schema: [PLAN.md §5](../PLAN.md#5-datenmodell-derby).

## 6. Suche

```
Query
  → Normalisierung + Glossar
  → BM25 (Top 50) ─┐
  → Body-KNN (Top 50) ─┼→ RRF → Heading-Token-Rerank → Heading-Vektor-Rerank (IBM)
  → Table-BM25 (Top 10) ┘        → MMR → Snippets → Zitation
```

- **BM25** ist die immer verfügbare Baseline, mit Identifier-Boost und produktspezifischen
  Phrase-Ankern.
- **HNSW/Body-KNN** ist additiv; ohne Modell fällt `hybrid` auf `keyword` zurück.
- **RRF** fusioniert Ranglisten, ohne Scores vergleichbar zu machen.
- **Tabellen-Zweig:** Für Lookup-förmige Queries (`TableIntent`) läuft eine
  zusätzliche BM25-Suche mit `chunk_kind=table` als dritte RRF-Liste. Der
  Heading-Vektor-Rerank wird für diese Query deaktiviert; der Top-1 des
  Tabellen-Zweigs ist cap-exempt. `table_rank` markiert den Treffer in der
  MCP-Antwort. Details: [SEARCH.md](SEARCH.md).
- **Heading-Vektor-Rerank** vergleicht die Query mit dem gespeicherten Heading-Vektor,
  normalisiert pro Dokument und wirkt nur für IBM-Produkte.
- **MMR** reduziert Near-Duplicates; der Doc-Cap begrenzt Chunks pro Dokument.

Details, Formeln und Messwerte: [SEARCH.md](SEARCH.md), [PLAN.md §7](../PLAN.md#7-suche-und-index).

## 7. MCP und UI

- **MCP** (Streamable HTTP oder stdio) liefert fünf öffentliche Lese-Tools: `kb_search`,
  `kb_get_document`, `kb_list_sources`, `kb_stats`, `kb_health`. `kb_ingest` und
  `kb_ingest_status` sind optional und nur mit `kb.admin.enabled=true` im
  `serve`-Modus registriert.
- Jeder Treffer enthält `doc_id`, Chunk-ID, Zeilenbereich, `heading_path`, `citation` und
  bei PDFs `pages` (`from`/`to` oder `null`); die UI zeigt den Bereich als `S. 1764-1764`.
  `pages` wird pro Chunk aus den Blockseiten berechnet, nicht aus der Section-Spanne.
- `kb_search` paginiert über `offset`/`next_offset` und filtert optional nach
  Produktversion; `kb_get_document` löst eine Zitation über `chunk_id` oder `lines` exakt
  auf und weist Trunkierung (`truncated`, `next_section_ordinal`) explizit aus.
- `kb_health` vergleicht zusätzlich die Embedding-Cache-Größe mit den aktiven Chunks und
  meldet Drift als Grund; `kb_ingest_status` beantwortet Fortschritt eines Laufs ohne
  Raten über `kb_stats`.
- **UI** ist eine read-only Website mit gemeinsamer, responsiver Shell: Dashboard als
  Landeseite (`GET /`, `/dashboard`), Status (`/status`), Suche (`/search`),
  Dokumentleser (`/document/{docId}`), seitenweiser PDF-Viewer
  (`/document/{docId}/pdf/view?page=N`) und Original-PDF (`/document/{docId}/pdf`).
  Der Viewer bettet genau eine Seite (`/document/{docId}/pdf/page/N`) in einem
  same-origin iframe ein, damit auch sehr große PDFs scrollbar bleiben; das vollständige
  PDF bleibt für Druck und Zoom verlinkt.
  Der Reader springt über `?chunk=<id>#chunk-<id>` exakt zum zitierten Chunk; das
  Original-PDF erhält Layout, Grafiken und Vektoren bytegenau.
  Für textbasierte Originale (AsciiDoc, Markdown, `text/plain`) zeigt der Quelltext-Viewer
  `/document/{docId}/source?line=N` die Rohdatei zeilennummeriert mit `#L<n>`-Ankern;
  `?highlight=Lx-Ly` hebt einen Bereich hervor, `/document/{docId}/source/raw` liefert die
  Datei als `text/plain`. Suchtreffer verlinken „Open ASCII source at line N“, der Reader
  pro Chunk „Source Lx-Ly“ (jeweils nur bei gesetzten Quellzeilen).
  Beim Ingest erfasste Bilder kommen ausschließlich über
  `/document/{docId}/asset?path=<logicalPath>`; der Pfad ist nur ein Lookup-Schlüssel in
  `document_asset` und wird nie direkt im Dateisystem aufgelöst.
  Suche und Reader rendern `chunk.presentation`, wenn es gesetzt ist. AsciiDoc liefert
  die Quelltext-Präsentation, PDF-Chunks eine aus `kind`, Text und optionalen
  Inline-Spans erzeugte Struktur (Code, Tabellen, Listen, Absätze, bold/italic/
  monospaced, Metadatenkopf). Gemischte Prosa-/Code-Chunks behalten ihre
  Monospace-Spans; COBOL-Beispiele mit zwei Leerzeichen werden als Code erkannt,
  und klein gesetzte COBOL-Syntaxdiagramme werden als eigener Syntaxblock mit
  erhaltenen Zeilen und Token-Abständen gerendert. Rastergrafiken aus PDFs werden als `document_asset`
  extrahiert und lazy unter dem Chunk angezeigt. Zusätzlich erkennt
  `ingest.diagram.VectorDiagramDetector` beim Ingest Vektordiagramme aus
  `PDFGraphicsStreamEngine`-Pfaden und Textzeilen (min. 3 Pfade, min. 2 Textzeilen,
  BBox min. 80×40 pt, max. 90 % der Seite, ohne Seitenrahmen und Tabellengitter).
  `PdfDiagramExtractor` rendert sie mit `PDFRenderer` bei 300 DPI, croppt auf die
  BBox und schreibt PNGs unter `pdf/diagram/page-<n>/<ordinal>.png` in den
  BlobStore/`document_asset`; Original-Layout, Vektoren und nicht darstellbare
  Diagramme bleiben im seitenweisen PDF-Viewer.
  Zeilen ohne Präsentation (ältere Daten/Index) rendert derselbe gemeinsame
  `ChunkBodyRenderer` als Fallback; der Snippet-Pfad bleibt für nicht darstellbare
  Treffer. `GET /assets/app.css`
  und `GET /assets/app.js` liefern die lokalen Assets; es gibt keine externen Fonts,
  kein CDN und keinen Build.
  Light/Dark-Theme, Sticky-Header, mobile Navigation, Cards, Badges, Tabellen und
  Copy-Buttons sind progressive Enhancement; die Seiten funktionieren ohne JavaScript.
- **Admin-UI** (`/admin`) ist optional und nur bei `kb.admin.enabled=true` aktiv. Sie
  nutzt Spring Security (Form-Login, CSRF), einen `AdminJobService` mit Ein-Job-Lock
  und die bestehenden Services für Ingest, Rebuild, Backup, Eval, Preflight,
  `retry-failed` und Quellenverwaltung. Die Historie liegt in `admin_job`; Spring
  Batch bleibt die Detailquelle für Ingestion. Ein Admin-Job läuft gleichzeitig
  im selben JVM; der Docker-Container wird weiterhin von Docker gestartet/gestoppt.
  Alle dynamischen Inhalte sind HTML-escaped. Die Read-only-Website hat keine
  POST-Endpunkte; nur die Admin-Formulare mutieren und sind CSRF-geschützt.
  Suche und Dokumentleser nutzen dieselben Services wie CLI und MCP.

## 8. Betriebstopologie

| Modus | Start | Voraussetzung |
|---|---|---|
| `serve` | `java -jar kb.jar` | kein anderer Prozess auf DB und Lucene im selben Home |
| `batch`, `rebuild-index`, `backup`, `eval` | eigener Prozess | Daemon gestoppt |
| `stdio` | eigener Prozess | `--kb.mcp.transport=stdio` |
| `status`, `doctor` | eigener Prozess | Daemon gestoppt |
| `preflight`, `preview` | eigener Prozess | Daemon gestoppt, read-only |
| `init`, `connect`, `probe` | vor Spring | kein DB/Lock; `probe` geht auch bei laufendem `serve` |

Embedded Derby verträgt nur einen Prozess (`db.lck`, `XSDB6`). Die Ein-JVM-Regel ist kein
Bug, sondern die Folge der Derby-Entscheidung. Mit H2 und `AUTO_SERVER=TRUE` sind mehrere
**DB**-Prozesse möglich; **Lucene hat aber weiterhin genau einen `IndexWriter`**, und der
Instanz-Lock schützt das Home. Für den laufenden Betrieb bleibt es deshalb bei einem
`serve`-Prozess pro `KB_HOME`. Details:
[PLAN.md ADR-2](../PLAN.md#adr-2-ein-jvm-prozess-embedded-derby-verträgt-nur-einen),
[H2-SPIKE.md](decisions/2026-10-25-h2-vs-sqlite.md).

**Docker:** ein Container (`kb`) mit einem `/data`-Volume für DB, Lucene, Modelle, Logs und
Backups. Der Host-Port bleibt Loopback; `KB_ADMIN_ENABLED=true` erlaubt Laufzeit-Ingestion
über `kb_ingest` im selben JVM. Kein separater `batch`-Container und kein `--scale` auf
demselben Volume. Details: [DOCKER.md](DOCKER.md).

## 9. Architekturentscheidungen (Kurzfassung)

| ADR | Entscheidung | Konsequenz |
|---|---|---|
| 1 | Derby = Default-System of Record, H2 optional, Lucene = abgeleiteter Index | Lucene jederzeit aus der DB neu baubar; kein Derby→H2-Datenimport |
| 2 | Ein JVM-Prozess pro Home | Serve und Batch nicht parallel; H2 `AUTO_SERVER` löst nur DB-Zugriff, nicht den Lucene-Writer |
| 3 | Offizielles MCP Java SDK statt Spring AI | Unabhängig von Spring-AI-/Boot-4-Kopplung |
| 4 | Hybride Suche mit RRF | BM25-Baseline + additive Vektorsuche |
| 5 | Mehrsprachige Embeddings, e5-base 768 dim | Cross-linguale Fragen; Rollback auf e5-small möglich |
| 6 | Lucene ist eine Library, kein Dienst | Kein Port, kein Daemon, keine Zusatzadministration |
| 7 | BM25 ist Baseline, Vektoren additiv | Betrieb auch ohne Modell möglich |

Vollständige ADRs: [PLAN.md §2](../PLAN.md#2-zentrale-architekturentscheidungen).

## 10. Nicht-Ziele

- Kein Multi-Tenant, keine Benutzerverwaltung, keine Cloud-Abhängigkeit.
- Keine generative Antwort-Synthese im Server: Der Server liefert Belege, das LLM formuliert.
- Keine externe Vektor-DB, kein Betrieb als verteiltes System.
- Kein `jpackage`-Paket und keine Container-Steuerung aus der Admin-UI; Docker/Compose
  startet und stoppt den Prozess.
