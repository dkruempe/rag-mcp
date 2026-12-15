# 05 — Retention-Verifikation

## 1. Ausgangsbefund und tatsächliche Ursache

Der Dry-Run in der Audit-Kopie meldete:

```text
query_log 0 of 132964 rows older than 2026-09-08T06:11:40Z
raw 0 of 0 files older than 2026-06-10T06:11:40Z (0 bytes, 6095 referenced paths protected)
backup available=false ageDays=null stale=false
blocked: no usable backup bundle: no manifest backup bundle
dry run only
```

Die drei scheinbar widersprüchlichen Zahlen haben getrennte Ursachen:

1. **132.964 sind Datenbankzeilen, keine Logzeilen.** `query_log` in der Audit-Kopie
   enthielt 132.964 Zeilen, älteste `2026-10-24`, neueste `2026-12-14`. Der Retention-
   Cutoff lag bei `now − 90 Tage − 7 Tage Grace = 2026-09-08`. Es gibt daher **0
   Kandidaten**, weil die gesamte vorhandene Log-Historie jünger als 51 Tage ist. Der
   Service hat korrekt nichts gelöscht.
2. **6.095 geschützte Pfade sind Referenzen, keine vorhandenen Dateien.** Die
   Audit-Kopie enthält bewusst kein `raw/`. `document.raw_path` referenziert 6.095
   unterschiedliche Pfade; vorhandene Raw-Dateien gab es in der Kopie nicht. Der neue
   Bericht trennt deshalb künftig `referenced_paths` von `protected_files` und
   `referenced_missing`.
3. **Apply war wegen des inspizierten Backup-Verzeichnisses blockiert.** Der
   Retention-Service inspiziert ohne `KB_BACKUP_ROOT` `$KB_HOME/backup`. In der
   Audit-Kopie ist dieses Verzeichnis leer. Das verifizierte Bundle lag extern unter
   `/home/dominik/kb-backups`, wurde aber von diesem Retention-Lauf nicht gesehen.
   `doctor` mit gesetztem `KB_BACKUP_ROOT` meldet dagegen `backup-current`.
   Das war ein Konfigurations-/Konsistenzproblem, kein Fehler der Backup-Prüfung.

Die Audit-Kopie wuchs durch die Verifikationsläufe auf 135.027 Query-Log-Zeilen;
der wiederholte Dry-Run am Ende zeigte weiterhin `deletable=0`, `not_due=135.027`,
`referenced_missing=6.095`. Das ist derselbe Effekt: Es gibt keine Zeile älter als
der Cutoff.

Die tatsächliche Logdatei war mit ca. 492 KB klein; es gab keine 132.964 Logzeilen und
kein zeilenweises Retention-Logging. Die frühere Formulierung „132.964 Log-Zeilen“ war
eine Fehlbenennung von `query_log`-Zeilen.

## 2. Behobene Inkonsistenzen

| Problem | Korrektur |
|---|---|
| Doctor, Dashboard und Retention interpretierten Backup-Bundles unterschiedlich | `ConfigDiagnostics` und Dashboard nutzen jetzt `BackupStatus`; einzige Quelle für Root, Manifest-Format, Alter, `unreadable`, `problem` |
| Kaputtes Manifest konnte als „usable“ gelten | `BackupStatus` liest das Manifest über `BackupBundle.readManifest`, verlangt `kb-full-backup/v1` und ein parsebares `createdAt`; kaputtes JSON/falsches Format → `unreadable`, nicht verfügbar |
| Dry-Run nannte keine geprüften/nicht fälligen/geschützten Mengen | `Plan` und CLI enthalten jetzt `checked`, `deletable`, `not_due`, `protected_files`, `referenced_paths`, `referenced_missing`, `skipped`, `walk_truncated` |
| CLI zeigte den inspizierten Backup-Pfad nicht | CLI druckt `backup root=…`, Bundles, unreadable, Alter, Problem und bei Blockade einen `KB_BACKUP_ROOT`-Hinweis |
| Kein kompakter Dry-Run-Bericht | 7 klare Zeilen statt verstreuter Meldungen; Kandidatenliste bleibt auf 20 begrenzt |
| Retention-Apply war ohne Backup nicht nachvollziehbar blockiert | Ursache und Auflösung stehen jetzt explizit im Bericht; die Sicherheitsregel bleibt unverändert |

## 3. Isolierter Retention-Test (keine Produktivdaten)

Test-Home: `/tmp/opencode/final-audit/retention-home`. Enthalten: 5 `query_log`-Zeilen
(2 alt, 3 frisch), 4 reguläre Raw-Dateien (1 alt unreferenziert, 1 alt referenziert,
1 frisch, 1 frisch referenziert), 3 referenzierte Pfade (davon 1 fehlend), 1 Symlink.
Ein gültiges Manifest-Bundle lag zunächst unter `backup/kb-test`.

### Dry-Run mit Backup

```text
retention: mode=dry-run
retention: query_log checked=5 deletable=2 not_due=3 cutoff=...
retention: raw checked=4 deletable=1 not_due=1 protected_files=2 referenced_paths=3 referenced_missing=1 skipped=1 deletable_bytes=13 cutoff=...
retention: backup root=/tmp/.../retention-home/backup available=true bundles=1 unreadable=0 ageDays=1 stale=false
retention: candidate raw/aa/old
retention: guards active_job=false apply_blocked=false
retention: no changes made (dry run)
```

### Dry-Run ohne Backup

```text
retention: backup root=.../backup available=false bundles=0 unreadable=0 problem=no manifest backup bundle
retention: guards active_job=false apply_blocked=true reasons=no usable backup bundle: no manifest backup bundle
retention: backup hint: point KB_BACKUP_ROOT at the backup directory or create a verified bundle under .../backup
retention: no changes made (dry run)
```

### Isolierter Apply und Idempotenz

Mit `KB_RETENTION_APPLY=true` und gültigem Backup:

```text
retention: applied=true blocked=false deletedQueryLogRows=2 deletedRawFiles=1 freedBytes=13
audit lines: 1
```

Zweiter Lauf:

```text
retention: query_log checked=3 deletable=0 not_due=3
retention: raw checked=3 deletable=0 not_due=1 protected_files=2 referenced_missing=1 skipped=1
retention: applied=true blocked=false deletedQueryLogRows=0 deletedRawFiles=0 freedBytes=0
audit lines: 2
```

Ergebnis: Genau die zwei alten Zeilen und die eine alte unreferenzierte Datei wurden
gelöscht; die referenzierte alte Datei blieb erhalten, die frische Datei blieb erhalten,
der Symlink wurde als `skipped` nicht angefasst. Die zweite Ausführung war idempotent.
Das ist ein isolierter Test, **kein** produktiver Apply.

## 4. Guards

| Guard | Verifikation |
|---|---|
| Dry-Run-Default | `kb.retention.apply=false`; CLI ohne Env ändert nichts |
| Referenzschutz | referenzierte alte Datei blieb in Apply stehen; `protected_files=2` |
| Grace Period | Cutoffs 90+7 bzw. 180+7 Tage |
| Fraktions-Guard | bestehende `RetentionServiceTest`-Fälle für > 50 % |
| Backup-Guard | ohne Manifest `apply_blocked=true`; mit gültigem Manifest Apply erlaubt |
| Aktive Jobs | frischer `RUNNING`-Job blockiert auch `force`; stale > 6 h blockiert nicht |
| Audit | `$KB_HOME/logs/retention-audit.jsonl`, eine Zeile pro Apply |
| Idempotenz | zweiter Lauf löscht 0 und schreibt eine zweite Audit-Zeile |

## 5. Produktivstatus

- `./data` wurde nicht geöffnet; es wurde kein produktiver Retention-Apply ausgeführt.
- Der produktive Apply bleibt freigabepflichtig und setzt einen verifizierten
  Manifest-Backup unter `KB_BACKUP_ROOT` voraus.
- Der nächste Produktions-Dry-Run muss `KB_BACKUP_ROOT` explizit setzen; die genaue
  Sequenz steht in `09_production_runbook.md`.
- **Status: PASS** für Service, Guards, Dry-Run-Bericht und isolierten Apply;
  **BLOCKED** für den produktiven Apply (bewusst nicht ausgeführt).
