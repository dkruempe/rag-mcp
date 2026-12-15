# Wave 2 — Retention (Dry-Run + isolierter Apply)

**Datum:** 2026-12-14 (UTC 2026-12-14T21:48Z)
**Home:** `/tmp/opencode/wave-retention` (isoliert; `./data` und Audit-Kopie unberührt)
**Aux-Guard-Homes:** `/tmp/opencode/wave-retention-fraction`, `/tmp/opencode/wave-retention-job`, `/tmp/opencode/wave-retention-nobackup`
**Externes Backup-Root:** `/tmp/opencode/wave-retention-backups/kb-test/manifest.json` mit `format=kb-full-backup/v1`, `createdAt=2026-12-14T00:00:00Z`

**Ergebnis: PASS** (Service, Breakdown, isolierter Apply, Idempotenz, Guards). Produktiver Apply: **nicht freigegeben / nicht ausgeführt** — Voraussetzungen unten.

---

## 1. Kontrollierte Testdaten (Main-Home)

| Objekt | Anzahl / Inhalt |
|---|---|
| `query_log` | 5 Zeilen: 2 alt (`2025-01-01`, `2025-01-02`), 3 frisch (`2026-12-10`..`12-12`) |
| Raw-Dateien | 4 reguläre Dateien: `raw/aa/old` (alt, unreferenziert, 13 Bytes), `raw/bb/referenced` (alt, referenziert), `raw/cc/fresh` (frisch, unreferenziert), `raw/dd/referenced-fresh` (frisch, referenziert); zusätzlich 1 Symlink `raw/zz-link → raw/aa/old` |
| Referenzierte Pfade | 3 (`bb/referenced`, `dd/referenced-fresh`, `ee/missing` fehlend) |
| Gültiges Backup-Manifest | extern unter `/tmp/opencode/wave-retention-backups` |

## 2. Dry-Run ohne `KB_BACKUP_ROOT`

`KB_HOME=/tmp/opencode/wave-retention java -jar target/kb.jar --kb.mode=retention` (Exit 0)

```text
retention: mode=dry-run
retention: query_log checked=5 deletable=2 not_due=3 cutoff=2026-09-08T21:46:26.861205509Z
retention: raw checked=4 deletable=1 not_due=1 protected_files=2 referenced_paths=3 referenced_missing=1 skipped=1 deletable_bytes=13 cutoff=2026-06-10T21:46:26.861205509Z
retention: backup root=/tmp/opencode/wave-retention/backup available=false bundles=0 unreadable=0 ageDays=null stale=false problem=no manifest backup bundle
retention: candidate raw/aa/old
retention: guards active_job=false apply_blocked=true reasons=no usable backup bundle: no manifest backup bundle
retention: backup hint: point KB_BACKUP_ROOT at the backup directory or create a verified bundle under /tmp/opencode/wave-retention/backup
retention: no changes made (dry run); set kb.retention.apply=true (or KB_RETENTION_APPLY=true) to delete
```

Breakdown korrekt: `checked/deletable/not_due` getrennt, `protected_files 2`, `referenced_paths 3`, `referenced_missing 1`, `skipped 1` (Symlink), `deletable_bytes 13`; Apply wegen fehlendem Backup blockiert.

## 3. Dry-Run mit `KB_BACKUP_ROOT`

`KB_HOME=/tmp/opencode/wave-retention KB_BACKUP_ROOT=/tmp/opencode/wave-retention-backups java -jar target/kb.jar --kb.mode=retention` (Exit 0)

```text
retention: mode=dry-run
retention: query_log checked=5 deletable=2 not_due=3 cutoff=2026-09-08T21:46:35.631372382Z
retention: raw checked=4 deletable=1 not_due=1 protected_files=2 referenced_paths=3 referenced_missing=1 skipped=1 deletable_bytes=13 cutoff=2026-06-10T21:46:35.631372382Z
retention: backup root=/tmp/opencode/wave-retention-backups available=true bundles=1 unreadable=0 ageDays=0 stale=false
retention: candidate raw/aa/old
retention: guards active_job=false apply_blocked=false
retention: no changes made (dry run); set kb.retention.apply=true (or KB_RETENTION_APPLY=true) to delete
```

## 4. Isolierter Apply und Idempotenz

### Erster Apply

`KB_HOME=/tmp/opencode/wave-retention KB_BACKUP_ROOT=/tmp/opencode/wave-retention-backups KB_RETENTION_APPLY=true java -jar target/kb.jar --kb.mode=retention` (Exit 0)

```text
retention: mode=apply
retention: query_log checked=5 deletable=2 not_due=3 ...
retention: raw checked=4 deletable=1 not_due=1 protected_files=2 referenced_paths=3 referenced_missing=1 skipped=1 deletable_bytes=13 ...
retention: backup root=/tmp/opencode/wave-retention-backups available=true bundles=1 unreadable=0 ageDays=0 stale=false
retention: candidate raw/aa/old
retention: guards active_job=false apply_blocked=false
retention: applied=true blocked=false deletedQueryLogRows=2 deletedRawFiles=1 freedBytes=13
```

Nach dem Apply: `raw/aa/old` gelöscht; `bb/referenced`, `cc/fresh`, `dd/referenced-fresh` und der Symlink `zz-link` blieben erhalten. Audit: 1 Zeile in `logs/retention-audit.jsonl`.

### Zweiter Apply (Idempotenz)

```text
retention: mode=apply
retention: query_log checked=3 deletable=0 not_due=3 ...
retention: raw checked=3 deletable=0 not_due=1 protected_files=2 referenced_paths=3 referenced_missing=1 skipped=1 deletable_bytes=0 ...
retention: backup root=/tmp/opencode/wave-retention-backups available=true bundles=1 unreadable=0 ageDays=0 stale=false
retention: guards active_job=false apply_blocked=false
retention: applied=true blocked=false deletedQueryLogRows=0 deletedRawFiles=0 freedBytes=0
```

Audit: 2. Zeile angehängt; nichts weiter gelöscht.

## 5. Guards

| Guard | Test-Home | Dry-Run | Apply mit `KB_RETENTION_APPLY=true` | Ergebnis |
|---|---|---|---|---|
| Fehlendes Backup | `/tmp/opencode/wave-retention-nobackup` (1 alt/2 frisch, 1 altes unref. Raw von 3) | `available=false`, `apply_blocked=true reasons=no usable backup bundle: no manifest backup bundle` | Exit 1, `applied=false blocked=true deleted…=0`; Dateien unverändert | **greift** |
| Aktive Jobs | `/tmp/opencode/wave-retention-job` (3 query_log: 1 alt; 3 Raw: 1 alt; `admin_job ID=job-test status=RUNNING started_at=now`) | `active_job=true apply_blocked=true reasons=an admin/ingest job is running or queued` | Exit 1, `applied=false blocked=true deleted…=0`; Dateien unverändert | **greift** (auch ohne `force`-CLI-Option) |
| Fraktions-Guard | `/tmp/opencode/wave-retention-fraction` (3 query_log: 2 alt = 67 %; 3 Raw: 1 alt = 33 %) | `apply_blocked=true reasons=query_log guard: 2 of 3 (67%) exceed max-delete-fraction 0.50` | Exit 1, `applied=false blocked=true deleted…=0`; kein Audit-Eintrag, Dateien unverändert | **greift** |
| Referenzschutz | Main-Home | `protected_files=2`; referenzierte alte Datei nie Kandidat | blieb nach Apply erhalten | **greift** |
| Symlink-Schutz | Main-Home | `skipped=1` | Symlink nicht angefasst | **greift** |
| Grace/Cutoffs | alle Läufe | Query-Cutoff = now − 97 Tage, Raw-Cutoff = now − 187 Tage (90+7 / 180+7) | – | **greift** |

Zusätzlich durch bestehende Unit-Tests abgedeckt (`RetentionServiceTest`): unlesbares/falsches Manifest, `force`-Override nur für Fraktion/Backup, stale Running-Job > 6 h blockiert nicht, Audit-/Idempotenzfälle.

## 6. Produktiv-Dry-Run für `./data` (nur vorbereitet, NICHT ausgeführt)

```bash
KB_HOME=/home/dominik/rag-mcp/data \
KB_BACKUP_ROOT=/home/dominik/kb-backups \
java -jar /home/dominik/rag-mcp/target/kb.jar --kb.mode=retention
```

Erwartete Ausgabe (Struktur; konkrete Zahlen beim Lauf prüfen):

```text
retention: mode=dry-run
retention: query_log checked=<alle Zeilen> deletable=0 not_due=<alle> cutoff=<now-97d>
retention: raw checked=<ca. 11700 Dateien> deletable=0 not_due=<Rest> protected_files=<referenzierte vorhandene Dateien> referenced_paths=<ca. 6095+> referenced_missing=0 skipped=<0 oder Symlinks> deletable_bytes=0 cutoff=<now-187d>
retention: backup root=/home/dominik/kb-backups available=true bundles=1 unreadable=0 ageDays=<0..1> stale=false
retention: guards active_job=false apply_blocked=false
retention: no changes made (dry run); set kb.retention.apply=true (or KB_RETENTION_APPLY=true) to delete
```

Annahmen für die Erwartung: alle vorhandenen `query_log`-Zeilen sind jünger als 97 Tage (die Audit-Kopie zeigte älteste Einträge vom 2026-10-24), alle Raw-Blobs sind jünger als 187 Tage; `./data` enthält im Gegensatz zur Audit-Kopie `raw/`, daher sollte `referenced_missing` 0 sein. Jede Abweichung (z. B. `deletable > 0` oder `apply_blocked=true`) ist vor jedem Apply zu reviewen. Der Befehl wurde **nicht** ausgeführt (Regel Nr. 1; seit dem dokumentierten Zwischenfall wurde `./data` nicht weiter geöffnet).

## 7. Freigabe

**Produktiv-Apply: NEIN (noch nicht).** Voraussetzungen für eine spätere Freigabe:

1. Entscheidung zum `./data`-Stand aus Wave 0 (akzeptierte Vorwärtsmigration oder Restore) und danach ein frisches, verifiziertes Vollbackup unter `KB_BACKUP_ROOT`.
2. Produktiv-Dry-Run (oben) durchführen und Ergebnis gegen die Erwartung prüfen; `available=true`, `problem` leer, `apply_blocked=false`, `deletable` plausibel (bei 0 ist kein Apply nötig).
3. Kein laufender Job/`serve` auf dem Home (Ein-Prozess-Regel; `serve` stoppen).
4. Explizite Betriebsfreigabe + aufbewahrter Dry-Run-Report; Apply danach mit `KB_RETENTION_APPLY=true`, anschließend zweiter Lauf zur Idempotenzprüfung und Audit-Zeile prüfen.

**Wave 2 abgeschlossen — weiter zu Wave 3.**
