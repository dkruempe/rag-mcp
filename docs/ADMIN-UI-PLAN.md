# Admin-UI-Plan: Betrieb über eine Weboberfläche

**Stand:** 2026-10-26
**Status:** Phase 0–2 umgesetzt; Phase-3-Kern (Session, Audit, Job-Wiederholen) umgesetzt. OIDC/Reverse-Proxy und Docker-Sidecar bleiben optional.
**Bezug:** [USABILITY-ROADMAP.md](USABILITY-ROADMAP.md) · [DOCKER.md](DOCKER.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [LATENCY.md](LATENCY.md)
**Ziel:** Im Docker-Betrieb alle routine- und administrationsrelevanten Aktionen über
die laufende Weboberfläche ausführen, ohne für jeden Lauf `java -jar … --kb.mode=…`
mit anderen Parametern zu starten.

## 1. Zielbild

Der Container startet weiterhin **einmal** im Modus `serve`. In diesem Prozess laufen:

- Web-UI unter `/`
- MCP unter `/mcp`
- Admin-UI unter `/admin`
- Admin-Jobs asynchron im selben JVM

Der Benutzer kann danach über die UI:

- Quellen ansehen, anlegen, bearbeiten, aktivieren/deaktivieren
- Ingestion starten (eine Quelle oder alle, incremental/full rescan)
- Index neu bauen
- Backup erstellen und prüfen
- `retry-failed` ausführen
- Preflight/Preview ausführen
- Evaluationen starten und Berichte ansehen
- laufende Jobs sehen, Logs lesen und abbrechen
- Status, Index-Lag, Fortschritt und letzte Läufe sehen

Die CLI bleibt für CI, Automatisierung und Notfälle erhalten. Die UI ist die
primäre Betriebsoberfläche, nicht der einzige Weg.

## 2. Wichtige Grenze: Container vs. Anwendung

Die UI kann **Jobs und Anwendungsaufgaben** starten und stoppen. Sie kann den
Docker-Container nicht starten, wenn dieser bereits gestoppt ist — dann läuft kein
HTTP-Server.

- Container-Start/-Stop: Docker Compose, Docker Desktop, Systemd oder eine
  Container-Plattform.
- Container-Neustart: `restart: unless-stopped` plus Healthcheck.
- Optional später: ein separater Management-Sidecar mit Docker-Socket und
  allowlisteten Aktionen. **Nicht Standard**, weil Docker-Socket-Zugriff
  praktisch Root auf dem Host bedeutet.

„Alles über die Weboberfläche“ heißt in diesem Plan daher:
**Ingestion, Index, Backup, Eval, Quellen und Diagnose**, nicht der Docker-Daemon.

## 3. Ist-Stand

Vorhanden:

- `serve` startet Web-UI und MCP im selben JVM.
- `AdminIngestService` startet `ingestJob` asynchron über einen eigenen
  `TaskExecutorJobLauncher`.
- `JobExplorer` liefert Job-Historie.
- `IngestProgressTracker` und Dashboard zeigen Fortschritt/ETA.
- `ModeRunner` kapselt `batch`, `rebuild-index`, `backup`, `eval`, `retry-failed`,
  `preflight`, `preview`, `status`, `doctor`.
- `BackupService`, `EvalRunner`, `PreflightService`, `IndexMaintenanceService`,
  `DocumentRepository`, `SkippedItemRepository` sind wiederverwendbare Services.
- Docker-Compose startet `serve`, setzt `KB_ADMIN_ENABLED=true` und bindet den
  Port standardmäßig nur an Loopback.

Fehlt:

- Admin-Authentifizierung für die Web-UI.
- Ein gemeinsamer Job-Service für alle Aufgabentypen.
- Admin-Seiten und Formulare.
- Cancel/Stop.
- Persistente Job-Historie außerhalb von Spring Batch.
- Quellen-CRUD.
- Backup-/Eval-/Preflight-Seiten.
- Schreibschutz gegen parallele Jobs.
- Audit-/Sicherheitskonzept für mutierende Web-Aktionen.

## 4. Zielarchitektur

```text
Browser
  │  HTTPS / HTTP (loopback oder Reverse Proxy)
  ▼
Spring MVC
  ├── /              read-only Dashboard/Suche/Dokument
  ├── /admin         Admin-UI (Login, Formulare, Job-Details)
  ├── /api/admin     JSON für Polling/Status
  └── /mcp           MCP (bestehender Token-Filter)
        │
        ▼
AdminJobService  ──────────────┐
  ├── AdminAuth / Audit        │
  ├── JobRegistry              │
  ├── JobExecutor (virtual)    │
  └── Cancel/Stop              │
        │                      │
        ├── AdminIngestService ─┴── ingestJob (Spring Batch)
        ├── IndexMaintenanceService ─ rebuild
        ├── BackupService ─────────── backup
        ├── EvalRunner ────────────── eval
        ├── PreflightService ──────── preflight/preview
        └── Repository-Services ───── retry-failed/source CRUD
```

Alle schreibenden Aktionen laufen im **selben JVM** wie Derby/H2 und Lucene. Es gibt
keinen zweiten Batch-Container gegen dasselbe `/data`-Volume.

## 5. Job-Modell

Neuer Service `AdminJobService` mit einem einheitlichen Modell:

```text
AdminJob
  id            UUID
  type          INGEST | REBUILD_INDEX | BACKUP | EVAL |
                RETRY_FAILED | PREFLIGHT | PREVIEW | SOURCE_TEST
  status        QUEUED | RUNNING | COMPLETED | FAILED | CANCELLED
  params        typabhängig, validiert
  createdAt     Instant
  startedAt     Instant
  finishedAt    Instant
  message       letzter Zustand/Fehler
  executionId   Spring-Batch-ID, falls vorhanden
  progress      processed/total/unit/ETA
  createdBy     Admin-Benutzer
```

Regeln:

- **Ein mutierender Job gleichzeitig.** Ein zweiter Start wird mit HTTP 409 und
  Verweis auf den laufenden Job abgelehnt. Optional später eine Queue.
- Read-only-Aufgaben wie Preflight können nur laufen, wenn kein mutierender Job
  aktiv ist, damit Derby nicht parallel belastet wird.
- Lange Aufgaben laufen auf virtuellen Threads; der HTTP-Request kehrt sofort zurück.
- `CANCELLED` ist kooperativ: Spring Batch über `JobOperator.stop`, eigene Schleifen
  prüfen ein `cancelRequested`-Flag pro Dokument/Chunk/Datei.
- Fehler werden als `FAILED` mit kurzer, sicherer Meldung gespeichert; Stacktraces
  bleiben im Log.

### Job-Typen und Dienste

| Typ | Dienst | Parameter | Fortschritt |
|---|---|---|---|
| `INGEST` | `AdminIngestService` / `ingestJob` | `source`, `fullRescan` | Dokumente, Chunks (vorhandener Tracker) |
| `REBUILD_INDEX` | `IndexMaintenanceService.rebuild` | keine | Chunks |
| `BACKUP` | `BackupService.backup` | Zielname optional | Dateien/Bytes |
| `EVAL` | `EvalRunner.runAndWrite` | Set, Modus, TopK | Fragen |
| `RETRY_FAILED` | `DocumentRepository`, `SkippedItemRepository` | Quelle optional | Dokumente |
| `PREFLIGHT` | `PreflightService.inspect` | Quelle, Limit | Dokumente |
| `PREVIEW` | `PreflightService.inspect` | Quelle, Limit, Chunk-Preview | Dokumente |
| `SOURCE_TEST` | Connector `discover`/`probe` | Quelle | optional |

`ModeRunner` bleibt bestehen, ruft aber dieselben Services auf. Die Web-UI ruft
**nie** `ModeRunner` oder `System.exit` auf.

## 6. Admin-UI-Seiten

### `/admin` — Übersicht

- Runtime-Status und Index-Lag
- aktiver Job mit Phase, Fortschritt, ETA, Cancel
- Schnellaktionen:
  - Ingest starten
  - Index neu bauen
  - Backup erstellen
  - Retry failed
  - Preflight/Preview
  - Evaluation starten
- Quellenübersicht mit letztem Sync
- letzte Jobs und Backups
- Audit-Hinweis: alle Aktionen werden protokolliert

### `/admin/jobs` und `/admin/jobs/{id}`

- laufende und historische Jobs
- Typ, Status, Parameter, Start/Ende, Dauer
- Fortschrittsbalken, Rate, ETA
- Log-Ausschnitt (ring buffer, keine beliebigen Dateipfade)
- Cancel-Button bei laufenden Jobs
- Wiederholen/„nochmal starten“ mit denselben validierten Parametern

### `/admin/sources`

- Liste mit Name, Kind, Produkt, Lizenz, Enabled, letzter Sync
- Anlegen/Bearbeiten/Deaktivieren
- Test/Discovery ohne Schreiben
- „Diese Quelle ingestieren“
- **Voraussetzung:** Quellen-Autorität ist geklärt (siehe §10).

### `/admin/backups`

- Backup erstellen
- vorhandene Backups listen (Name, Zeit, Größe)
- Verify/Restore-Drill anstoßen
- Restore selbst bleibt zunächst CLI-only oder braucht eine sehr deutliche
  Bestätigung und einen gestoppten Job.

### `/admin/evals`

- Set aus Allowlist wählen (`questions-ibm.yaml`, `questions-ibm-chunking.yaml`,
  `questions.yaml`)
- Modus (`keyword`, `hybrid`, `vector`), TopK
- Lauf starten, Fortschritt, Bericht/Diagnostics öffnen
- letzte Läufe mit Recall/MRR/p95

### `/admin/settings`

- read-only: DB-URL, Index-Pfad, Embedding-Modell, aktive Features
- Änderungen an sicherheitsrelevanten Einstellungen nur über Umgebungsvariablen
  und Neustart, nicht über die UI.

## 7. HTTP-Endpunkte

HTML:

```text
GET  /admin
GET  /admin/jobs
GET  /admin/jobs/{id}
POST /admin/jobs
POST /admin/jobs/{id}/cancel
GET  /admin/sources
POST /admin/sources
POST /admin/sources/{id}
POST /admin/sources/{id}/test
POST /admin/sources/{id}/ingest
GET  /admin/backups
POST /admin/backups
POST /admin/backups/{name}/verify
GET  /admin/evals
POST /admin/evals
GET  /admin/settings
```

JSON (für Polling, kein separater SPA-Client):

```text
GET  /api/admin/status
GET  /api/admin/jobs
GET  /api/admin/jobs/{id}
GET  /api/admin/jobs/{id}/progress
GET  /api/admin/backups
GET  /api/admin/evals
```

Alle mutierenden Endpunkte:

- nur `POST`
- CSRF-Token
- validierte Parameter
- Audit-Eintrag
- `303 See Other` zurück auf die Detailseite
- keine Dateipfade, Shell-Kommandos oder SQL aus Request-Daten

## 8. Sicherheit

Die aktuelle Web-UI ist read-only und unauthentifiziert. Mit mutierenden Aktionen
ist das nicht mehr akzeptabel.

Empfehlung:

- `spring-boot-starter-security`
- Form-Login mit einem Admin-Benutzer aus der Umgebung:
  - `KB_ADMIN_USER`
  - `KB_ADMIN_PASSWORD` (oder `KB_ADMIN_PASSWORD_HASH` mit BCrypt)
- Session-Cookie: `HttpOnly`, `SameSite=Lax`, bei TLS `Secure`
- CSRF standardmäßig aktiv
- `/admin/**` und `/api/admin/**` nur für Rolle `ADMIN`
- `/mcp` behält seinen separaten Bearer-Token-Filter
- Admin standardmäßig **aus** (`KB_ADMIN_ENABLED=false`)
- Wenn Admin aktiviert ist und kein Passwort gesetzt ist:
  - Start abbrechen, wenn der Port nicht ausschließlich an Loopback gebunden ist
  - oder mit klarer Warnung nur Loopback erlauben

Weitere Leitplanken:

- Audit-Log `kb.admin.audit` mit Benutzer, Aktion, Parametern, Ergebnis, Dauer
- keine Docker-Socket-Mounts im Standard
- keine freie Shell, kein `Runtime.exec`
- Eval-/Backup-Pfade nur aus Allowlist bzw. festen Verzeichnissen
- Rate-Limit für Login und Job-Start
- Restore/Full-Rescan nur mit expliziter Bestätigung
- Logs redigieren Token, Passwörter, Authorization-Header

## 9. Docker-UX

Ziel: `docker compose up -d` genügt.

Compose-Erweiterung:

```yaml
environment:
  KB_HOME: /data
  KB_MODE: serve
  KB_ADMIN_ENABLED: "true"
  KB_ADMIN_USER: "${KB_ADMIN_USER:-admin}"
  KB_ADMIN_PASSWORD: "${KB_ADMIN_PASSWORD:?set KB_ADMIN_PASSWORD}"
  KB_MCP_HOST: "0.0.0.0"
  KB_MCP_TOKEN: "${KB_MCP_TOKEN:-}"
ports:
  - "127.0.0.1:8080:8080"
volumes:
  - kb-data:/data
restart: unless-stopped
```

- Ein Container, ein `/data`, keine parallelen Batch-Container.
- Backups liegen unter `/data/backup` und überleben Container-Neustarts.
- Healthcheck bleibt `/actuator/health`.
- Die Admin-UI ist unter `http://127.0.0.1:8080/admin` erreichbar.
- Für Remote-Zugriff: Reverse Proxy mit TLS und Authentifizierung; nicht den
  Port ungefiltert veröffentlichen.

## 10. Voraussetzungen im Datenmodell

### Quellen-Autorität

Die UI darf Quellen nur bearbeiten, wenn sie nach einem Neustart nicht wieder aus
YAML überschrieben werden. Nötig:

- YAML nur als Bootstrap für noch nicht vorhandene Quellen
- danach Derby/H2 autoritativ
- optional `managed_by` (`yaml`/`ui`) und `updated_at`
- `SourceRegistrar` entsprechend anpassen
- Test: UI-Änderung überlebt Neustart

### Job-Historie

Phase 1 kann die Historie im Speicher halten (überlebt keinen Neustart). Für
Belastbarkeit:

```sql
CREATE TABLE admin_job (
  id             VARCHAR(36) PRIMARY KEY,
  type           VARCHAR(32) NOT NULL,
  status         VARCHAR(16) NOT NULL,
  params_json    VARCHAR(4000),
  execution_id   BIGINT,
  message        VARCHAR(1000),
  created_by     VARCHAR(200),
  created_at     TIMESTAMP NOT NULL,
  started_at     TIMESTAMP,
  finished_at    TIMESTAMP
);
```

Schema-Version erhöhen und idempotent migrieren. Spring-Batch-`JobExecution`
bleibt die Detailquelle für Ingestion.

## 11. Umsetzungsphasen

### Phase 0 — Fundament (1–2 Tage)

- Quellen-Autorität korrigieren (YAML überschreibt UI/DB nicht mehr).
- `AdminJobService` + `JobRegistry` + einheitliches Fortschrittsmodell.
- Bestehende Services aus `ModeRunner` herauslösen, sodass CLI und UI dieselben
  Codepfade nutzen.
- Tests für Zustandsmaschine und Ein-Job-Lock.

**Akzeptanz:** Zwei mutierende Jobs werden nie parallel gestartet; CLI funktioniert
unverändert.

### Phase 1 — Admin-UI-Kern (3–5 Tage)

- Spring Security, Login, CSRF, Audit.
- `/admin`-Übersicht und `/admin/jobs/{id}`.
- Aktionen: Ingest, Rebuild, Backup, Retry failed.
- Fortschritt, Logs, Cancel.
- Docker-Compose-Variablen und Doku.

**Akzeptanz:** `docker compose up -d` → Login → Ingest/Rebuild/Backup ohne CLI;
Status und Fehler sichtbar; Cancel möglich.

### Phase 2 — Quellen, Eval, Preflight (3–4 Tage)

- Quellen-CRUD mit Test/Discovery.
- Preflight/Preview.
- Eval-Seite mit Allowlist und letzten Berichten.
- Backup-Liste/Verify.
- Persistente `admin_job`-Historie.

**Akzeptanz:** Quelle anlegen → testen → ingestieren; Eval starten und Bericht
öffnen; Backups listen und prüfen.

### Phase 3 — Härtung und Komfort (2–3 Tage)

- Session-Timeout, Login-Rate-Limit, Audit-Ansicht.
- „Job wiederholen“, Filter/Suche in Job-Historie.
- Optional: OIDC/Reverse-Proxy-Integration.
- Optional: separater Management-Sidecar für Container-Aktionen (nur mit
  ausdrücklicher Entscheidung und Docker-Socket-Risiko).

## 12. Teststrategie

- Unit: `AdminJobService` (Queue/Lock/Cancel/Fehler), Parameter-Validierung.
- MockMvc: Login, 401/403, CSRF, Formulare, Redirects, Job-Start mit Fake-Runner.
- Integration: Ingest über `AdminIngestService` mit Test-DB; Progress-Tracker.
- Security: Admin disabled → keine Admin-Routen; falsches Passwort; CSRF fehlt;
  manipulierte Parameter.
- Docker-Smoke: Compose up, Login, Preflight ausführen, Status prüfen.
- Regression: bestehende 387 Tests inklusive 1 opt-in PDF-Audit bleiben grün.

## 13. Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Admin-UI ohne Auth öffentlich | Jeder kann Ingestion/Restore auslösen | Admin default aus, Security verpflichtend, Loopback-Bindung |
| Parallele Jobs auf Derby | Locks/Corruption-ähnliche Fehler | Ein mutierender Job, zentraler Lock |
| Lange Jobs blockieren HTTP | UI wirkt tot | Asynchron, Fortschritt pollen |
| Cancel bleibt hängen | Job läuft weiter | Kooperative Checks, Status „cancelling“ |
| YAML überschreibt UI-Quellen | Änderungen verschwinden | Quellen-Autorität vor UI-CRUD |
| Docker-Socket im Container | Root auf Host | Nicht Standard, separater Sidecar nur optional |
| Restore zerstört Daten | Datenverlust | Restore CLI-only oder starke Bestätigung + Backup |
| Log-/Pfad-Injection | Datenleck/Path Traversal | Allowlists, keine freien Pfade |
| Eval-/Backup-Pfade beliebig | Dateisystemzugriff | Feste Verzeichnisse, Allowlist |

## 14. Bewusst nicht enthalten

- Kein SPA/React/npm-Build.
- Kein Docker-Socket im Standard-Container.
- Keine freie Shell oder SQL-Konsole.
- Keine parallelen Ingestion-Jobs.
- Kein automatischer Modell-Download aus der UI (Phase 3+).
- Kein Restore ohne explizite, verlangsamte Bestätigung.

## 15. Definition of Done

- [x] `docker compose up -d` startet `serve`; `/admin` ist nach Login erreichbar.
- [x] Ingest, Rebuild, Backup, Retry failed, Preflight und Eval lassen sich über
      die UI starten.
- [x] Laufender Ingest/Rebuild zeigt Fortschritt, Rate und ETA; Backup/Eval zeigen
      Status und Meldung, solange sie keine chunk-/fragenbasierte Fortschrittsquelle haben.
- [x] Ein zweiter mutierender Job wird abgelehnt (HTTP 409).
- [x] Cancel funktioniert kooperativ; Batch-Ingest und Rebuild reagieren auf Stop/Interrupt.
- [x] Quellen können ohne YAML-Änderung bearbeitet werden und überleben Neustarts.
- [x] Alle mutierenden Aktionen sind authentifiziert, CSRF-geschützt und auditiert.
- [x] Admin ist standardmäßig aus; Loopback ist der Default.
- [x] CLI-Modi bleiben für CI/Notfälle funktionsfähig.
- [x] Tests und Doku sind aktualisiert.
