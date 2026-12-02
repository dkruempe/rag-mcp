---
status: active
updated: 2026-12-01
supersedes: []
---

# Öffentliche GitHub-Bereitstellung — Wellenplan

Quellplan: `~/.opencode/plan/2026-12-01-github-publication.md`

Kurzfassung: öffentliches `github.com/dkruempe/rag-mcp`, Apache-2.0, englische lebende
Doku, grüne GitHub-CI, kein interner Infrastruktur-Stand im HEAD. Kein History-Rewrite,
keine Übersetzung von `PLAN.md`/`docs/plans/`/`docs/archive/`/`docs/decisions/`, kein
Registry-Push, kein Release.

Alle Wellen laufen **seriell** im Haupt-Worktree. Kein paralleler Schreiber, keine
Worktrees.

## Abhängigkeiten

```
W1 ─┐
W2 ─┼─▶ W4 ──▶ W5 ──▶ W6 ──▶ W7 ──▶ W8 ──▶ W9 ──▶ W10 ──▶ W11
W3 ─┘
```

## Nachweis: Ziel vor Konsument

| Rename in | Heading | Konsument (Welle) |
|---|---|---|
| W4 | `PDF-QUALITY#104-…current-baseline` | W4 (self `:100`), W5 (`SEARCH:861`), W9 (`DEVELOPMENT:383`) |
| W4 | `PDF-QUALITY#5-result-…` | nur Archiv (Shim) |
| W5 | `SEARCH#filters` | W9 (`SOURCES:280`) |
| W5 | `SEARCH#online-metrics` | W6 (`USAGE:545`), W8 (`OPERATIONS:434`) |
| W5 | `SEARCH#chunking-and-parser-phase-12` | W6 (`USAGE:286`), W9 (`DEVELOPMENT:295`), W11 (`README:220`) |
| W5 | `SEARCH#search-modes` | W11 (`docs/README:62`) |
| W5 | `SEARCH#answerability-measurement` | nur `docs/plans` (Shim) |
| W5 | `SEARCH#current-state-2026-11-01-important` | W5 (self `:777`) |
| W6 | `USAGE#modes` | W11 (`README:272`, `docs/README:65`) |
| W6 | `USAGE#what-is-it-for` | W11 (`docs/README:20`) |
| W6 | `USAGE#quick-start-in-five-minutes` | W11 (`docs/README:60`) |
| W6 | `USAGE#connecting-sources` | W11 (`docs/README:61`) |
| W6 | `USAGE#connecting-clients` | W11 (`README:251`) |
| W6 | `USAGE#retention-and-garbage-collection` | W8 (`OPERATIONS:457`) |
| W7 | `DOCKER#persistence-and-backup` | W8 (`OPERATIONS:334`), W11 (`README:324`) |
| W7 | `DOCKER#registry-deployment-with-github-actions` | nur Archiv (Shim) |
| W8 | `OPERATIONS#cleaning-up-a-duplicate-source-name` | W9 (`SOURCES:35`) |
| W9 | `SOURCES#duplicates` | W9 (self `:176`) |

Zwei Renames ändern nur den Text, nicht den Slug, und brauchen deshalb keine Zeile:
`## Cross-Encoder (Option B)` → `## Cross-encoder (option B)` (Slug
`cross-encoder-option-b`, Konsument `USAGE:665` bleibt intakt) und `## Query-Pipeline` →
`## Query pipeline` (`query-pipeline`). `### Messwerte Runde 4 …` → `### Round 4
measurements …` ändert den Slug, hat aber keinen lebenden Konsumenten.

**Übergangszustände:** Für jede Zeile dieser Tabelle gilt — liegt die Konsumentenwelle
hinter der Rename-Welle, ist der alte Slug bis dahin tot. Das sind alle Zeilen mit
höherer Wellennummer: W4 zwei (`SEARCH:861`, `DEVELOPMENT:383`), W5 sechs (`USAGE:286`,
`:545`, `OPERATIONS:434`, `DEVELOPMENT:295`, `README:220`, `docs/README:62`), W6 sieben
(`OPERATIONS:457`, `README:251`, `:272`, `docs/README:20`, `:60`, `:61`, `:65`), W7 zwei,
W8 eine. Deshalb gilt: **keine Teilauslieferung**. Jede Welle protokolliert die aktuelle
Resolver-Menge im `--links-only`-Modus (Exit 0); die Abnahme ist die Baseline-Menge am
Ende.

## Ankerplan (verbindlich)

| Datei | Heading heute | Heading (Ziel) | Slug |
|---|---|---|---|
| `docs/USAGE.md` | `## Wofür?` | `## What is it for?` | `what-is-it-for` |
| `docs/USAGE.md` | `## Schnellstart in fünf Minuten` | `## Quick start in five minutes` | `quick-start-in-five-minutes` |
| `docs/USAGE.md` | `## Quellen anbinden` | `## Connecting sources` | `connecting-sources` |
| `docs/USAGE.md` | `## Modi` | `## Modes` | `modes` |
| `docs/USAGE.md` | `## Clients verbinden` | `## Connecting clients` | `connecting-clients` |
| `docs/USAGE.md` | `## Retention und Garbage Collection` | `## Retention and garbage collection` | `retention-and-garbage-collection` |
| `docs/SEARCH.md` | `## Suchmodi` | `## Search modes` | `search-modes` |
| `docs/SEARCH.md` | `## Filter` | `## Filters` | `filters` |
| `docs/SEARCH.md` | `### Online-Metriken` | `### Online metrics` | `online-metrics` |
| `docs/SEARCH.md` | `### Chunking und Parser (Phase 1/2)` | `### Chunking and parser (phase 1/2)` | `chunking-and-parser-phase-12` |
| `docs/SEARCH.md` | `### Answerability-Messung` | `### Answerability measurement` | `answerability-measurement` |
| `docs/SEARCH.md` | `### Aktueller Stand 2026-11-01 (wichtig)` | `### Current state 2026-11-01 (important)` | `current-state-2026-11-01-important` |
| `docs/PDF-QUALITY.md` | `### 10.4 Ergebnis nach Re-Ingest (2026-10-25): aktuelle Baseline` | `### 10.4 Result after re-ingest (2026-10-25): current baseline` | `104-result-after-re-ingest-2026-10-25-current-baseline` |
| `docs/PDF-QUALITY.md` | `## 5. Ergebnis (2026-10-25, Hybrid, Top-10)` | `## 5. Result (2026-10-25, hybrid, top 10)` | `5-result-2026-10-25-hybrid-top-10` |
| `docs/OPERATIONS.md` | `## Quellen-Name bereinigen` | `## Cleaning up a duplicate source name` | `cleaning-up-a-duplicate-source-name` |
| `docs/DOCKER.md` | `## Persistenz und Backup` | `## Persistence and backup` | `persistence-and-backup` |
| `docs/DOCKER.md` | `## Registry-Deployment mit Gitea Actions` | `## Registry deployment with GitHub Actions` | `registry-deployment-with-github-actions` |
| `docs/SOURCES.md` | `## Duplikate` | `## Duplicates` | `duplicates` |
| `docs/SEARCH.md` | `## MCP-Vertrag` | `## MCP contract` | `mcp-contract` |

Text ändert sich, Slug bleibt: `## Cross-Encoder (Option B)` → `## Cross-encoder (option B)`;
`## Query-Pipeline` → `## Query pipeline`.

**Müssen unverändert bleiben**, weil reparierte Links darauf zeigen:
`## Evaluation` (`W6 LATENCY:57`, `W11 README:210`), `## Backup` (`W6 USAGE:118`),
`## Troubleshooting` (`W11 docs/README:68`), `## Home Assistant` (`W5 SEARCH:582`).

Nicht ändern müssen (stehen deshalb in der Allowlist des Heading-Checks): `## MCP-Tools`,
`## MCP-Sessions`, `## Passage-Rerank (opt-in)`.

Gleich-Datei-Anker: `SOURCES:176` `#duplikate`→`#duplicates`; `SEARCH:777`
`#aktueller-stand-2026-11-01-wichtig`→`#current-state-2026-11-01-important`;
`PDF-QUALITY:100` `#104-ergebnis-…`→`#104-result-after-re-ingest-2026-10-25-current-baseline`;
`OPERATIONS:467` `#backup` unverändert.

## Legacy-Anker für unveränderliche Inbound-Links

`PLAN.md`, `docs/plans/**`, `docs/archive/**` bleiben uneditiert. Sechs Headings erhalten
eine Ankerzeile mit `id` und `name`:

```html
<a id="104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline" name="104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline"></a>
### 10.4 Result after re-ingest (2026-10-25): current baseline
```

| Datei | Legacy-`id` | Inbound aus |
|---|---|---|
| `docs/PDF-QUALITY.md` | `104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline` | `PLAN.md:17,2383`; `docs/archive/plans/2026-10-25-chunking-phase2.md:17`; `…-chunking-phase2-implementation.md:17`; `…-platform.md:17`; `docs/archive/reports/2026-10-25-quality-report.md:13` |
| `docs/PDF-QUALITY.md` | `5-ergebnis-2026-10-25-hybrid-top-10` | `docs/archive/plans/2026-10-25-chunking-phase2.md:221` |
| `docs/DOCKER.md` | `persistenz-und-backup` | `PLAN.md:1612` |
| `docs/DOCKER.md` | `registry-deployment-mit-gitea-actions` | `docs/archive/plans/2026-10-25-platform.md:109` |
| `docs/OPERATIONS.md` | `quellen-name-bereinigen` | `docs/archive/reports/2026-11-10-backlog-hardening.md:15` |
| `docs/SEARCH.md` | `answerability-messung` | `docs/plans/2026-11-05-answerability-gate.md:32` |

Die `id` enthält `gitea`; deshalb filtern die Gitea-Prüfungen `:<a id=`-Treffer heraus.
Shim-Zeilen sind Zusätze: der Zahl-Check blendet sie aus.

**Bereits tote Anker** (W1 misst, nicht der Plan): `PLAN.md:1549` → `AGENTS.md#dokumentation`
(bleibt tot, akzeptiert), `README.md:210`, `docs/LATENCY.md:57`, `docs/README.md:113`
(werden repariert).

## Glossar (verbindlich)

| Deutsch | Englisch | | Deutsch | Englisch |
|---|---|---|---|---|
| Dokument | document | | Abschnitt | section |
| Chunk | chunk | | Zitat/Beleg | citation/evidence |
| Treffer | hit | | Quelle/Connector | source/connector |
| Ingestion | ingestion | | Re-Ingest | re-ingest |
| Suchindex | search index | | Retrieval | retrieval |
| Reranking | reranking | | Schwelle | threshold |
| Gold-Set | gold set | | Antwortbarkeit | answerability |
| Trefferquote | recall | | Wiederholung | repetition |
| Rang | rank | | Belegstelle | citation |

Unverändert: Produktnamen, Modusnamen, Flags/Variablen, Datei-/Klassenpfade, Feldnamen,
Zahlen und Einheiten.

## Gemeinsame Regeln

1. **Nur eigene Dateien anfassen** (Ausnahme: W10 in den drei Ordner-READMEs).
2. **Front Matter:** Schlüssel unverändert, `updated: 2026-12-01`.
3. **Zahlen und Code invariant** gegen `$BASE`. Erlaubte Abweichungen, jeweils im
   Wellenbericht mit `diff` belegt:
   - Testzahl in `README.md` (Zeile 76 und 335) und `AGENTS.md:17` → Wert aus
     `/tmp/opencode/test-count.txt`;
   - `10.0.0.2:5000` → `registry.example.org:5000` in `docs/DOCKER.md` (Token `10.0` und
     `0.2` verschwinden, `5000` bleibt);
   - der Lizenzstring `Apache-2.0` in `README.md` (Token `2.0` kommt hinzu);
   - die Pagination-Grenzen `180`, `20` und `200` in `docs/SEARCH.md` (neu hinzugefügte
     Token in der Limits-Sektion, kein geänderter Messwert).
   Ziffern, die Bestandteil eines Produkt- oder Dateinamens sind (`db2-luw`, `db2-zos`,
   `db2z_12_codesbook.pdf`), sind ebenfalls keine Messwert-Abweichung.
   Jede weitere Abweichung ist ein Fehlschlag. Linkziele werden vor dem Zählen entfernt
   (aus einem Markdown-Link bleibt nur sein Text), damit Anker-Reparaturen wie
   `#aktuelle-messwerte-2026-10-25-…` → `#evaluation` keine Zahlen-Differenz erzeugen.
4. **Deutsche Beispiele nicht übersetzen** (zitierte Queries, `de-paraphrase`-Fälle).
5. **`Gitea` → `GitHub Actions`**, wo CI gemeint ist; `.gitea/`-Pfade →
   `.github/workflows/ci.yml`.
6. **Keine Strukturänderung:** gleiche Abschnittsreihenfolge, gleiche Heading-Anzahl, gleiche
   Codeblöcke. Tabellen behalten Zeilenzahl, Reihenfolge, Spalten und die Zahlenfolge je
   Zeile; die **Prosa in Kopf- und Zellen** wird übersetzt (byte-identische Tabellen würden
   dem Sprach-Check widersprechen). In Fences sind **Befehle, Flags, Schlüssel, Pfade und
   Zahlen byte-identisch**; ASCII-Diagramm-Beschriftungen und `#`-Kommentare werden
   übersetzt, weil sie Dokumentation sind und sonst deutsch im öffentlichen Repo stehen.
7. **Eine Datei ist ganz oder gar nicht dran.**
8. **Basis-Commit:** `BASE=$(git rev-parse HEAD)`; `[ -n "$BASE" ] || exit 1`.
9. Nach jeder Welle: `scripts/check-docs.sh` und Resolver im `--links-only`-Modus
   (Exit 0, nur Ausgabe) protokollieren. Der volle Modus mit Exit-Code läuft ausschließlich
   im Integrationsschritt.

**Sprach-Ausnahmen:** Deutsche Testdaten (Regel 4), die der Sprach-Check nicht über ein
Anführungszeichen-Paar erkennt, werden in `/tmp/opencode/lang-exempt.txt` als
`datei:zeile # Begründung` geführt. Regeln: höchstens 10 Einträge insgesamt, jede Welle
zeigt `diff` gegen den Stand am Wellenbeginn (`/dev/null`, wenn es noch keine Datei gab)
und begründet jede neue Zeile im Bericht; der Reviewer prüft die Liste. Ohne Eintrag gilt
`0 findings`. Eine Welle, die ihre eigene deutsche Prosa freistellt, fällt damit im Review
auf, nicht still durch.

## Wellen

### W1 Lizenz, Hygiene und Messbasis

- **Owns:** `LICENSE` (neu), `NOTICE` (neu), `pom.xml`, `.gitignore`.
- **Depends on:** keine.
- **Tests:**
  - `head -3 LICENSE | grep -q 'Apache License'`; `test -s NOTICE`
  - `python3 -c "import xml.dom.minidom; xml.dom.minidom.parse('pom.xml')"`
  - `mvn -B -ntp -q -DskipTests validate`
  - `mvn -B -ntp clean test` (frisches `target/`, keine Altberichte); Summe aus
    `grep -h 'Tests run' target/surefire-reports/*.txt` nach
    `/tmp/opencode/test-count.txt`, im Bericht zitiert
  - `git check-ignore .env .env.local` → beide Pfade
  - `git add -A` danach Resolver `--links-only` →
    `/tmp/opencode/anchor-baseline.txt`; das Skript endet in diesem Modus **immer mit 0**;
    `test -s` danach; Inhalt im Bericht
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Apache-2.0-Volltext; `NOTICE` = `kb — local knowledge base` + Copyright;
  `pom.xml` = `<url>`, `<licenses>`, `<scm>`, `<developers>`; `.gitignore` = `.env`,
  `.env.*`, `!.env.example`. Exakter `<scm>`-Block (Remote ist
  `git@github.com:dkruempe/rag-mcp.git`):

  ```xml
  <scm>
      <connection>scm:git:https://github.com/dkruempe/rag-mcp.git</connection>
      <developerConnection>scm:git:git@github.com:dkruempe/rag-mcp.git</developerConnection>
      <url>https://github.com/dkruempe/rag-mcp</url>
      <tag>HEAD</tag>
  </scm>
  ```

### W2 GitHub-CI und Workflow-Link

- **Owns:** `.github/workflows/ci.yml` (neu), `.gitea/` (löschen), `.dockerignore`,
  **temporär** die zwei Workflow-Zeilen in `docs/DOCKER.md` (~36, ~440). Der Endtext
  beider Zeilen gehört W7; W2 hält sie nur konsistent, solange die Datei deutsch ist.
- **Depends on:** keine.
- **Tests** (nach `git add -A`; `absent` aus §Abwesenheits-Helfer):
  - `test -f .github/workflows/ci.yml && test ! -e .gitea`
  - `for p in 'runs-on: ubuntu-latest' 'actions/checkout@v4' 'actions/setup-java@v4' 'scripts/check-docs.sh' 'mvn -B -ntp test' 'actions/upload-artifact' 'workflow_dispatch' 'push:' 'pull_request' 'contents: read' 'cancel-in-progress: true'; do grep -q "$p" .github/workflows/ci.yml || exit 1; done`
  - `absent '10\.0\.0\.2|REG_USER|REG_PASS|buildkitd' .github/workflows/ci.yml`
  - `grep -qx '.github/' .dockerignore`; `absent '^\.gitea/$' .dockerignore`
  - `absent '\.gitea/workflows' docs/DOCKER.md`; `grep -q '\.github/workflows/ci.yml' docs/DOCKER.md`
  - YAML: `python3 -c "import yaml; yaml.safe_load(open('.github/workflows/ci.yml'))"`
    (ohne PyYAML: `mvn validate` + Vermerk)
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Job mit `runs-on: ubuntu-latest`, `permissions: contents: read`,
  `concurrency` mit `cancel-in-progress: true`; Schritte `actions/checkout@v4`,
  Docs-Check, `actions/setup-java@v4` (temurin 21, `cache: maven`),
  `mvn -B -ntp test`, `mvn -B -ntp package -DskipTests`,
  `actions/upload-artifact@v4` (`target/kb.jar`). Trigger `push: [main]`,
  `pull_request`, `workflow_dispatch`. Kein Login, kein Push. Verlust der Image-Build-CI
  im Bericht als akzeptiert.

### W3 Skripte und interne Pfade in Code und Compose

- **Owns:** `scripts/deploy-check.sh`, `scripts/clean-dev-artifacts.sh`,
  `scripts/reload-and-eval.sh`, `scripts/eval-gate-selftest.sh`,
  `scripts/answerability-gate-selftest.sh`, `docker-compose.yml`,
  `AnswerabilityProbeVerificationTest.java`, `AnswerabilityModelTrainingTest.java`,
  `PdfSideColumnAuditTest.java`, `AdminIngestToolTest.java` (unter `src/test/java/`).
- **Depends on:** keine.
- **Tests:**
  - `for f in scripts/{deploy-check,clean-dev-artifacts,reload-and-eval,eval-gate-selftest,answerability-gate-selftest}.sh; do bash -n "$f" || exit 1; done`
  - `absent '/srv/kb|/home/dominik' scripts/deploy-check.sh scripts/clean-dev-artifacts.sh scripts/reload-and-eval.sh scripts/eval-gate-selftest.sh scripts/answerability-gate-selftest.sh docker-compose.yml src/test/java/io/github/dkruempe/kb/eval/AnswerabilityProbeVerificationTest.java src/test/java/io/github/dkruempe/kb/eval/AnswerabilityModelTrainingTest.java src/test/java/io/github/dkruempe/kb/ingest/parse/PdfSideColumnAuditTest.java src/test/java/io/github/dkruempe/kb/mcp/AdminIngestToolTest.java`
  - `scripts/eval-gate-selftest.sh` → `eval-gate-selftest: alle Fälle grün`
  - `scripts/answerability-gate-selftest.sh` → `answerability-gate-selftest: alle Fälle grün`
  - `mvn -B -ntp -Dtest=AdminIngestToolTest,McpExposureWarningTest test` → grün
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Pfade generisch (`$KB_HOME`, `$KB_PROD_HOME`); `docker-compose.yml:47` →
  `$KB_PROD_HOME/.env`; `DEFAULT_HOME` → `System.getProperty("user.dir") + "/data"`;
  Javadoc → `./data/ibm`; Redaction-Fixture → `/home/user/private` (Assertions mitziehen);
  Gate-Fixtures → `/opt/kb/…` (Abweichung vom Quellplan, im Bericht ausweisen).
  `McpExposureWarningTest` `kb.internal` bleibt. Keine Logikänderung.

### W4 PDF-Qualität und Architektur

- **Owns:** `docs/PDF-QUALITY.md`, `docs/ARCHITECTURE.md`.
- **Depends on:** W1.
- **Tests:**
  - Zahl-Check → leer (Shims ausgeblendet)
  - Sprach-Check → `0 findings`; Heading-Check → `0 findings`
  - `grep -q '^### 10.4 Result after re-ingest (2026-10-25): current baseline$' docs/PDF-QUALITY.md`
  - `grep -q '^## 5. Result (2026-10-25, hybrid, top 10)$' docs/PDF-QUALITY.md`
  - `test "$(grep -c '104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline' docs/PDF-QUALITY.md)" = 1`
  - `absent '^#+ (Frage|Analyse|Ursache|Ergebnis|Vergleich|Varianten|Reproduktion|Verworfene|Nächste)' docs/PDF-QUALITY.md`
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Übersetzung, zwei Legacy-Anker, Gleich-Datei-Link, Zahlen/Tabellen
  unverändert. `### Re-Ingest` bleibt byte-identisch (in der Allowlist); alle anderen
  Re-Ingest-Überschriften werden englisch.

### W5 Suche und Messwerte

- **Owns:** `docs/SEARCH.md`.
- **Depends on:** W4.
- **Tests:**
  - Zahl-Check → **leer** (Shims ausgeblendet)
  - `test "$(grep -c '^|' docs/SEARCH.md)" = "$(git show "$BASE":docs/SEARCH.md | grep -c '^|')"`
  - Sprach-Check → `0 findings` (zitierte deutsche Queries ausgenommen, im Bericht gelistet)
  - Heading-Check → `0 findings`
  - `grep -q '<a id="answerability-messung" name="answerability-messung"></a>' docs/SEARCH.md`
  - `absent '^#+ (Suchmodi|Filter|Online-Metriken|Chunking und Parser|Answerability-Messung|Aktueller Stand)([^A-Za-z-]|$)' docs/SEARCH.md`
    (der Terminator verhindert, dass `Filter` das korrekte `## Filters` trifft)
  - `grep -q '^## Search modes$' docs/SEARCH.md`; `grep -q '^## Filters$' docs/SEARCH.md`
  - `grep -q '^## MCP contract$' docs/SEARCH.md`
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Übersetzung; deutsche zitierte Queries bleiben; Gleich-Datei-Anker;
  Legacy-Anker; `## Evaluation`, `## Tuning`, `## Passage-Rerank (opt-in)` bleiben.

### W6 USAGE und Latenz

- **Owns:** `docs/USAGE.md`, `docs/LATENCY.md`.
- **Depends on:** W5.
- **Tests:**
  - Zahl-Check → leer; Sprach-Check → `0 findings`; Heading-Check → `0 findings`
  - `grep -q '^## What is it for?$' docs/USAGE.md`; `grep -q '^## Quick start in five minutes$' docs/USAGE.md`
  - `grep -q '^## Connecting sources$' docs/USAGE.md`; `grep -q '^## Modes$' docs/USAGE.md`
  - `grep -q '^## Connecting clients$' docs/USAGE.md`; `grep -q '^## Retention and garbage collection$' docs/USAGE.md`
  - `absent 'aktuelle-messwerte-2026-10-28' docs/LATENCY.md`; `grep -q 'SEARCH.md#evaluation' docs/LATENCY.md`
  - `absent '/srv/|/home/dominik' docs/USAGE.md docs/LATENCY.md`
    (`/srv/` ist die interne Mount-Konvention, vgl. W9)
  - `absent 'USAGE\.md#(wofür|quellen-anbinden|schnellstart-in-fünf-minuten|clients-verbinden|modi|retention-und-garbage-collection)' docs/USAGE.md docs/LATENCY.md`
    (nur eigene Dateien; `docs/README.md` prüft W11)
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Übersetzung gemäß Ankerplan; `#evaluation` als Latenz-Ziel; `#backup` bleibt.

### W7 Docker und Sync

- **Owns:** `docs/DOCKER.md` (Endtext aller Zeilen, auch der beiden W2-Zeilen),
  `docs/SYNC.md`.
- **Depends on:** W2, W6.
- **Tests:**
  - Zahl-Check → leer (Shims ausgeblendet)
  - Sprach-Check → `0 findings`; Heading-Check → `0 findings`
  - `absent 'kb\.intern([^a-z]|$)|10\.0\.0\.2|/srv/kb|/home/dominik' docs/DOCKER.md docs/SYNC.md`
  - `hits=$(grep -ih 'gitea' docs/DOCKER.md docs/SYNC.md | grep -v '^<a id=' || true); [ -z "$hits" ]`
  - `absent '\.gitea/' docs/DOCKER.md docs/SYNC.md`
  - `grep -q '^<a id="persistenz-und-backup" name="persistenz-und-backup"></a>$' docs/DOCKER.md`
  - `grep -q '^<a id="registry-deployment-mit-gitea-actions" name="registry-deployment-mit-gitea-actions"></a>$' docs/DOCKER.md`
  - `grep -q '^## Persistence and backup$' docs/DOCKER.md`
  - `grep -q '^## Registry deployment with GitHub Actions$' docs/DOCKER.md`
  - `grep -q '\.github/workflows/ci.yml' docs/DOCKER.md`
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Übersetzung; `10.0.0.2:5000` → `registry.example.org:5000`; `kb.intern` →
  `kb.example.org`; `/srv/kb` → `$KB_PROD_HOME`. Das Registry-Kapitel sagt ausdrücklich,
  dass der Repo-Workflow **nicht** pusht.

### W8 Betrieb und Annotationsleitfaden

- **Owns:** `docs/OPERATIONS.md`, `docs/ANNOTATION-GUIDE.md`.
- **Depends on:** W7, W6, W5.
- **Tests:**
  - Zahl-Check → leer; Sprach-Check → `0 findings`; Heading-Check → `0 findings`
  - `absent 'kb\.intern([^a-z]|$)|/srv/kb|/home/dominik' docs/OPERATIONS.md docs/ANNOTATION-GUIDE.md`
  - `grep -q '^<a id="quellen-name-bereinigen" name="quellen-name-bereinigen"></a>$' docs/OPERATIONS.md`
  - `grep -q '^## Cleaning up a duplicate source name$' docs/OPERATIONS.md`
  - `grep -q '^## Backup$' docs/OPERATIONS.md`
  - `grep -q 'USAGE.md#retention-and-garbage-collection' docs/OPERATIONS.md`
  - `grep -q 'SEARCH.md#online-metrics' docs/OPERATIONS.md`
  - `grep -q 'DOCKER.md#persistence-and-backup' docs/OPERATIONS.md`
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Übersetzung; `KB_HOME=/home/dominik/rag-mcp/data` → `KB_HOME=/path/to/data`.
  `ANNOTATION-GUIDE`: `:58` zitiertes deutsches Query bleibt, `:65-68` Prosa-Block wird
  englisch.

### W9 Quellen und Entwicklung

- **Owns:** `docs/SOURCES.md`, `docs/DEVELOPMENT.md`.
- **Depends on:** W8, W5, W4.
- **Tests:**
  - Zahl-Check → leer; Sprach-Check → `0 findings`; Heading-Check → `0 findings`
  - `absent '/srv/|/home/dominik|\.gitea/' docs/SOURCES.md docs/DEVELOPMENT.md`
    (`/srv/` ist die interne Mount-Konvention; `docs/SOURCES.md:44` und `:250` sind
    betroffen)
  - `absent 'Gitea|gitea' docs/SOURCES.md docs/DEVELOPMENT.md`
    (kein Shim in diesen Dateien)
  - `grep -q 'OPERATIONS.md#cleaning-up-a-duplicate-source-name' docs/SOURCES.md`
  - `grep -q 'SEARCH.md#filters' docs/SOURCES.md`
  - `grep -q 'PDF-QUALITY.md#104-result-after-re-ingest-2026-10-25-current-baseline' docs/DEVELOPMENT.md`
  - `grep -q '^## Duplicates$' docs/SOURCES.md`; `grep -q '\[Duplicates\](#duplicates)' docs/SOURCES.md`
  - `grep -q '\.github/workflows/ci.yml' docs/DEVELOPMENT.md`
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Übersetzung; `docs/SOURCES.md:44` → `$KB_HOME/ibm/db2`; Docker-Abschnitt in
  `DEVELOPMENT.md` beschreibt GitHub Actions.

### W10 AGENTS.md und Kennzeichnung der deutschen Artefakte

- **Owns:** `AGENTS.md`, `docs/plans/README.md`, `docs/archive/README.md`,
  `docs/decisions/README.md`.
- **Depends on:** W1.
- **Tests:**
  - `diff <(git show "$BASE":AGENTS.md | grep '^## ') <(grep '^## ' AGENTS.md)` → leer
  - `test "$(grep -oE 'currently [0-9]+ tests' AGENTS.md | grep -oE '[0-9]+')" = "$(cat /tmp/opencode/test-count.txt)"`
  - `absent 'Gitea|gitea' AGENTS.md`
  - `for f in docs/plans/README.md docs/archive/README.md docs/decisions/README.md; do grep -q 'kept in German' "$f" || exit 1; done`
  - `grep -q '2026-12-01-github-publication.waves.md' docs/plans/README.md`
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** `AGENTS.md` ist **bereits englisch** — Verifikation: Testzahl, Gitea-Satz in
  §Known stale docs, sonst nichts. Drei Ordner-READMEs je ein Satz: „Dated artifacts are
  kept in German as the original engineering log; they are not translated." Die
  Tabellenzeile für diesen Wellenplan bleibt unverändert.

### W11 Einstieg, Sprachhinweis und globale Gates

- **Owns:** `README.md`, `docs/README.md`, `documents/README.md`.
- **Depends on:** W5, W6, W7, W10.
- **Tests:**
  - Zahl-Check → leer; die drei in Regel 3 genannten Abweichungen sind im `diff`
    begründet
  - Sprach-Check → `0 findings`; Heading-Check → `0 findings`
  - `absent 'Fehler|Wiederholung|Eintrag' README.md` (Restfälle des Sprach-Checks)
  - `grep -q '^## License and text notices$' README.md`; `grep -q 'Apache-2.0' README.md`
  - `absent 'Gitea|gitea' README.md docs/README.md documents/README.md`
  - `absent 'AGENTS.md#dokumentation' docs/README.md`; `grep -q 'AGENTS.md#documentation' docs/README.md`
  - `absent 'aktuelle-messwerte-2026-10-25' README.md`; `grep -q 'SEARCH.md#evaluation' README.md`
  - `grep -q 'USAGE.md#modes' README.md`; `grep -q 'USAGE.md#modes' docs/README.md`
  - `absent 'USAGE\.md#(wofür|modi|quellen-anbinden|schnellstart-in-fünf-minuten|clients-verbinden)' README.md docs/README.md`
  - `grep -q 'kept in German' docs/README.md`
  - Anker-Baseline: `git add -A`; Resolver `--links-only` → `/tmp/opencode/anchor-now.txt`;
    `test -s`; `LC_ALL=C comm -13 /tmp/opencode/anchor-baseline.txt /tmp/opencode/anchor-now.txt` → leer
  - globale Gates 1–6 (§Globale Gates)
  - `scripts/check-docs.sh` → `docs check OK`
- **Inhalt:** Übersetzung der drei Dateien; Apache-2.0 in der bestehenden Lizenzsektion;
  Testzahl an zwei Stellen; Gitea → GitHub Actions; Anker gemäß Plan; Sprachhinweis in
  `docs/README.md`.

## Akzeptanz

### Abwesenheits-Helfer

```bash
# absent <BRE-Pattern> <Datei...> ; Exit 2 = Datei/Muster-Fehler, Exit 1 = Muster gefunden
absent() {
  local pat="$1"; shift
  local f out rc=0
  for f in "$@"; do test -r "$f" || { echo "absent: missing file $f"; exit 2; }; done
  out=$(grep -nE "$pat" "$@") || rc=$?
  if [ $rc -eq 0 ]; then echo "absent: forbidden '$pat'"; echo "$out"; exit 1; fi
  if [ $rc -ne 1 ]; then echo "absent: grep error rc=$rc"; exit 2; fi
}
```

Damit ist ein fehlendes Ziel, ein unbekanntes Muster und ein Treffer jeweils ein Fehler —
anders als bei `! grep -q`, wo ein kaputtes Muster als Erfolg durchgeht.

### Zahl-Check

```bash
[ -n "$BASE" ] || { echo "BASE unset"; exit 1; }
strip_fm() { awk 'NR==1 && /^---$/{fm=1; next} fm==1 && /^---$/{fm=0; next} fm==0{print}' "$1"; }
numbers() { grep -v '^<a id=' | sed -E 's/\]\([^)]*\)/]/g' | grep -oE '[0-9]+([.,][0-9]+)?'; }
for f in <owned files>; do
  git show "$BASE:$f" > /tmp/opencode/src.md
  strip_fm /tmp/opencode/src.md | numbers | sort | uniq -c > /tmp/opencode/num.base
  strip_fm "$f"                  | numbers | sort | uniq -c > /tmp/opencode/num.after
  diff /tmp/opencode/num.base /tmp/opencode/num.after || echo "NUMBER-DIFF $f"
done
```

### Heading-Check (Default-Deny, vollständige Allowlists)

Regel: ein Heading, das byte-identisch aus dem Basisstand übernommen wurde und **nicht**
in `ALLOW` steht, ist ein Fehlschlag. Die Allowlists enthalten deshalb jede Überschrift,
deren englischer Text zwangsläufig gleich bleibt (Produktbegriffe, englische Wörter,
Zahlen-Titel). Alles andere muss sich ändern.

```bash
python3 - "$BASE:$f" "$f" <<'PY'
import os, re, subprocess, sys

ALLOW = {
    "README.md": {
        "## Status", "## MCP-Tools", "### Docker (optional)"},
    "docs/README.md": set(),
    "docs/USAGE.md": {
        "## MCP-Tools", "## Troubleshooting", "## FAQ", "## Docker (optional)"},
    "docs/SEARCH.md": {
        "## Evaluation", "## Tuning", "## Passage-Rerank (opt-in)",
        "### BM25", "#### Phase 2 (2026-10-25)"},
    "docs/PDF-QUALITY.md": {
        "### Tests", "### Fix", "### Lint", "### IBM 160", "### Spring 30",
        "### Re-Ingest", "## 9. Commits"},
    "docs/ARCHITECTURE.md": {
        "## 3. Ingestion", "## 4. Derby ↔ Lucene"},
    "docs/SOURCES.md": {
        "## Home Assistant", "## Confluence Data Center/Server", "## Git-Repository",
        "### `spring-boot-docs`: `main` → `v4.0.9`"},
    "docs/DEVELOPMENT.md": {
        "## Tests", "## Debugging", "## Schema-Migration", "## Chunking-Eval",
        "### Release-Gate"},
    "docs/DOCKER.md": {
        "## Compose"},
    "docs/OPERATIONS.md": {
        "## Backup", "## MCP-Sessions", "## Deployment-Preflight", "## Schema-Upgrade",
        "## Dev→Prod-Sync", "## Ingest-Scheduler (opt-in)", "### Web-Security",
        "### Interpretation"},
    "docs/SYNC.md": {
        "# Dev → Prod Sync", "## Bundle", "## Rollback"},
    "docs/LATENCY.md": {
        "## MCP-Attribution 2026-11-08"},
    "docs/ANNOTATION-GUIDE.md": {
        "# Annotation guide: answerability", "## What counts as 1", "## What counts as 0",
        "## Worked examples", "## Workflow", "## Decision rule"},
    "AGENTS.md": {
        "# AGENTS.md", "## What this is", "## Build and test",
        "## Runtime model and commands", "## Sources and ingestion", "## PDF specifics",
        "## Text/AsciiDoc specifics", "## Search and evaluation",
        "## Web, citations, security", "## Documentation", "## Repository map",
        "## Known stale docs"},
    "documents/README.md": {"# Documents"},
}

def headings(text):
    out, fence = [], False
    for raw in text.splitlines():
        if raw.startswith("```"):
            fence = not fence
            continue
        if fence:
            continue
        m = re.match(r"^(#{1,6})\s+(.*?)\s*$", raw.rstrip())
        if m:
            out.append(f"{m.group(1)} {m.group(2)}")
    return out

spec, path = sys.argv[1], sys.argv[2]
if ":" in spec:
    base_text = subprocess.run(["git", "show", spec], capture_output=True,
                               text=True, check=True).stdout
else:
    base_text = open(spec, encoding="utf-8").read()
base, new = headings(base_text), headings(open(path, encoding="utf-8").read())
allow = ALLOW.get(os.path.normpath(path), set())

bad = []
if len(base) != len(new):
    bad.append(f"{path}: heading count {len(base)} -> {len(new)}")
for h in new:
    if h in base and h not in allow:
        bad.append(f"{path}: unchanged heading not allowlisted: {h}")
print("\n".join(bad))
print(f"heading check: {len(bad)} findings")
sys.exit(1 if bad else 0)
PY
```

Braucht eine Welle eine zusätzliche Ausnahme (etwa ein Produktbegriff, der übersehen
wurde), ist das eine **Planänderung**: die Allowlist hier ergänzen, erneut reviewen. Kein
Ad-hoc-Eingriff im Wellenlauf.

### Sprach-Check

Drei Zweige, alle im Code:

```bash
python3 - README.md docs/README.md <<'PY'
import re, sys

MARK = re.compile(
    r"\b(der|die|das|und|ist|sind|nicht|wird|werden|für|auf|dass|eine|einen|einem|einer|"
    r"auch|sich|kann|können|muss|müssen|mit|von|zum|zur|des|den|dem|wie|wenn|dann|aber|"
    r"oder|nur|noch|hier|diese|dieser|dieses|ohne|unter|über|durch|gegen|zwischen|"
    r"bereits|außerdem|daher|deshalb|sondern|könnte|sollte|würde|sowie|bleibt|kein|keine|"
    r"keinen|keiner|zu|im|nach|seit|bis|beim|vom|als|jedoch|damit|dabei|ob|sehr|viele|"
    r"alle|mehr)\b", re.IGNORECASE)
NOUN = re.compile(
    r"\b(fehler|grenze|grenzen|quelle|quellen|suche|abschnitt|abschnitte|betrieb|"
    r"entwicklung|voraussetzung|voraussetzungen|konfiguration|ergebnis|ergebnisse|"
    r"messung|messwerte|seite|seiten|zeile|zeilen|datei|dateien|befehl|tabelle|tabellen|"
    r"beispiel|hinweis|änderung|wert|werte|grund|gründe|dokument|dokumente|zitat|zitate|"
    r"treffer|absatz|übersicht|architektur|komponenten|datenmodell|systembild|"
    r"projektstruktur|konventionen|verzeichnisse|metriken|schnellstart|anbindung|"
    r"fragenschema|messinvarianten|varianten|reproduktion|seitennummerierung|"
    r"evaluationsbild|spaltenfusion|rangverteilung|vergleich|glossar|vertrag|provenienz|"
    r"vektoren|kapazität|zeitplan|begriffe|ordner|referenz|lesepfade|felder|"
    r"quelltext|suchtreffer|eingabeformat|frage|fragen|handbuch|handbücher|pfad)\b",
    re.IGNORECASE)

def clean(line):
    line = re.sub(r"`[^`]*`", "", line)
    line = re.sub(r"\]\([^)]*\)", "]", line)
    line = re.sub(r"<[^>]+>", "", line)
    line = re.sub(r'"[^"]{0,400}"', '""', line)
    line = re.sub(r"„[^“]{0,400}“", "„“", line)
    return line

findings = []
exempt = set()
try:
    for raw in open("/tmp/opencode/lang-exempt.txt", encoding="utf-8"):
        raw = raw.split("#", 1)[0].strip()
        if ":" not in raw:
            continue
        f, n = raw.rsplit(":", 1)
        exempt.add((f.strip(), int(n.strip())))
except FileNotFoundError:
    pass

for path in sys.argv[1:]:
    fence = False
    for n, raw in enumerate(open(path, encoding="utf-8"), 1):
        if raw.startswith("```"):
            fence = not fence
            continue
        if fence or (path, n) in exempt:
            continue
        line = clean(raw)
        if not line.strip():
            continue
        marks = {m.group(0).lower() for m in MARK.finditer(line)}
        nouns = {m.group(0).lower() for m in NOUN.finditer(line)}
        if re.match(r"^#{1,6}\s", line):
            if marks or re.search(r"[äöüßÄÖÜ]", line):
                findings.append(f"{path}:{n}: heading: {line.strip()[:90]}")
        elif (marks and nouns) or len(marks) >= 2 or len(nouns) >= 2:
            findings.append(f"{path}:{n}: prose: {line.strip()[:90]}")
print("\n".join(findings))
print(f"language check: {len(findings)} findings")
sys.exit(1 if findings else 0)
PY
```

Zitierte Spans werden durch `""` ersetzt, nicht die ganze Zeile freigestellt; `experiment`
und `umlaut` sind aus der Nomenliste entfernt, weil ihre englischen Träger legitim sind.

### Anker-Resolver

```bash
python3 - [--links-only] <<'PY'
import os, re, sys

skip = {".git", "target", "data", "node_modules"}
links_only = "--links-only" in sys.argv[1:]

def slug(h):
    h = h.strip().lower().replace("`", "")
    h = re.sub(r"[^\w\s-]", "", h, flags=re.UNICODE)
    return h.replace(" ", "-")

def anchors(text):
    found, fence = set(), False
    for line in text.splitlines():
        if line.startswith("```"):
            fence = not fence
            continue
        if fence:
            continue
        m = re.match(r"^(#{1,6})\s+(.*?)\s*$", line)
        if m:
            found.add(slug(m.group(2)))
        found.update(re.findall(r'(?:id|name)="([^"]+)"', line))
    return found

md = []
for dp, dns, fns in os.walk("."):
    dns[:] = [d for d in dns if d not in skip]
    md += [os.path.join(dp, f) for f in fns if f.endswith(".md")]

cache, bad = {}, []
for src in md:
    text = re.sub(r"`[^`\n]*`", "", open(src, encoding="utf-8").read())
    for m in re.finditer(r"\]\(\s*([^)\s]+?)\s*\)", text):
        target = m.group(1)
        if target.startswith(("http", "mailto:", "tel:")):
            continue
        if target.startswith("#"):
            path, anchor = src, target[1:]
        elif "#" in target:
            rel, _, anchor = target.partition("#")
            path = os.path.normpath(os.path.join(os.path.dirname(src), rel))
        else:
            continue
        if not os.path.exists(path) or not path.endswith(".md"):
            continue
        if path not in cache:
            cache[path] = anchors(open(path, encoding="utf-8").read())
        if anchor not in cache[path]:
            bad.append(f"{src} -> {target}")

for b in sorted(bad):
    print(b)
if links_only:
    sys.exit(0)          # reine Ausgabe für Baseline und Vergleich
print(f"anchor check: {len(bad)} missing")
sys.exit(1 if bad else 0)
PY
```

Baseline (W1) und Ist-Stand (W11) werden mit identischem Aufruf und `git add -A` erzeugt;
der Vergleich läuft unter `LC_ALL=C`:

```bash
LC_ALL=C comm -13 /tmp/opencode/anchor-baseline.txt /tmp/opencode/anchor-now.txt
```

### Globale Gates (W11, nach `git add -A`)

Jedes Gate unterscheidet `git grep`-Treffer (0), Nicht-Treffer (1) und Fehler (>1). Ein
Tippfehler im Muster darf nicht als Erfolg durchgehen.

```bash
gate() {  # gate <label> <pattern> -- <pathspec...>; gefundene Zeilen auf stderr
  local label="$1" pat="$2"; shift 2
  if [ "$1" = "--" ]; then shift; fi
  local out rc=0
  out=$(git grep -nE "$pat" -- "$@") || rc=$?
  case $rc in
    0) echo "$label: found"; echo "$out"; return 1 ;;
    1) return 0 ;;
    2|*) echo "$label: git grep error rc=$rc"; return 2 ;;
  esac
}

git grep -q 'kb' -- README.md || { echo "git grep broken"; exit 2; }

gate "internal-paths" '10\.0\.0\.2|/srv/|/home/dominik' -- \
  . ':!PLAN.md' ':!docs/plans' ':!docs/archive' || exit $?
gate "internal-host" 'kb\.intern([^a-z]|$)' -- \
  . ':!PLAN.md' ':!docs/plans' ':!docs/archive' || exit $?
gate "old-workflow" '\.gitea/' -- \
  README.md AGENTS.md documents/README.md ':(glob)docs/*.md' || exit $?

# Gitea: Legacy-Ankerzeilen sind erlaubt
rc=0; hits=$(git grep -ni 'gitea' -- README.md AGENTS.md documents/README.md ':(glob)docs/*.md') || rc=$?
case $rc in
  0) bad=$(printf '%s\n' "$hits" | grep -v ':<a id=' || true)
     [ -z "$bad" ] || { echo "$bad"; exit 1; } ;;
  1) : ;;
  *) echo "gitea gate: git grep error rc=$rc"; exit 2 ;;
esac

if git ls-files | grep -qE '^(data|target)/|\.onnx$|hs_err|\.env$'; then
  echo "artifacts in index"; exit 1
fi

gate "secrets" '(password|passwd|secret|api[_-]?key)[[:space:]]*[:=][[:space:]]*["'"'"'][^"'"'"']{8,}' -- \
  . ':!docs/plans' ':!docs/archive' || exit $?
```

**Bewusste Ausnahme:** `PLAN.md`, `docs/plans/**` und `docs/archive/**` behalten interne
Pfade und Hostnamen (`/srv/kb`, `/home/dominik/…`, `kb.intern`). Es sind datierte,
unveränderliche Artefakte; sie werden nicht bereinigt und deshalb von den Gates
ausgenommen. Das ist eine dokumentierte Entscheidung, keine Lücke — der Abschlussbericht
benennt sie.

### Wellenmatrix

| Welle | Fachtest | Doku-Test | Erwartet |
|---|---|---|---|
| W1 | `mvn -B -ntp test` | `check-docs.sh`, Baseline | Tests grün, `test-count.txt`, `anchor-baseline.txt` |
| W2 | Workflow-Greps, YAML | `check-docs.sh` | alle Greps grün, `docs check OK` |
| W3 | Gate-Selbsttests, `bash -n`, Zieltest | `check-docs.sh` | `alle Fälle grün`, `docs check OK` |
| W4 | Zahl-, Sprach-, Heading-Check | `check-docs.sh`, Legacy-Anker | `0 findings` |
| W5 | dito + Tabellenzeilen | dito | Zeilenzahl identisch |
| W6 | dito | dito | `0 findings` |
| W7 | dito | dito + Legacy-Anker | `0 findings`, Gitea nur im Shim |
| W8 | dito | dito + Legacy-Anker | `0 findings` |
| W9 | dito | dito | `0 findings` |
| W10 | Heading-Inventar, Messzahl | dito | Inventar identisch, Zahl = Messwert |
| W11 | globale Gates 1–6, Baseline | dito | alle leer, `comm` leer |
| Integration | `mvn -B -ntp test` | `check-docs.sh` + Resolver `--links-only` + `comm -13` | Tests grün, `comm` leer |

## Nachtrag: Runde 1 der Review-Fixes (Phase 7)

Der Review der Auslieferung fand vier öffentlich falsche Aussagen und deutschen Text in
Fences. Diese Runde läuft **seriell in einer Session** (keine parallelen Schreiber); die
Wellen-Ownership gilt für die Erstimplementierung, nicht für diese Reparatur.

**Fixes (eigene Änderung oder durch diese Auslieferung falsch geworden):**

| # | Datei | Fix |
|---|---|---|
| F1 | `README.md:64` | „build and registry deployment" → „build and test (jar artifact)"; es gibt keinen Image-/Registry-Workflow mehr |
| F2 | `AGENTS.md:317` | „still reports older test counts" streichen (README und AGENTS nennen jetzt beide 1645), IBM-Metriken-Satz behalten |
| F3 | `AGENTS.md:319` | Registry-Variablen-Satz auf den `docs/DOCKER.md`-Entwurf einschränken oder streichen |
| F4 | `docs/SEARCH.md:1089` | falsche Aussage „no offset pagination" korrigieren; `offset`/`next_offset` existieren (siehe `:126`, `:211`) |
| F5 | `docs/OPERATIONS.md:382-385`, `docs/README.md:100` | Lese-Tool-Zahl: sechs (`kb_search`, `kb_get_document`, `kb_list_documents`, `kb_list_sources`, `kb_stats`, `kb_health`), acht mit `kb_ingest`/`kb_ingest_status` |
| F6 | `docs/ARCHITECTURE.md:14-35` | ASCII-Diagramm-Beschriftungen englisch, Kasten-Ausrichtung erhalten, Zahlen (`JDK 21`, `8080`) unverändert |
| F7 | `docs/DEVELOPMENT.md:309-313` | deutscher Blockquote steckt **im** ```bash-Fence: herausziehen und übersetzen, SIGSEGV-Fakt erhalten |
| F8 | `docs/DEVELOPMENT.md:299`, `docs/LATENCY.md:14` | `/tmp/opencode/...`-Pfade durch `data/eval/...` ersetzen oder streichen |
| F9 | Fences in `README`, `USAGE`, `SEARCH`, `PDF-QUALITY`, `DEVELOPMENT`, `DOCKER`, `SYNC`, `SOURCES`, `OPERATIONS` | deutsche `#`-Kommentare und Diagramm-Labels englisch; Befehle/Flags/Pfade/Zahlen unverändert (Regel 6) |
| F10 | `LICENSE:1` | führende Leerzeile entfernen; Datei beginnt mit `Apache License` |
| F11 | `docker-compose.yml:46-47` | Kommentar sagt `.env` werde geladen, die Datei definiert kein `env_file:` — Formulierung korrigieren |
| F12 | `docs/PDF-QUALITY.md:174,178,186` | „gate missed" → „target not met"; deutsche Anführungszeichen um englischen Text → einfache Anführungszeichen |
| F13 | `docs/plans/2026-12-01-github-publication.waves.md:9` | persönlicher Pfad → `~/.opencode/plan/…` |

**Nur belegen, nicht ändern (vorbestehend, nicht durch diese Auslieferung entstanden):**

| # | Befund | Vorgehen |
|---|---|---|
| D1 | IBM-Metrik-Paare widersprechen sich (`README.md:66` 0,858, `README.md:349` 0,862, `README.md:293`/`docs/PDF-QUALITY.md` 0,870 — plausibel drei Messrunden) | `git show 998cda9:<datei>` belegen, dass die Zahlen **unverändert** sind; dann als vorbestehende Messinkonsistenz berichten, nicht raten. `docs/SEARCH.md:716` (`0,967/0,651`) ist **kein** IBM-Paar, sondern der ungescopte Spring-30-Wert und gehört nicht in diesen Befund |
| D2 | dokumentierte `--kb.retention.*`-Flags existieren nicht im Code | als vorbestehend berichten; Korrektur braucht eine Produktentscheidung, nicht eine Übersetzung |
| D3 | `groupId` | entschieden: `io.github.dkruempe` + `io.github.dkruempe.kb` (umgesetzt) |

Nach den Fixes: Zahl-, Sprach- und Heading-Check für jede berührte Datei, `scripts/check-docs.sh`,
Anker-Resolver und der volle Testlauf erneut.

## Nicht im Scope

- History-Rewrite (Quellplan §6/R6).
- Übersetzung von `PLAN.md`, `docs/plans/**.md` (außer README), `docs/archive/**`,
  `docs/decisions/**.md` (außer README).
- Anker-Validierung in `scripts/check-docs.sh` (Quellplan §10, eigener Commit).
- `SECURITY.md`, `CONTRIBUTING.md`, `THIRD-PARTY.md`.
- Repo-Anlage, Push, GitHub-Settings (Phase F des Quellplans). Konkret für die Übergabe:

  ```bash
  git remote add github git@github.com:dkruempe/rag-mcp.git   # falls gh ihn nicht anlegt
  gh repo create dkruempe/rag-mcp --public --source=. --remote=github \
    --description "Local RAG knowledge base: Spring Batch ingestion, Derby, Lucene, MCP"
  git push github main
  git push github parser-tables version-gate
  ```

  `origin` bleibt die interne Gitea-URL. Branch `main`, Topics (`rag`, `mcp`, `lucene`,
  `spring-boot`, `derby`), Branch Protection (PR + grüner CI-Lauf), Secret Scanning +
  Push Protection, Dependabot, Actions-Permissions `read`.
- Tag/Release, Versionswechsel `0.1.0-SNAPSHOT`.
- Image-Build in CI (entfällt mit `.gitea/`; im Bericht als akzeptiert).
