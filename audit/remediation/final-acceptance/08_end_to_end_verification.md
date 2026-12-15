# 08 — End-to-End-Verifikation

**Umgebung:** Branch `feat/gui-ux-overhaul`, HEAD `2b92c9c`, uncommitted Arbeitsbaum.
Produktivdaten `./data` unangetastet. Audit-Korpus: `/home/dominik/kb-audit-home`,
Fingerprint `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`.
Isolierte Retention-Home: `/tmp/opencode/final-audit/retention-home`.

## 1. Build und Tests

| Befehl | Ergebnis |
|---|---|
| `mvn -B -ntp verify` | **BUILD SUCCESS**, **2.037 Tests**, 0 Failures, 13 skipped, PMD 7.17 Gate grün |
| `quality-check.py standard` | **quality-check: OK** (Maven/Frontend/ShellCheck/Docs/Test-Count; 1 SKIP: SQLFluff nicht installiert; Compose-Warnung nur Advisory wegen fehlender `KB_ADMIN_PASSWORD`-Interpolation) |
| `mvn -B -ntp -Pfrontend -DskipTests package` | **BUILD SUCCESS**, React-Bundle in `target/kb.jar` |
| `scripts/check-test-count.sh` | OK, 2.037 Tests; README/AGENTS stimmen |
| `scripts/check-docs.sh` | OK, 171 Markdown-Dateien |
| `scripts/check-anchors.sh` | OK, 430 Anchors in 15 verlinkten Dateien |
| `scripts/check-eval-fixtures.sh` | OK, 39 YAML-Sets identisch in `main`/`test` |
| `scripts/check-holdout.sh` | OK, `questions-holdout.yaml` |
| `mvn -B -ntp -Dtest=…` (gezielt) | ProductEvidence/Lucene/Retention/Backup/JobHistory/Answer/PDF/Dashboard-Tests grün; Details in `01_architecture_audit.md` |

Der erste `mvn verify`-Ausgangsstand war 2.020 Tests / 13 skipped. Die Differenz sind
die neuen Audit-/Regressionstests dieser Runde (u. a. Analyzer-Normalisierung,
Retention-Breakdown, PDF-Fallback, 50-Fragen-Harness).

## 2. MCP-Contract

`scripts/mcp-contract.sh` gegen das frisch gebaute Jar:

```text
mcp-contract: mcp-tools.json matches the default surface
mcp-contract: OK (~/rag-mcp/target/mcp-tools.json)
```

- Default-Oberfläche: **6 Tools** (`kb_search`, `kb_get_document`, `kb_list_documents`,
  `kb_list_sources`, `kb_stats`, `kb_health`).
- `kb_answer` ist nicht vorhanden (`kb.answer.provider=none`).
- Read-only-/destructive-/idempotent-/openWorld-Annotationshints stimmen mit
  `mcp-tools.json` überein.
- Der Latency-Probe musste an den **stateless** HTTP-Transport angepasst werden: Ein
  fehlender `Mcp-Session-Id` ist jetzt korrekt, statt als Fehler zu gelten. Danach:
  `scripts/mcp-latency-probe.sh …` → `EXIT:0`.

## 3. Retrieval- und Answerability-Evaluation

Alle Läufe auf dem identischen Audit-Fingerprint:

| Set | Recall@10 | MRR@10 | p95 |
|---|---:|---:|---:|
| IBM 162 unscoped | 0,790 | 0,632 | 164 ms |
| IBM 162 scoped | 0,969 | 0,852 | 255 ms |
| Mixed 20 | 0,950 | 0,850 | 212 ms |
| Spring Boot 33 | 0,879 | 0,697 | 251 ms |
| Spring Batch 23 | 0,957 | 0,922 | 193 ms |
| IBM chunking 29 | 0,862 | 0,776 | 342 ms |
| Deutsch 35 | 0,657 | 0,493 | 300 ms |
| Cross-product 8 | 0,750 | 0,363 | 372 ms |
| **Holdout 240** | **0,758** | **0,603** | 134 ms |

Holdout: 240/240 gültig, Eval-Datei-SHA `a7b26905…27e57a`, keine Änderung gegenüber
der Referenz. Die IBM-Fehleranalyse (34 Misses / 37 Rangverluste) ist in
`02_retrieval_error_analysis.md` und `retrieval_error_analysis.csv` vollständig.

Answerability (`strict`, 303 Negativ-Probes + 162 IBM-Goldfragen):

| Kennzahl | Wert | 95-%-CI |
|---|---:|---:|
| FPR | 1,65 % (5/303) | 0,71–3,80 % |
| TPR | 93,63 % (147/157) | 88,67–96,50 % |
| Support@1 / @5 | 0,9259 / 0,9363 | – |

Der ältere Referenzwert (FPR 2,31 %, TPR 93,63 %) bleibt dokumentiert; beide Läufe
nutzen denselben Korpus und dieselben 303 Probes.

## 4. Frontend

| Befehl | Ergebnis |
|---|---|
| `npm run typecheck` | 0 |
| `npm run lint` | 0 |
| `npm test` (Vitest) | 6 Dateien, **10 Tests**, grün |
| `npm run build` | Vite-Build erfolgreich; Bundle wird in das Jar kopiert |
| `npm run test:e2e` (Playwright, packaged jar) | **43/43 passed** in 1,5 min |

Die Playwright-Suite lief gegen `scripts/e2e-server.sh` mit temporärer `KB_HOME` auf
Port 18080; `./data` wurde nicht berührt. Abgedeckt sind u. a. Login/Logout,
Admin-Jobs, Quellen-Ingest, Suche/Reader/PDF, Eval- und Optimizer-Flows, responsive
Masken (320–1280 px) und die Accessibility-/Semantik-Checks. Keine Fehler.

## 5. Operations-Karte mit echten Backend-Daten

Für die Live-Prüfung wurde `serve` auf der Audit-Home gestartet
(`KB_HOME=/home/dominik/kb-audit-home`, `KB_BACKUP_ROOT=/home/dominik/kb-backups`,
Port 18181), danach sauber per SIGTERM beendet. `/live` und `/ready` antworteten,
`status=READY`.

`GET /api/dashboard` lieferte real:

| Feld | API-Wert |
|---|---|
| `health` | `live=true`, `ready=true`, `status=READY` |
| `backup` | `available=true`, `newest=kb-2026-12-13T212111Z`, `ageDays=0`, `bundles=1` |
| `retention` | `dryRun=true`, `queryLogRows=134.957`, `queryLogCandidates=0`, `queryLogNotDue=134.957`, `rawFiles=0`, `rawReferencedPaths=6.095`, `rawReferencedMissing=6.095`, `blocked=false` |
| `failedJobs` | echte historische Admin-/Batch-Fehler (u. a. Optimizer-Policy-Gate, fehlgeschlagene Ingests) |
| `runningJobs` | `[]` |

Die React-Operations-Karte zeigte im echten Browser exakt:

```text
READINESS  Ready
LATEST BACKUP  0 days old · 1 verified bundle · kb-2026-12-13T212111Z
RETENTION  Dry run · 0 of 134.957 log rows and 0 of 0 raw files would expire.
ACTIVE JOBS  0 · 5 recent failures
```

Zusätzlich wurde `/admin/jobs` nach Login geprüft: die Seite enthält die Überschrift
„Unified job history“, **nicht** mehr den alten „not implemented“-Hinweis; die Tabelle
kommt aus `/api/admin/jobs/history`. Keine Konsolenfehler.

Mobile Prüfung: Dashboard bei 375 px → `scrollWidth=375`, `clientWidth=375` (kein
horizontaler Überlauf). Screenshots: `dashboard-desktop.png`, `dashboard-mobile.png`,
`admin-jobs-unified.png` im temporären Audit-Verzeichnis.

## 6. Performance

MCP-Latency-Probe gegen den laufenden Audit-Serve (warm-ish, 54 unterschiedliche
Fragen, 10 Warmup + 60 gemessene `kb_search`-Calls, hybrid, top 8):

```text
initialize=3.3ms tools_list=13.9ms
n=60 p50=93.3ms p95=206.9ms
ttfb_p50=92.8ms ttfb_p95=206.9ms
```

Das sind **Client-seitige HTTP/MCP-Gesamtzeiten** auf der Audit-Home; sie sind nicht
mit dem Eval-`p95` (Suchkern) oder mit anderen Korpora zu vergleichen. Der Serve wurde
mit Graceful Shutdown in unter einer Sekunde beendet; `Derby`/`Hikari` sauber
geschlossen, Lock freigegeben.

## 7. Migrations- und PDF-Prüfungen

- Schema v11: `DatabaseBootstrapTest.migratesV10ToV11…` grün.
- Audit-Home: `schema_version=11`; 32 PDF-Dokumente, `page_count` bei allen NULL,
  `document_outline` 0 Zeilen → Altbestand ohne Rescan (siehe `06`).
- Neue/fehlerhafte/leere PDF-Outlines: Processor-/Writer-/Repository-/API-Tests grün;
  persistierte Outline wird bevorzugt, Altbestand fällt auf Live-Parse zurück.

## 8. Nicht ausgeführt

- Kein produktiver `--kb.full-rescan=true`, keine Retention-Löschung auf `./data`,
  kein Restore, keine Migration.
- Kein Ollama-/Answer-Synthesis-Lauf (keine Runtime); `answer-eval` ohne Provider
  endet korrekt mit Exit 2 und schreibt kein Paket.
- Kein Docker-Betrieb, keine Systemberechtigungen geändert.
- Kein vollständiger Cold-Cache-Lasttest über alle Produkte; die Performance-Zahl oben
  ist eine begrenzte, dokumentierte Stichprobe.

## 9. Ergebnis

Der technische End-to-End-Stand ist grün: Maven/PMD, 2.037 Tests, MCP-Contract,
Dokumentations-/Fixture-/Holdout-Gates, React-Typecheck/Lint/Vitest/Build, 43/43
Playwright-Tests, echte Dashboard-Daten und eine begrenzte Performance-Messung.
Offen bleiben ausschließlich die in `06`, `07` und `10` benannten produktiven
Freigaben bzw. Qualitätsmessungen.
