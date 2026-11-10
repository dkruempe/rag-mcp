---
status: archived
updated: 2026-11-10
supersedes: []
---

# Backlog-Härtung — Wellenplan

Quellplan: [2026-11-10-backlog-hardening.md](2026-11-10-backlog-hardening.md)

Alle Wellen laufen **seriell** im Haupt-Worktree (kein paralleler Schreiber, keine
Worktrees).

## Abhängigkeiten

```
W1 ──▶ W2 ──▶ W3 ──▶ W4 ──▶ W5a ──▶ W5 ──▶ W6
```

## Wellen

### W1 Quellen-Namenseindeutigkeit

- **Ziel:** `findByKindAndName` + `findAllByName`; `upsert` lehnt einen bereits
  vorhandenen Namen mit anderem Kind ab; Registrar unterscheidet same-kind/no-op von
  other-kind/WARN+skip; Admin lehnt jeden Duplikat-Namen bei Neuanlage ab; Altbestand
  liefert eine handlungsfähige Meldung mit Runbook-Verweis.
- **Owns:** `src/main/java/org/example/kb/store/SourceRepository.java`,
  `src/main/java/org/example/kb/store/jdbc/JdbcSourceRepository.java`,
  `src/main/java/org/example/kb/config/SourceRegistrar.java`,
  `src/main/java/org/example/kb/admin/AdminSourceService.java`,
  `docs/OPERATIONS.md` (nur das Runbook `Quellen-Name bereinigen`,
  `#quellen-name-bereinigen`),
  `src/test/java/org/example/kb/store/jdbc/JdbcSourceRepositoryTest.java` (neu),
  `src/test/java/org/example/kb/config/SourceRegistrarTest.java`,
  `src/test/java/org/example/kb/admin/AdminSourceServiceTest.java`.
- **Depends on:** keine.
- **Akzeptanztests:** `mvn -B -ntp -Dtest=JdbcSourceRepositoryTest,SourceRegistrarTest,AdminSourceServiceTest test`
  → grün. Fälle: Insert, same-kind idempotent, other-kind `IllegalArgumentException`,
  `findAllByName`, `findByKindAndName` (Treffer/Nicht-Treffer),
  Mehrzeilen-`findByName`-Meldung (Fixture per direktem `INSERT`, nicht `upsert`),
  Admin gleiches/anderes Kind; `scripts/check-docs.sh` → `docs check OK` (Runbook).
- **Parallel group:** seriell.

### W2 Confluence-HTTP + gemeinsame Helfer

- **Ziel:** `HttpSupport` (`readBounded`, `closeQuietly`, `safeUrl`, `retryAfterMillis`,
  normalisierte `Origin`/`sameOrigin`); `AbstractSitemapConnector` delegiert inkl.
  `globPaths`-Hook: `matchesGlobs` wertet **jeden** Pfad aus `globPaths(url)` aus
  (Include = irgendein Treffer, Exclude = irgendein Treffer), Default ist genau der
  bisherige `globPath(url)`. `readBounded`/`safeUrl`/`retryAfterMillis` bleiben als
  delegierende Methoden auf der Basisklasse, damit bestehende Aufrufer kompilieren.
  `ConfluenceConnector` folgt nur same-origin (max. 5 Hops, `Redirect.NEVER`), liest
  Bodies capped (64 MiB), kappt `Retry-After`, validiert URLs vor der Retry-Schleife,
  redigiert Meldungen und sendet den `User-Agent`.
- **Owns:** `src/main/java/org/example/kb/ingest/connector/HttpSupport.java` (neu),
  `src/main/java/org/example/kb/ingest/connector/ConfluenceConnector.java`,
  `src/main/java/org/example/kb/ingest/connector/AbstractSitemapConnector.java`,
  `src/test/java/org/example/kb/ingest/connector/HttpSupportTest.java` (neu),
  `src/test/java/org/example/kb/ingest/connector/ConfluenceConnectorTest.java`.
- **Depends on:** W1 (Reihenfolge; keine Dateiüberschneidung).
- **Akzeptanztests:** `mvn -B -ntp -Dtest=HttpSupportTest,ConfluenceConnectorTest,IbmDocsConnectorTest,PublicWebConnectorTest test`
  → grün. Fälle: Cross-Origin-Redirect 0 Requests, same-origin Redirect,
  same-host http→https-Redirect abgelehnt (0 Requests, Meldung nennt die konfigurierte
  `baseUri`/HTTPS-Hinweis), `HttpSupport.sameOrigin` inkl. `www.`-Host und Port,
  Body-Limit, `retryAfterMillis` direkt, Fehlermeldung ohne `?token=`/Body.
- **Parallel group:** seriell.

### W3 baseUri-Redaktion

- **Ziel:** `UrlRedaction.safe` (Userinfo/Query/Fragment, beide scp-Formen, lokale Pfade);
  Dashboard und MCP redigieren; `GitRepositoryConnector.displayRemote` delegiert
  schema-tragende Remotes, behält lokale/scp/Sentinel.
- **Owns:** `src/main/java/org/example/kb/util/UrlRedaction.java` (neu),
  `src/main/java/org/example/kb/web/DashboardPageRenderer.java`,
  `src/main/java/org/example/kb/mcp/KbToolCatalog.java`,
  `src/main/java/org/example/kb/ingest/connector/GitRepositoryConnector.java`,
  `src/test/java/org/example/kb/util/UrlRedactionTest.java` (neu),
  `src/test/java/org/example/kb/web/DashboardPageRendererTest.java` (neu),
  `src/test/java/org/example/kb/mcp/KbToolCatalogContractTest.java`,
  `src/test/java/org/example/kb/ingest/connector/GitRepositoryConnectorTest.java`.
- **Depends on:** W2 (Reihenfolge).
- **Akzeptanztests:** `mvn -B -ntp -Dtest=UrlRedactionTest,DashboardPageRendererTest,KbToolCatalogContractTest,GitRepositoryConnectorTest test`
  → grün.
- **Parallel group:** seriell.

### W4 Markdown-Kanten + Index-Glob

- **Ziel:** CRLF-Normalisierung; Listen-Zustandsautomat inkl. Fence im Listenitem;
  Inline-Endtag-Schutz. Der `docs/**`-Indexfall wird durch die `/**`-Regel in
  `SourceGlobs` (W2) abgedeckt: kein synthetischer `<pfad>/index`, `docs/**` matcht das
  Verzeichnis `docs` selbst, ein blankes `index` bleibt segmentbezogen. `PublicWebConnector`
  und `AbstractSitemapConnector` werden nicht geändert; `PublicWebConnectorTest` deckt den
  Fall ab.
- **Owns:** `src/main/java/org/example/kb/ingest/parse/MarkdownParser.java`,
  `src/main/java/org/example/kb/ingest/parse/MarkdownPreprocessor.java`,
  `src/main/java/org/example/kb/ingest/connector/PublicWebConnector.java`,
  `src/test/java/org/example/kb/ingest/parse/MarkdownParserTest.java`,
  `src/test/java/org/example/kb/ingest/parse/MarkdownPreprocessorTest.java`,
  `src/test/java/org/example/kb/ingest/connector/PublicWebConnectorTest.java`.
- **Depends on:** W3.
- **Akzeptanztests:** `mvn -B -ntp -Dtest=MarkdownParserTest,MarkdownPreprocessorTest,PublicWebConnectorTest,IbmDocsConnectorTest test`
  → grün. Fälle: CRLF-Frontmatter, Listen-Callout, Fence im Listenitem,
  literales Endtag im offenen Block, `docs/`-Indexseite mit Query-String,
  Listeneintrag + Leerzeile + 4-Space-Block bleibt Code (Fortsetzung ohne Leerzeile
  wird Prosa).
- **Parallel group:** seriell.

### W5a Leere Markdown-Stubs

- **Ziel:** HA-Integrationsseiten, die nach Front-Matter-/Include-Strip leer sind,
  werden als `EmptyDocumentException` erkannt und im Processor als zero-chunk
  `ChangedDocument` behandelt: der neue Hash wird gespeichert, alte Sections/Chunks
  werden gelöscht, der nächste Lauf ist unverändert (kein `FAILED`, kein
  Skip-Limit-Abbruch). Titel-only-Seiten erzeugen einen Titel-Chunk.
- **Owns:** `src/main/java/org/example/kb/ingest/parse/EmptyDocumentException.java` (neu),
  `src/main/java/org/example/kb/ingest/parse/MarkdownParser.java`,
  `src/main/java/org/example/kb/ingest/batch/DocumentIngestProcessor.java`,
  `src/test/java/org/example/kb/ingest/parse/MarkdownParserTest.java`,
  `src/test/java/org/example/kb/ingest/batch/DocumentIngestProcessorTest.java`.
- **Depends on:** W4.
- **Akzeptanztests:** `mvn -B -ntp -Dtest=MarkdownParserTest,MarkdownPreprocessorTest,DocumentIngestProcessorTest test`
  → grün; der anschließende Voll-Ingest bricht nicht am Skip-Limit ab.
- **Parallel group:** seriell.

### W5 HA-Voll-Ingest + Eval-Baseline

- **Ziel:** kopierten HA-Checkout von
  `/tmp/opencode/kb-ha-smoke/repos/git_repo-home-assistant-docs` **exakt** nach
  `/tmp/opencode/kb-ha-full/repos/git_repo-home-assistant-docs` kopieren (Fallback: neuer
  Clone) und dort `git rev-parse HEAD` prüfen; eine Kopie von
  `examples/home-assistant-docs.yml` (nie `ha-smoke.yml`) nach
  `/tmp/opencode/kb-ha-full/ha-full.yml` mit `"update":false` legen. 14/14 Gold prüfen,
  Modelle bereitstellen, `doctor` `embedding: ready` (nicht `self_test`, das ist im
  `doctor`-Modus `not_run`), Batch im Hintergrund ohne Timeout mit
  `--kb.embedding.threads=2 --kb.embedding.batch-size=8` (kein Stopp von `serve` während
  des Laufs), Eval; Sanity-Gate vor der Baseline: `embedded_vectors > 0`, Coverage nahe 1,
  mindestens 14 Dokumente und mindestens 1000 Chunks, sonst „keine Baseline“.
  SHA/Fingerprint/Zahlen in `docs/SEARCH.md`; Report
  `docs/archive/reports/2026-11-10-backlog-hardening.md` mit Front Matter
  (`status: archived`, `updated: 2026-11-10`) und **Zeile in der Berichte-Tabelle** von
  `docs/archive/README.md` (dort `updated: 2026-11-10`).
- **Owns:** `docs/SEARCH.md`, `docs/archive/reports/2026-11-10-backlog-hardening.md`
  (neu), `docs/archive/README.md` (nur die Bericht-Zeile), Betriebsverzeichnis
  `/tmp/opencode/kb-ha-full`.
- **Depends on:** W5a (finaler Jar).
- **Akzeptanztests:** zuerst `mvn -B -ntp test` und
  `mvn -B -ntp -DskipTests package`; dann `doctor` + `batch` + `eval` im HA-`KB_HOME`;
  `./data` unberührt; Zahlen/SHA/Fingerprint im Bericht; `scripts/check-docs.sh` → OK.
  Orchestrator führt die Betriebsschritte aus, ein `docs`-Agent trägt die Zahlen ein.
- **Parallel group:** seriell.

### W6 Doku + Archiv

- **Ziel:** Namenseindeutigkeit, Confluence-Grenzen, Redaktion, Index-Glob,
  Full-Rescan-Hinweis dokumentieren; Plan/Wellenplan archivieren und die **zwei**
  Zeilen (Plan, Wellenplan) in `docs/archive/README.md` ergänzen (die Bericht-Zeile
  gehört W5); Backlog-Status aktualisieren.
- **Owns:** `docs/SOURCES.md`, `docs/DEVELOPMENT.md`,
  `docs/plans/README.md`, `docs/archive/README.md`,
  `docs/plans/2026-11-10-backlog-hardening*.md`.
- **Depends on:** W5.
- **Akzeptanztests:** `scripts/check-docs.sh` → `docs check OK`; `mvn -B -ntp test`
  (voller Lauf) → grün; `git worktree list` → nur der Haupt-Worktree.
- **Parallel group:** seriell.

## Verifikationsmatrix

| Welle | Command | Erwartung |
|---|---|---|
| W1 | `mvn -B -ntp -Dtest=JdbcSourceRepositoryTest,SourceRegistrarTest,AdminSourceServiceTest test` | grün |
| W2 | `mvn -B -ntp -Dtest=HttpSupportTest,ConfluenceConnectorTest,IbmDocsConnectorTest,PublicWebConnectorTest test` | grün |
| W3 | `mvn -B -ntp -Dtest=UrlRedactionTest,DashboardPageRendererTest,KbToolCatalogContractTest,GitRepositoryConnectorTest test` | grün |
| W4 | `mvn -B -ntp -Dtest=MarkdownParserTest,MarkdownPreprocessorTest,PublicWebConnectorTest,IbmDocsConnectorTest test` | grün |
| W5a | `mvn -B -ntp -Dtest=MarkdownParserTest,MarkdownPreprocessorTest,DocumentIngestProcessorTest test` | grün |
| W5 | `mvn -B -ntp test` + `package`, dann `doctor` + `batch` + `eval` im HA-`KB_HOME` | Report/SHA oder begründet offen |
| W6 | `mvn -B -ntp test` + `scripts/check-docs.sh` + `git worktree list` | grün / OK / nur Haupt-Worktree |

## Out of scope

- DB-Migration oder Delete-Endpunkt für Alt-Duplikate.
- genereller HTTP-Client-Refactor für Git/IBM/PublicWeb (nur die gemeinsamen Helfer).
- Ranking-/Answerability-Tuning für Home Assistant.
- Änderung der Lizenz-/Attributionslogik.
- Umbau des Job-Parameters `source` auf Source-IDs (`--kb.source` bleibt ein Name).
- Änderung der IBM-/`PUBLIC_WEB`-Discovery-Semantik außer der Indexseiten-Glob-Regel.
