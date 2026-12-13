# Erweiterte Verifikation mutierender Funktionen

**Datum:** 2026-12-13
**Grundsatz:** Keine mutierende Aktion gegen `./data` oder den produktiven Korpus. Jede Prüfung nutzt
ein eigenes temporäres `KB_HOME`; Testinstanzen werden danach beendet, temporäre Häuser entfernt.

---

## 1. Sicherheitsregeln

- Produktiver Korpus `./data` wurde fachlich nur gelesen (Suche, Status, Dokument-/PDF-API). Kein
  Ingest, kein Rebuild, kein Backup/Restore, kein Löschen. Wie jeder normale UI-Betrieb schreiben
  Suchanfragen den `query_log` und der Admin-Login ggf. das Audit-Log; Inhalte, Index und Schema
  wurden nicht verändert.
- Mutierende Tests liefen unter `/tmp/opencode/*` bzw. in den von `scripts/e2e-server.sh` erzeugten
  temporären Häusern.
- Keine produktiven Zugangsdaten. Das Admin-Passwort der E2E-Instanz ist ein Wegwerf-Fixture
  (`e2e-admin-password`) und wird nirgends committet.
- Backups wurden vor Restore-Tests kopiert; das Restore-Ziel war immer ein frisches temporäres Haus.
- Nach den Tests wurden die Serverprozesse beendet (siehe Abschnitt 8).

## 2. Testumgebungen

| Umgebung | Zweck | Home | Prozess |
|---|---|---|---|
| Produktiv-Lesetest | Responsive-, Answerability-, PDF- und Status-Messungen | `./data` | `serve` auf 18080, nur lesend |
| E2E | Browser-Regression inkl. Admin/Ingest/Backup/Eval/Optimizer | temporär via `scripts/e2e-server.sh` | `serve` auf 18082 |
| CLI-Drill | Ingest, Backup, Verify, Rebuild, Doctor, Eval | `/tmp/opencode/kb-ext` | CLI-Modi, kein Server |
| Restore-Drill | Restore + Rebuild in Wegwerf-Haus | `mktemp` unter `/tmp/opencode` | `scripts/kb-verify-restore.sh` |
| Admin-deaktiviert | 404-/Disabled-UI | `/tmp/opencode/kb-disabled` | `serve` auf 18083 |

## 3. Ingest

**E2E (Browser):** Der bestehende Admin-Test legt eine `DOC_DIR`-Quelle mit Markdown/AsciiDoc an,
startet den Ingest über den Wizard, sucht den eindeutigen Begriff und liest das Dokument.
Ergebnis: **PASS** (`frontend/tests/e2e/admin.spec.ts`, 4,3 s).

**CLI:** Frisches Haus, zwei Dateien (`guide.md`, `notes.adoc`), `--kb.mode=batch --kb.source=fixture
--kb.full-rescan=true`, Embedding deaktiviert.

```
status exit=0
manifest counts: sources=1, sections=3, chunks=3, embeddings=0, documents=2
```

Ergebnis: **PASS**. Keine Netzwerkabhängigkeit, keine Änderung am Produktivkorpus.

## 4. Rebuild

- CLI `--kb.mode=rebuild-index` auf dem Drill-Haus: **PASS** (exit 0).
- Restore-Drill: Nach dem Restore wurde Lucene neu gebaut; Status danach **READY**.
- Der Produktivindex wurde **nicht** neu gebaut.

## 5. Backup und Verify

**E2E:** Backup über die Admin-UI erstellt und verifiziert (`admin creates and verifies a backup`):
**PASS**.

**CLI:**

```
--kb.mode=backup
bundle=/tmp/opencode/kb-ext/backup/kb-2026-12-13-192308
manifest: format=kb-full-backup/v1, schemaVersion=10, dbProduct=derby,
          documents=2, chunks=3, rawFiles=2
--kb.mode=verify-backup --kb.restore-from=<bundle>
verify-backup: OK
```

Ergebnis: **PASS**. Das Manifest enthält SHA-256-Prüfsummen für Datenbank und Rohdateien.

## 6. Restore

```
TMPDIR=/tmp/opencode bash scripts/kb-verify-restore.sh <bundle>
→ restore, status, rebuild-index
→ kb-restore: restore drill OK: backup is readable and READY after rebuild-index.
```

Ergebnis: **PASS**. Das Skript arbeitet ausschließlich in einem temporären Haus und löscht es im
`trap`-Cleanup. Der Produktivkorpus war nicht beteiligt.

## 7. Eval und Optimizer

- **Eval (CLI, Drill-Haus):** 1 Frage, 1 gültig, Recall@3 1.000, MRR@3 1.000, p95 16 ms; Exit 0.
- **Eval (Produktivkorpus, nur lesend):** IBM-Set 162 Fragen: Recall@10 0.969, MRR@10 0.852,
  p95 148 ms; Negativ-Set: FPR 4,7 %, TPR 93,6 % (strict).
- **Optimizer (E2E):** Lauf auf kleinem Produkt, Empfehlung angewandt; Coverage-Blockade geprüft:
  **PASS** (`admin.spec.ts`).

## 8. Import, Sitzung, Clipboard, defekte PDF-Seiten

| Bereich | Geprüft | Ergebnis |
|---|---|---|
| Import-Upload | E2E: Nicht-Backup-Datei wird abgelehnt, keine internen Pfade im Fehler | **PASS** |
| Import anwenden | Nicht ausgeführt. Ein vollständiger Import tauscht die Datenbank; der Restore-Drill prüft denselben Swap-Mechanismus, aber nicht den Pending-/Restart-Pfad. | **NICHT GETESTET** |
| Sitzungsablauf | Logout und Session-Redirect geprüft (Smoke/Admin); echter Ablauf (Timeout) nicht abgewartet | **TEILWEISE** |
| Clipboard-Inhalt | „Copied citation“ wird angekündigt; Browser erlaubt keinen zuverlässigen Lesezugriff im Test | **TEILWEISE** |
| Defekte PDF-Seite | Seite 9999 wird validiert; Rendering-Fehlerzustand implementiert, aber kein absichtlich korrupter PDF-Datensatz getestet | **TEILWEISE** |
| Sehr große Uploads (> 4 GiB) | Nicht getestet | **NICHT GETESTET** |
| MCP-Handshake | Nicht Teil dieses UI-Auftrags; bestehender `scripts/mcp-contract.sh` unverändert | **NICHT GETESTET** |

## 9. Beendete Instanzen

Am Ende der Verifikation wurden beendet:

- Produktiv-Leseinstanz `serve` auf 18080,
- E2E-Instanz auf 18082 (Cleanup entfernt das temporäre Home),
- Admin-deaktiviert-Instanz auf 18083; das temporäre Home wurde entfernt.

Es lief kein Ingest, Rebuild oder Restore gegen `./data`.

## 10. Bewertung

Die mutierenden Kernpfade (Ingest, Backup, Verify, Restore, Rebuild, Doctor, Eval, Optimizer) sind auf
isolierten Daten nachweislich lauffähig. Nicht abgedeckt bleiben Import-Anwenden, echter
Sitzungsablauf, korrupte PDFs und große Uploads; diese Einschränkungen stehen in
`05_remaining_issues.md`.
