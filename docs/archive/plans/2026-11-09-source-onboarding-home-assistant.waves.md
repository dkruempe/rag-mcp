---
status: archived
updated: 2026-11-09
supersedes: []
---

# Quellen-Onboarding + Home Assistant — Wellenplan

Quellplan: [2026-11-09-source-onboarding-home-assistant.md](2026-11-09-source-onboarding-home-assistant.md)

Alle Wellen laufen **seriell** im Haupt-Worktree: Es gibt keinen parallelen Schreiber, also
keine Worktrees. Jede Welle ist eine Implementer-Einheit; die Datei-Ownership ist
disjunkt.

## Abhängigkeiten

```
W1 ──▶ W2 ──▶ W3 ──▶ W4 ──▶ W5 ──▶ W6
```

## Wellen

### W1 Mehrfach-Globs für Quellen

- **Ziel:** `SourceConfig` akzeptiert `includeGlobs`/`excludeGlobs` (JSON-Arrays); Git und
  Verzeichnis-Connectoren werten sie aus. Gemeinsamer Matcher `SourceGlobs` mit dem
  Vertrag `matches(String slashNormalizedRelativePath, String glob)`: für **Git** matcht
  ein Glob mit `/` den checkout-relativen Pfad inkl. `subdir`, ein Glob ohne `/` den
  Dateinamen; `*` bedeutet „jede Datei“. **`AbstractDirectoryConnector`** bleibt bei
  Dateinamen-Matching, unterstützt aber ebenfalls Listen. Singular-Felder bleiben
  rückwärtskompatibel.
- **Owns:** `src/main/java/org/example/kb/ingest/SourceConfig.java`,
  `src/main/java/org/example/kb/ingest/connector/SourceGlobs.java` (neu),
  `src/main/java/org/example/kb/ingest/connector/GitRepositoryConnector.java`,
  `src/main/java/org/example/kb/ingest/connector/AbstractDirectoryConnector.java`,
  `src/test/java/org/example/kb/ingest/SourceConfigTest.java` (neu),
  `src/test/java/org/example/kb/ingest/connector/GitRepositoryConnectorTest.java`,
  `src/test/java/org/example/kb/ingest/connector/AbstractDirectoryConnectorTest.java`.
- **Depends on:** keine.
- **Akzeptanztests:** `mvn -B -ntp -Dtest=SourceConfigTest,GitRepositoryConnectorTest,AbstractDirectoryConnectorTest test`
  → grün. Neue Fälle: zwei Include-Globs, ein Exclude-Glob, `subdir`-Präfix
  (`source/_integrations/x.markdown`, `source/index.markdown`, `source/_posts/y.markdown`,
  `source/_includes/z.html`), Default `*`, Verzeichnis-Glob-Liste gegen Dateinamen,
  Fallback auf ein **nicht-default** Singular-Feld, 7-Argument-Kompatibilitätskonstruktor.
- **Parallel group:** seriell.

### W2 Sitemap-Basis + `PUBLIC_WEB` + IBM-Refactor

- **Ziel:** `PUBLIC_WEB` ist ein funktionierender, sitemap-basierter HTML-Connector;
  `IbmDocsConnector` nutzt dieselbe Basis ohne Verhaltensänderung. Glob-Filter wirken auf
  Kandidaten **und** `allExternalIds` (Deletion). MIME wird aus der Endung abgeleitet
  (`.pdf`, `.html/.htm`/endungslos, sonst skip). `examples/public-web.yml` dokumentiert das
  Gerüst und wird von `PublicWebConnectorTest` gebunden/geparst.
- **Schritt 0 (vor dem Refactor):** `IbmDocsConnectorTest` um `complete()==true`, exakte
  `allExternalIds` und sortierte Kandidatenreihenfolge erweitern und gegen den
  **unveränderten** `IbmDocsConnector` grün laufen lassen. Die Ausgabe wird für den
  Abschlussbericht festgehalten (kein eigener Wellenbericht).
- **Owns:** `src/main/java/org/example/kb/ingest/connector/AbstractSitemapConnector.java`
  (neu), `src/main/java/org/example/kb/ingest/connector/PublicWebConnector.java` (neu),
  `src/main/java/org/example/kb/ingest/connector/IbmDocsConnector.java`,
  `src/test/java/org/example/kb/ingest/connector/IbmDocsConnectorTest.java`,
  `src/test/java/org/example/kb/ingest/connector/PublicWebConnectorTest.java` (neu),
  `src/test/java/org/example/kb/ingest/connector/ConnectorRegistryTest.java` (neu),
  `src/test/java/org/example/kb/KbIntegrationTest.java`,
  `examples/public-web.yml` (neu).
- **Depends on:** W1 (Glob-Accessoren, `SourceGlobs`).
- **Akzeptanztests:** `mvn -B -ntp -Dtest=IbmDocsConnectorTest,PublicWebConnectorTest,ConnectorRegistryTest,KbIntegrationTest test`
  → grün. IBM-Baseline ist **neu abgesichert** (nicht „vorher schon vorhanden“).
  `PUBLIC_WEB` deckt Sitemap-Index/Urlset, Glob-Filter, `maxPages`, Inkrement, 304, Retry,
  MIME, Deletion, fehlenden Sitemap und das Beispiel-YAML ab. `KbIntegrationTest` ist
  isoliert (`@DynamicPropertySource` setzt `kb.home` auf ein Temp-Verzeichnis,
  `jdbc:derby:memory:kb-it`, `kb.mcp.transport=none`); der Lauf ist daher unabhängig von
  `./data`.
- **Parallel group:** seriell.

### W3 Markdown ohne Template-Rauschen

- **Ziel:** Markdown-Doku mit YAML-Front-Matter und Liquid-Tags erzeugt sauberen Chunk-Text.
  Front-Matter-`title` wird als H1 ergänzt, wenn der CommonMark-AST keine H1 enthält
  (AST, nicht Regex; `#` in einem Fence zählt nicht). `MarkdownPreprocessor` ist
  fence-bewusst und setzt genau diese Matrix um:
  `{% raw %}…{% endraw %}` → Inhalt; `{% my … title="X" %}` → `X`;
  `{% term X %}`/`{% term "X" %}` → `X`; `{% icon … %}` → leer;
  `{% include … %}` und unbekannte `{% … %}` → leer;
  `{% important|note|warning|tip %}…{% end… %}` → Blockquote mit fettem Label;
  `{% details "T" %}…{% enddetails %}` → `#### T` + Inhalt;
  `{% configuration %}`/`{% configuration_basic %}` → fenced `yaml`-CODE-Block
  (Inhalt bleibt erhalten, nicht löschen).
- **Owns:** `src/main/java/org/example/kb/ingest/parse/MarkdownPreprocessor.java` (neu),
  `src/main/java/org/example/kb/ingest/parse/MarkdownParser.java`,
  `src/test/java/org/example/kb/ingest/parse/MarkdownPreprocessorTest.java` (neu),
  `src/test/java/org/example/kb/ingest/parse/MarkdownParserTest.java`.
- **Depends on:** W2 (nur Reihenfolge; keine Dateiüberschneidung).
- **Akzeptanztests:** `mvn -B -ntp -Dtest=MarkdownParserTest,MarkdownPreprocessorTest test`
  → grün. Tabellengetriebene Fälle für jede Zeile der Matrix, inkl.
  `{% configuration %}` → CODE; Fence-Test mit `#` nur im Codeblock; bestehender
  Heading-/Code-/Tabellentest bleibt unverändert.
- **Parallel group:** seriell.

### W4 Home-Assistant-Quelle, Produkt-Scope, Eval

- **Ziel:** `home-assistant-docs` ist als `GIT_REPO`-Beispiel definiert, `home-assistant` ist
  Produktfilter **und** Label ("Home Assistant") + Auto-Scope + MCP-Hinweis, ein Eval-Set
  liegt in beiden Resource-Bäumen, und `ExampleSourcesTest` validiert beide Beispiele.
  Das HA-Beispiel trägt exakt diese Listen:
  `includeGlobs`: `source/*.markdown`, `source/**/*.markdown`, `source/*.md`,
  `source/**/*.md`; `excludeGlobs`: `source/_posts/**`, `source/changelogs/**`,
  `source/_includes/**`, `source/_data/**`, `source/_layouts/**`, `source/_templates/**`,
  `source/_integrations/_integration_docs_template.markdown`.
  Der Test assertiert beide Arrays **literal** (ein Tippfehler im YAML ändert den geparsten
  Wert und schlägt fehl), nutzt ein `@TempDir`-`kb.home` und ein Fixture-Repo auf Branch
  `current`; er berührt `./data/repos/git_repo-home-assistant-docs` nicht. „Provisional“
  ist ein YAML-Kommentar plus Abschlussbericht-Marker, kein neues YAML-Feld (der Loader
  lehnt unbekannte Keys ab).
- **Owns:** `examples/home-assistant-docs.yml` (neu),
  `src/main/java/org/example/kb/search/SearchFilterOptions.java`,
  `src/main/java/org/example/kb/search/ProductScope.java`,
  `src/main/java/org/example/kb/mcp/KbToolCatalog.java`,
  `src/main/resources/eval/questions-home-assistant.yaml` (neu),
  `src/test/resources/eval/questions-home-assistant.yaml` (neu),
  `src/test/java/org/example/kb/search/SearchFilterServiceTest.java`,
  `src/test/java/org/example/kb/search/ProductScopeTest.java`,
  `src/test/java/org/example/kb/index/LuceneQueryFactoryTest.java`,
  `src/test/java/org/example/kb/config/ExampleSourcesTest.java` (neu),
  `src/test/java/org/example/kb/eval/EvalSetLoaderTest.java`,
  `src/test/java/org/example/kb/mcp/KbToolCatalogContractTest.java`.
- **Depends on:** W1, W2, W3.
- **Akzeptanztests:** `mvn -B -ntp -Dtest=SearchFilterServiceTest,ProductScopeTest,LuceneQueryFactoryTest,ExampleSourcesTest,EvalSetLoaderTest,KbToolCatalogContractTest test`
  → grün. Die Fixture-Discovery erwartet exakt die zulässigen `external_id`s
  (u. a. `source/_integrations/x.markdown`, `source/index.markdown`) und **keine** aus
  `_posts`/`_includes`/`_integration_docs_template.markdown`.
- **Parallel group:** seriell.

### W5 Dokumentation

- **Ziel:** Die Doku beschreibt den neuen Stand: `PUBLIC_WEB`, Mehrfach-Globs,
  HA-Quelle/Lizenz/Checkout/Drift/Include-Grenze, Full-Rescan-Pflicht nach
  Markdown-Parser-Änderungen, korrigierte Schema-Zahl 8, Onboarding-Rezept.
- **Owns:** `docs/SOURCES.md`, `docs/DEVELOPMENT.md`, `docs/OPERATIONS.md`,
  `docs/USAGE.md`, `docs/README.md`, `README.md`, `docs/SEARCH.md`, `AGENTS.md`
  (Schema-Zahl 7 → 8).
- **Depends on:** W1–W4.
- **Akzeptanztests:** `scripts/check-docs.sh` → `docs check OK (… markdown files)`, exit 0.
- **Parallel group:** seriell.

### W6 Abschluss

- **Ziel:** Voller Testlauf, bedingter HA-Smoke inklusive Eval-Gold-Gate, Abschlussbericht,
  Backlog-Transfer und Plan-Archivierung.
- **Bedingter HA-Smoke:** in einem **eigenen** `KB_HOME` (z. B. `mktemp -d
  /tmp/opencode/kb-ha-smoke.XXXX`) und mit gestopptem `serve` (Lock), damit `./data` und
  die Bootstrap-Quellen unberührt bleiben. `preflight` mit engem Glob; danach
  `git -C $KB_HOME/repos/git_repo-home-assistant-docs ls-tree -r --name-only HEAD -- source`
  gegen die `external_id`s des Eval-Sets prüfen. Nur bei Treffer wird
  `AdminEvalService` um `questions-home-assistant.yaml` erweitert. Ohne Netz/Platz bleiben
  Whitelist und Verhalten unverändert; das Set bleibt `provisional` und der Bericht sagt
  „nicht ausgeführt“. In Dev-Läufen erscheint das Set über `src/test/resources/eval`
  ohnehin; nur die gepackte Admin-Ansicht ändert sich.
- **AdminEvalService-Test:** `devEval` und die gebündelte Eval-Liste werden **unabhängig
  vom Eval-Gate** injizierbar. Der öffentliche 2-Argument-Spring-Konstruktor bleibt
  (`@Autowired`) und delegiert an einen package-private Konstruktor
  `(KbProperties, AdminJobService, Path devEval, List<String> bundledEval)` mit dem
  bisherigen Default (`src/test/resources/eval`) und der bisherigen Literal-Liste; damit
  ist das Produktionsverhalten unverändert. Der Test setzt `KbProperties.home` und
  `devEval` auf `@TempDir`-Verzeichnisse, legt ein Decoy-`*.yaml` in `devEval` (muss
  erscheinen, beweist die Injektion), übergibt für `AdminJobService` einen Mock (von
  `files()` nicht benutzt) und prüft `questions-home-assistant.yaml` einmal mit leerer
  Liste (abwesend) und einmal mit Liste, die den Namen enthält (anwesend). Nur der
  produktive Whitelist-Eintrag bleibt gated.
- **Backlog:** den `(kind,name)`-vs-`findByName`-Punkt aus dem Quellplan in die
  Backlog-Tabelle in `docs/plans/README.md` übernehmen (Voraussetzung für die
  Archivierung).
- **Bericht:** `docs/archive/reports/2026-11-09-source-onboarding-home-assistant.md` mit
  Front Matter (`status: archived`, `updated`), Testanzahl aus `target/surefire-reports`,
  `check-docs`-Ergebnis, HA-Smoke-Status, W2-Schritt-0-Evidenz und offenen Punkten.
- **Archiv:** beide Plan-Dateien per `git mv` nach `docs/archive/plans/`, Front Matter
  `status: archived`, Zeilen für Plan **und** Wellenplan **sowie den Bericht** (Berichte-
  Tabelle) in `docs/archive/README.md`, `updated` dort anheben, und den Eintrag aus der
  „Aktiv“-Tabelle in `docs/plans/README.md` entfernen. Ohne die Bericht-Zeile schlägt
  `scripts/check-docs.sh` an der Reachability-Regel fehl.
- **Owns:** `src/main/java/org/example/kb/admin/AdminEvalService.java` (Konstruktor-Refactor
  **immer**, produktiver Whitelist-Eintrag **nur** nach bestandener Eval-Gold-Prüfung),
  `src/test/java/org/example/kb/admin/AdminEvalServiceTest.java` (neu),
  `docs/plans/README.md`, `docs/archive/README.md`, `docs/archive/reports/2026-11-09-source-onboarding-home-assistant.md`
  (neu), `docs/plans/2026-11-09-source-onboarding-home-assistant*.md`.
- **Depends on:** W5.
- **Akzeptanztests:** `mvn -B -ntp test` → grün; `scripts/check-docs.sh` → OK;
  `git worktree list` → nur der Haupt-Worktree; Gate-Ergebnis und Surefire-Zahl im
  Bericht.
- **Parallel group:** seriell.

## Verifikationsmatrix

| Welle | Unit-/Integrationstest | Erwartung |
|---|---|---|
| W1 | `mvn -B -ntp -Dtest=SourceConfigTest,GitRepositoryConnectorTest,AbstractDirectoryConnectorTest test` | grün |
| W2 | `mvn -B -ntp -Dtest=IbmDocsConnectorTest,PublicWebConnectorTest,ConnectorRegistryTest,KbIntegrationTest test` | grün |
| W3 | `mvn -B -ntp -Dtest=MarkdownParserTest,MarkdownPreprocessorTest test` | grün |
| W4 | `mvn -B -ntp -Dtest=SearchFilterServiceTest,ProductScopeTest,LuceneQueryFactoryTest,ExampleSourcesTest,EvalSetLoaderTest,KbToolCatalogContractTest test` | grün |
| W5 | `scripts/check-docs.sh` | exit 0, `docs check OK` |
| W6 | `mvn -B -ntp test` + `scripts/check-docs.sh` + bedingter `preflight`/`git ls-tree` | grün / OK / Gate protokolliert |

## Out of scope

- Sparse-Checkout/Teil-Clone (JGit 7.8 kann es nicht).
- Auflösung von Jekyll-`{% include %}`-Snippets (AsciiDoc-Includes bleiben unverändert).
- Markdown-Bild-Assets und Markdown-Präsentationsrenderer.
- `MARKDOWN_DIR`/`DOCS_DIR`-Connector für lokale gemischte Verzeichnisse.
- Ranking-/Answerability-Tuning für `home-assistant`.
- Umbau der Namens-Identität `(kind, name)` → global eindeutiger Name (Backlog-Punkt,
  W6 überträgt ihn).
- Voll-Ingest des HA-Korpus als Testpflicht; der Lauf bleibt Betriebsschritt.
