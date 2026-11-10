---
status: active
updated: 2026-11-10
supersedes: []
---

# Betrieb

Kurz-Runbook für die lokale Wissensbibliothek. Maßgeblich sind `application.yml` und der
Code; das Zielbild steht in [PLAN.md](../PLAN.md) §11. Alle Pfade beziehen sich auf
`KB_HOME` (Default `./data`). Derby ist Default; H2 ist optional über `KB_DB_URL`.

## Siehe auch

- [ARCHITECTURE.md](ARCHITECTURE.md) – Komponenten und DB/Lucene-Konsistenz
- [USAGE.md](USAGE.md) – Modi und Troubleshooting
- [DOCKER.md](DOCKER.md) – Container, Volume-Backup, Healthcheck
- [H2-SPIKE.md](decisions/2026-10-25-h2-vs-sqlite.md) – H2-Entscheidung und offene Punkte
- [SEARCH.md](SEARCH.md) – Evaluation und Tuning

## Grundregeln

- **Ein Prozess pro `KB_HOME`.** Embedded Derby und Lucene vertragen keinen zweiten
  Schreiber. `KbRuntime` hält dafür `.kb.lock`; ein zweiter Start endet mit einer klaren
  Meldung (Derby-Code `XSDB6`). H2 mit `AUTO_SERVER=TRUE` erlaubt mehrere DB-Prozesse,
  aber **nicht** mehrere Lucene-Writer; der Lock bleibt.
- **Daemon stoppen vor** `batch`, `backup`, `rebuild-index` und `retry-failed`. `serve`
  ist der einzige langlaufende Modus. Ausnahmen: Laufzeit-Ingestion über `kb_ingest`
  und Online-Backup über `/admin/backups` laufen im selben `serve`-JVM.
- **Scheduler opt-in.** `kb.ingest.schedule.cron` aktiviert einen In-JVM-Lauf (Default
  leer/aus); alternativ laufen Zeitpläne extern (z. B. systemd-Timer), solange
  `serve` gestoppt ist; alternativ `kb_ingest` im laufenden Dienst.
- Nach jedem Restore oder Upgrade: `rebuild-index`, dann `status` bzw. `doctor`.

## Verzeichnisse, Logs, Health

```
$KB_HOME/
├── derby/kb/       System of Record (Derby, Default)
├── h2/kb.mv.db     System of Record (H2, optional; bei `KB_DB_URL`)
├── lucene/         abgeleiteter Index, jederzeit aus der DB neu baubar
├── raw/            optionale Original-Blobs (Re-Parsing ohne erneuten Download)
├── logs/kb.log     Anwendungslog, rollierend
├── logs/derby.log  Derby-Diagnose
├── logs/hs_err_pid*.log  nativer JVM-Crash (ONNX/libonnxruntime)
├── logs/java_pid*.hprof  Heapdump bei OutOfMemoryError
├── backup/         Default für Backup-Ziele
├── models/         ONNX-Modell und Tokenizer
└── instance.json   PID/Mode des laufenden Prozesses (nur bei `serve`/`stdio`)
```

- `logs/kb.log` rotiert täglich bzw. bei 100 MB pro Datei, **7 Tage** Aufbewahrung,
  Gesamtdeckel 700 MB, alte Dateien als `.gz`. `stdout` bleibt im stdio-Modus
  JSON-RPC-rein; Logs gehen immer nach `stderr` und in die Datei.
- Unter systemd landen `stderr`/`stdout` zusätzlich im Journal
  (`journalctl -u kb -f`).
- Für host-native Läufe empfiehlt sich derselbe Crash-Schutz wie im Container:
  `-XX:ErrorFile=$KB_HOME/logs/hs_err_pid%p.log -XX:+HeapDumpOnOutOfMemoryError
  -XX:HeapDumpPath=$KB_HOME/logs`. Ein nativer `SIGSEGV` ist aus Java nicht
  abfangbar; die Datei ist die einzige Diagnose.
- ONNX ist hart begrenzt: `threads` ≤ 2, `batch-size` ≤ 8. Höhere Konfigurationen
  werden geklemmt und als WARN geloggt. Der Startup-Selbsttest embedded einen festen
  Satz; bei Fehler bleibt der Dienst oben, Suche fällt auf Keyword zurück und
  `kb_health` meldet `embedding: fallback` mit `DEGRADED`. Ein fehlendes Modell
  bleibt dagegen der bewusste Keyword-only-Betrieb (`embedding: unavailable`, `READY`).
- Health: `curl -fsS http://127.0.0.1:8080/actuator/health` (nur `serve`).
  `DEGRADED` bedeutet Index-Drift; `DOWN` bedeutet Datenbank (Derby/H2) oder Lucene nicht
  erreichbar. Die Details enthalten `index_lag`, `reasons`, `derby`, `documents`, `chunks`,
  `indexed_chunks`, `derby_rev`, `max_document_rev` und `next_step`.

### Embedding-Kennzahlen (seit 2026-10)

`kb_health` (und `/actuator/health`) unterscheidet **Vektoren** von **abgedeckten
Chunks**. Das ist kein Widerspruch: identischer Chunk-Text teilt sich einen Cache-Eintrag
(SHA-256), deshalb ist `embedded_vectors` normalerweise kleiner als `chunks`.

| Feld | Bedeutung |
|---|---|
| `embedded_vectors` | distinkte Zeilen im Embedding-Cache (Body-Modell) |
| `covered_chunks` | aktive Chunks, für die ein Vektor im Cache liegt |
| `embedding_coverage_ratio` | `covered_chunks / chunks`, 0…1, auf 4 Stellen gerundet |
| `orphaned_embeddings` | Cache-Zeilen ohne zugehörigen Chunk; nur Information, kein Fehler |
| `embedding_lag` | wird nur gesetzt, wenn `covered_chunks < chunks` |

- **Bewertung:** `DEGRADED` mit Grund `Embedding coverage is incomplete: …` nur bei
  fehlender Abdeckung. Waisen allein (`orphaned_embeddings > 0`) lassen den Status
  `READY`; sie kosten nur Platz und werden von `doctor`/`rebuild-index`/`batch`
  aufgeräumt.
- **Abgekündigt (eine Release):** `embedded_chunks` = Alias für `embedded_vectors`,
  `embedded_coverage` = Alias für `covered_chunks`. Nicht mehr für neue Auswertungen
  verwenden.
- `kb_stats` ist die eine Aggregat-Sicht: `documents`, `chunks`, `indexed_chunks`,
  `embedded_vectors`, `embedding_coverage_ratio`, `covered_chunks`, `failed_documents`,
  `unresolved_skipped_items`, `query_count` und pro Quelle `documents`/`chunks`/`versions`.
  `kb_list_sources` bleibt die paging-fähige Quellenliste, `kb_health` die
  Zustandsampel. Die Online-Perzentile (`latency_p50_ms`/`latency_p95_ms`) nutzen die
  letzten 20 000 `query_log`-Zeilen mit Latenz, damit die Übersicht bei wachsendem
  Verlauf nicht immer teurer wird. `search_p50/p95_ms` benennt denselben Search-Core
  explizit; Stage-Perzentile kommen aus den Schema-v8-Spalten, MCP-/HTTP-/Provenance-
  Perzentile aus dem In-Memory-Ring und sind nach einem Neustart leer. `n` steht
  jeweils in `*_sample_count`/`latency_sample_count`.
  `kb_stats`/`kb_health` sind read-through gecacht (`KbReadCache`): der erste
  Aufruf berechnet, Folgetreffer lesen den Cache. Index-/Korpus-Änderungen
  (`derbyRev`, `luceneGen`, `chunkCount`) oder TTL starten einen
  Hintergrund-Refresh; der Aufrufer sieht den alten Wert mit `cache_stale=true`.
  TTLs: `kb.cache.stats-ttl-seconds` (30), `kb.cache.health-ttl-seconds` (60).
  Der strukturelle Tabellen-Zweig (`kb.search.table-branch-*`) läuft nur für
  Lookup-Queries und nur im Hybrid-Pfad mit Query-Vektor. `table_rank` fehlt
  außerhalb des Zweigs; ein gesetztes `KB_SEARCH_TABLE_BOOST>0` deaktiviert
  den Zweig beim Start (`TableBranchConfigGuard`, WARN im Log).
- `kb_ingest_status` liefert zusätzlich zu Status/Timings die Spring-Batch-Zähler
  `read_count`, `write_count`, `commit_count`, `read_skip_count`, `write_skip_count`,
  `filter_count`, `failed_count`, `exit_code`, `start_time` und `end_time`.
- Dieselbe Sicht ohne HTTP:

  ```bash
  java -jar target/kb.jar --kb.home=./data --kb.mode=status
  java -jar target/kb.jar --kb.home=./data --kb.mode=doctor
  ```

  Exit-Codes: `0` = READY, `1` = DEGRADED, `2` = DOWN/Fehler.

`/status` und `/dashboard` teilen sich einen **10-Sekunden-Snapshot** derselben
Status-/Statistikwerte. Nach Ablauf liest die GUI zuerst den letzten persistierten
`metric_snapshot`-Lauf (`source=kb`, `scope=instance`, max. 120 s alt) und berechnet
nur dann live neu; der neue Lauf wird geschrieben. Ein Lauf älter als 30 s wird als
`STALE` markiert. Ein Klick wiederholt die teuren Derby-Abfragen daher nicht; die
Seite zeigt weiterhin `checked_at` aus dem Snapshot. Der GUI-Snapshot überspringt
den ANN-Probe (`ann_recall: not_checked`); `/actuator/health`, `doctor`, `status` und
`kb_health` messen ihn unverändert. Die Tabelle `metric_snapshot` ist bewusst
quellenagnostisch: JUnit- oder HomeAssistant-Adapter schreiben `source`/`scope`/
`metric` und brauchen kein Schema-Upgrade.

### Erwartete PDFBox-Warnungen

Einige IBM-PDFs enthalten LZW-komprimierte Bilder ohne sauberes EOD-Ende. PDFBox meldet
dafür `Premature EOF in LZW stream` mit Stacktrace, liefert danach aber ein teilweise
dekodiertes Bild; der Extraktor speichert es, solange die Dekodierung nicht hart
fehlschlägt. Der Batch läuft weiter. Der Logger
`org.apache.pdfbox.filter.LZWFilter` steht deshalb auf `ERROR`, damit dieser erwartete
Fall die Betriebslogs nicht flutet. Echte PDFBox-Fehler bleiben sichtbar.

### Web-Security

Alle HTML-Antworten tragen `Content-Security-Policy` ohne `unsafe-inline` für Styles
oder Scripts, `frame-ancestors 'self'` (der PDF-Seiten-Iframe bleibt same-origin),
`Referrer-Policy: same-origin` und `X-Content-Type-Options: nosniff`. Der Admin-Login
drosselt Fehlversuche pro Remote-Adresse und Benutzername (5/Minute, 15 Minuten
Lockout, HTTP 429 mit `Retry-After`). Bei Nicht-Loopback-Bind und leerem
`KB_MCP_TOKEN` protokolliert der Start eine Warnung.

### ANN-Self-Recall (seit 2026-10)

Abdeckung zählt nur, **dass** ein Vektor existiert. Der ANN-Probe prüft, ob der
approximative HNSW-Graph ihn auch wiederfindet: `n` gesampelte Chunk-Vektoren werden
jeweils als eigene KNN-Query benutzt (k=3, ungefiltert). Ein Treffer ist gezählt, wenn
der gesampelte Chunk in seinen eigenen Top-3 liegt. Vektoren kommen aus den
Lucene-Vektordaten (nicht aus dem Embedding-Cache), also genau die Werte, mit denen
der Graph gebaut wurde; der Probe ist rein lesend.

| Feld | Bedeutung |
|---|---|
| `ann_recall` | `hits / samples` (0…1) bzw. `disabled`/`unavailable`/`not_checked` (GUI) |
| `ann_recall_hits` | Treffer unter den abgeschlossenen Samples |
| `ann_recall_samples` | tatsächlich gemessene Samples (kann unter der Konfiguration liegen) |
| `ann_recall_ci_low` / `ann_recall_ci_high` | Wilson-95-%-Intervall |
| `ann_recall_duration_ms` | Laufzeit des Probes |

- Property `kb.health.ann-recall-samples` (Env `KB_HEALTH_ANN_RECALL_SAMPLES`, Default
  `200`, `0` = aus). Bei `0` meldet `kb_health`/`doctor` `ann_recall: disabled` und
  degradiert **nicht**.
- Zeitdeckel: 1,5 s pro Probe. Wird er erreicht, bricht der Probe ab und
  `ann_recall_samples` nennt das erreichte `n` (Default-200 auf 35k Chunks liegt
  deutlich darunter).
- `k=3` ist bewusst streng: Lucene sucht den HNSW-Graphen mit Beam-Breite `k`, die
  produktive Vektorsuche läuft dagegen mit `kb.search.vector-top-k` (Default 50).
  Ein niedriger Wert hier heißt also „der Graph findet den Vektor bei kleinem k nicht",
  nicht „der Vektor fehlt".
- Schwelle: `ann_recall < 0.98` ⇒ `DEGRADED` mit Grund `ann_recall_below_target: …`.
  Die Exit-Codes von `doctor` bleiben unverändert (`0`/`1`/`2`); der Probe fügt nur
  einen weiteren DEGRADED-Grund hinzu. `rebuild-index` ist der nächste Schritt.
- Ein Fehler des Probes (z. B. geschlossener Index) ist informativ:
  `ann_recall: unavailable`, kein Statuswechsel.
- Referenzmessung 2026-10-30 (35 371 Chunks, `multilingual-e5-base`, 1 Segment):
  `ann_recall=0.835` (167/200, Wilson 95 % CI 0.7773–0.88), 118–243 ms. Bei `k=50`
  (produktive Breite) liegt die Selbst-Recall bei 0.99. Der Default-`doctor` meldet
  für diesen Index daher `DEGRADED`; das ist die Messung, kein Defekt der Vektoren.

## MCP-Sessions

Streamable-HTTP-Sessions liegen **nur im Speicher** des `serve`-Prozesses
(`HttpServletStreamableServerTransportProvider`). Nach einem Neustart – Deployment,
Upgrade, Crash – ist jede vom Client gehaltene `Mcp-Session-Id` ungültig. Der Server
antwortet dann mit HTTP **404**; die Meldung lautet (JSON-RPC-Code `-32603`):

```
Session not found: <alte-session-id>
```

Das ist kein Routing- und kein Auth-Fehler. Der Body ist das serialisierte `McpError`
(Feld `jsonRpcError` mit Code `-32603`, dazu Stacktrace); der Client erkennt den Fall an
HTTP 404 **und** der Meldung `Session not found: <alte-session-id>`. Ein Retry mit
derselben ID kann nicht gelingen; der Client muss **neu `initialize`** senden und den
ursprünglichen Aufruf **einmal** wiederholen. Bei gesetztem `KB_MCP_TOKEN` gilt der
Bearer-Token auch für das neue `initialize`. Alte IDs müssen nicht aufgeräumt werden.

| Property | Env | Default | Bedeutung |
|---|---|---|---|
| `kb.mcp.keep-alive-seconds` | `KB_MCP_KEEP_ALIVE_SECONDS` | `30` | Ping-Intervall pro Session; hält gesunde, aber idle Clients im Sweep-Fenster. `0` = aus |
| `kb.mcp.session-sweep-seconds` | `KB_MCP_SESSION_SWEEP_SECONDS` | `1800` | Sessions ohne Request und ohne offenen Stream werden nach diesem Fenster verworfen. `0` = aus |

Der Sweep ist reine Speicherhygiene; er ersetzt keinen Client-Reconnect. Bei einem 404 mit
gesendeter `Mcp-Session-Id` setzt ein Filter zusätzlich `Mcp-Session-Invalid: true` und
`Retry-After: 0` – Status, Content-Type und Body bleiben unverändert.

Retry-Muster für einen einfachen HTTP-Client:

```js
// Pseudocode: initialize liefert die neue ID im Response-Header.
async function call(url, token, sessionId, payload) {
  const res = await fetch(url, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Accept: "application/json, text/event-stream",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(sessionId ? { "Mcp-Session-Id": sessionId } : {}),
    },
    body: JSON.stringify(payload),
  });
  if (res.status === 404 && res.headers.get("Mcp-Session-Invalid") === "true") {
    return reconnectAndRetry(url, token, payload); // genau einmal
  }
  return res;
}
// reconnect: POST initialize ohne Mcp-Session-Id, neue ID aus dem Header lesen,
// dann notifications/initialized und den fehlgeschlagenen Aufruf mit der neuen ID senden.
```

```bash
# Neue Session (ohne Mcp-Session-Id); ID aus dem Response-Header übernehmen.
SID=$(curl -si -X POST http://127.0.0.1:8080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"curl","version":"0"}}}' \
  | tr -d '\r' | awk -F': ' 'tolower($1)=="mcp-session-id"{print $2}')

# Der zuvor fehlgeschlagene Aufruf, jetzt mit der neuen ID.
curl -sS -X POST http://127.0.0.1:8080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -H "Mcp-Session-Id: $SID" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'
```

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

## Deployment-Preflight

Vor einem rsync/Deployment beider Homes (Quelle und Ziel) den `serve` stoppen und
die Provenienz vergleichen:

```bash
scripts/deploy-check.sh /home/dominik/rag-mcp/data /srv/kb/data
```

Das Skript ruft für beide Homes `doctor` auf und bricht mit Exit 1 ab, wenn
`build_dirty=true`, eine Build-SHA fehlt/abweicht oder der
`corpus_fingerprint` (`chunk_count:document_count:max_document_rev:sha256`)
nicht identisch ist. Ein Build aus einem dirty Worktree wird damit nie als
sauberes Deployment durchgelassen.

## Backup

Voraussetzung: `serve` ist gestoppt, `target/kb.jar` ist gebaut (`mvn package`).

```bash
scripts/kb-backup.sh /backup/kb-2026-10-24
# oder ohne Ziel: $KB_HOME/backup/kb-<UTC-Zeitstempel>
```

Das Skript prüft Jar, DB-Verzeichnis und eine laufende Instanz, ruft
`--kb.mode=backup --kb.backup-dir=…` auf. Bei Derby prüft es `service.properties` und
`seg0` im Ziel; bei H2 entsteht ein ZIP-Archiv. Bei Fehlern bleibt das Teilziel zur
Diagnose stehen.

Manuell (ohne Skript):

```bash
java -jar target/kb.jar --kb.home=./data \
  --kb.mode=backup --kb.backup-dir=/backup/kb-2026-10-24
```

**Derby:** `SYSCS_UTIL.SYSCS_BACKUP_DATABASE` schreibt das Verzeichnis-Backup.
**H2:** `BackupService` nutzt `BACKUP TO` und legt im Ziel `kb.zip` ab. Ein H2-Restore-Drill
ist **noch nicht getestet**; der bestehende `kb-verify-restore.sh` deckt Derby ab. Für H2
bis dahin zusätzlich einen Volume-Snapshot des gesamten `KB_HOME` bei gestopptem Dienst
behalten.

**Online-Backup über die Admin-UI:** Bei aktiviertem Admin startet
`/admin/backups` denselben `BackupService.backup` im laufenden `serve`-JVM und legt
das Backup unter `KB_HOME/backup/kb-<UTC>` ab. Das ist ein konsistenter DB-Snapshot
ohne Lucene; danach ist kein Neustart nötig. Ein H2-In-Memory-Backend schlägt mit
einem sichtbaren `FAILED`-Job fehl. Verify prüft nur Vorhandensein/Form, keinen
Restore.

Regeln:

- **Lucene nicht mitsichern.** Nach einem Restore wird der Index aus der DB neu gebaut.
- `raw/` ist optional. Ohne `raw/` ist nach einem Restore nur der normalisierte Text in
  der DB vorhanden.
- Aufbewahrung: 7 tägliche, 4 wöchentliche Stände. Backups außerhalb von `KB_HOME` oder
  auf ein anderes Medium kopieren.
- Ein Backup ist erst nach einem erfolgreichen Restore-Drill brauchbar.

**Docker:** Volume `kb-data` nur bei gestopptem Container sichern. Entweder der
App-Backup-Modus (`docker compose run --rm kb --kb.mode=backup …`) oder ein
`tar`-Snapshot des Volumes; für ein Online-DB-Backup bei laufendem Container
`/admin/backups` verwenden. Befehle und Restore in ein leeres Volume stehen in
[DOCKER.md](DOCKER.md#persistenz-und-backup).

## Dev→Prod-Sync

Für den regelmäßigen Weg von Entwicklungsdaten nach `kb.intern` gibt es ein
portables Backup-Bundle (`--kb.mode=export`) und den Admin-Upload unter
`/admin/import`. Der eigentliche Swap läuft offline im Container-Entrypoint;
die vorherige DB bleibt unter `backup/pre-import-<UTC>`. Ablauf, Rollback und
Grenzen: [SYNC.md](SYNC.md).

## Restore-Drill (monatlich)

Der Drill kopiert das Backup in ein temporäres Home, prüft Derby mit `status`, baut
Lucene neu und verlangt abschließend `READY`. Echte Daten werden nur gelesen; das
temporäre Home wird per `trap` entfernt. **H2 ist derzeit nicht Teil des Drills.**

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

## Laufzeit-Ingestion

Neue Inhalte im laufenden `serve`-Prozess kommen über das MCP-Tool `kb_ingest` hinzu.
Zwei Schalter steuern das; **beide** müssen `true` sein, sonst fehlen `kb_ingest` und
`kb_ingest_status` in `tools/list` und sind nicht aufrufbar:

| Property | Env-Variable | Default | Wirkung |
|---|---|---|---|
| `kb.admin.enabled` | `KB_ADMIN_ENABLED` | `false` | Admin-Subsystem: `/admin`, Admin-Jobs, Ingest-Dienst im `serve`-JVM |
| `kb.admin.ingest-enabled` | `KB_ADMIN_INGEST_ENABLED` | `false` | gibt `kb_ingest`/`kb_ingest_status` zusätzlich über MCP frei |

- **Geteilte Deployments** (z. B. `kb.intern`) setzen `KB_ADMIN_INGEST_ENABLED=false`.
  Der MCP-Server bietet dann nur die fünf Read-only-Tools (`kb_search`,
  `kb_get_document`, `kb_list_sources`, `kb_stats`, `kb_health`).
- **Ingestion nur auf dem dedizierten Admin-Host:** dort `KB_ADMIN_ENABLED=true` und
  `KB_ADMIN_INGEST_ENABLED=true` (sieben Tools). Ein Full-Rescan blockiert den Index
  mehrere Minuten und darf von beliebigen MCP-Clients nicht auslösbar sein.
- Die Admin-UI (`/admin`) hängt weiterhin nur an `kb.admin.enabled`; das neue Flag
  betrifft ausschließlich die MCP-Tools.
- Voraussetzungen für einen Lauf: ein MCP-Client gegen `http://127.0.0.1:8080/mcp` und
  bei gesetztem `KB_MCP_TOKEN` der Bearer-Token.
- Der Job läuft im selben JVM, asynchron und serialisiert; Start/Ende/Fehler stehen im
  Audit-Log unter `$KB_HOME/logs/`.
- Ein paralleler Aufruf und unbekannte Quellen werden abgelehnt.
- Ein abgebrochener Lauf (Container-Restart, OOM, nativer Crash) hinterlässt eine
  Spring-Batch-Execution im Status `STARTED`. `serve` markiert solche Executions beim
  Start und vor jedem `kb_ingest` als `FAILED`; sonst würde „An ingest job is already
  running“ jeden weiteren Lauf dauerhaft blockieren. Der Grund steht in `logs/kb.log`.
- Kein separater `batch`-Prozess gegen denselben Lucene-Index, auch nicht mit H2.
- `source` weglassen, um alle aktivierten Quellen zu verarbeiten; `full_rescan` erzwingt
  einen vollständigen Lauf.

## Index neu bauen

Nötig nach Restore, Dimensionswechsel des Embedding-Modells, Lucene-Fehler oder
Drift (`index_lag`). Vorher Daemon stoppen.

```bash
java -jar target/kb.jar --kb.home=./data --kb.mode=rebuild-index
```

Der Rebuild liest Chunks und gecachte Embeddings aus der Datenbank (Derby oder H2) und
tauscht das Lucene-Verzeichnis atomar. Ohne verfügbares Modell wird ohne Vektoren
indiziert; Keyword-Suche bleibt vollständig, Hybrid fällt auf Keyword zurück.

## Ingest-Scheduler (opt-in)

Ohne `kb.ingest.schedule.cron` gibt es keinen Scheduler. Ist ein Cron gesetzt, startet
`serve` denselben guarded Ingest-Job wie `kb_ingest`: ein Job gleichzeitig, kein
`full-rescan`, Abbruch nach `kb.ingest.schedule.max-runtime-minutes` (Default 120).
Freshness und Fehler stehen als `last_ingest_*`/`next_run` in `status`, `kb_health`,
`/actuator/health` und `/status`. Voraussetzung ist `kb.admin.enabled=true`; fehlt es,
wird der Lauf als `SKIPPED` verbucht. Alternative: externer Timer plus
`--kb.mode=batch` (dann muss `serve` für den Lauf gestoppt werden).

## Retention und Garbage Collection

> **Stand 2026-11-08:** Die `--kb.retention.*`-Flags sind in diesem Build
> **nicht implementiert**. `doctor` meldet derzeit keine Raw-GC/Query-Log-
> Retention, und die folgenden Befehle sind Zielbild, nicht aktuelles
> Verhalten. Nur `metric_snapshot` hat eine Retention. Siehe
> [SEARCH.md](SEARCH.md#online-metriken).

Raw-Blobs sind content-addressed und werden beim Re-Ingest nicht überschrieben; ohne GC
wächst `$KB_HOME/raw` monoton. `doctor` berechnet deshalb den Referenzabgleich gegen
`document.raw_path` (alle Status) und `document_asset.blob_path` und meldet zusätzlich
`query_log`-Alter und -Umfang. Standard ist Dry-Run:

```bash
# Bericht (read-only)
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor

# Raw-GC anwenden
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor --kb.retention.raw-dry-run=false

# Query-Log-Retention anwenden (Default-Fenster 180 Tage)
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor \
  --kb.retention.query-log-dry-run=false --kb.retention.query-log-days=180
```

Sicherheitsregeln: Blobs innerhalb der Schonfrist (`raw-grace-hours`, Default 24) werden
nie gelöscht; `DELETED`/`DISABLED`-Dokumente halten ihre Blobs für einen Restore; bei
leerer Dokumenttabelle wird das Löschen verweigert. `query-log-days=0` deaktiviert die
Retention. Nach dem Löschen beschreiben `kb_stats` und die Online-Perzentile nur noch das
aufbewahrte Fenster. Details und Flags: [USAGE.md](USAGE.md#retention-und-garbage-collection).

## Quellen-Name bereinigen

`source.name` ist der öffentliche Schlüssel für `--kb.source`, Admin-Jobs und MCP; Namen
müssen deshalb global eindeutig sein. Die DB-Constraint bleibt `(kind,name)`. Ein
Altbestand mit zwei Zeilen gleichen Namens wird nicht mehr stillschweigend ausgewählt:
`findByName` meldet den mehrdeutigen Zustand mit einem Verweis hierher.

1. Alle Modi auf dem betroffenen `KB_HOME` stoppen (`serve`, `batch`, `rebuild-index`, …).
2. Backup erstellen, siehe [Backup](#backup).
3. Betroffene Zeilen mit Derby-`ij` gegen `$KB_HOME/derby/kb` prüfen und eine Zeile
   umbenennen:

   ```bash
   ij
   ij> connect 'jdbc:derby:/pfad/zu/data/derby/kb';
   ij> SELECT id, kind, name FROM source WHERE name = 'docs';
   ij> UPDATE source SET name = 'docs-html' WHERE id = 42;
   ij> exit;
   ```

4. `serve` bzw. den nächsten Modus neu starten.

Danach ist der Name wieder eindeutig. Die Umbenennung ändert den öffentlichen Schlüssel:
Skripte, Zeitpläne und Jobs, die den alten Namen verwenden, müssen angepasst werden. Für
H2 gilt dasselbe Vorgehen über die H2-Konsole; die Anwendung prüft die Eindeutigkeit
unabhängig vom Backend.

## Schema-Upgrade

`schema_version` steht auf **8**. Bei jedem Start laufen additive, idempotente
`ensure*`-Schritte: Sie ergänzen fehlende Tabellen und Spalten (`admin_job`,
`skipped_item`, die `query_log`-Answerability-Spalten, `chunk.source_line_*`/
`presentation`, `document_asset` inklusive `description` für Diagrammtexte und
`metric_snapshot`); fehlende Seitenbereiche (`chunk.page_from`/`page_to`) werden
nachgefüllt. `schema_version` zeichnet danach **8** auf.
Ein allgemeines Migrationswerkzeug für künftige
Versionen fehlt weiterhin; `DatabaseBootstrap` bricht **fail-fast** ab, wenn die gespeicherte
Version neuer als das Binary ist.

1. Daemon stoppen und Backup erstellen (siehe oben).
2. Neues Jar einspielen.
3. `status`/`doctor` starten. Bei einer neueren Version startet die Anwendung nicht und nennt
   die erwartete/gefundene Version.
4. Bei Fehlschlag: altes Jar und Backup zurückrollen; keine manuellen Schemaänderungen.
5. Nach erfolgreichem Start: `rebuild-index`, falls sich Parser, Chunker oder
   Embedding-Dimension geändert haben. Für bereits vorhandene Chunk-Seitenfelder genügt
   `rebuild-index` (kein Re-Ingest, kein Re-Embedding).

## Einzelinstanz und Diagnose

| Symptom | Ursache | Maßnahme |
|---|---|---|
| `XSDB6` / Boot-Fehler „another instance is running“ | zweiter Prozess auf demselben `KB_HOME` | anderen Prozess beenden; `instance.json` und `.kb.lock` nicht manuell löschen, solange der Prozess lebt |
| `DEGRADED`, `index_lag=true` | DB und Lucene divergieren | `rebuild-index`; bei `PENDING`-Dokumenten vorher `batch` |
| `DOWN`, `derby: unreachable` | falscher Pfad, kaputte DB, Lock | `kb.db.url`/`KB_HOME` prüfen, `logs/derby.log`, Einzelinstanz |
| H2-Datei gesperrt / `Database may be already in use` | zweiter Prozess auf demselben Home | anderen `serve`/`batch` stoppen; `AUTO_SERVER` ersetzt keinen Lucene-Writer |
| H2 leer nach Umstellung | `KB_DB_URL` zeigt auf neues Home | H2 frisch ingestieren; es gibt keine Derby→H2-Migration |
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
Daemon `kb_ingest` im selben JVM verwenden; der Daemon muss dafür nicht gestoppt werden.
Ein separater `batch`-Prozess bleibt ausgeschlossen.

### ANN-Self-Recall und gelöschte Vektoren

Ein Full-Rescan löscht und ersetzt Chunks; die alten Vektoren bleiben bis zum
Segment-Merge im Vektorfeld. Der Probe sampelt deshalb **nur Live-Dokumente**
(`LiveDocs`-Prüfung pro Leaf). Ohne diesen Filter meldet ein frisch rescanter
Index fälschlich ~0,81 statt 0,99, weil gelöschte Chunks sich selbst nie
zurückliefern können. Gemessen nach dem `ibm-zos`-Rescan: 0,81 → 1,00.

## Kapazität

Read-only-Messung des Suchkerns mit `--kb.mode=load-test`: mehrere Threads rufen den
echten `SearchService` in-process auf (Top-8, Snippet-Budget 300, Default `hybrid`),
Warmup 5 Queries, danach `kb.load.queries` Suchen verteilt auf `kb.load.clients`
Threads. Der Modus nimmt den normalen Instanz-Lock, schreibt
`$KB_HOME/eval/load-test.md` und ändert keine Defaults, Thread-Zahlen oder
Cache-Größen. Achtung: jeder Messaufruf läuft durch den echten `SearchService` und
schreibt eine `query_log`-Zeile (plus 5 Warmup-Zeilen). Ein Lasttest verfälscht
damit `query_count`, die Verdict-Füllrate und jede spätere `pi`-Stichprobe; für
saubere Messungen ein separates `KB_HOME` verwenden.

```bash
KB_HOME=/home/dominik/rag-mcp/data java -jar target/kb.jar \
  --kb.mode=load-test --kb.load.clients=8 --kb.load.queries=40
```

Messung 2026-10-31, IBM-Korpus im Dev-Datenverzeichnis (`multilingual-e5-base`,
ONNX-Threads 2, Query-Cache 256, 4-Kern-Host). Drei Läufe je Variante; angegeben ist
der Median, in Klammern die Spanne.

| Lauf | verschiedene Fragen | qps | p50 | p95 | p99 | Fehler | Embedding-Anteil |
|---|---|---|---|---|---|---|---|
| Default-Liste (8 Fragen, zyklisch) | 8 | **51,8** (48,7–53,8) | 79 ms (79–90) | 337 ms (320–344) | 400 ms (371–415) | 0 | 20–24 % |
| 40 IBM-Goldfragen (`--kb.load.query-file`) | 40 | **25,7** (23,8–32,6) | 268 ms (215–302) | 503 ms (382–520) | 528 ms (423–569) | 0 | 48–51 % |

Der Einzellauf des Befehls oben (letzter Lauf) ergab 50,57 qps, p50 86 ms, p95 342 ms,
p99 365 ms, 0 Fehler, Embedding-Anteil 21 %. Rohbericht:
`$KB_HOME/eval/load-test.md` (jeder Lauf überschreibt ihn).

### Interpretation

- **Der Audit-Wert ist in-process nicht reproduzierbar.** Die Beobachtung von außen
  (8 parallele MCP-Aufrufe, Wand 2,9 s, p95 2,5–2,9 s, ~2,7 qps) steht 24–33 qps
  (kalt) bzw. 49–54 qps (warm) und p95 ≤ 0,52 s im Suchkern gegenüber.
- **Kein einzelner Engpass.** Bei 40 verschiedenen Fragen teilt sich die Zeit etwa
  hälftig: Query-Embedding (ONNX) 48–51 %, Rest (Lucene, Answerability, Query-Log)
  49–52 %. Weder ONNX noch Lucene dominiert allein.
- **Wiederholte Fragen sind billiger.** Der 256er-Query-Vektor-Cache senkt den
  Embedding-Anteil auf 20–24 % und verdoppelt den Durchsatz (25,7 → 51,8 qps).
  Kalte Inferenz kostet, ist aber nicht die einzige Ursache.
- **Die Lücke liegt außerhalb von `SearchService`.** Der Load-Test misst weder
  MCP-JSON-Rendering noch Highlight-/Snippet-Aufbau noch HTTP. Der nächste Schritt
  wäre die Messung dieser Schicht, nicht eine Optimierung des Suchkerns.

### Grenze

- Belastbare Aussage: **8 gleichzeitige Clients, ~26 qps kalt / ~52 qps warm,
  p95 ≤ 0,52 s, 0 Fehler** auf diesem Host. Das ist die gemessene Kapazität des
  Suchkerns, keine Zusage für den MCP-Pfad.
- Oberhalb von 8 Clients und für den MCP-/HTTP-Pfad gibt es keine Messung; eine
  Warteschlange mit 503 ist nicht implementiert.
- Für kalte Messungen eine Query-Datei mit mindestens so vielen verschiedenen Fragen
  wie Suchen verwenden (`--kb.load.query-file`); sonst greift der Query-Cache.
