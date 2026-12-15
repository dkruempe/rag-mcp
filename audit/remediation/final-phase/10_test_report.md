# 10 — Test- und Verifikationsbericht

Alle Zahlen stammen aus Läufen dieser Sitzung; Logs unter `/tmp/opencode/`.

## Build und Suite

| Befehl | Ergebnis |
|---|---|
| `mvn -B -ntp test` (vor Änderung) | 1943 Tests, 0 Failures, 13 skipped |
| `mvn -B -ntp verify` (final) | **2020 Tests, 0 Failures, 13 skipped**, PMD 7.17 Gate grün, BUILD SUCCESS |
| `mvn -B -ntp -DskipTests package` | BUILD SUCCESS, `target/kb.jar` |
| `mvn -B -ntp -Pfrontend -DskipTests package` | BUILD SUCCESS (React-Bundle im Jar) |
| `scripts/mcp-contract.sh` | **OK**, 6 Tools + Annotation-Hints, `mcp-tools.json` unverändert |
| `scripts/check-docs.sh` | OK (146 Markdown-Dateien) |
| `scripts/check-anchors.sh` | OK (428 Anchors) |
| `scripts/check-test-count.sh` | OK (2020; README/AGENTS stimmen) |
| `scripts/check-eval-fixtures.sh` | OK |
| `scripts/check-holdout.sh` | OK (`questions-holdout.yaml`, SHA-256) |

## Frontend

| Befehl | Ergebnis |
|---|---|
| `npm run typecheck` | 0 |
| `npm run lint` | 0 |
| `npm test` (Vitest) | 6 Dateien, 10 Tests, alle grün |
| `npm run build` | 0 |
| `npx playwright test tests/e2e/smoke.spec.ts` | **3/3 pass** (Dashboard inkl. Operations-Karte, React-Routen, Admin-Login), keine Konsolenfehler |

Ein erster E2E-Lauf schlug fehl, weil `getByRole("heading", {name:"Operations"})` auch
„Quality and operations“ traf (strict-mode violation); der Locator ist jetzt
`exact: true`, der zweite Lauf ist grün.

## Neue/geänderte Tests

- `ProductEvidenceTest` (10): klare/schwache/mehrdeutige/konfliktäre Evidenz,
  Korpusgrößen-Unabhängigkeit, Db2-Merge, Normalisierung.
- `LuceneSearchIndexTest.productTermStats…`: exakte Partition der globalen DF, Cache-
  Invalidierung nach neuer Generation.
- `MultiQueryPlannerTest` (7), `MultiQueryFusionTest` (5), `SearchServiceTest` (+2:
  Provenienz/Default aus).
- `EvidenceClustersTest` (7), `FollowUpsTest` (5), `MultiProductEvidenceTest` (5),
  `DocumentServiceTest` (+2 Sektionskontext).
- `DuplicateReportTest` (+2 Review-Plan/Content-Gruppen), `JdbcDocumentRepositoryTest`
  (+2 PageInfo/Content-Duplikate/Raw-Referenzen).
- `RetentionServiceTest` (7): Plan, Apply/Idempotenz, Fraktions-Guard, aktiver/stale Job,
  Backup-Guard, Manifest-Alter.
- `JobHistoryServiceTest` (5), `DashboardPageControllerTest` (+1 JSON-Felder).
- `AnswerServiceTest` (4), `OllamaAnswerProviderTest` (3).
- `DatabaseBootstrapTest.migratesV10ToV11…`, `DocumentIngestProcessorTest` (+2 PDF),
  `DocumentIngestWriterTest` (+1), `DocumentApiControllerTest` (3 neu).

## Messläufe (audit-home, unveränderter Fingerprint)

| Messung | Wert | Log |
|---|---|---|
| IBM 162 unscoped, Default (PE an) | 0,784 / 0,626, p95 137 ms | `/tmp/opencode/default-questions-ibm.log` |
| Mixed 20 unscoped, Default | 0,950 / 0,850, p95 223 ms | `/tmp/opencode/default-questions-unscoped.log` |
| Holdout aus / ein | 0,700/0,524 → **0,758/0,603** | `/tmp/opencode/holdout-pe-*.log` |
| Multi-Query-Matrix | IBM 0,735/0,550; Spring 0,818/0,624; … | `/tmp/opencode/a2-matrix-summary.txt` |
| Duplikat-Simulation | 97.313→97.306 Chunks, 0,741/0,559 unverändert | `/tmp/opencode/dedupe-sim.log` |
| Retention Dry-Run | 132.964 Log-Zeilen, 0 Kandidaten, 6.095 Pfade geschützt, Apply blockiert (kein Backup) | `/tmp/opencode/retention-audit-home.log` |

## Nicht ausgeführt

- Kein produktiver `--kb.full-rescan=true` (PDF-Seiten/Outline und Produkt-Evidenz-
  Statistik brauchen ihn für den Altbestand; `./data` unangetastet).
- Kein Retention-Apply gegen produktive Daten.
- Kein echter Ollama-Lauf (keine Runtime; Docker-Socket ohne Berechtigung) → keine
  Citation-Precision-/Unsupported-Zahlen.
- Kein vollständiger Playwright-Suite-Lauf, nur die Smoke-Spezifikation.
- Kein erneuter Docker-Stop-Test.
