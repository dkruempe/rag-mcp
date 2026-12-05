---
status: proposed
updated: 2026-12-05
supersedes: []
---

# Major-Upgrades: Vorgehen und erster Zug (Spring Boot 4)

Dependabot schlägt Major-Updates bewusst vor, und sie werden **nicht** ignoriert. Damit
sie den Update-Fluss nicht blockieren und trotzdem kontrolliert landen, braucht jeder
Major einen eigenen Branch, einen eigenen Plan und dieselbe Abnahme. Dieses Dokument
legt das Vorgehen fest und wendet es auf den ersten Fall an: Spring Boot 4.

## Ausgangslage

- PR #5 (`org.springframework.boot:spring-boot-starter-parent` 3.5.16 → 4.2.0) ist rot.
  Der Compiler meldet fehlende Batch-Typen: `JobExplorer` in
  `web/DashboardPageController`, `JobExecution` in `admin/AdminJobService` und
  `mcp/AdminIngestService`, `JobParameters`/`JobParametersBuilder` in
  `mcp/AdminIngestService`. Die Batch-Pakete haben sich mit Spring Batch 6 verschoben.
  Zusätzlich sind Boot-4-Property-Umbenennungen zu erwarten (die Release Notes von 4.2.0
  nennen einen Properties-Migrator, der einige in 4.0 umbenannte Properties nicht
  migriert).
- PR #1 (`maven:3.9-eclipse-temurin-21` → `3.10.0-eclipse-temurin-27`) ist grün, ändert
  aber das Build-JDK von 21 auf 27 — ein Toolchain-Sprung, kein Routineaustausch.
- Mit fünf offenen PRs ist `open-pull-requests-limit: 5` erreicht; weitere Updates stauen
  sich, solange ein Major offen bleibt.
- Spring Batch Schema-DDL kommt aus dem Klassenpfad
  (`org/springframework/batch/core/schema-{derby,h2}.sql`, siehe
  `DatabaseBootstrap`). Ein Major-Wechsel betrifft damit auch bestehende Datenbanken,
  nicht nur neuen Code.

## Entscheidung

1. **Keine Major-Ignores.** Majors bleiben sichtbar und werden bewusst abgearbeitet.
2. **Ein Major = ein Branch + ein Planabschnitt.** Nie automatisch gemergt, nie in einem
   gruppierten Minor-Patch-PR versteckt.
3. **Minor/Patch bleiben gruppiert** und werden weiterhin zügig gemergt; Majors bekommen
   mehr Queue-Platz statt eines Ignore.
4. **Dieselbe Abnahme für jeden Major** (§Abnahme). Kein Major ohne grünes Eval-Gate.

## W0 — Leitplanken (sofort)

- `open-pull-requests-limit` für Maven auf 10 erhöhen, damit Minor-Updates hinter einem
  offenen Major nicht warten.
- Majors bleiben Einzel-PRs (die Gruppen decken nur `minor`/`patch` ab) — das ist gewollt
  und bleibt so.
- Faustregel für die Warteschlange: minor/patch mergen, sobald CI grün ist; ein offener
  Major-PR blockiert die anderen nicht mehr.

## W1 — Toolchain (PR #1, PR #4)

- **PR #4** (`git-commit-id-maven-plugin` 9 → 10) unabhängig prüfen und mergen; CI ist
  grün, das Plugin erzeugt nur `git.properties`.
- **PR #1** nicht als Routinemerge behandeln: Build-JDK und Laufzeit-JDK auseinander-
  zuziehen ist eine Entscheidung. Vorgabe bleibt **JDK 21 als Ziel**; ein höheres
  Build-JDK nur, wenn Boot 4 es erzwingt. Dann in einem eigenen Schritt mit
  Docker-Build, `--release 21`-Prüfung und einem Eintrag in `docs/DEVELOPMENT.md`.
- Maven-Version nur mit Begründung heben; Patch/Minor bevorzugt.

## W2 — Spring Boot 4 / Spring Batch 6 (der Kern)

Branch `feat/spring-boot-4` von `main`. Wellen, jede mit eigenem Commit und
kompilierbarem Zwischenstand:

### W2.1 Bump und Fehlerinventar

- Parent auf die aktuelle 4.x-Version, `pom.xml`-Eigenschaften prüfen (`lucene.version`,
  `derby.version`, `mcp.version`, `pdfbox.version`).
- `mvn -B -ntp -DskipTests compile` laufen lassen und die **vollständige** Fehlerliste
  als Inventar in diesen Plan übernehmen. Erwartet: Batch-Pakete, ggf. Security-DSL,
  Actuator-Info, Test-Annotationen.

**Ergebnis 2026-12-04 (Branch `feat/spring-boot-4`, Parent 4.2.0):** 200 Compile-Fehler,
verteilt auf vier Ursachen — alle aufgelöst.

| Ursache | Umfang | Auflösung |
|---|---|---|
| Spring Batch 6 Paketumzug | 21 Importe, 29 Dateien | Mapping `core.job.*`, `core.job.parameters.*`, `core.listener.*`, `core.step.*`, `core.repository.explore.JobExplorer`, `infrastructure.item.*`, `infrastructure.repeat.*` |
| `JobExecution`-API | 11 Teststellen + 2 Produktivstellen | Konstruktor `(long, JobInstance, JobParameters)`, `getId()` primitiv, `JobParameters.getString(name, default)` statt `getParameters()` |
| Jackson 3 | 32 Dateien | `tools.jackson.databind.*`, `tools.jackson.dataformat.yaml.*`, `JsonMapper.builder()`/`YAMLMapper.builder()`, `JacksonException` statt `IOException` beim Parsen |
| Boot-4-Testmodule, Security, Properties | 5 Testklassen, 2 Stellen | `spring-boot-starter-webmvc-test` + `org.springframework.boot.webmvc.test.autoconfigure.*`, explizite Session-Rotation, `spring.batch.jdbc.initialize-schema` entfernt |

Offen bis zur Abnahme: Eval-Gate gegen die Baseline, Bestands-Schema-Migration und der
Release (Version/Tag).

### W2.2 Spring Batch 6

Betroffene Dateien (Ist-Stand: 15 produktive Dateien, 13 Testklassen):

- `ingest/batch/{IngestJobConfiguration,DiscoverTasklet,DocumentIngestProcessor,DocumentIngestWriter,PendingDocumentReader,IngestDigestListener,IngestSkipListener}`
- `admin/AdminJobService`, `mcp/AdminIngestConfiguration`, `mcp/AdminIngestService`
- `config/ModeRunner`, `config/DatabaseBootstrap`
- `ops/{IngestMetricsListener,IngestProgressListener}`, `web/DashboardPageController`

Zu klären, jeweils am Compiler und an der Batch-6-Migrationsdoku:

- neue Pakete für `JobExecution`, `JobParameters`, `JobParametersBuilder`,
  `JobExplorer`, `JobLauncher`, `JobRepository`
- Job-/Step-Builder-DSL und `Tasklet`-Signatur
- Listener-Schnittstellen (`JobExecutionListener`, `StepExecutionListener`,
  `SkipListener`)
- Reader/Writer-Verträge in `PendingDocumentReader`/`DocumentIngestWriter`

### W2.3 Schema und bestehende Datenbanken

- `DatabaseBootstrap.createBatchSchema` liest die DDL aus dem Batch-Jar. Für **neue**
  Homes genügt der neue Klassenpfad; **bestehende** Derby-/H2-Homes brauchen einen
  Migrations- oder Neuaufbauweg (Spring Batch bringt Upgrade-Skripte mit; Auswahl und
  Reihenfolge sind zu prüfen).
- Abnahme: `DatabaseBootstrapTest`, `H2BootstrapTest`, `KbIntegrationTest`,
  `IngestFailureIntegrationTest` grün; ein Bestands-Home wird einmal real migriert
  (Backup vorher, `docs/OPERATIONS.md` ergänzen).

### W2.4 Security und Properties

- Spring Security folgt dem Parent (7.x). `AdminSecurityConfiguration` prüfen:
  `SecurityFilterChain`, `authorizeHttpRequests`, CSRF-Ausnahme für `/mcp`,
  Matcher-API. Die bestehenden Security-Tests sind die Abnahme
  (`AdminSecurityIntegrationTest`, `AdminDisabledSecurityTest`).
- Boot-4-Property-Umbenennungen: `application.yml` gegen die Migrationshinweise prüfen
  (`spring.batch.*`, `management.*`, `server.*`). Den Properties-Migrator höchstens
  temporär einsetzen und danach entfernen.

### W2.5 Tests und Test-API

- `spring-boot-starter-test`/`spring-batch-test` folgen dem Parent; Ersatz für
  entfallene Test-Annotationen (z. B. gemockte Beans) einarbeiten.
- Testzahl in `README.md` und `AGENTS.md` nachziehen — der Gate
  (`scripts/check-test-count.sh`) erzwingt das.

### W2.6 Doku und Release

- `AGENTS.md` (Versionen, Batch-Hinweise), `README.md` (Status, Versionen),
  `docs/DEVELOPMENT.md` (Build/Batch), `CHANGELOG.md`.
- Version als Minor-Release bumpen (z. B. 0.2.0), Tag `vX.Y.Z`; der Release-Workflow
  prüft Tag gegen `pom.xml`.

## W3 — Weitere Majors (nach Bedarf, je eigener Abschnitt)

Gleiche Mechanik, eigener Branch, eigene Risiken:

| Bibliothek | Zusätzliches Risiko | Zusatzabnahme |
|---|---|---|
| Apache Lucene | Indexformat | `--kb.mode=rebuild-index`, Eval-Gate, `CorpusCatalogChunkingAuditTest` (opt-in) |
| ONNX Runtime / DJL | native Bibliothek, SIGSEGV-Historie | nightly ONNX, `threads=2`/`batch-size=8`, `doctor` danach |
| PDFBox | Parser-/Layout-Verhalten | `PdfLayoutExtractorTest`, `PdfIbmExtractionRegressionTest`, Full-Rescan |
| Derby/H2 | Schema, JDBC-Verhalten | Backup/Restore-Drill, `H2BootstrapTest` |
| JGit, MCP-SDK | Connector-/Tool-Verträge | `GitRepositoryConnectorTest`, MCP-Contract-Tests |

## Abnahme (für jeden Major identisch)

1. `mvn -B -ntp clean verify` grün; Testzahl in `README.md` und `AGENTS.md` aktuell.
2. `scripts/check-docs.sh`, `scripts/check-anchors.sh`, `scripts/check-eval-fixtures.sh`
   grün.
3. `KB_RELEASE_EVAL=1 scripts/release-check.sh` gegen die Baseline ohne Regress
   (Recall/MRR je Set).
4. CI `image`-Job grün (Compose, Build, Container-Smoke).
5. Nightly-ONNX grün, wenn der Modellpfad betroffen ist.
6. `CHANGELOG.md`-Eintrag und Doku-Update im selben Branch.
7. Erst dann Tag und Release.

## Risiken

- **Batch-Metadatenschema**: falsche Reihenfolge bei der Migration kann eine bestehende
  Installation unbrauchbar machen. Vor jedem Bestands-Umbau Backup
  (`scripts/kb-backup.sh`) und ein Trockenlauf auf einer Kopie.
- **Property-Renames** wirken still: ein nicht migriertes Property fällt nicht auf, es
  greift nur der Default. Der Migrator ist deshalb nur ein Zwischenschritt.
- **Queue-Effekt**: solange ein Major offen ist, sammeln sich Minor-Updates. Deshalb W0.
- **Eval-Baseline**: ein Major kann Embedding-/Index-Verhalten indirekt verändern; das
  Gate entscheidet, nicht das Gefühl.

## Abschluss Boot 4 (2026-12-05)

Boot 4.2 ist auf `main` und als `v0.1.0` veröffentlicht. Der Ranking-Vergleich
vor/nach der Migration lief auf demselben Index (Pre-Jar `d683992` gegen den
aktuellen Jar, fünf Sets, hybrid, top-k 10): Recall und MRR sind in allen Sets
**unverändert** (Delta 0.000), `eval-gate.sh` grün. Der alte, fingerprint-lose
Baseline-Satz liegt als `data/eval/baseline-pre-boot4`; die aktuelle Messung ist
die neue Baseline. Offen bleibt nur die Batch-6-Migration bestehender
Produktions-Homes (W2.3), die kein Release-Blocker für diese Instanz war.

## Wiederholung: 4 → 5 → 6

Die nächsten Spring-Boot-Majors kommen als Dependabot-PR und brauchen keinen neuen Plan,
nur eine neue Runde in diesem Dokument:

1. Branch `feat/spring-boot-<major>` von `main`, Parent bumpen.
2. `mvn -B -ntp -DskipTests compile` und `test-compile` als vollständiges Fehlerinventar
   (§W2.1) — nicht raten, welche Pakete umziehen.
3. Dieselben Wellen abarbeiten: Batch, Security, Properties, Testmodule, Doku, Release.
4. Abnahme unverändert (§Abnahme): Tests, Doku-Gates, Eval-Baseline, Image-Smoke, Release.
5. Der Dependabot-PR bleibt offen, bis der Branch grün ist; danach wird er durch den
   gemergten Branch ersetzt und geschlossen.

Erwartbare zusätzliche Brüche je Major (prüfen, nicht annehmen): Spring Batch folgt dem
Boot-Major (7 nach 6), ebenso Spring Security (8 nach 7) und die Test-Starter; Jackson
bleibt voraussichtlich auf 3.x; Actuator- und Property-Umbenennungen wiederholen sich.

Was beim Boot-4-Zug Zeit gespart hat, steht in §W2.1 (Paket-Mapping, Jackson-3-Fallen,
`spring-boot-starter-webmvc-test`, Security-Verhalten) — beim nächsten Major zuerst dort
nachsehen.

## Nicht im Scope

- Automatisches Mergen von Majors.
- Ein Boot-4-Umstieg, der eine Java-Baseline über 21 verlangt — das wäre ein eigener
  JDK-Plan.
- Feature-Arbeit während der Migration; der Branch bleibt eine reine Umstellung.

## Exit-Kriterium

Spring Boot 4.x läuft auf `main`: CI vollständig grün, Eval-Gate ohne Regress,
Docker-Smoke grün, Release veröffentlicht, `CHANGELOG.md` und Referenzdoku aktualisiert.
Die Checkliste in §Abnahme gilt danach unverändert für den nächsten Major.
