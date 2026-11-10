---
status: archived
updated: 2026-11-10
supersedes: []
---

# Plan: Backlog-Härtung Quellen, Confluence, Redaktion, Markdown

## Ziel

Die sechs offenen Punkte aus dem archivierten Plan
`docs/archive/plans/2026-11-09-source-onboarding-home-assistant.md` sind geschlossen:

1. Quellennamen sind eindeutig; der Unterschied zwischen Speicher-Key `(kind,name)` und
   Namens-Lookup (`--kb.source`, Admin, MCP) erzeugt keinen mehrdeutigen Zustand mehr.
2. `CONFLUENCE` folgt keinen Cross-Origin-Redirects mehr, begrenzt Antwortgrößen,
   kappt `Retry-After` und schreibt keine Tokens/Query-Strings/Response-Bodies in
   persistierte Fehlermeldungen.
3. Dashboard und MCP geben `baseUri` ohne Userinfo/Query/Fragment aus.
4. Markdown verliert bei CRLF-Front-Matter, Listeneinrückungen und Inline-Endtags kein
   Template-Rauschen und keine Inhalte; `PUBLIC_WEB` matcht mit `docs/**` auch die
   `docs/`-Indexseite.
5. Die Home-Assistant-Quelle ist vollständig ingestiert und die Eval-Baseline gemessen
   (oder der Lauf ist als „nicht abgeschlossen“ mit Grund belegt).

## Non-goals

- Kein Umbau des Job-Parameters `source` auf Source-IDs. `--kb.source` bleibt ein
  Namens-String; Namen werden global eindeutig.
- Kein DB-Migrationszwang für bestehende Duplikate. `upsert` und die Admin-Validierung
  verhindern neue; ein Altbestand mit doppelten Namen bleibt ein klar gemeldeter Fehler.
- Kein genereller HTTP-Client-Refactor für alle Connectoren. Nur Confluence und die
  gemeinsamen Helfer, die dafür nötig sind.
- Keine Änderung an IBM-/`PUBLIC_WEB`-Discovery-Semantik außer der Glob-Regel für
  Verzeichnis-URLs.
- Keine Ranking-Optimierung für Home Assistant; nur Baseline messen.
- Keine Änderung an der Lizenz-/Attributionslogik.

## Current state

### 1. Quellenidentität

- DB-Key ist `(kind, name)` (`src/main/resources/db/schema.sql:13`), der Lese-Key ist
  `name`: `SourceRepository.findByName` (`store/SourceRepository.java:20`),
  `JdbcSourceRepository.findByName` (`store/jdbc/JdbcSourceRepository.java:75-80`).
- `JdbcSourceRepository.upsert` schreibt/liest dagegen `(kind, name)`
  (`:83-120`). `SourceRegistrar` prüft nur den Namen (`config/SourceRegistrar.java:45`).
- `findByName` nutzt Spring `.optional()`, also `DataAccessUtils.singleResult`: zwei
  Zeilen werfen `IncorrectResultSizeDataAccessException` statt „erste Zeile“. Das
  passiert heute in Bootstrap (`SourceRegistrar`), Batch (`DiscoverTasklet:115`),
  Preflight (`PreflightService:89`), retry-failed (`ModeRunner:375`),
  MCP-Ingest (`AdminIngestService:96`), Admin-Retry (`AdminJobService:439`) und Eval
  (`EvalRunner:866`).
- `AdminSourceService.save` validiert den Namen nur auf „nicht leer“
  (`admin/AdminSourceService.java:73-90`, `required` `:218-223`); ein zweiter Name mit
  anderem Kind wird eingefügt.
- Es gibt keinen `JdbcSourceRepository`-Test; die Source-Repository-Interaktionen in den
  Service-Tests sind Mocks, für andere Repositories (Document/Chunk) existieren echte
  JDBC-Tests.

### 2. Confluence-HTTP

- `ConfluenceConnector` nutzt `HttpClient.Redirect.NORMAL` ohne Origin-Prüfung
  (`ingest/connector/ConfluenceConnector.java:62-65`), `BodyHandlers.ofString()` ohne
  Limit (`:199`), `Retry-After` ohne Obergrenze (`:345-355`), keinen `User-Agent`
  (`:184-190`) und keine URL-Redaktion. Fehlermeldungen enthalten die volle URL und bis
  zu 300 Zeichen Response-Body (`:217-218`, `:230-231`); diese Strings landen über
  `IngestSkipListener` in `skipped_item.reason` (`ingest/batch/IngestSkipListener.java:45-50`,
  `schema.sql:147`).
- Der Sitemap-Connector hat die nötigen Bausteine bereits:
  `readBounded` (`AbstractSitemapConnector.java:754`, package-private),
  `safeUrl` (`:595-601`, protected static), `retryAfterMillis` mit 10-s-Cap (`:770-781`)
  und manuelle Same-Origin-Redirects (`:433-481`, private).
- `ConfluenceConnectorTest` deckt Redirects, Body-Größen und URL-Redaktion nicht ab
  (`src/test/.../ConfluenceConnectorTest.java:40-186`).

### 3. baseUri-Anzeige

- Öffentlich: `DashboardPageRenderer` zeigt `source.baseUri()` im Quellenblock
  (`web/DashboardPageRenderer.java:360-362`), erreichbar ohne Admin
  (`admin/AdminSecurityConfiguration.java:55-60`). `KbToolCatalog.sourceMap` liefert
  `base_uri` an `kb_list_sources`/`kb_stats` (`mcp/KbToolCatalog.java:1787`, `:877-882`,
  `:1049-1050`).
- Admin: `AdminSourcePageRenderer:33-39`/`:106-108` (ADMIN-geschützt).
- Es gibt keine gemeinsame Redaktion: `AbstractSitemapConnector.safeUrl` ist protected,
  `GitRepositoryConnector.displayRemote`/`redactedMessage` sind package-private,
  `AdminAudit.clean` ist private.

### 4. Markdown und URL-Globs

- `MarkdownParser` erkennt den Front-Matter-Schluss nur mit `' '`/`'\t'` nach `---`
  (`MarkdownParser.java:177-188`); `---\r` (CRLF) wird abgelehnt, das Front Matter bleibt
  im Dokument (`:134-142`, `:173`). `MarkdownPreprocessor` splittet auf `\n` und behält
  `\r` (`MarkdownPreprocessor.java:51-52`).
- `MarkdownPreprocessor.isIndentedCode` behandelt jede Zeile mit ≥4 Leerzeichen als Code
  (`:432-438`), auch Listenfortsetzungen; `findBlockEnd`/`scanTagLines` überspringen
  solche Zeilen (`:165-167`, `:199-201`), aber Inline-Code-Spans werden beim Endtag-Scan
  nicht übersprungen (`:147-175`).
- `PublicWebConnector.globPath` entfernt alle abschließenden `/` (`PublicWebConnector.java:53-59`);
  `SourceGlobs` matcht den Pfad ohne Index-Variante (`SourceGlobs.java:48-61`). Damit
  matcht `docs/**` die Sitemap-URL `.../docs/` (Pfad `docs`) nicht.
- Tests: `MarkdownParserTest` ist LF-only (`:129-183`), `MarkdownPreprocessorTest` hat
  keinen Listen-/Inline-Endtag-Fall (`:191-209`), `PublicWebConnectorTest` keinen
  `docs/`-Index-Fall (`:110-150`).

### 5. HA-Voll-Ingest

- Rezept: `docs/SOURCES.md:442-447`; sichere Embedding-Werte 2/8 aus
  `scripts/reload-and-eval.sh:45-52` und `AGENTS.md:84-92`.
- Der Vorlauf hat nur `mqtt.markdown` geparst (`chunks=71`), nicht den vollen Korpus.
  `docs/SEARCH.md:554-562` sagt ausdrücklich „keine Baseline“.
- Ein voller Lauf braucht ein eigenes `KB_HOME` (Lock, ein Prozess pro `KB_HOME`) und
  darf `./data` nicht anfassen; der Checkout aus dem Smoke liegt unter
  `/tmp/opencode/kb-ha-smoke/repos/git_repo-home-assistant-docs`.

## Constraints

- Java 21/Spring Boot, keine neuen Dependencies.
- Tests ohne Netz: lokale `com.sun.net.httpserver.HttpServer`, lokale Git-Repos.
- Parser-/Chunker-Änderungen an Markdown ändern Chunk-Text/Hashes → bestehende
  Markdown-Quellen brauchen `--kb.full-rescan=true`; das wird dokumentiert.
- `source.name` bleibt der öffentliche Schlüssel für `--kb.source`, MCP und Admin-Jobs.
  Die DB-Constraint `(kind,name)` bleibt; Eindeutigkeit des Namens wird zusätzlich
  validiert.
- Persistierte Skip-Gründe dürfen keine Tokens/Query-Strings/Response-Bodies enthalten.
- Der HA-Voll-Ingest läuft in eigenem `KB_HOME`, ohne Timeout, mit
  `--kb.embedding.threads=2 --kb.embedding.batch-size=8`; `serve` auf diesem `KB_HOME`
  bleibt gestoppt (`AGENTS.md:47-49`).
- Doku-Lifecycle: Front Matter, Plan-Registry, `scripts/check-docs.sh` → exit 0.

## Approach

### P1 — Globale Namenseindeutigkeit

1. `SourceRepository` erweitern:
   - `findByKindAndName(SourceKind, String)` für den Update-/Bootstrap-Vergleich,
   - `findAllByName(String)` für die Duplikaterkennung.
2. `JdbcSourceRepository.upsert` prüft vor einem Insert, ob der Name bereits existiert
   (gleiches **oder** anderes Kind) und wirft `IllegalArgumentException` mit den
   vorhandenen Kinds. `findByName` fängt `IncorrectResultSizeDataAccessException` und
   wirft `IllegalStateException("Source name 'x' is not unique (ids …); see
   docs/OPERATIONS.md#quellen-name-bereinigen")`, damit Altbestände eine
   handlungsfähige Meldung liefern. Gleiches Kind bleibt der idempotente Update-Pfad.
3. `SourceRegistrar` nutzt `findAllByName`:
   - gleicher Name + gleiches Kind → no-op (bestehendes Verhalten),
   - gleicher Name + anderes Kind → WARN + skip (kein Startup-Crash),
   - sonst `upsert`.
4. `AdminSourceService.save` (beide Overloads) lehnt bei `id == null` **jeden** bereits
   vorhandenen Namen ab (gleiches oder anderes Kind); bei Edit bleibt der Name
   unveränderlich.
5. Altbestands-Reparatur: `docs/OPERATIONS.md` bekommt ein kurzes Runbook (alle Modi
   stoppen, Backup, Derby-`ij`-`UPDATE source SET name = ... WHERE id = ...`, Neustart);
   die Fehlermeldung nennt das Runbook. Kein neuer Delete-Endpunkt.
6. Tests: neuer `JdbcSourceRepositoryTest` (H2/Test-DB: Insert, gleiches Kind =
   idempotenter Update, anderes Kind = `IllegalArgumentException`, `findAllByName`,
   `findByName`-Mehrzeilenmeldung), `SourceRegistrarTest` (gleiches Kind no-op, anderes
   Kind WARN+skip), `AdminSourceServiceTest` (Duplikat gleiches/anderes Kind abgelehnt).

### P2 — Confluence-HTTP härten

1. Neues package-private `HttpSupport` in `ingest/connector`:
   `readBounded(InputStream, long, String)`, `closeQuietly(HttpResponse<?>)`,
   `safeUrl(String)`, `retryAfterMillis(HttpResponse<?>, int)` (10-s-Cap),
   `Origin`/`originOf(URI)` (Scheme/Host lowercase, `www.`-unabhängig, Effektivport) und
   `sameOrigin(URI, URI)` auf normalisierten Origins.
2. `AbstractSitemapConnector` delegiert seine Helfer an `HttpSupport` (inkl.
   `Origin`/`originOf`/`sameOrigin`); Verhalten unverändert, bestehende Tests bleiben
   grün, plus ein `www.`-Host-Redirect-Test in `PublicWebConnectorTest`.
3. `ConfluenceConnector`:
   - URL einmal vor der Retry-Schleife validieren (`URI.create` in `try`,
     `IllegalArgumentException` → `ConnectorException` mit `safeUrl`); IO-Fehler melden
     nur `e.getClass().getSimpleName()`, nie `e.getMessage()`.
   - `Redirect.NEVER`; `Location` manuell auflösen, maximal 5 Hops, nur same-origin
     (normalisierter Origin); Cross-Origin/nicht-http(s) → `ConnectorException` ohne
     Request. Schema-Wechsel (http→https) gilt als cross-origin, wird abgelehnt und die
     Meldung nennt die konfigurierte `baseUri` mit dem Hinweis, sie auf die HTTPS-URL
     umzustellen.
   - `BodyHandlers.ofInputStream()` + `readBounded` (64 MiB); `Content-Length` über dem
     Limit vor dem Lesen ablehnen; Response in jedem Fehler-/Limitpfad schließen.
   - `Retry-After` über `HttpSupport` kappen; `User-Agent` aus `SourceConfig`.
   - Fehlermeldungen mit `safeUrl`, ohne Response-Body; `baseUri`-Meldung ohne
     Userinfo/Query.
4. Tests: Cross-Origin-Redirect abgelehnt (zweiter lokaler Server, 0 Requests),
   Same-Origin-Redirect verfolgt, `www.`-Host als same-origin, `readBounded`-Limit,
   `HttpSupport.retryAfterMillis` direkt mit synthetischer `HttpResponse` (kein 10-s-Sleep),
   Fehlermeldung ohne `?token=`/Body-Text.

### P3 — baseUri redigieren

1. Neue öffentliche Utility `util/UrlRedaction.safe(String)`:
   - URI mit Scheme: Userinfo, Query und Fragment entfernen, Scheme/Host/Port/Pfad
     behalten.
   - scp-artig **beide** Formen: `user@host:path` und `user:pass@host:path`
     → `host:path` (Passwort verschwindet).
   - lokale Pfade (`/documents/...`, `./data/...`) unverändert; ungültige Remote-Strings
     liefern den bestehenden Sentinel `<invalid-remote>` nicht — dieser bleibt in
     `GitRepositoryConnector` und wird dort weiter getestet.
2. `DashboardPageRenderer` (öffentlich) und `KbToolCatalog.sourceMap` (MCP) nutzen die
   Utility. `AdminSourcePageRenderer` bleibt vollständig (ADMIN), damit die Quelle
   editierbar bleibt; die Admin-Tabelle darf redigiert werden, das Formular nicht.
3. `GitRepositoryConnector.displayRemote` delegiert jeden String mit URI-Scheme
   (`^[a-z][a-z0-9+.-]*://`, inkl. `ssh://`/`git://`) an `UrlRedaction`; lokale Pfade und
   scp-artige Remotes (`user@host:path`) bleiben unverändert, ebenso der
   `<invalid-remote>`-Sentinel, damit `redactedMessage` weiter funktioniert.
4. Tests: `UrlRedactionTest` (Userinfo, Query, Fragment, beide scp-Formen, lokaler Pfad,
   `ssh://` mit Query); neuer `DashboardPageRendererTest` (kein `token@`/`?token=` im
   HTML); `KbToolCatalogContractTest` (strukturierte `base_uri` redigiert, Textausgabe
   unverändert); `GitRepositoryConnectorTest` behält die drei `displayRemote`-Fälle.

### P4 — Markdown-Kanten und Index-Glob

1. `MarkdownParser` normalisiert CRLF (`\r\n`/`\r` → `\n`) vor Front-Matter und
   Preprocessor; Test mit CRLF-Front-Matter und CRLF-Body.
2. `MarkdownPreprocessor`:
   - Listenfortsetzung als Zustandsautomat: Listenmarker
     (`^\s*(?:[-*+]|\d+[.)])\s+`) merkt sich die Item-Einrückung; eine Zeile mit
     4+ Leerzeichen relativ dazu ist Fortsetzung (Inline-Verarbeitung), keine
     Indented-Code-Zeile. Eine Leerzeile beendet den Listenkontext; ein Codeblock nach
     einer Leerzeile bleibt Code.
   - Fences **innerhalb** eines Listenitems (auch mit 4+ Leerzeichen) bleiben Fences und
     schützen ihren Inhalt; `fenceOpen`/`fenceCloser` prüfen die Einrückung relativ zur
     Item-Einrückung.
   - `findBlockEnd`/`scanTagLines` überspringen Backtick-Spans (bestehender
     `codeSpanEnd`), damit ein literales `{% endnote %}` im Code den Block nicht schließt.
3. `PublicWebConnector`: `globPaths(String url)` wertet den Pfad über
   `URI.getRawPath()` aus (nicht den rohen URL-String, damit Query-Strings nichts
   verändern) und entfernt abschließende `/`; es wird **keine** synthetische
   `<pfad>/index`-Variante erzeugt. `SourceGlobs` lässt einen Glob, der auf `/**` endet,
   stattdessen auch sein eigenes Verzeichnis matchen (`docs/**` matcht den Pfad `docs`);
   ein blankes `index` bleibt segmentgebunden. Die Regel gilt für Include- **und**
   Exclude-Globs in `AbstractSitemapConnector.matchesGlobs`. `docs/**` matcht damit
   `.../docs/` und `.../docs/mqtt/`.
4. Tests: CRLF-Frontmatter, Listen-Callout, Fence im Listenitem, Inline-Endtag,
   `docs/`-Index-Seite **mit Query-String** in `PublicWebConnectorTest`,
   `IbmDocsConnectorTest` bleibt grün.
5. Doku: `docs/SOURCES.md` (Glob-Verhalten, Full-Rescan nach Markdown-Änderung).

### P5 — HA-Voll-Ingest und Eval-Baseline

- `mvn -B -ntp -DskipTests package`; neues `KB_HOME=/tmp/opencode/kb-ha-full`; den
  vorhandenen Checkout aus dem Smoke dorthin kopieren (kein zweiter 620-MB-Clone).
- **Checkout pinnen:** eine Kopie von `examples/home-assistant-docs.yml` nach
  `/tmp/opencode/kb-ha-full/ha-full.yml` legen und dort `"update":false` setzen, damit
  der kopierte Stand nicht still auf den aktuellen `current`-Tip springt.
  `git -C …/repos/git_repo-home-assistant-docs rev-parse HEAD` notieren; mit
  `git ls-tree -r --name-only HEAD -- source` alle 14 Eval-`external_id`s prüfen.
  Fehlt eine ID, wird der Lauf nicht als Baseline gewertet.
- **Embedding-Modelle:** `data/models` nach `/tmp/opencode/kb-ha-full/models` kopieren
  (oder symlinken). `doctor` muss `embedding: ready` melden; `doctor` exit 0 allein
  reicht nicht (ein fehlendes Modell bleibt READY). `embedding_self_test` ist nur im
  `serve`-Modus verfügbar und bleibt bei `doctor` `not_run`; stattdessen nach dem Batch
  `embedded_vectors > 0` und eine Embedding-Coverage nahe 1 prüfen (oder `serve` kurz
  starten und den Health-Self-Test lesen). Ist das Modell nicht verfügbar oder bleibt
  `embedded_vectors` 0, ist die Hybrid-Baseline ungültig und der Lauf wird nicht als
  Baseline gewertet.
- Batch mit beiden Flags:
  `KB_HOME=/tmp/opencode/kb-ha-full java -jar target/kb.jar
  --spring.config.additional-location=file:/tmp/opencode/kb-ha-full/ha-full.yml
  --kb.home=/tmp/opencode/kb-ha-full --kb.mode=batch --kb.source=home-assistant-docs
  --kb.full-rescan=true --kb.embedding.threads=2 --kb.embedding.batch-size=8`
  im Hintergrund, ohne Timeout.
- Danach `doctor` und Eval mit demselben Home/YAML:
  `KB_HOME=/tmp/opencode/kb-ha-full java -jar target/kb.jar
  --spring.config.additional-location=file:/tmp/opencode/kb-ha-full/ha-full.yml
  --kb.home=/tmp/opencode/kb-ha-full --kb.mode=doctor`
  bzw.
  `… --kb.mode=eval --kb.eval.file=src/main/resources/eval/questions-home-assistant.yaml
  --kb.eval.mode=hybrid --kb.eval.top-k=10`.
- Metriken (Recall/MRR/p95, Fragenanzahl, Chunk-Zahl), `git rev-parse HEAD` und den
  `corpus_fingerprint` aus dem Eval-Report in `docs/SEARCH.md` eintragen. Meldet der
  Eval-Lauf eine ungültige Gold-Auflösung (`resolution=invalid`), wird keine Baseline
  eingetragen. Wird der Lauf nicht abgeschlossen, bleibt „keine Baseline“ stehen und der
  Bericht nennt den Grund (Laufzeit/Platz/Netz/Embedding fehlt).
- `./data` und der laufende `serve`-Prozess bleiben unberührt.

### P5a — Leere Markdown-Stubs (Nachtrag aus dem ersten Voll-Ingest)

Der erste HA-Voll-Ingest brach am Skip-Limit 50 ab: 156+ `_integrations`-Seiten
bestehen nur aus Front Matter + `{% include ... %}`. `MarkdownParser` wirft dafür
`EmptyDocumentException`; `DocumentIngestProcessor` behandelt das als zero-chunk
`ChangedDocument`: der neue Hash wird gespeichert, alte Sections/Chunks werden gelöscht,
und der nächste Lauf nimmt den Unchanged-Pfad (kein `FAILED`, kein Skip-Limit-Abbruch).
Front-Matter-`title` allein erzeugt weiterhin einen Titel-Chunk. Kein
Skip-Limit-/Writer-/DB-Umbau.

### P6 — Doku und Abschluss

- `docs/SOURCES.md` (Namenseindeutigkeit, Confluence-Sicherheitsgrenzen, Index-Glob,
  Full-Rescan), `docs/DEVELOPMENT.md` (Test-/Connector-Hinweise),
  `docs/SEARCH.md` (Baseline oder „nicht abgeschlossen“), `docs/OPERATIONS.md`
  (Confluence-/Redaktionshinweis).
- Plan/Wellenplan/Bericht archivieren, Backlog-Zeilen entfernen oder aktualisieren.

## Work breakdown

| Paket | Schritte | Dateien | Verifikation |
|---|---|---|---|
| P1 | Interface + SQL + Registrar + Admin + Tests | `store/SourceRepository.java`, `store/jdbc/JdbcSourceRepository.java`, `config/SourceRegistrar.java`, `admin/AdminSourceService.java`, `src/test/.../JdbcSourceRepositoryTest.java` (neu), `SourceRegistrarTest.java`, `AdminSourceServiceTest.java` | `mvn -B -ntp -Dtest=JdbcSourceRepositoryTest,SourceRegistrarTest,AdminSourceServiceTest test` |
| P2 | `HttpSupport`, Confluence-Fixes, Tests | `ingest/connector/HttpSupport.java` (neu), `ConfluenceConnector.java`, `AbstractSitemapConnector.java`, `ConfluenceConnectorTest.java`, `PublicWebConnectorTest.java` | `mvn -B -ntp -Dtest=ConfluenceConnectorTest,PublicWebConnectorTest,IbmDocsConnectorTest test` |
| P3 | `UrlRedaction`, Renderer/MCP, Tests | `util/UrlRedaction.java` (neu), `web/DashboardPageRenderer.java`, `mcp/KbToolCatalog.java`, `ingest/connector/GitRepositoryConnector.java`, `src/test/.../UrlRedactionTest.java` (neu), `DashboardPageRendererTest.java` (neu), `KbToolCatalogContractTest.java`, `GitRepositoryConnectorTest.java` | `mvn -B -ntp -Dtest=UrlRedactionTest,DashboardPageRendererTest,KbToolCatalogContractTest,GitRepositoryConnectorTest test` |
| P4 | CRLF/Listen/Inline/Index-Glob | `ingest/parse/MarkdownParser.java`, `MarkdownPreprocessor.java`, `ingest/connector/PublicWebConnector.java`, `AbstractSitemapConnector.java`, `MarkdownParserTest.java`, `MarkdownPreprocessorTest.java`, `PublicWebConnectorTest.java` | `mvn -B -ntp -Dtest=MarkdownParserTest,MarkdownPreprocessorTest,PublicWebConnectorTest,IbmDocsConnectorTest test` |
| P5 | Voll-Ingest + Eval | Betrieb, `docs/SEARCH.md`, Bericht | Checkout pinnen + 14/14 Gold prüfen, Modelle kopieren, `doctor` `embedding: ready`, nach dem Batch `embedded_vectors > 0`/Coverage, `batch` + `eval`; SHA/Fingerprint/Zahlen im Bericht |
| P5a | Leere Markdown-Stubs | `ingest/parse/EmptyDocumentException.java` (neu), `MarkdownParser.java`, `ingest/batch/DocumentIngestProcessor.java`, `MarkdownParserTest.java`, `DocumentIngestProcessorTest.java` | `mvn -B -ntp -Dtest=MarkdownParserTest,MarkdownPreprocessorTest,DocumentIngestProcessorTest test`; Voll-Ingest ohne Skip-Limit-Abbruch |
| P6 | Doku + Archiv | `docs/SOURCES.md`, `docs/DEVELOPMENT.md`, `docs/SEARCH.md`, `docs/OPERATIONS.md`, `docs/plans/README.md`, `docs/archive/README.md` | `scripts/check-docs.sh` → OK |

## Test strategy

- P1: echter Repository-Test gegen die Test-DB (kein Mock), Duplicate-Name-Fall,
  `findByKindAndName`; Registrar-/Admin-Validierung.
- P2: lokale HTTP-Server für Cross-Origin-Ablehnung, Same-Origin-Redirect, Body-Limit,
  Retry-Cap, URL-/Body-Redaktion; alle bestehenden Confluence-Tests bleiben grün.
- P3: Unit-Test der Redaktion (Userinfo, Query, Fragment, scp, lokaler Pfad);
  Renderer-/MCP-Ausgabe ohne Token.
- P4: CRLF, Listenfortsetzung, Fence im Listenitem, literales Endtag **innerhalb eines
  offenen Blocks**, `docs/`-Index-Glob mit Query-String; bestehende Markdown-Tests
  (Indented Code, Inline-Spans) bleiben unverändert grün.
- P5: voller `mvn -B -ntp test` vor dem Betriebslauf; `doctor`/`eval`-Ausgabe als
  Nachweis.

## Risks

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Namens-Validierung bricht Altbestand | Start schlägt fehl | Registrar nur WARN+Skip; `upsert` nur bei neuem Duplikat; Doku |
| Confluence-Redirect-Verbot bricht legitime http→https-Redirects | Dokument-Fail | same-origin (Schema-Wechsel ist cross-scheme und wird abgelehnt) dokumentieren; Test |
| Body-Cap zu klein für große Confluence-Seiten | Parse-Fehler | 64 MiB, gleicher Wert wie Sitemap-Dokumente |
| `UrlRedaction` verändert lokale Pfade | kaputte Anzeige | lokale Pfade unverändert; Test |
| CRLF-Normalisierung ändert Hashes | Re-Ingest | Full-Rescan-Pflicht dokumentieren |
| HA-Voll-Ingest dauert/verbraucht CPU | kein Abschluss | eigener `KB_HOME`, Hintergrund, 2/8, Abbruch möglich; Bericht ehrlich |
| Markdown-Listen-Heuristik verändert Code-Erkennung | Code wird Prosa | Test: Code nach Leerzeile bleibt Code, Listenfortsetzung wird Prosa |

## Assumptions

1. `.optional()` wirft bei >1 Zeile (`DataAccessUtils.singleResult`); geprüft an der
   Spring-Version im Projekt. Prüfung: `JdbcSourceRepositoryTest` mit zwei Zeilen.
2. Confluence liefert JSON mit `Content-Length` oder gestreamtem Body; ein 64-MiB-Cap
   reicht für reale Seiten. Prüfung: bestehende Confluence-Tests + lokaler Server.
3. Lokale Pfade als `baseUri` dürfen unverändert angezeigt werden (kein Geheimnis).
   Prüfung: `UrlRedactionTest`.
4. Der HA-Checkout aus dem Smoke ist wiederverwendbar (`/tmp/opencode/kb-ha-smoke/repos/...`).
   Prüfung: Verzeichnis existiert; sonst neuer Clone.
5. Die Embedding-Modelle liegen unter `data/models` und werden in das Test-`KB_HOME`
   kopiert/symlinkt; ohne sie ist die Hybrid-Baseline ungültig. Prüfung:
   `doctor`/`kb_stats` vor dem Eval.
6. Ein voller HA-Lauf passt in die verfügbare Zeit/Platz (358 GB frei). Prüfung:
   Hintergrundlauf; bei Abbruch bleibt „keine Baseline“.
7. `DashboardPageRendererTest` ist neu; es gibt heute nur
   `DashboardPageControllerTest`. Prüfung: Testdatei anlegen.
8. Die Verzeichnis-Glob-Regel (`docs/**` matcht auch `docs`) gilt für Include- und
   Exclude-Globs; ein blankes `index` bleibt segmentgebunden. Prüfung:
   `PublicWebConnectorTest`.

## Open questions

- Soll die Eval-Baseline im selben `KB_HOME` wie der Live-Korpus liegen? Der Plan nutzt
  ein getrenntes `/tmp/opencode/kb-ha-full`, damit `./data` unberührt bleibt; die Zahlen
  sind trotzdem auf dem HA-Korpus gemessen.

## Exit-Kriterien

1. `upsert`/`SourceRegistrar`/Admin lehnen einen doppelten Namen mit anderem Kind klar
   ab; `findByKindAndName` ist getestet.
2. Confluence folgt nur same-origin, capped Bodies/Retry-After und schreibt keine
   Tokens/Bodies in Skip-Gründe; Tests grün.
3. Dashboard und MCP zeigen `baseUri` ohne Userinfo/Query/Fragment; Tests grün.
4. CRLF-Frontmatter, Listen-Callout, Inline-Endtag und `docs/`-Index-Glob sind getestet;
   bestehende Markdown-Tests grün.
5. `mvn -B -ntp test` grün und `scripts/check-docs.sh` liefert `docs check OK`.
6. HA-Voll-Ingest und Eval sind entweder gemessen (Zahlen, Commit-SHA und
   `corpus_fingerprint` in `docs/SEARCH.md`) oder als „nicht abgeschlossen“ mit Grund im
   Bericht belegt; eine ungültige Gold-Auflösung verhindert die Baseline.
