# 05 — Retention und Job-Historie (W4-2, W4-5)

## W4-2 — Sicherer Retention-Service

`ops/RetentionService` + `--kb.mode=retention`:

| Anforderung | Umsetzung |
|---|---|
| Dry-Run Standard | `kb.retention.apply=false`; nur `apply()` löscht |
| Fristen | `query-log-days=90`, `raw-days=180`, konfigurierbar |
| Grace Period | `grace-days=7` wird beiden Cutoffs addiert |
| Aktive Jobs | laufende/wartende Admin-Jobs < 6 h blockieren **immer** (nicht erzwingbar); ältere gelten als stale |
| Referenzierte Daten | `document.raw_path` aller Dokumente (jeder Status) schützt Blobs; Recheck beim Löschen |
| Letztes Backup | Apply verlangt ein nutzbares Manifest-Bundle (`BackupStatus`); Backups werden nie gelöscht |
| Datenverlust-Guard | > `max-delete-fraction` (0,5) von `query_log` oder Raw-Dateien → blockiert; `apply(true)` ist der dokumentierte Review-Override |
| Audit | eine JSON-Zeile pro Apply in `$KB_HOME/logs/retention-audit.jsonl` |
| Idempotenz | exakte Cutoffs; zweiter Lauf löscht 0 |
| Locking | CLI hält den Home-Lock; `apply()` ist zusätzlich `synchronized` |
| Wiederanlauf | Dateien werden einzeln gelöscht, Fehler nur geloggt; ein Abbruch hinterlässt keine inkonsistente DB |

**Messung (Dry-Run, `kb-audit-home`):** 132.964 `query_log`-Zeilen, davon **0** älter als
der 97-Tage-Cutoff; 6.095 referenzierte Raw-Pfade geschützt; `raw/` der Kopie leer (die
Kopie enthält keine Blobs); kein Manifest-Backup → Apply wäre blockiert. Es wurde nichts
gelöscht und keine Audit-Zeile geschrieben.

Die Raw-Löschpfade sind durch `RetentionServiceTest` mit künstlichen Zeitstempeln
(200/10 Tage), Referenzschutz, Fraktions-Guard, aktivem/stale Job, Backup-Guard,
Idempotenz und Audit abgedeckt. Ein Lauf gegen produktive Blobs bleibt bewusst
deaktiviert.

## W4-5 — Einheitliche Job-Historie

`ops/JobHistoryService` + `GET /api/admin/jobs/history` (ADMIN):

- vereinigt `admin_job` und die Spring-Batch-`ingestJob`-Executions,
- dedupliziert über `admin_job.execution_id` (eine Ausführung erscheint nicht doppelt),
- einheitliche Felder: `id`, `source` (`admin`/`batch`), `type`, `status`, `createdAt`,
  `startedAt`, `finishedAt`, `durationMs`, `processed`, `total`, `percent`, `unit`,
  `message`, `detail`, `executionId`, `retryOf`,
- Sortierung neueste zuerst, Pagination (`limit`, `offset`), Filter (`status`, `type`),
- read-only, keine zweite Persistenz.

Tests: `JobHistoryServiceTest` (5: Mapping/Dauer, Dedupe, Filter, Pagination,
Retry-Verknüpfung). Berechtigung: der Admin-Controller ist bereits ADMIN-geschützt;
ohne Service liefert der Endpunkt 503 statt einer leeren Liste.

## Status

- W4-2: **PASS** (implementiert, Guards getestet; produktiver Apply deaktiviert)
- W4-5: **PASS**
