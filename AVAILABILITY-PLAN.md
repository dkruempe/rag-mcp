# Verfügbarkeit des Repos — Arbeitsplan

> Arbeitsdokument für die Abarbeitung der Analyse vom 2026-12-02.
> **Nicht eingecheckt.** Wird gelöscht, sobald die Punkte erledigt oder verworfen sind.

Stand: 2026-12-04

## Ausgangsbefund (belegt)

| Befund | Nachweis |
|---|---|
| CI ist grün | Run `46947871402` (`CI`, `main`, `push`): **success**, 2m24s. Der erste Blick am 2026-12-02 zeigte 0 Runs, weil der Lauf ~14 min in der Queue stand — Actions war nie deaktiviert. |
| Tests grün, auch ohne `data/` | Clean-Checkout: `Tests run: 1645, Failures: 0, Errors: 0, Skipped: 24`, `BUILD SUCCESS`, 1:42 min |
| Doku konsistent | `scripts/check-docs.sh` → `docs check OK (63 Dateien)` |
| GitHub-Metadaten leer | `description: null`, `topics: []`, 0 Tags, 0 Releases |
| Anker ungeprüft | 47 `*.md#anchor`-Links, kein Prüfer im Repo; ein toter Anker vorhanden (`PLAN.md -> AGENTS.md#dokumentation`) |
| Evaluation doppelt | `src/main/resources/eval` = `src/test/resources/eval` (18 `*.yaml`) |
| Keine Secrets in der Historie | `gitleaks 8.30.1` über `main`, `deploy`, `parser-tables`, `version-gate`: **no leaks found** |

## Umgesetzt

### P0 — CI lauffähig und schnell

| # | Punkt | Datei | Status |
|---|---|---|---|
| P0-1 | Actions aktiviert und grün (keine Aktion nötig) | Repo-Setting | ✔ `enabled=true`, `allowed_actions=all`, Run grün |
| P0-2 | `mvn test` + `package -DskipTests` → ein `mvn -B -ntp verify` | `.github/workflows/ci.yml` | ✔ |
| P0-3 | `timeout-minutes`, Surefire-Upload bei Fehler, Jar + SHA-256 als Artefakt | `.github/workflows/ci.yml` | ✔ |
| P0-4 | Testzahl-Gate README/AGENTS vs. Surefire | `scripts/check-test-count.sh` | ✔ exit 0 bei 1646 |

### P1 — Prüfungen, Release, Standarddateien

| # | Punkt | Datei | Status |
|---|---|---|---|
| P1-1 | Anker-Check | `scripts/check-anchors.sh` | ✔ 0 Befunde, 13 Dateien / 383 Anker |
| P1-2 | Eval-Fixture-Guard | `scripts/check-eval-fixtures.sh` | ✔ 18 Sets identisch |
| P1-3 | Schneller Doku-Job parallel | `.github/workflows/ci.yml` (`docs`) | ✔ |
| P1-4 | `docker build` + Compose-Check + Container-Smoke | `.github/workflows/ci.yml` (`image`) | ✔ (läuft erst nach dem Push) |
| P1-5 | ShellCheck + Actionlint | `.github/workflows/ci.yml` (`scripts`) | ✔ lokal geprüft (shellcheck 0.12.0, actionlint 1.7.12) |
| P1-6 | Release bei Tag `v*` | `.github/workflows/release.yml` | ✔ actionlint-clean; Tag-Gate gegen `pom.xml` |
| P1-7 | Dependabot maven/actions/docker | `.github/dependabot.yml` | ✔ |
| P1-8 | Dependency Review bei PRs | `.github/workflows/ci.yml` (`dependency-review`) | ✔ |
| P1-9 | Community-Dateien | `CONTRIBUTING.md`, `SECURITY.md`, `CODE_OF_CONDUCT.md`, `CHANGELOG.md`, `.github/ISSUE_TEMPLATE/{bug_report,feature_request,config}.yml`, `.github/pull_request_template.md`, `.github/CODEOWNERS` | ✔ |
| P1-10 | Repo-Hygiene | `.gitattributes`, `.editorconfig`, `.env.example`, `.gitignore` | ✔ |
| P1-11 | Badges + Contributing/Security im README | `README.md` | ✔ |
| P1-12 | Registry-Abschnitt ehrlich | `docs/DOCKER.md`, `docs/DEVELOPMENT.md` | ✔ |
| P1-13 | GitHub-Metadaten + Ruleset | Repo-Setting | ✔ Beschreibung, 14 Topics, Wiki/Projects aus, Squash-only, Auto-Merge, Head-Branch löschen, Ruleset `docs`+`build` |

### P2 — Härtung

| # | Punkt | Datei | Status |
|---|---|---|---|
| P2-1 | Nightly-ONNX mit Modell-Cache | `.github/workflows/nightly.yml`, `scripts/download-test-models.sh` | ✔ |
| P2-2 | Version aus einer Quelle | `config/BuildInfo.java`, `mcp/*`, `eval/EvalRunner.java`, `ops/SnapshotService.java` | ✔ kein `"0.1.0"` mehr im Code |
| P2-3 | `.gitea`-Politik dokumentiert | `AGENTS.md`, `CONTRIBUTING.md` | ✔ |
| P2-4 | Historie-Secret-Scan | lokal, gitleaks | ✔ keine Treffer (4 Branches) |
| P2-5 | Security-Settings | Repo-Setting | ✔ Secret Scanning + Push Protection, Dependabot-Alerts, Security-Updates, Private Vulnerability Reporting, CodeQL default setup |

## Nicht umgesetzt (bewusst)

- **Screenshots** für README: brauchen eine laufende Instanz mit Korpus und einen Browser.
- **Echte IBM-PDFs in CI**: Lizenz verbietet das Einchecken; bleibt lokal/opt-in.
- **H2-Restore-Drill**: Betriebsaufgabe.
- **Maven Wrapper**: laut `AGENTS.md` bewusst nicht vorhanden.
- **Erster Lauf der neuen Workflows**: erst nach dem Push; lokal nur syntaxgeprüft
  (`actionlint`) und inhaltlich über die Skripte.

## Reihenfolge der Abarbeitung

1. Skripte (`check-anchors`, `check-eval-fixtures`, `check-test-count`,
   `download-test-models`) und CI-Workflow.
2. Release- und Nightly-Workflow, Dependabot, Community-Dateien, Repo-Hygiene.
3. Doku-Korrekturen (`DOCKER.md`, `DEVELOPMENT.md`, `docs/README.md`, `AGENTS.md`,
   `README.md`), Version-Single-Source, toter PLAN-Anker.
4. Repo-Settings per `gh`, Secret-Scan.
5. Abschlussprüfung: `check-docs`, `check-anchors`, `check-eval-fixtures`,
   `check-test-count`, `mvn -B -ntp verify`.

## Abschlussprüfung

| Prüfung | Ergebnis |
|---|---|
| `mvn -B -ntp clean verify` | BUILD SUCCESS, `Tests run: 1646, Failures: 0, Errors: 0, Skipped: 11` |
| Clean-Checkout-Simulation (ohne `data/`, ohne `.git`) | BUILD SUCCESS, `Tests run: 1646, Failures: 0, Errors: 0, Skipped: 24` |
| `scripts/check-test-count.sh` | `test count OK (1646 tests; README.md and AGENTS.md agree)` |
| `scripts/check-docs.sh` | `docs check OK (69 markdown files)` |
| `scripts/check-anchors.sh` | `anchor check OK (13 linked files, 383 anchors)`; manipulierter Link → exit 1 |
| `scripts/check-eval-fixtures.sh` | `eval fixtures OK (18 yaml sets identical in both copies)` |
| actionlint 1.7.12 | exit 0 für alle drei Workflows |
| shellcheck 0.12.0 (`--severity=error`) | exit 0 für alle Bash-Skripte |
| `docker compose config` | exit 0 (mit `KB_ADMIN_PASSWORD`) |
| gitleaks 8.30.1 | keine Treffer in `main`, `deploy`, `parser-tables`, `version-gate` |
| `gh api` Read-back | Beschreibung/Topics/Ruleset/Security-Flags gesetzt; CodeQL-Run `47397833485` success |

## Unterwegs beobachtet

- **CI war nie deaktiviert.** Der erste Blick am 2026-12-02 (0 Runs) fiel in das
  ~14-Minuten-Fenster, in dem der Lauf noch in der Queue stand. Run `46947871402` ist
  danach grün durchgelaufen.
- **Latente Bean-Kollision gefunden:** `spring-boot:build-info` erzeugt
  `META-INF/build-info.properties`; Spring Boot registriert dann einen Bean
  `buildInfoContributor`, der mit dem gleichnamigen `@Component` des Projekts kollidiert
  und den ApplicationContext nicht starten lässt (`BeanDefinitionOverrideException`).
  Aufgefallen über die Admin-Security-Tests nach dem ersten `verify`. Das Goal ist wieder
  entfernt; der Bean-Name ist jetzt explizit `kbBuildInfoContributor`, damit dieselbe
  Falle nicht wieder zuschnappt.
- **Stale Build-Ausgabe** in `target/classes` kann einen vermeintlichen Testfehler
  erzeugen; die Abschlussprüfung läuft deshalb mit `mvn clean verify`.

## Risiken / Hinweise

- Das Ruleset verlangt `docs` und `build`; beide Checks existieren erst, wenn der neue
  Workflow auf `main` liegt. Bis dahin blockiert es Pull Requests, nicht direkte Pushes
  (`enforce_admins=false`).
- Der Testzahl-Gate bricht CI, wenn Tests hinzukommen, ohne README/AGENTS anzupassen —
  gewollt.
- Der `image`-Job kostet ~5–8 min; deshalb eigener Job mit `gha`-Cache.
- `derby.log` und `hs_err_pid3512177.log` liegen weiter im Arbeitsverzeichnis (ignoriert);
  `scripts/clean-dev-artifacts.sh` entfernt sie, wurde aber nicht ohne Rückfrage
  ausgeführt.
