---
status: archived
updated: 2026-11-09
supersedes: []
---

# Plan: Quellen-Onboarding härten und Home-Assistant-Dokumentation anbinden

## Ziel

Zwei beobachtbare Ergebnisse:

1. Eine neue Dokumentationsquelle lässt sich in wenigen Schritten anbinden: ein Eintrag in
   `kb.sources[]` mit `kind`, `baseUri`, `licenseTag` und `configJson`, danach
   `preflight` → `batch --kb.source=<name>` → Suche mit Produktfilter. Für öffentliche
   HTML-Doku mit Sitemap gibt es dafür künftig den bislang toten `kind: PUBLIC_WEB`;
   Markdown-/Jekyll-Seiten werden ohne Template-Rauschen und mit Front-Matter-Titel
   indexiert; mehrere Include-/Exclude-Präfixe sind pro Quelle möglich.
2. `home-assistant/home-assistant.io` ist als Quelle `home-assistant-docs` definiert,
   dokumentiert, mit Produkt-Scope und Beispielkonfiguration hinterlegt und über
   Fixture-Tests sowie einen `preflight`-Lauf gegen das echte Repository belegt.

## Non-goals

- Kein Voll-Ingest des gesamten HA-Korpus als Testpflicht. Der Lauf ist ein Betriebsschritt
  mit Netz und ~620 MB Checkout; die Befehle stehen im Beispiel und in `docs/SOURCES.md`.
- Kein Sparse-Checkout und keine Teil-Clone-Filter. JGit 7.8 bietet im vorhandenen
  `CloneCommand` weder `setSparseCheckout` noch Blob-Filter (`javap` auf
  `org.eclipse.jgit-7.8.0*.jar`); `excludeGlobs` verkleinert den **Index**, nicht den
  Checkout. Das wird dokumentiert, nicht versprochen.
- Keine neue Präsentations-Pipeline für Markdown. Der Reader nutzt weiter
  `ChunkBodyRenderer`; AsciiDoc-/PDF-Präsentation bleibt unverändert. Relative
  Markdown-Bilder (Bild-Syntax mit relativem Pfad) werden nicht in `document_asset`
  übernommen und bleiben im Reader unaufgelöst.
- Keine Auflösung von Jekyll-`{% include %}`-Snippets. Includes werden entfernt; dadurch
  können Setup-Schritte fehlen, die nur in `source/_includes/integrations/config_flow.md`,
  `source/_includes/triggers/ui_header.md` und ähnlichen Fragmenten stehen. Die Grenze
  wird dokumentiert.
- Kein Umbau der Namens-Identität `(kind, name)` → global eindeutiger Name. Der
  `findByName`-Fußabdruck bleibt bestehen und wird als Backlog-Punkt vermerkt.
- Kein neuer `MARKDOWN_DIR`/`DOCS_DIR`-Connector für gemischte Verzeichnisse. Git deckt den
  HA-Fall ab; lokale Markdown-Verzeichnisse bleiben ein Folgeschritt.
- Keine Ranking-Optimierung für `home-assistant` (keine ungemessenen BM25-Gewichte, kein
  Cross-Encoder). Produktfilter und Auto-Scope werden ergänzt; der Query-Pfad bleibt der
  Default-/Nicht-IBM-Pfad. Answerability bleibt ungemessen.

## Current state

### Erweiterungspunkte (Ist)

- Quellenmodell: `kb.sources[]` bindet auf `KbProperties.SourceDefinition`
  (`src/main/java/org/example/kb/config/KbProperties.java:39`, `:1899-1905`).
- Kind-Enum: `PUBLIC_WEB`, `CONFLUENCE`, `PDF_DIR`, `HTML_DIR`, `GIT_REPO`, `IBM_DOCS`
  (`src/main/java/org/example/kb/domain/SourceKind.java:3-10`).
  `PUBLIC_WEB` hat **keinen** Connector; `ConnectorRegistry.connectorFor` wirft zur Laufzeit
  `"No connector registered for source kind PUBLIC_WEB"`
  (`src/main/java/org/example/kb/ingest/connector/ConnectorRegistry.java:21-27`).
  Die Admin-Auswahl bietet den Wert trotzdem an
  (`src/main/java/org/example/kb/admin/AdminSourcePageRenderer.java:98-105`).
- Connector-Vertrag: `kind()`, `discover()`, `fetch()`, optional bedingtes
  `fetch(source, candidate, previous)` (`SourceConnector.java:9-29`); Discovery ist
  `complete` oder `partial` + `allExternalIds` (`Discovery.java:17-33`).
- Git: MIME-Whitelist `.adoc/.md/.markdown/.html/.pdf`, Skip-Verzeichnisse inkl. `assets`,
  `partials`, `examples` (`GitRepositoryConnector.java:53-65`); Include-/Exclude-Glob
  **einzelne** Strings. Entscheidend: gematcht wird `checkout.relativize(path)`, also
  **inklusive** `subdir`; ein Glob mit `/` matcht den vollen Repo-Pfad, sonst nur den
  Dateinamen (`GitRepositoryConnector.java:98-108`, `:334-337`). Präzedenzfall:
  `examples/spring-batch-docs.yml:20` schreibt den Exclude als
  `spring-batch-docs/modules/ROOT/pages/…`, obwohl `subdir` schon gesetzt ist.
- Verzeichnisse: `AbstractDirectoryConnector` kennt genau eine Extension-Menge und einen
  MIME-Typ (`:43-45`), Glob nur gegen den Dateinamen (`:60-61`).
- IBM Docs: sitemap-basierte Discovery inkl. Sitemap-Index, `lastmod`-Inkrement,
  `maxPages`, HTTP-Validatoren und Retry liegt komplett in `IbmDocsConnector`
  (`:80-145`, `:147-188`, `:236-289`). Das ist die Vorlage für `PUBLIC_WEB`.
  Bestehende Tests prüfen nur die **partiellen** Fälle (`complete()==false`,
  `allExternalIds().hasSize(3)`, `IbmDocsConnectorTest.java:99-126`); sie prüfen
  **nicht** `complete()==true`, die exakte vollständige ID-Menge oder die sortierte
  Kandidatenreihenfolge.
- Markdown: `MarkdownParser` entfernt Front Matter, rendert CommonMark → HTML und delegiert
  an `HtmlDocumentParser` (`MarkdownParser.java:47-77`). Front-Matter-`title` wird
  verworfen; Liquid-Tags (`{% include %}`, `{% term %}`, `{% my %}`, `{% configuration %}`,
  `{% important %}` …) landen als Klartext im Chunk. HA nutzt genau diese Tags massiv.
- Parser-Wahl: erstes `supports()`, automatische Bean-Registrierung über `List<DocumentParser>`
  (`ParserRegistry.java:18-25`). Die Doku behauptet noch manuelle Registrierung
  (`docs/DEVELOPMENT.md:166`).
- Produkt: freier String; Default-Liste und Labels in
  `SearchFilterOptions.java:22-38`, Auto-Erkennung in `ProductScope.java:37-45`.
  Die Default-Liste ist in `SearchFilterServiceTest.java:36-38` und `:65-67` exakt
  festgeschrieben.
- Eval: je Quelle ein `questions-*.yaml` in `src/main/resources/eval/` **und**
  `src/test/resources/eval/`; Admin-Whitelist in `AdminEvalService.java:44-45`.
  `AdminEvalService.files()` scannt zusätzlich `src/test/resources/eval`
  (`AdminEvalService.java:42-43`), dort abgelegte Sets erscheinen in Dev-Läufen also
  ohnehin. Ein Beispiel-YAML wird von keinem Test geladen.
- MCP-Produkthinweis nennt nur `db2, cics, cobol, zos, spring-boot, spring-batch`
  (`src/main/java/org/example/kb/mcp/KbToolCatalog.java:259-260`).

### Reibung beim Anbinden einer neuen Quelle

| # | Reibung | Beleg | Dieser Plan |
|---|---|---|---|
| R1 | `PUBLIC_WEB` ist deklariert, aber nicht implementiert; Auswahl scheitert erst beim Job | `SourceKind.java:3-10`, `ConnectorRegistry.java:21-27` | P1 |
| R2 | Nur ein Include-/Exclude-Glob pro Quelle; echte Doku-Sites brauchen mehrere Präfixe | `SourceConfig.java:15-16`, `GitRepositoryConnector.java:98-108` | P1 |
| R3 | Markdown verliert Front-Matter-Titel und behält Liquid-/Jekyll-Tags als Prosa | `MarkdownParser.java:53`, `:62-77` | P2 |
| R4 | Onboarding-Doku ist veraltet (Schema 5 statt 8, `nextCursor`, manuelle Parser-Registrierung) | `docs/DEVELOPMENT.md:133`, `:159`, `:166` | P4 |
| R5 | Kein Beispiel und kein Rezept für eine sitemap-/markdown-basierte öffentliche Quelle; `IBM_DOCS` ist der einzige Sitemap-Fall | `docs/SOURCES.md:13-19`, `examples/` | P1/P4 |
| R6 | Kind→Connector-Abdeckung ist nicht getestet; IBM-Tests sichern nur partielle Discovery ab (kein `complete==true`, keine exakte ID-Menge/Ordnung) | `ConnectorRegistry.java`, `IbmDocsConnectorTest.java:99-126` | P1 |
| R7 | Namens-Lookup ignoriert `kind`, obwohl der DB-Key `(kind,name)` ist | `SourceRegistrar.java:45-51`, `JdbcSourceRepository.java:75-80` | Backlog, bewusst nicht hier |

### Home Assistant (Ist, geprüft am 2026-11-09)

Prüfbar über GitHub-API und Tree-Listing:
`https://api.github.com/repos/home-assistant/home-assistant.io` und
`https://api.github.com/repos/home-assistant/home-assistant.io/git/trees/current?recursive=1`.

- Repository: `https://github.com/home-assistant/home-assistant.io`, Default-Branch
  `current`, **keine Tags** (`/tags` liefert `[]`); Checkout-Größe ~620 MB, davon
  ~482 MB `source/images`.
- Doku liegt als Markdown mit YAML-Front-Matter unter `source/`:
  `_integrations` (1.609), `_actions` (1.095), `_triggers` (215),
  `_template_functions` (206), `_conditions` (172), `_docs` (88), `_dashboards` (45),
  `_faq` (29), `_building_blocks` (14) sowie Prosa-Seiten wie `common-tasks`,
  `getting-started`, `voice_control`, `more-info`, `installation`.
- Nicht indexieren: `_posts` (Blog, 550), `changelogs` (58), `_includes` (86),
  `_data`, `_layouts`, `_templates`, `_integrations/_integration_docs_template.markdown`.
- Lizenz: **CC BY-NC-SA 4.0** (`README.md`, `LICENSE.md` im Repo, geprüft per Raw-URL).
- Veröffentlichte Site: 4.428 URLs im Sitemap (`https://www.home-assistant.io/sitemap.xml`);
  alle `lastmod`-Werte sind der Deploy-Zeitpunkt, HTTP-Antworten ohne
  `ETag`/`Last-Modified` (geprüft per `curl -I`). Deshalb `GIT_REPO` statt `PUBLIC_WEB`.

## Constraints

- Java 21/Spring Boot, keine neuen Dependencies. JGit 7.8 und CommonMark 0.31 sind vorhanden.
- Bestehende Tests und Verhalten dürfen nicht brechen: `IbmDocsConnectorTest` ist das Gate
  für den Sitemap-Refactor (vorher um die fehlenden Semantik-Assertions ergänzen);
  `MarkdownParserTest` für die Parser-Änderung.
- Tests brauchen kein Netz: HTTP über `com.sun.net.httpserver.HttpServer`
  (`IbmDocsConnectorTest.java:36-80`), Git über lokale Repos (`GitRepositoryConnectorTest.java:30-60`).
- **Glob-Semantik:** Pfad mit `/` im Glob → voller, checkout-relativer Pfad (inkl.
  `subdir`); Glob ohne `/` → Dateiname. `*` bedeutet daher „jede Datei“, auch verschachtelt.
  Neue Konfigurationen müssen den `subdir`-Präfix mitschreiben.
- Selektoren/Globs sind untrusted input: Pfad-Confinement bleibt, Sitemap-XML bleibt mit
  `disallow-doctype-decl` gehärtet (`IbmDocsConnector.java:295-306`).
- `licenseTag` ist Pflicht; HA-Inhalte sind non-commercial. Länge passt in `VARCHAR(32)`
  (`schema.sql:9`).
- **Full-Rescan:** Jede Änderung an `MarkdownParser`/`MarkdownPreprocessor` ändert Chunk-
  Text und -Hashes. Bestehende Markdown-Quellen brauchen danach
  `--kb.full-rescan=true`; `rebuild-index` parst nicht neu (`AGENTS.md`, Abschnitt
  „Parser, chunker, or page-metadata changes“). Das gilt auch für die neue HA-Quelle bei
  späteren Parser-Änderungen. Neue Quellen sind ohnehin Erstablettern.
- Doku-Lifecycle: Front Matter, `docs/plans/README.md`-Eintrag, `scripts/check-docs.sh`
  muss `exit 0` liefern (`AGENTS.md`, `scripts/check-docs.sh:49-116`). Beim Abschluss
  `git mv` nach `docs/archive/plans/`, `status: archived`, Zeile in
  `docs/archive/README.md`, Eintrag aus „Aktiv“ entfernen.

## Approach

### Entscheidung für Home Assistant: `GIT_REPO`, nicht `PUBLIC_WEB`

| Kriterium | `GIT_REPO` (gewählt) | `PUBLIC_WEB` (verworfen) |
|---|---|---|
| Erstlauf | ein Clone (~620 MB), danach Delta-Fetch | 4.428 HTTP-Requests, bei 1 req/s ~74 min |
| Folge-Läufe | `git fetch` + Hash-Skip | kein `ETag`/`Last-Modified` → jeder Lauf lädt alles neu |
| Last auf HA-Site | ein Git-Fetch | tausende Requests pro Lauf |
| Textqualität | Markdown mit Front Matter; Liquid muss vorverarbeitet werden | gerendertes HTML; Boilerplate-/Navigationsrisiko |
| Drift | Branch `current` (keine Tags) | Sitemap ist ebenfalls `current` |
| Offline | Checkout bleibt nutzbar (`update:false`) | nein |

`PUBLIC_WEB` wird trotzdem als generischer Enabler gebaut (R1), weil es für andere
Doku-Sites der kürzere Weg ist und der Enum-Wert sonst weiterhin ins Leere zeigt.

### P1 — Generischer Sitemap-Connector `PUBLIC_WEB` + Mehrfach-Globs

1. **P1.0 Baseline sichern, bevor refaktoriert wird.** In `IbmDocsConnectorTest`
   ergänzen: `complete == true` bei nicht-inkrementeller Discovery ohne `maxPages`,
   Größe/Inhalt von `allExternalIds` und sortierte Kandidatenreihenfolge. Diese Tests
   müssen auf dem **alten** Code grün sein.
2. **Gemeinsame Basis extrahieren.** Neues `AbstractSitemapConnector` mit
   Sitemap-Index/Urlset, `lastmod`-Inkrement, `maxPages`, Glob-Filter, Retry/Status-
   behandlung, bedingtem `fetch` und gehärtetem XML aus `IbmDocsConnector`. Abstrakt
   bleiben `kind()` und `label()`; Hooks für Kandidaten-Slug und Inhaltsprüfung.
   `IbmDocsConnector` wird dünner Subtyp (IBM-Notice-Seite, `topic=`-Slug,
   `deriveSitemap`). Verhalten und Meldungen bleiben kompatibel.
3. **`PublicWebConnector`** (`kind=PUBLIC_WEB`): `sitemap` ist Pflicht (klare Fehlermeldung),
   Kandidaten aus dem Sitemap, `externalId` = Pfad + Query. MIME wird aus der Endung
   abgeleitet: `.pdf` → `application/pdf`, `.html`/`.htm`/endungslos → `text/html`;
   andere Endungen werden mit Log übersprungen (kein JSON/XML als HTML parsen).
   `includeGlobs`/`excludeGlobs` matchen mit derselben Regel wie Git: Glob mit `/` gegen
   den URL-Pfad **ohne** führenden `/` (z. B. `integrations/**`), Glob ohne `/` gegen das
   letzte Pfadsegment; leere Listen = alle. `incremental`, `maxPages`, `requestDelayMs`,
   `userAgent`, `mainSelector` kommen aus `SourceConfig`.
   **Deletion:** Kandidaten **und** `allExternalIds` laufen durch denselben Glob-Filter.
   Ein später ausgeschlossener, früher ingestierter URL fällt damit aus
   `allExternalIds` und wird beim nächsten vollständigen Lauf `DELETED`
   (`DiscoverTasklet.java:177-203`). Testen.
4. **Mehrfach-Globs** in `SourceConfig` ergänzen: `includeGlobs`, `excludeGlobs`
   (JSON-Arrays), Default leer; Accessoren `includeGlobsOrDefault()` /
   `excludeGlobsOrDefault()` fallen auf die Singular-Felder zurück. Der 7-Argument-
   Kompatibilitätskonstruktor bleibt. Gemeinsamer Matcher `SourceGlobs` (Git:
   checkout-relativer Pfad inkl. `subdir` bei `/` im Glob, sonst Dateiname) für
   `GitRepositoryConnector` und `PublicWebConnector`; `AbstractDirectoryConnector`
   unterstützt Listen, bleibt aber beim Dateinamen-Matching.
5. **Abdeckung festhalten.** Neuer `ConnectorRegistryTest` (Lookup + Fehlermeldung) und
   eine Assertion in `KbIntegrationTest`, dass jedes `SourceKind` auflösbar ist (der Test
   bootet den vollen Kontext). Partielle `new ConnectorRegistry(List.of(...))`-Tests
   bleiben unverändert gültig. `GitRepositoryConnectorTest` um Mehrfach-Glob- und
   `subdir`-Präfix-Fälle erweitern.
6. **`examples/public-web.yml`** als dokumentiertes Gerüst (Platzhalter-`baseUri`/`sitemap`,
   Kommentar zu Politesse und `includeGlobs`). Es wird von `ExampleSourcesTest` gebunden
   und geparst, aber nicht im Test gegen das Netz ausgeführt; die Funktion deckt
   `PublicWebConnectorTest` mit einem lokalen HTTP-Server ab.

### P2 — Markdown-Doku ohne Template-Rauschen

1. **Front Matter auswerten.** `MarkdownParser` liest `title` aus dem YAML-Block
   (nur einfache `key: value`-Zeilen, Quotes entfernt), rendert den Rest wie bisher.
   Hat der Body **im CommonMark-Baum** keine `Heading`-Ebene 1, wird `# <title>`
   vorangestellt; ein vorhandenes H1 gewinnt. Die Erkennung läuft über den geparsten
   AST, nicht per Regex, damit `# Kommentar` in einem Fence nicht als H1 zählt.
2. **`MarkdownPreprocessor`** (neue, statische, fence-bewusste Utility):
   - Fenced Code (``` und ~~~) bleibt unangetastet, inkl. Jinja-`{{ … }}`.
   - `{% raw %}…{% endraw %}` → Inhalt.
   - `{% my <tag> title="…" %}` → `title`-Text; `{% term … %}` → Term; `{% icon … %}` → leer.
   - `{% include … %}`, unbekannte `{% … %}` → leer.
   - `{% important/note/warning/tip %}…{% end… %}` → Blockquote mit fettem Label.
   - `{% details "Titel" %}…{% enddetails %}` → `#### Titel` + Inhalt.
   - `{% configuration %}…{% endconfiguration %}` und `configuration_basic` → fenced
     `yaml`-Block (Struktur bleibt als CODE-Chunk erhalten).
3. Tests: tabellengetriebene Tag-Fälle, Fence-Schutz, Front-Matter-Titel, Vorrang der
   Body-H1, `#` nur im Fence, bestehender `rendersHeadingsCodeAndTables`-Test bleibt
   unverändert grün.
4. **Betrieb:** Bestehende Markdown-Quellen nach dem Merge mit
   `--kb.full-rescan=true` neu ingestieren (Chunk-Text/-Hash ändert sich); in
   `docs/DEVELOPMENT.md` und `docs/SOURCES.md` als Pflichtschritt vermerken.

### P3 — Home-Assistant-Quelle, Produkt-Scope, Eval

1. `examples/home-assistant-docs.yml`:
   `GIT_REPO`, `name: home-assistant-docs`, `baseUri:
   https://github.com/home-assistant/home-assistant.io.git`,
   `licenseTag: CC-BY-NC-SA-4.0`, `configJson` mit `ref: current`, `subdir: source`,
   `product: home-assistant`, `version: current`, `lang: en`, `shallow: true`,
   `includeGlobs: ["source/*.markdown","source/**/*.markdown","source/*.md","source/**/*.md"]`,
   `excludeGlobs: ["source/_posts/**","source/changelogs/**","source/_includes/**",
   "source/_data/**","source/_layouts/**","source/_templates/**",
   "source/_integrations/_integration_docs_template.markdown"]`.
   Kommentarblock: Lizenz + Attribution, Checkout-Größe, Branch-Drift, Laufzeit,
   Hinweis, dass `excludeGlobs` nur den Index verkleinert (kein Sparse-Checkout),
   und dass HA-`{% include %}`-Fragmente entfernt werden.
2. Produkt-Scope: `home-assistant` in `SearchFilterOptions.DEFAULT_PRODUCTS` und
   `PRODUCT_LABELS` ("Home Assistant"); `ProductScope`-Pattern
   `home[\s-]?assistant|homeassistant|hass` (Wortgrenzen). Bestehende exakte
   Assertions in `SearchFilterServiceTest` anpassen. Ein Query-Factory-Test stellt
   sicher, dass `product=home-assistant` einen Lucene-Term erzeugt und den
   Default-/Nicht-IBM-Pfad nimmt (kein IBM-Sonderzweig,
   `LuceneQueryFactory.java:315-323`). Answerability bleibt ausdrücklich ungemessen.
3. Eval: `questions-home-assistant.yaml` (12–15 Fragen aus Integrationen, Docs,
   Dashboards, Templates, Actions) mit `source: home-assistant-docs`,
   `product: home-assistant`, exakten `external_id`-Pfaden (`source/_integrations/…`).
   Identisch in `src/main/resources/eval/` und `src/test/resources/eval/`.
   Die Admin-Whitelist (`AdminEvalService.java:44-45`) wird **erst** ergänzt, wenn P5 die
   `external_id`-Pfade validiert hat (P5-Aufgabe); vorher bleibt die Datei als
   `provisional` markiert. Einschränkung: `AdminEvalService.files()` liest zusätzlich
   `src/test/resources/eval` (`:42-43`), in Dev-Läufen erscheint das Set daher ohnehin;
   das Gate betrifft die gepackte Admin-Ansicht.
4. Beispiel-Validierung: neuer Test `ExampleSourcesTest` bindet
   `examples/home-assistant-docs.yml` **und** `examples/public-web.yml` über
   `YamlPropertySourceLoader` in `KbProperties`, parst jedes `configJson` mit
   `SourceConfigCodec` und prüft, dass `ConnectorRegistry.connectorFor(kind)` auflöst.
   Für HA werden die exakten `includeGlobs`/`excludeGlobs` aus dem Beispiel assertiert
   (ein Tippfehler darf nicht an `@JsonIgnoreProperties` vorbeirutschen) und dieselbe
   `SourceConfig` gegen ein lokales HA-förmiges Repo laufen gelassen (siehe
   `GitRepositoryConnectorTest`); erwartet wird die exakte Kandidatenmenge ohne
   `_posts`/`_includes`.
5. MCP-Hinweis in `KbToolCatalog` um `home-assistant` ergänzen.

### P4 — Doku und Onboarding-Rezept

- `docs/SOURCES.md`: `PUBLIC_WEB` in Übersicht + eigener Abschnitt (Sitemap-Pflicht,
  Glob-Semantik auf URL-Pfad, `allExternalIds`-Filter/Deletion, Politesse/User-Agent,
  Lizenz); `includeGlobs`/`excludeGlobs` bei Git **und** HTML-/PDF-Verzeichnissen
  dokumentieren (dort Dateiname-Semantik); HA-Abschnitt mit YAML, Lizenz, Scope,
  Checkout-Größe, Drift, Include-Grenze.
- `docs/DEVELOPMENT.md`: korrektes Rezept „Neue Quelle anbinden" (Kind → Connector →
  `SourceConfig`-Felder → MIME/Parser → Fixture-Test → `preflight` → SOURCES.md →
  Beispiel → optional Eval); veraltete Zeilen 133/159/166 korrigieren.
- `docs/USAGE.md` + `README.md`: Quellentabelle um `PUBLIC_WEB` und HA ergänzen;
  veraltete Schema-Angabe (v7 → v8) korrigieren.
- `docs/README.md`: Ingestion-Zeile und Schema-Angabe aktualisieren.
- `docs/OPERATIONS.md:461-465` und `docs/DEVELOPMENT.md:133-142`/`:317`: Schema-Zahl auf
  **8** korrigieren und die Migrationsbeschreibung an den Code angleichen: additive,
  idempotente `ensure*`-Schritte laufen bei jedem Start, `schema_version` zeichnet 8 auf;
  keine erfundene v6/v7/v8-Chronologie. Auch `AGENTS.md` („Schema version is 7“) auf 8
  korrigieren.
- `docs/SEARCH.md`: HA-Eval-Set nennen, Laufbefehl, „noch keine Baseline“, bis gemessen;
  Full-Rescan-Pflicht nach Markdown-Parser-Änderungen verlinken.
- `scripts/check-docs.sh` ausführen.

### P5 — Verifikation und Abschluss

- Voller Testlauf und Doku-Check.
- **HA-Smoke (bedingt):** `preflight` gegen das echte HA-Repo mit engem `includeGlobs`
  (`source/_integrations/mqtt.markdown`) prüft Clone + Parser + Chunker. Die
  `preflight`-Ausgabe listet nur bis zu `limit` Dokumente (`PreflightService.java:62`,
  `:116`), taugt also **nicht** als Eval-Gold-Prüfung.
- **Eval-Gold-Validierung:** nach dem Clone
  `git -C $KB_HOME/repos/git_repo-home-assistant-docs ls-tree -r --name-only HEAD -- source`
  ausführen und die `external_id`s aus `questions-home-assistant.yaml` dagegen prüfen.
  Erst danach `AdminEvalService`-Whitelist ergänzen (Ownership liegt in P5). Ohne
  Netz/Platz bleibt das Set `provisional`, die Whitelist unverändert und der Bericht sagt
  „nicht ausgeführt“.
- Plan archivieren: offene Reste in `docs/plans/README.md`-Backlog (inkl. `(kind,name)`-
  vs-`findByName`-Punkt), `git mv` nach `docs/archive/plans/`, Front Matter
  `status: archived`, Zeile in `docs/archive/README.md`, Eintrag aus „Aktiv" entfernen.
- Abschlussbericht unter `docs/archive/reports/2026-11-09-source-onboarding-home-assistant.md`
  (Testanzahl, `check-docs`-Ergebnis, HA-Smoke-Status, offene Punkte) plus Zeile in
  `docs/archive/README.md`.

## Work breakdown

Reihenfolge; P1 und P2 sind dateidisjunkt und können parallel laufen.

| Paket | Schritte | Dateien | Verifikation |
|---|---|---|---|
| P1 | Baseline-Tests, Basis extrahieren, `PUBLIC_WEB`, Mehrfach-Globs, Abdeckung | `ingest/connector/AbstractSitemapConnector.java` (neu), `PublicWebConnector.java` (neu), `IbmDocsConnector.java`, `SourceConfig.java`, `ingest/connector/SourceGlobs.java` (neu), `GitRepositoryConnector.java`, `AbstractDirectoryConnector.java`, `examples/public-web.yml` (neu), `src/test/.../IbmDocsConnectorTest.java`, `PublicWebConnectorTest.java` (neu), `ConnectorRegistryTest.java` (neu), `GitRepositoryConnectorTest.java`, `AbstractDirectoryConnectorTest.java`, `SourceConfigTest.java` (neu), `KbIntegrationTest.java` | `mvn -B -ntp -Dtest=PublicWebConnectorTest,IbmDocsConnectorTest,GitRepositoryConnectorTest,AbstractDirectoryConnectorTest,SourceConfigTest,ConnectorRegistryTest,KbIntegrationTest test` |
| P2 | Front-Matter-Titel, Liquid-Preprocessor, Tests | `ingest/parse/MarkdownPreprocessor.java` (neu), `MarkdownParser.java`, `MarkdownParserTest.java`, `MarkdownPreprocessorTest.java` (neu) | `mvn -B -ntp -Dtest=MarkdownParserTest,MarkdownPreprocessorTest test` |
| P3 | HA-Beispiel, Produkt-Scope, Eval, Beispiel-Test | `examples/home-assistant-docs.yml` (neu), `SearchFilterOptions.java`, `ProductScope.java`, `KbToolCatalog.java`, `eval/questions-home-assistant.yaml` (beide Bäume), `SearchFilterServiceTest.java`, `ProductScopeTest.java`, `LuceneQueryFactoryTest.java`, `ExampleSourcesTest.java` (neu), `EvalSetLoaderTest.java`, `KbToolCatalogContractTest.java` | `mvn -B -ntp -Dtest=SearchFilterServiceTest,ProductScopeTest,LuceneQueryFactoryTest,ExampleSourcesTest,EvalSetLoaderTest,KbToolCatalogContractTest test` |
| P4 | Doku + Rezept | `docs/SOURCES.md`, `docs/DEVELOPMENT.md`, `docs/OPERATIONS.md`, `docs/USAGE.md`, `docs/README.md`, `README.md`, `docs/SEARCH.md`, `AGENTS.md` | `scripts/check-docs.sh` → `docs check OK` |
| P5 | Vollverifikation, Eval-Validierung, Archiv | `docs/plans/README.md`, `docs/archive/README.md`, Plan-Datei, `AdminEvalService.java` | `mvn -B -ntp test`; `scripts/check-docs.sh`; `preflight`-Smoke + `git ls-tree`-Eval-Prüfung (bedingt) |

## Test strategy

- **Neu:** `PublicWebConnectorTest` — Sitemap-Index und Urlset, Pfad-Globs (mit und ohne
  `/`), MIME-Ableitung (HTML/PDF, unbekannte Endung wird übersprungen), `maxPages`,
  `incremental` mit `lastmod`, `304` über `previous.etag()`, Retry bei 500, fehlender
  Sitemap, `allExternalIds` nach Glob-Filter (Deletion).
- **Neu:** `MarkdownPreprocessorTest` — jede Tag-Klasse, Fence-Schutz, unbekannte Tags.
- **Neu:** `ConnectorRegistryTest` — Lookup und Fehlermeldung; plus Abdeckungs-Assertion
  in `KbIntegrationTest`.
- **Neu:** `SourceConfigTest` — Glob-Listen, Fallback auf Singular-Felder, 7-Argument-
  Kompatibilitätskonstruktor.
- **Neu:** `ExampleSourcesTest` — bindet beide Beispiele, prüft `connectorFor(kind)`,
  assertiert die exakten HA-Globs und lässt die geparste `SourceConfig` gegen ein lokales
  HA-förmiges Repo laufen (exakte Kandidatenmenge).
- **Erweitert:** `MarkdownParserTest` — Front-Matter-Titel als H1, Body-H1 gewinnt,
  `#` nur im Fence zählt nicht, `{% term %}`/`{% include %}` erscheinen nicht im Chunk-Text.
- **Erweitert:** `GitRepositoryConnectorTest` — zwei Include-Globs, ein Exclude-Glob,
  `subdir`-Präfix wie im HA-Beispiel (lokales Repo mit
  `source/_integrations/x.markdown`, `source/index.markdown`, `source/_posts/y.markdown`,
  `source/_includes/z.html`; exakte Kandidatenmenge inkl. `source/index.markdown`, damit
  `source/*.markdown` wirklich getestet wird).
- **Erweitert:** `AbstractDirectoryConnectorTest` — Glob-Liste.
- **Erweitert:** `IbmDocsConnectorTest` — `complete`, `allExternalIds`, Sortierung.
- **Erweitert:** `SearchFilterServiceTest` (Default-Liste), `ProductScopeTest`
  ("Home Assistant", "HASS"), `LuceneQueryFactoryTest` (`product=home-assistant`),
  `EvalSetLoaderTest` (HA-Set lädt strukturell).
- **Regression:** kompletter Bestand, insbesondere `DocumentIngestProcessorTest`, muss
  unverändert grün bleiben.
- **Manuell:** `preflight` gegen das echte HA-Repo mit engem Glob; optional kompletter
  `batch`-Lauf (nicht CI, Netz und ~620 MB).

## Risks

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Sitemap-Refactor ändert IBM-Verhalten | IBM-Ingest bricht oder löscht nicht mehr | P1.0-Baseline-Tests für `complete`/`allExternalIds`/Sortierung; bestehende Tests unverändert |
| Glob-Präfix mit `subdir` vergessen | HA indexiert Blog/Includes oder gar nichts | Beispiel-Globs mit `source/`-Präfix; lokaler Fixture-Test mit HA-förmigem Repo |
| Liquid-Preprocessor beschädigt echten Markdown-Code | Chunks verlieren Code | Fence-bewusste Verarbeitung + Tests mit Jinja-/YAML-Fences |
| Front-Matter-H1 verändert bestehende Markdown-Quellen | doppelte H1/andere Heading-Pfade | AST-basierte H1-Erkennung; H1 nur ergänzen, wenn keine Body-H1 existiert; Test |
| 620-MB-Checkout | Plattenplatz/Zeit | Größe und Alternative in Doku; `update:false` für Offline; Index-Scope per Glob verkleinerbar (Checkout bleibt groß) |
| Branch `current` driftet | Korpus ändert sich still | explizit als `version: current` dokumentiert; Drift ist gewollt, keine Tag-Lüge |
| CC BY-NC-SA 4.0 | kommerzielle Nutzung unzulässig | `licenseTag` gesetzt, Lizenzhinweis + Attribution in SOURCES.md; Aktivierung nur für non-commercial |
| Eval-Gold passt nicht zum echten Chunking | falsche Regression | `external_id` erst nach P5-Preflight validieren; Admin-Whitelist bis dahin aus |
| `PUBLIC_WEB`-Deletion durch Glob-Filter | veraltete Treffer bleiben | `allExternalIds` durch dieselben Globs; eigener Test |

## Assumptions

1. HA-Repo-Struktur, Branch `current`, Collection-Größen, ~620 MB und fehlende Tags gelten
   zum 2026-11-09. Prüfung: `curl -s https://api.github.com/repos/home-assistant/home-assistant.io`
   sowie `.../git/trees/current?recursive=1` und `.../tags`; bei Abweichung Globs anpassen.
2. HA-Inhalte stehen unter CC BY-NC-SA 4.0. Prüfung:
   `curl -s https://raw.githubusercontent.com/home-assistant/home-assistant.io/current/LICENSE.md`
   und `README.md`. Konsequenz: nur non-commercial betreiben, Attribution erhalten.
3. `license_tag VARCHAR(32)` nimmt `CC-BY-NC-SA-4.0` auf. Prüfung: `schema.sql:9`.
4. Java-`FileSystems`-Globs verhalten sich für URL-Pfade wie für Repo-Pfade. Prüfung:
   `PublicWebConnectorTest` mit `integrations/**` und `docs/*`.
5. `MarkdownParser` kann den Front-Matter-Titel als H1 voranstellen, ohne
   `HtmlDocumentParser`-Titel-Logik zu ändern. Prüfung: `MarkdownParserTest`.
6. Ein enger `preflight`-Glob auf dem echten Repo ist als Smoke-Test ausreichend; der
   Voll-Ingest bleibt Betriebsentscheidung. Prüfung: P5-Schritt, Ergebnis im
   Abschlussbericht. Falls Netz/Platz fehlen, bleibt das als „nicht ausgeführt“ markiert
   und der Fixture-Test trägt die Abdeckung.

## Open questions

- Soll der HA-Korpus dauerhaft im selben `KB_HOME` wie IBM/Spring liegen (Empfehlung: ja,
  Produktfilter `home-assistant`), oder in einem getrennten `KB_HOME`? Der Plan nimmt
  dasselbe `KB_HOME` an; die Beispielkonfiguration ist davon unabhängig.
- Soll der Referenz-Teil (`_actions`, `_triggers`, `_conditions`, `_template_functions`)
  initial mit ingestiert werden? Der Plan tut es (Default-Globs umfassen alle Markdown-
  Collections), weil die Seiten klein sind; über `excludeGlobs` ist der **Index**, nicht
  der Checkout, verkleinerbar.

## Exit-Kriterien

1. `PUBLIC_WEB` ist implementiert, per lokalem HTTP-Fixture abgedeckt (inkl. Deletion über
   `allExternalIds`), `examples/public-web.yml` wird von `ExampleSourcesTest` validiert und
   jedes `SourceKind` löst auf; kein Enum-Wert läuft mehr ins Leere.
2. Markdown-Doku mit Liquid/Front Matter erzeugt Chunk-Text ohne `{% %}`-Rauschen und mit
   korrektem Titel; bestehende Markdown-Tests bleiben grün; die Full-Rescan-Pflicht für
   bestehende Markdown-Quellen ist dokumentiert.
3. `examples/home-assistant-docs.yml` existiert, wird von `ExampleSourcesTest` inklusive
   exakter Globs und Fixture-Discovery validiert und ist dokumentiert (Lizenz, Größe,
   Drift, Scope, Include-Grenze); `home-assistant` ist als Produktfilter + Auto-Scope
   verfügbar und per Query-Test belegt.
4. `mvn -B -ntp test` grün (Zahl aus `target/surefire-reports` im Abschlussbericht) und
   `scripts/check-docs.sh` liefert `docs check OK`.
5. **Bedingt durch Netz/Platz:** `preflight` gegen das echte HA-Repo mit engem Glob liefert
   geparste Chunks; `git ls-tree` validiert die Eval-`external_id`s, erst danach die
   Admin-Whitelist. Ist der Lauf nicht möglich, trägt der Fixture-Test die Abnahme, das Set
   bleibt `provisional`, die Whitelist unverändert, und der Abschlussbericht markiert den
   Lauf als „nicht ausgeführt“. Der Voll-Ingest-Befehl steht in `docs/SOURCES.md`.
