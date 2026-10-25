# Entwicklung

**Bezug:** [Dokumentations-Hub](README.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [PLAN.md](../PLAN.md)

## Build und Tests

```bash
mvn package                 # kompiliert und baut target/kb.jar
mvn test                    # kompletter Testlauf (derzeit 326 Tests)
mvn -Dtest=LuceneSearchIndexTest test
```

Voraussetzungen: JDK 21, Maven 3.9+. Die Tests laufen mit In-Memory-Derby und benötigen
keinen laufenden Server. Modell-Smoke-Tests werden übersprungen, wenn die ONNX-Dateien
fehlen.

```bash
# Einzelnen Modus lokal starten
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-dev
java -jar target/kb.jar --kb.home=/tmp/kb-dev --spring.config.additional-location=file:/tmp/kb-dev/application.yml
```

## Projektstruktur

```
src/main/java/org/example/kb/
├── KbApplication.java      Web-Start und Pre-Spring-Modi
├── config/                 Properties, Runtime, Schema, ModeRunner, Health
├── domain/                 Records/Enums, domain/norm
├── store/                  Repository-Ports + JDBC-Adapter
├── index/                  Lucene, QueryFactory, RRF, MMR, Rerank, Catch-up
├── embed/                  ONNX-e5, Tokenizer, Embedding-Cache
├── rerank/                 optionaler Cross-Encoder (default aus)
├── ingest/
│   ├── connector/          Git, IBM Docs, Confluence, PDF/HTML
│   ├── fetch/              BlobStore
│   ├── parse/              PDF, PdfLayoutExtractor (HEADING/PROSE/CODE/TABLE/LIST/CAPTION),
│   │                       HTML, AsciiDoc, Markdown, Confluence
│   ├── chunk/              StructureAwareChunker (inkl. IBM-Boilerplate-Filter), HeadingPaths
│   ├── preflight/          read-only Preflight/Preview
│   └── batch/              Steps, Reader/Processor/Writer, Digest
├── search/                 SearchService, QueryExpander, DocumentService, Stats
├── eval/                   Golden-Set, Matcher, Metriken, Report
├── mcp/                    Tool-Katalog, HTTP/stdio, Token, Admin-Ingest
├── web/                    PageChrome, read-only Dashboard/Status/Suche/Dokument
├── ops/                    Backup, Metriken, Ingest-Listener
└── util/                   Hashes
```

Die Website liegt unter `src/main/resources/static/assets/` (`app.css`, `app.js`); beides ist
lokal, ohne CDN und ohne npm-Build. `app.js` ist progressive Enhancement (Theme, mobile
Navigation, Copy-Buttons), die Seiten funktionieren auch ohne JavaScript.

## Wo ändere ich was?

| Aufgabe | Ort |
|---|---|
| Neuer Connector | `ingest/connector/`, `SourceKind`, `ConnectorRegistry` |
| Neuer Parser | `ingest/parse/`, `ParserRegistry` |
| Chunking/Heading-Logik | `ingest/chunk/StructureAwareChunker`, `HeadingPaths`; IBM-Boilerplate über `kb.ingest.drop-boilerplate` |
| PDF-Layout | `ingest/parse/PdfLayoutExtractor`, `PdfBlock`, `PdfBlockKind`; opt-in über `kb.ingest.pdf-layout` |
| Neues Suchsignal | `index/LuceneQueryFactory`, `LuceneSearchIndex`, `KbProperties.Search` |
| Embedding/Modell | `embed/OnnxEmbeddingModel`, `EmbeddingService` |
| Rerank | `rerank/`, `KbProperties.Rerank`, `SearchService` |
| MCP-Tool | `mcp/KbToolCatalog`, ggf. `McpHttpConfiguration` |
| UI-Seite | `web/`, `PageChrome`, `src/main/resources/static/assets/app.css`, `app.js` |
| Modus/CLI | `config/ModeRunner`, `config/KbRuntime`, `KbApplication` |
| Schema | `resources/db/schema.sql`, `DatabaseBootstrap` |
| Chunk-Seitenbereiche | `ChunkDraft`, `ChunkRecord`, `StructureAwareChunker`, `DocumentIngestWriter`, `JdbcChunkRepository`, `LuceneFields`, `SearchHit` |
| Glossar | `resources/db/seed-term-alias.sql`, `QueryExpander` |

## Schema-Migration

`DatabaseBootstrap.CURRENT_SCHEMA_VERSION` steht auf **2**. Die v1→v2-Migration ist additiv
und läuft beim Start:

- `chunk.page_from`/`page_to` werden nur ergänzt, wenn die Spalten fehlen.
- Backfill aus `section.page_from/page_to` für Chunks mit `section_id`.
- `schema_version` wird auf 2 gesetzt (Beschreibung `chunk page ranges`).
- Die Migration ist idempotent; ein zweiter Start ändert nichts.
- Fail-fast nur, wenn die gespeicherte Version **neuer** als das Binary ist.

Kein Chunk-Hash-Change, kein Re-Embedding. Nach der Migration `--kb.mode=rebuild-index`,
damit die Lucene-StoredFields die Seiten enthalten. Tests: `DatabaseBootstrapTest`
(frische DB, v1→v2 mit Backfill, doppelte Migration), `JdbcChunkRepositoryTest`,
`LuceneSearchIndexTest`, `KbToolCatalogContractTest`.

## Connector hinzufügen

1. `SourceKind` um den neuen Wert erweitern.
2. `SourceConnector` implementieren (`kind`, `discover`, `fetch`); optional den
   bedingten `fetch(source, candidate, previous)` für HTTP-Validatoren überschreiben.
3. Als Spring-Bean registrieren; `ConnectorRegistry` findet ihn automatisch.
4. `Discovery` mit `candidates`, `complete` und optionalem `nextCursor` zurückgeben.
5. Tests mit einem Fixture-Verzeichnis/HTTP-Stub; `preflight` als manueller Smoke-Test.
6. Doku in [SOURCES.md](SOURCES.md) ergänzen.

## Parser hinzufügen

1. `DocumentParser` implementieren (`supports`, `parse`).
2. In `ParserRegistry` registrieren.
3. `NormDoc`/`NormSection`/`NormBlock` liefern; Code-Blöcke nicht zerschneiden.
4. Tests mit einer kleinen Fixture; bei PDFs `PdfOutlineParserTest` als Vorbild.
5. Layout-Blöcke nur über `PdfLayoutExtractor` und `kb.ingest.pdf-layout` (Default aus)
   einführen; der Extraktor ist experimentell, der Abschnittssplit (`NormBlock.Heading`)
   wurde in Phase 2 gemessen und brachte keinen Gewinn.

## Chunking-Eval

Das 29-Fragen-Regressionsset prüft Tabellen, Code, Fehler, mehrseitige Abschnitte, Syntax
und Headings. Es läuft gegen den Live-Index:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval \
  --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid \
  --kb.eval.diagnostics=true
```

Baseline (Default-Index, 350-Token-Chunks, Boilerplate-Filter, e5-base): 0,966 Recall /
0,834 MRR, p95 169 ms. Nach Chunker-/Parser-Änderungen mit `--kb.full-rescan=true`
ingestieren und den Index neu bauen, sonst misst der Lauf alte Chunks. Kategorien,
Boilerplate-Filter und der opt-in Layout-Extraktor:
[SEARCH.md](SEARCH.md#chunking-und-parser-phase-1), [PLAN.md §7.6](../PLAN.md#76-chunking-und-parser-phase-1-2026-10-25).

### Phase-2-A/B (Db2-Subset)

Das Db2-Subset besteht aus den 10 `product: db2`-Fragen des Chunking-Sets
(`/tmp/opencode/q-db2-chunking.yaml`) und wird zuerst keyword gemessen. Nach jeder
Ingest-Änderung: neu ingestieren, `rebuild-index`, dann eval.

```bash
# Baseline: 350 Token, Layout aus
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=/tmp/opencode/q-db2-chunking.yaml \
  --kb.eval.mode=keyword --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/phase2-db2-keyword-base

# WP2: Layout-Split
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.source=ibm-db2 --kb.full-rescan=true --kb.ingest.pdf-layout=true
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=/tmp/opencode/q-db2-chunking.yaml \
  --kb.eval.mode=keyword --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/phase2-db2-keyword-layout2

# WP3: Budget 500
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.source=ibm-db2 --kb.full-rescan=true --kb.ingest.chunk-tokens=500
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=/tmp/opencode/q-db2-chunking.yaml \
  --kb.eval.mode=keyword --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/phase2-db2-500-keyword
```

Ergebnis: Baseline 0,911; Layout-Split 0,910; Budget 500 0,911. Kein Gewinn, also kein
Hybrid-Lauf und keine Flag-Änderung. Danach mit `pdf-layout=false` und
`chunk-tokens=350` neu ingestieren und `rebuild-index`.

## Tests

| Ebene | Beispiele |
|---|---|
| Unit | Chunker, Parser, Normalisierung, RRF, MMR, VectorCodec, QueryFactory |
| Store | In-Memory-Derby, CRUD, Upsert, `rev`-Monotonie; Schema-Migration v1→v2 inkl. Backfill (`DatabaseBootstrapTest`) |
| PDF-Layout | `PdfLayoutExtractorTest`: Kopfzeilen/Tabellen/Code/Listen aus Font- und Positionsdaten, Fixtures zur Laufzeit; `PdfOutlineParserTest` prüft Heading-Split und Fallback |
| Index | `LuceneSearchIndexTest`, Heading-Rerank, Fallbacks, Seitenfelder im Hit |
| Batch | `KbIntegrationTest`, `IngestFailureIntegrationTest`, Digest |
| MCP | Tool-Handler, Contract-Tests (`pages` vorhanden/`null`), Citation-Auflösung |
| Eval | Loader, Metriken, HitMatcher, Live-Eval; `questions-ibm-chunking.yaml` deckt die Kategorien table/code/error/multi-page/syntax/heading ab |
| UI | MockMvc für Dashboard/Status/Suche/Dokument, gemeinsame Shell (`PageChrome`), statische Assets, Routen, Escaping |
| Preflight | `PreflightServiceTest`, `PreflightPrinterTest` |

Regeln:

- Neue Ranking-Änderung nur mit Messung gegen das Golden-Set; Zahlen im Commit/Plan
  festhalten.
- Keine echten Netzwerkzugriffe in Unit-Tests.
- Modell-Smoke-Tests mit `assumeTrue` überspringen, wenn die Dateien fehlen.
- UI-Ausgaben immer HTML-escapen; keine schreibenden Endpunkte.

## Qualitätsrunden

Die Qualitätshistorie steht in [PLAN.md Anhang D–F](../PLAN.md#anhang-d-qualitätsrunden-2026-10-24):

- Runde 1: 10-Fragen-Smoke → 160-Fragen-Gold, Identifier/Heading.
- Runde 2: Glossar, Stemming, Doc-Cap, Eval-Matcher.
- Runde 3: Heading-Vektor-Rerank (0,668).
- Runde 4: e5-base + Produktanker (0,705), Cross-Encoder negativ.
- Phase 1 Chunking/Parser: 29-Fragen-Regressionsset, IBM-Boilerplate-Filter, Layout-Extraktor
  (opt-in, neutral); Details in [PLAN.md Anhang H](../PLAN.md#anhang-h-chunking-und-website-2026-10-25).
- Phase 2 Chunking/Parser: WP1 Chunk-Seitenbereiche aktiv (Schema v2, 27 781/28 613 Chunks);
  WP2 Layout-Split (0,911 → 0,910) und WP3 Budget 500 (0,911 → 0,911) ohne Gewinn, nicht
  aktiviert; Details in [PLAN.md Anhang I](../PLAN.md#anhang-i-chunkingparser-phase-2-2026-10-25).

Jede Runde dokumentiert: Ausgangslage, Maßnahme, Messung, Entscheidung, Rollback.

## Debugging

```bash
# Status und konkrete Hinweise
java -jar target/kb.jar --kb.mode=status
java -jar target/kb.jar --kb.mode=doctor

# Quelle ohne Schreiben testen
java -jar target/kb.jar --kb.mode=preflight --kb.source=<name> --kb.limit=5
java -jar target/kb.jar --kb.mode=preview --kb.source=<name> --kb.limit=2

# Eval mit Top-K-Diagnose
java -jar target/kb.jar --kb.mode=eval --kb.eval.mode=hybrid \
  --kb.eval.diagnostics=true
```

Logs: `data/logs/kb.log`, Rollover 7 Tage/100 MB. Health:
`http://127.0.0.1:8080/actuator/health`. Metriken:
`/actuator/metrics/kb.search.latency` usw.

## Konventionen

- Conventional Commits (`feat`, `fix`, `docs`, `test`, `refactor`).
- Docs und Code im selben Commit, wenn eine Änderung beides betrifft.
- Öffentliche APIs/Records dokumentieren; keine stillen Fallbacks ohne Log/Warnung.
- Derby bleibt System of Record; Lucene nie als Wahrheit behandeln.
- `application.yml` ist für den Betrieb maßgeblich; Plan bei Abweichungen nachziehen.
