# Betrieb

Kurz-Runbook für die lokale Wissensbibliothek. Maßgeblich sind `application.yml` und der
Code; das Zielbild steht in [PLAN.md](../PLAN.md) §11. Alle Pfade beziehen sich auf
`KB_HOME` (Default `./data`).

## Siehe auch

- [ARCHITECTURE.md](ARCHITECTURE.md) – Komponenten und Derby/Lucene-Konsistenz
- [USAGE.md](USAGE.md) – Modi und Troubleshooting
- [SEARCH.md](SEARCH.md) – Evaluation und Tuning

## Grundregeln

- **Ein Prozess pro `KB_HOME`.** Embedded Derby und Lucene vertragen keinen zweiten
  Schreiber. `KbRuntime` hält dafür `.kb.lock`; ein zweiter Start endet mit einer klaren
  Meldung (Derby-Code `XSDB6`).
- **Daemon stoppen vor** `batch`, `backup`, `rebuild-index` und `retry-failed`. `serve`
  ist der einzige langlaufende Modus.
- **Kein Scheduler im Prozess.** Zeitpläne laufen extern (z. B. systemd-Timer), solange
  `serve` gestoppt ist.
- Nach jedem Restore oder Upgrade: `rebuild-index`, dann `status` bzw. `doctor`.

## Verzeichnisse, Logs, Health

```
$KB_HOME/
├── derby/kb/       System of Record (Derby)
├── lucene/         abgeleiteter Index, jederzeit aus Derby neu baubar
├── raw/            optionale Original-Blobs (Re-Parsing ohne erneuten Download)
├── logs/kb.log     Anwendungslog, rollierend
├── logs/derby.log  Derby-Diagnose
├── backup/         Default für Backup-Ziele
├── models/         ONNX-Modell und Tokenizer
└── instance.json   PID/Mode des laufenden Prozesses (nur bei `serve`/`stdio`)
```

- `logs/kb.log` rotiert täglich bzw. bei 100 MB pro Datei, **7 Tage** Aufbewahrung,
  Gesamtdeckel 700 MB, alte Dateien als `.gz`. `stdout` bleibt im stdio-Modus
  JSON-RPC-rein; Logs gehen immer nach `stderr` und in die Datei.
- Unter systemd landen `stderr`/`stdout` zusätzlich im Journal
  (`journalctl -u kb -f`).
- Health: `curl -fsS http://127.0.0.1:8080/actuator/health` (nur `serve`).
  `DEGRADED` bedeutet Index-Drift; `DOWN` bedeutet Derby oder Lucene nicht erreichbar.
  Die Details enthalten `index_lag`, `reasons`, `derby`, `documents`, `chunks`,
  `indexed_chunks`, `derby_rev`, `max_document_rev` und `next_step`.
- Dieselbe Sicht ohne HTTP:

  ```bash
  java -jar target/kb.jar --kb.home=./data --kb.mode=status
  java -jar target/kb.jar --kb.home=./data --kb.mode=doctor
  ```

  Exit-Codes: `0` = READY, `1` = DEGRADED, `2` = DOWN/Fehler.

## Metriken

Micrometer ist über Actuator vorhanden; keine zusätzliche Abhängigkeit. Abrufbar unter
`/actuator/metrics/<name>`:

| Metrik | Typ | Tags | Bedeutung |
|---|---|---|---|
| `kb.search.latency` | Timer | `mode`, `outcome` | Suche inkl. Embedding und Lucene |
| `kb.search.hits` | Counter | `mode` | ausgelieferte Treffer |
| `kb.ingest.duration` | Timer | `outcome` | Laufzeit des Batch-Jobs |
| `kb.index.catchup.duration` | Timer | `outcome` | Derby→Lucene-Abgleich |
| `kb.index.catchup.chunks` | Counter | – | dabei geschriebene Chunks |

Alarmierung: `index_lag=true` länger als 10 Minuten, `status=DOWN` oder wiederholte
`outcome=failed`-Timings.

## Backup

Voraussetzung: `serve` ist gestoppt, `target/kb.jar` ist gebaut (`mvn package`).

```bash
scripts/kb-backup.sh /backup/kb-2026-10-24
# oder ohne Ziel: $KB_HOME/backup/kb-<UTC-Zeitstempel>
```

Das Skript prüft Jar, Derby-Verzeichnis und eine laufende Instanz, ruft
`--kb.mode=backup --kb.backup-dir=…` auf und prüft, dass `service.properties` und `seg0`
im Ziel liegen. Bei Fehlern bleibt das Teilziel zur Diagnose stehen.

Manuell (ohne Skript):

```bash
java -jar target/kb.jar --kb.home=./data \
  --kb.mode=backup --kb.backup-dir=/backup/kb-2026-10-24
```

Regeln:

- **Lucene nicht mitsichern.** Nach einem Restore wird der Index aus Derby neu gebaut.
- `raw/` ist optional. Ohne `raw/` ist nach einem Restore nur der normalisierte Text in
  Derby vorhanden.
- Aufbewahrung: 7 tägliche, 4 wöchentliche Stände. Backups außerhalb von `KB_HOME` oder
  auf ein anderes Medium kopieren.
- Ein Backup ist erst nach einem erfolgreichen Restore-Drill brauchbar.

## Restore-Drill (monatlich)

Der Drill kopiert das Backup in ein temporäres Home, prüft Derby mit `status`, baut
Lucene neu und verlangt abschließend `READY`. Echte Daten werden nur gelesen; das
temporäre Home wird per `trap` entfernt.

```bash
scripts/kb-verify-restore.sh /backup/kb-2026-10-24
# nur Derby-Lesbarkeit, ohne Rebuild:
KB_DRILL_REBUILD=false scripts/kb-verify-restore.sh /backup/kb-2026-10-24
```

Erwartung: `derby: up`, plausible `documents`/`chunks`, danach
`restore drill OK`. Ein leeres Backup wird als Warnung gemeldet, nicht als Erfolg eines
nicht-leeren Restores. Bei Fehlern nennt das Skript den Schritt; das temporäre Verzeichnis
wird beim Beenden entfernt (für eine tiefere Diagnose mit `bash -x` starten).

## Restore im Ernstfall

1. `serve` stoppen und prüfen, dass kein `kb`-Prozess mehr läuft.
2. Aktuelles Derby-Verzeichnis beiseitelegen:
   `mv "$KB_HOME/derby/kb" "$KB_HOME/derby/kb.broken-$(date -u +%Y%m%dT%H%M%SZ)"`.
3. `cp -a /backup/kb-2026-10-24/kb "$KB_HOME/derby/kb"` (bzw. den Unterordner, der
   `service.properties` enthält) und eine eventuell vorhandene `db.lck` entfernen.
4. Optional `raw/` aus dem Backup zurückkopieren.
5. `java -jar target/kb.jar --kb.home=./data --kb.mode=rebuild-index`
6. `java -jar target/kb.jar --kb.home=./data --kb.mode=doctor` → `READY`.
7. `serve` starten und `/actuator/health` prüfen.

## Index neu bauen

Nötig nach Restore, Dimensionswechsel des Embedding-Modells, Lucene-Fehler oder
Drift (`index_lag`). Vorher Daemon stoppen.

```bash
java -jar target/kb.jar --kb.home=./data --kb.mode=rebuild-index
```

Der Rebuild liest Chunks und gecachte Embeddings aus Derby und tauscht das
Lucene-Verzeichnis atomar. Ohne verfügbares Modell wird ohne Vektoren indiziert;
Keyword-Suche bleibt vollständig, Hybrid fällt auf Keyword zurück.

## Schema-Upgrade

`schema_version` steht auf **2**. Die v1→v2-Migration läuft beim Start automatisch, additiv
und idempotent: Sie ergänzt `chunk.page_from`/`page_to` und füllt sie aus
`section.page_from/page_to` zurück. Ein allgemeines Migrationswerkzeug für künftige
Versionen fehlt weiterhin; `DatabaseBootstrap` bricht **fail-fast** ab, wenn die gespeicherte
Version neuer als das Binary ist.

1. Daemon stoppen und Backup erstellen (siehe oben).
2. Neues Jar einspielen.
3. `status`/`doctor` starten. Bei einer neueren Version startet die Anwendung nicht und nennt
   die erwartete/gefundene Version.
4. Bei Fehlschlag: altes Jar und Backup zurückrollen; keine manuellen Schemaänderungen.
5. Nach erfolgreichem Start: `rebuild-index`, falls sich Parser, Chunker oder
   Embedding-Dimension geändert haben. Für die Chunk-Seitenfelder aus v2 genügt
   `rebuild-index` (kein Re-Ingest, kein Re-Embedding).

## Einzelinstanz und Diagnose

| Symptom | Ursache | Maßnahme |
|---|---|---|
| `XSDB6` / Boot-Fehler „another instance is running“ | zweiter Prozess auf demselben `KB_HOME` | anderen Prozess beenden; `instance.json` und `.kb.lock` nicht manuell löschen, solange der Prozess lebt |
| `DEGRADED`, `index_lag=true` | Derby und Lucene divergieren | `rebuild-index`; bei `PENDING`-Dokumenten vorher `batch` |
| `DOWN`, `derby: unreachable` | falscher Pfad, kaputte DB, Lock | `kb.db.url`/`KB_HOME` prüfen, `logs/derby.log`, Einzelinstanz |
| `DOWN`, `lucene: unreachable` | Indexpfad/Platte | `logs/kb.log`, `rebuild-index` |
| Suche liefert weniger als erwartet | Hybrid ohne Modell | `kb_stats`/Log auf `embedding_available`, ggf. Modell installieren und `rebuild-index` |
| Backup verweigert | Daemon läuft noch | Prozess stoppen, Backup erneut starten |

## Zeitplan (extern)

Solange `serve` gestoppt ist, per systemd-Timer oder Cron:

```
täglich 02:00       Confluence inkrementell (batch)
wöchentlich So 03:00 öffentliche Docs (Hash-basiert, meist No-Op)
monatlich           Restore-Drill + IBM-Offline-Import manuell
```

Ein laufender Daemon und ein Batch-Lauf schließen sich aus. Für Ingestion bei laufendem
Daemon gibt es derzeit kein Admin-Tool; der Daemon wird kurz gestoppt.
