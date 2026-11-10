---
status: active
updated: 2026-11-10
supersedes: []
---

# Entwicklung

**Bezug:** [Dokumentations-Hub](README.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [PLAN.md](../PLAN.md)

## Build und Tests

```bash
mvn package                 # kompiliert und baut target/kb.jar
mvn test                    # kompletter Testlauf (1 opt-in PDF-Audit wird normal übersprungen)
scripts/pdf-footer-audit.sh # opt-in Audit über echte IBM-PDFs (data/ibm)
mvn -Dtest=LuceneSearchIndexTest test
mvn -Dtest='Admin*Test,AdminIngestToolTest' test  # fokussierte Admin-UI/Job-Tests
```

Voraussetzungen: JDK 21, Maven 3.9+. Die Tests laufen mit In-Memory-Derby sowie
H2-Schema-/Bootstrap-/Store-Tests und benötigen keinen laufenden Server. Modell-Smoke-Tests
werden übersprungen, wenn die ONNX-Dateien fehlen.

```bash
# Einzelnen Modus lokal starten
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-dev
java -jar target/kb.jar --kb.home=/tmp/kb-dev --spring.config.additional-location=file:/tmp/kb-dev/application.yml
```

## H2 lokal testen

Derby bleibt Default. H2 läuft über dieselbe Anwendung, braucht aber ein frisches Home:

```bash
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-h2
KB_DB_URL='jdbc:h2:file:/tmp/kb-h2/h2/kb;AUTO_SERVER=TRUE' \
  java -jar target/kb.jar --kb.home=/tmp/kb-h2 \
  --spring.config.additional-location=file:/tmp/kb-h2/application.yml --kb.mode=batch
KB_DB_URL='jdbc:h2:file:/tmp/kb-h2/h2/kb;AUTO_SERVER=TRUE' \
  java -jar target/kb.jar --kb.home=/tmp/kb-h2 --kb.mode=status
```

`DatabaseBootstrap` erkennt das Produkt und wählt `schema-h2.sql` für Spring Batch; das
Anwendungsschema `schema.sql` ist geteilt. `KbRuntime` setzt Derby-Properties nur bei
Derby-URLs, `BackupService` nutzt H2 `BACKUP TO`. Keine Datenmigration Derby→H2, keine
H2-Zugangsdaten (Benutzer/Passwort leer), kein H2-Restore-Drill. Tests:
`DatabaseBootstrapTest`, Store-/Batch-Smoke-Tests auf H2. Details:
[H2-SPIKE.md](decisions/2026-10-25-h2-vs-sqlite.md).

## Docker und Gitea

```bash
docker build -t kb:local .
KB_ADMIN_PASSWORD=test docker compose config   # Syntax/Environment prüfen
docker compose up -d --build
docker compose ps
docker compose logs -f kb
docker compose down            # Volume kb-data bleibt
```

`docker compose up` braucht zusätzlich `KB_ADMIN_PASSWORD` (Compose-`:?`).

Der Build ist zweistufig (`maven:3.9-eclipse-temurin-21` → `eclipse-temurin:21-jre`),
läuft als UID/GID `10001`, nutzt `/data` und Port 8080 mit Healthcheck. Compose setzt Derby
als Default, `KB_ADMIN_ENABLED=true` und bindet den Host-Port auf Loopback. H2 ist optional. Ein Container
pro Volume, weil Lucene genau einen Schreiber hat. Der lokale Build konnte in dieser
Umgebung mangels `docker.sock`-Berechtigung nicht ausgeführt werden; Compose-Konfiguration
und Entrypoint-Syntax wurden validiert. Gitea-Workflow:
`.gitea/workflows/build-and-push.yml` (`mvn test` → Package → Docker-Build; Login/Push nur
mit dem Workflow-`REGISTRY` und den Repository-Variablen `REG_USER`/`REG_PASS`). Details:
[DOCKER.md](DOCKER.md).

## Projektstruktur

```
src/main/java/org/example/kb/
├── KbApplication.java      Web-Start und Pre-Spring-Modi
├── config/                 Properties, Runtime (Derby-Properties nur bei Derby), Schema, ModeRunner, Health
├── domain/                 Records/Enums, domain/norm
├── store/                  Repository-Ports + JDBC-Adapter (Derby/H2)
├── index/                  Lucene, QueryFactory, RRF, MMR, Rerank, Catch-up
├── embed/                  ONNX-e5, Tokenizer, Embedding-Cache
├── rerank/                 optionaler Cross-Encoder (Default: nur spring-batch)
├── ingest/
│   ├── connector/          Git, IBM Docs, Confluence, PDF/HTML
│   ├── fetch/              BlobStore
│   ├── parse/              PDF, PdfLayoutExtractor (HEADING/PROSE/CODE/TABLE/LIST/CAPTION),
│   │                       HTML, AsciiDoc, Markdown, Confluence
│   ├── chunk/              StructureAwareChunker (inkl. IBM-Boilerplate-Filter), HeadingPaths
│   ├── present/            AsciiDoc-/PDF-Chunk-Präsentation, SourceAssetService
│   ├── preflight/          read-only Preflight/Preview
│   └── batch/              Steps, Reader/Processor/Writer, Digest
├── search/                 SearchService, QueryExpander, DocumentService, Stats
├── eval/                   Golden-Set, Matcher, Metriken, Report
├── mcp/                    Tool-Katalog, HTTP/stdio, Token, Admin-Ingest
├── admin/                  Admin-UI, AdminJobService, Security, Quellen/Backup/Eval-Seiten
├── progress/               IngestProgressTracker, optionaler Batch-Progress-Server
├── web/                    PageChrome, read-only Dashboard/Status/Suche/Dokument,
│                           DocumentSourceController/-Renderer, DocumentAssetController
├── ops/                    Backup, Metriken, Ingest-Listener
└── util/                   Hashes, UrlRedaction
```

Die Website liegt unter `src/main/resources/static/assets/` (`app.css`, `app.js`); beides ist
lokal, ohne CDN und ohne npm-Build. `app.js` ist progressive Enhancement (Theme, mobile
Navigation, Copy-Buttons, Fortschritts-Polling), die Seiten funktionieren auch ohne JavaScript.

## Wo ändere ich was?

| Aufgabe | Ort |
|---|---|
| Neuer Connector | `ingest/connector/`, `SourceKind`, `ConnectorRegistry` |
| HTTP-Helfer (Body-Limit, `Retry-After`, Origin-Vergleich) | `ingest/connector/HttpSupport` |
| Anzeige/Redaktion von URLs und Remotes | `util/UrlRedaction` (`safe`) |
| Neuer Parser | `ingest/parse/` (automatische Registrierung als `DocumentParser`-Bean) |
| Chunking/Heading-Logik | `ingest/chunk/StructureAwareChunker`, `HeadingPaths`; IBM-Boilerplate über `kb.ingest.drop-boilerplate` |
| PDF-Layout | `ingest/parse/PdfLayoutExtractor`, `PdfBlock`, `PdfBlockKind`; Default `kb.ingest.pdf-layout=true` |
| Neues Suchsignal | `index/LuceneQueryFactory`, `LuceneSearchIndex`, `KbProperties.Search` |
| Embedding/Modell | `embed/OnnxEmbeddingModel`, `EmbeddingService` |
| Rerank | `rerank/`, `KbProperties.Rerank`, `SearchService` |
| MCP-Tool | `mcp/KbToolCatalog`, ggf. `McpHttpConfiguration` |
| UI-Seite | `web/`, `PageChrome`, `src/main/resources/static/assets/app.css`, `app.js` |
| Admin-UI/Jobs | `admin/AdminJobService`, `AdminPageController`, `AdminSecurityConfiguration`, `admin_job` |
| Ingest-Fortschritt/ETA | `progress/IngestProgressTracker`, `progress/BatchProgressServer`, `ops/IngestProgressListener`, `DashboardPageRenderer` |
| Modus/CLI | `config/ModeRunner`, `config/KbRuntime`, `KbApplication` |
| Schema | `resources/db/schema.sql`, `DatabaseBootstrap` |
| DB-Backend | `config/DatabaseBootstrap` (Produkt/Schema), `KbRuntime` (nur Derby-Properties), `ops/BackupService` (Derby/H2) |
| Chunk-Seitenbereiche | `ChunkDraft`, `ChunkRecord`, `StructureAwareChunker`, `DocumentIngestWriter`, `JdbcChunkRepository`, `LuceneFields`, `SearchHit` |
| Quellzeilen/Präsentation/Assets | `AsciiDocParser`, `StructureAwareChunker`, `DocumentIngestProcessor`, `ingest/present/AsciiDocPresentationRenderer`, `PdfChunkPresentationRenderer`, `present/ChunkBodyRenderer`, `SourceAssetService`, `document_asset`, `DocumentSourceController` (`/document/{id}/source`, `/document/{id}/source/raw`), `DocumentAssetController` (`/document/{id}/asset`) |
| Glossar | `resources/db/seed-term-alias.sql`, `QueryExpander` |

## Schema-Migration

`DatabaseBootstrap.CURRENT_SCHEMA_VERSION` steht auf **8**. Die Migration ist additiv: Bei
jedem Start laufen idempotente `ensure*`-Schritte, die fehlende Tabellen und Spalten
ergänzen — `skipped_item`, `admin_job`, die `query_log`-Answerability-Spalten,
`chunk.source_line_start`/`source_line_end`/`presentation`, `document_asset` inklusive
`description` für Diagrammtexte und `metric_snapshot`. Danach zeichnet `schema_version`
**8** auf. Datenbanken ohne Versionstabelle und ältere Versionen erhalten zusätzlich den
Legacy-Backfill für `chunk.page_from`/`page_to` aus `section.page_from/page_to`. Ein zweiter
Start ändert nichts; Fail-fast nur, wenn die gespeicherte Version **neuer** als das Binary
ist.

Kein Chunk-Hash-Change, kein Re-Embedding. Nach der Migration `--kb.mode=rebuild-index`,
damit die Lucene-StoredFields die Seiten enthalten. Die neuen Quellzeilen, Präsentationen
und Assets entstehen jedoch erst beim Parsen: Für bestehende Dokumente ist zusätzlich
`--kb.full-rescan=true` nötig; `rebuild-index` allein re-parst nicht. Tests:
`DatabaseBootstrapTest`
(frische DB, Backfill, doppelte Migration), `JdbcChunkRepositoryTest`,
`LuceneSearchIndexTest`, `KbToolCatalogContractTest`.

## Neue Quelle anbinden

1. **Kind und Connector.** `SourceKind` erweitern, `SourceConnector` implementieren
   (`kind`, `discover`, `fetch`); optional den bedingten
   `fetch(source, candidate, previous)` für HTTP-Validatoren überschreiben. Als
   Spring-Bean registrieren; `ConnectorRegistry` findet ihn automatisch.
2. **Konfiguration.** Neue Felder in `SourceConfig` (JSON in `configJson`) ergänzen und im
   kompakten Konstruktor defaulten. Mehrfach-Globs als `includeGlobs`/`excludeGlobs`
   (Listen) vorsehen, die Singular-Felder als Fallback.
3. **MIME und Parser.** Im Connector die Endung auf einen MIME-Typ abbilden und nicht
   unterstützte Endungen überspringen; den passenden `DocumentParser` implementieren oder
   erweitern. Parser werden automatisch als `DocumentParser`-Beans registriert;
   `ParserRegistry` nicht bearbeiten.
4. **Discovery-Semantik.** `Discovery.complete(candidates)` nur bei vollständiger
   Discovery; sonst `Discovery.partial(candidates, allExternalIds)`. Der ID-Sweep läuft,
   sobald `allExternalIds` vorhanden ist — genau so propagieren partielle und
   inkrementelle Läufe Löschungen. Übersprungen wird er nur, wenn die Discovery
   unvollständig ist **und** keine ID-Menge vorliegt (Log: „partial discovery without id
   sweep"). `allExternalIds` muss dieselben Filter (z. B. Globs) durchlaufen wie die
   Kandidaten. Ein `nextCursor` existiert nicht.
5. **Tests.** Fixture-Verzeichnis oder lokalen HTTP-Server
   (`com.sun.net.httpserver.HttpServer`) verwenden; kein Netz in Unit-Tests.
6. **Trockenlauf.** `--kb.mode=preflight --kb.source=<name>` prüft Discovery, Fetch, Parse
   und Chunk ohne DB-/Blob-/Lucene-Schreibzugriff; `--kb.mode=preview` zeigt Heading und
   Textanfang.
7. **Beispiel und Doku.** Beispiel-YAML unter `examples/` anlegen, wenn möglich von
   `ExampleSourcesTest` binden lassen, und [SOURCES.md](SOURCES.md) ergänzen.
8. **Scope und Eval (optional).** Produktfilter/`ProductScope`-Muster ergänzen,
   `questions-<quelle>.yaml` in `src/main/resources/eval/` **und**
   `src/test/resources/eval/` ablegen; `AdminEvalService` erst nach validierten
   `external_id`s erweitern.
9. **Full-Rescan.** Parser-/Chunker-Änderungen ändern Chunk-Text und -Hashes: bestehende
   Quellen brauchen `--kb.full-rescan=true`; `rebuild-index` parst nicht neu.

Geteilte HTTP-Helfer (Body-Limit, `Retry-After`, Origin-Vergleich, URL-Redaktion) gehören
in `ingest/connector/HttpSupport` statt in den einzelnen Connector. Öffentliche Ausgaben
zeigen URLs nur über `UrlRedaction.safe` (Dashboard, `kb_list_sources`/`kb_stats`); im
Admin-Formular bleibt der vollständige Wert erhalten.

## Parser hinzufügen

1. `DocumentParser` implementieren (`supports`, `parse`) und als `@Component` registrieren;
   die automatische Bean-Erkennung wählt den ersten passenden Parser.
2. `NormDoc`/`NormSection`/`NormBlock` liefern; Code-Blöcke nicht zerschneiden.
3. Tests mit einer kleinen Fixture; bei PDFs `PdfOutlineParserTest` als Vorbild.
4. Layout-Blöcke laufen über `PdfLayoutExtractor` und `kb.ingest.pdf-layout` (Default
   `true`); der Multi-Heading-Split (`NormBlock.Heading`) ist die erfolgreiche Phase-2-
   Variante. Der frühere Single-Heading-Split war flach. Analyse:
   [PDF-QUALITY.md](PDF-QUALITY.md).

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

### Kompletter Reload + Eval

Nach Parser-, Chunker- oder Korpus-Änderungen:

```bash
mvn package
scripts/reload-and-eval.sh
scripts/eval-summary.sh
```

Das Skript lädt die IBM-PDFs, startet einen Full Rescan mit reduzierter
Embedding-Parallelität, prüft `doctor`, und legt IBM-, Spring-, Spring-Batch-,
Chunking- und de-freeform-Reports unter `data/eval/reload-<UTC>/` ab. Es verweigert
den Lauf, wenn noch ein `kb`-Prozess auf dem Home läuft. Die Auswertung bleibt lokal
(`data/` ist gitignored); stabile Kennzahlen werden in
[SEARCH.md](SEARCH.md) nachgetragen.

### Release-Gate

Ranking-Regressionen sollen vor dem Release auffallen, nicht nach dem nächsten
Korpus-Update. Das Gate läuft auf dem Host gegen den echten Index; im CI gibt es
weder Index noch `data/`, deshalb bleibt der Gitea-Workflow bei `mvn test`.

```bash
# einmalig: eine geprüfte Messung als Baseline ablegen
cp -a data/eval/reload-<UTC> data/eval/baseline

# vor dem Release
scripts/reload-and-eval.sh
scripts/eval-gate.sh data/eval/reload-<UTC> data/eval/baseline

# oder beides zusammen, inklusive Unit-Tests:
KB_RELEASE_EVAL=1 scripts/release-check.sh

# Tabellen-Retrieval (blind/natural/fresh12), Pin + 80-%-Schwelle:
scripts/table-gate.sh --set=blind --accept --report=<run>/eval-report.json
scripts/table-gate.sh --set=natural --accept --report=<run>/eval-report.json
scripts/table-gate-selftest.sh
```

`release-check.sh` führt immer `mvn test` aus. Mit `KB_RELEASE_EVAL=1` prüft es
zusätzlich, dass kein `serve`-Prozess den Index hält, startet
`reload-and-eval.sh`, nimmt den neuesten `reload-*`-Report und vergleicht ihn mit
`KB_EVAL_BASELINE` (Default `data/eval/baseline`).

`eval-gate.sh` ordnet die Reports über den Basename von `evalFile` zu und vergleicht
je Set `recallAtK` und `mrrAtK`. Jeder neue Report trägt zusätzlich einen
`corpus`-Fingerprint (Dokumente, Chunks, Sections, Index-Generation, Watermark, Schema,
Modelle, optional Commit/Version); weicht er ab, verweigert das Gate den Vergleich mit
Exit 2. `--allow-corpus-drift` erzwingt ihn bewusst. Eine Regression ist Baseline minus
neu größer als die Schwelle; Default sind 0,02 für beide, überschreibbar über
`KB_EVAL_MAX_MRR_DROP` und `KB_EVAL_MAX_RECALL_DROP`. Ausgabe ist eine Tabelle mit
Set, Recall alt/neu/Delta, MRR alt/neu/Delta und Status. Exit 0 = grün, 1 =
Regression, 2 = fehlender/kaputter Report oder Corpus-Drift. Das Skript liest nur; es
schreibt weder in den Lauf noch in die Baseline. Ohne zweites Argument gilt
`$KB_HOME/eval/baseline`. `scripts/eval-gate-selftest.sh` prüft die Exit-Fälle
(inkl. Drift und `--allow-corpus-drift`) mit synthetischen Reports unter `/tmp/opencode`.

Ein Lauf mit `--kb.eval.negatives=...` schreibt neben `answerability-audit.md` eine
maschinenlesbare `answerability.json` (FPR/TPR der konfigurierten Regel plus die
gepaarten Zeilen `v1`, `v2`, `mixed`, `strict`, `calibrated`).

```bash
scripts/answerability-gate.sh data/eval/reload-<UTC> data/eval/baseline
```

`answerability-gate.sh` prüft absolut **FPR ≤ 10 %** und **TPR ≥ 90 %**
(`KB_ANSWERABILITY_MAX_FPR`, `KB_ANSWERABILITY_MIN_TPR`) auf der Zeile
`--rule=<name>` (Default `strict`). Mit Baseline wird zusätzlich der
Corpus-Fingerprint aus `eval-report.json` verglichen; Drift und fehlende/kaputte
Artefakte enden mit Exit 2, `--allow-corpus-drift` erzwingt den Vergleich.
`scripts/answerability-gate-selftest.sh` deckt die Exit-Fälle ab.

Phase-1-Baseline (Default-Index, 350-Token-Chunks, Boilerplate-Filter, e5-base):
0,966 Recall / 0,834 MRR, p95 216 ms. Aktuell nach Multi-Page-Tables
(2026-10-27): **1,000/0,881**, p95 186 ms. Nach Chunker-/Parser-Änderungen mit `--kb.full-rescan=true`
ingestieren und den Index neu bauen, sonst misst der Lauf alte Chunks. Kategorien,
Boilerplate-Filter, Layout-Extraktor und die PDF-Analyse:
[SEARCH.md](SEARCH.md#chunking-und-parser-phase-12),
[PLAN.md §7.6](../PLAN.md#76-chunking-und-parser-phase-1-2026-10-25),
[PDF-QUALITY.md](PDF-QUALITY.md).

### Phase-2-A/B (Db2-Subset und voller IBM-Lauf)

Das Db2-Subset besteht aus den 10 `product: db2`-Fragen des Chunking-Sets
(`/tmp/opencode/q-db2-chunking.yaml`) und wurde zuerst keyword gemessen. Nach jeder
Ingest-Änderung: neu ingestieren, `rebuild-index`, dann eval.

```bash
# Aktueller Pfad: Multi-Heading-Split (Default true)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true --kb.ingest.pdf-layout=true
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

> **Rescan-Hinweis:** Große Läufe mit `--kb.embedding.threads=2
> --kb.embedding.batch-size=8` fahren. `threads=4`/`batch-size=16` hat am
> 2026-10-27 beim Db2-Rescan einen nativen `SIGSEGV` in `libonnxruntime.so`
> ausgelöst; nach dem Crash hilft `--kb.mode=rebuild-index` (Doctor prüft
> `derby_rev`/`max_document_rev`).
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/layout-all-chunking

# Rollback: Single-Heading-Split war 0,911 → 0,910 (Db2, keyword)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true --kb.ingest.pdf-layout=false
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

# WP3: Budget 500 (verworfen)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.source=ibm-db2 --kb.full-rescan=true --kb.ingest.chunk-tokens=500
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
```

Ergebnis: Single-Heading-Split 0,910 (Db2 keyword); **Multi-Heading-Split 0,966/0,925**
(Chunking 29, hybrid); Budget 500 0,911 (Db2 keyword). Der Multi-Heading-Split ist Default,
WP3 nicht. Danach mit `pdf-layout=true` und `chunk-tokens=350` neu ingestieren und
`rebuild-index`.

## Tests

| Ebene | Beispiele |
|---|---|
| Unit | Chunker, Parser, Normalisierung, RRF, MMR, VectorCodec, QueryFactory, `AsciiDocPresentationRenderer`, `SourceAssetService` |
| Store | In-Memory-Derby, CRUD, Upsert, `rev`-Monotonie; Schema-Migration inkl. Backfill (`DatabaseBootstrapTest`), `document_asset`/`description`, `metric_snapshot` |
| H2 | Produkterkennung, geteiltes `schema.sql`, `schema-h2.sql` für Spring Batch, H2-Store-/Batch-Smoke, H2-`BACKUP TO` |
| PDF-Layout | `PdfLayoutExtractorTest`: Kopfzeilen/Tabellen/Code/Listen aus Font- und Positionsdaten, Fixtures zur Laufzeit; `PdfOutlineParserTest` prüft Multi-Heading-Split (mehrere Starts pro Seite), Text vor dem ersten Heading und Fallback. |
| Index | `LuceneSearchIndexTest`, Heading-Rerank, Fallbacks, Seitenfelder im Hit |
| Batch | `KbIntegrationTest`, `IngestFailureIntegrationTest`, Digest |
| MCP | Tool-Handler, Contract-Tests (`pages` vorhanden/`null`), Citation-Auflösung |
| Eval | Loader, Metriken, HitMatcher, Live-Eval; `questions-ibm-chunking.yaml` deckt die Kategorien table/code/error/multi-page/syntax/heading ab |
| UI | MockMvc für Dashboard/Status/Suche/Dokument, Quelltext-Viewer (`DocumentSourceControllerTest`), Assets (`DocumentAssetControllerTest`), gemeinsame Shell (`PageChrome`), statische Assets, Routen, Escaping |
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
  (später Default); Details in [PLAN.md Anhang H](../PLAN.md#anhang-h-chunking-und-website-2026-10-25).
- Phase 2 Chunking/Parser: WP1 Chunk-Seitenbereiche aktiv (Schema v2, damals 26 785/27 617
  Chunks; aktuell nach Parser-Fix 26 665/27 497); WP2 **Multi-Heading-Split aktiv**
  (IBM 0,881/0,745, Chunking MRR 0,925); der frühere Single-Heading-Split war flach
  (0,911 → 0,910), WP3 Budget 500 ohne Gewinn. Details in
  [PLAN.md Anhang I](../PLAN.md#anhang-i-chunkingparser-phase-2-2026-10-25) und
  [PDF-QUALITY.md](PDF-QUALITY.md).
- Parser-Fix- und Alias-Runde: Kopf-/Fußzeilen im Layout-Pfad und absolute Seitennummern;
  Re-Ingest 27 497 Chunks, CICS-Alias `concurrent tasks → MXT`, IBM 160
  **0,994/0,870**, Chunking 0,966/0,888. Details in
  [PDF-QUALITY.md §10.4](PDF-QUALITY.md#104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline).
- Gruppen-Fixes: option-qualifizierte CICS-Identifier als SHOULD, kanonische
  Begriffe (TRUNCATE/SAVEPOINT/LISTAGG/EXTERNAL/nested), gezielte Heading-Begriffe,
  Gold-Label `cobol-nat-nested-if` auf EVALUATE und Outline-Prosa-Fallback für
  `RETURN IMMEDIATE`. Ergebnis: IBM 160 **0,994/0,870**, Chunking 0,966/0,888.
- Plattform-/Qualitätsrunde: Gold-Hygiene (19 Labels, IBM 0,881/0,745 → **0,913/0,802**,
  0 Fragen entfernt), Duplikat-Report (0 exakte Korpus-Duplikate), optionale H2-Implementierung,
  Docker/Gitea. Details in [PLAN.md Anhang J](../PLAN.md#anhang-j-plattform--und-qualitätsrunde-2026-10-25),
  [QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md), [PLATFORM-PLAN.md](archive/plans/2026-10-25-platform.md).
- Multi-Page-Tables + Voll-Re-Ingest (2026-10-27): IBM 160 **0,994/0,858**
  (strict 0,975/0,844), Spring 30 **1,000/0,897**, Chunking **1,000/0,881**;
  35.143 aktive Chunks, 113 Dokumente inkl. Db2 z/OS Codes (Sidecar `product=db2-zos`).
  Reports: `data/eval/final-2026-10-27-v3/`.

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
- Derby bleibt Default-System of Record, H2 ist optional; Lucene nie als Wahrheit behandeln.
- `application.yml` ist für den Betrieb maßgeblich; Plan bei Abweichungen nachziehen.
