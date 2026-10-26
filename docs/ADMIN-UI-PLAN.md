# Admin-UI-Plan: Betrieb über eine Weboberfläche

**Stand:** 2026-10-26
**Status:** Phase 0–3 umgesetzt. Offen bleiben nur optionale Punkte: OIDC/Reverse-Proxy, Management-Sidecar, Login-Rate-Limit und Filter in der Job-Historie.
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
- laufende Jobs sehen, Meldung/Detail lesen und abbrechen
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

## 3. Ist-Stand (2026-10-26)

Umgesetzt:

- `serve` startet Web-UI, MCP und Admin-UI im selben JVM.
- `AdminJobService` serialisiert alle Admin-Jobs (auch Preflight/Preview/Eval),
  persistiert die Historie in `admin_job`, bietet „Run again“ und kooperatives
  Cancel für Ingest und Rebuild.
- `ModeRunner` kapselt `batch`, `rebuild-index`, `backup`, `eval`, `retry-failed`,
  `preflight`, `preview`, `status`, `doctor`; CLI und UI nutzen dieselben Services.
- Spring Security mit Form-Login, Session-Timeout, CSRF und Rolle `ADMIN`; alle
  mutierenden Aktionen werden über `kb.admin.audit` protokolliert.
- Seiten `/admin`, `/admin/jobs`, `/admin/jobs/{id}`, `/admin/sources` (inkl.
  New/Edit), `/admin/backups`, `/admin/evals`, `/admin/settings` sowie JSON unter
  `/api/admin/**`.
- Quellen-CRUD (YAML nur Bootstrap), Backup-Liste/Verify, Eval-Allowlist mit
  Berichten, Preflight/Preview und Retry failed.
- Docker-Compose mit Loopback-Port, Pflicht-Passwort, H2-Default, Healthcheck,
  `restart: unless-stopped` und persistentem `/data` inklusive `/data/backup`.

Bewusste Grenzen:

- Kein Start/Stop des Docker-Containers aus der UI; das bleibt Docker Compose,
  Docker Desktop, systemd oder der Container-Plattform vorbehalten.
- Restore und Restore-Drill bleiben CLI-only.
- Backup und Eval zeigen Status und Meldung, aber keinen dokument- bzw.
  fragenbasierten Fortschritt. Cancel ist dort kooperativ und greift erst nach
  dem laufenden Backup-/Eval-Schritt.
- Keine Log-Ansicht; die Job-Seite zeigt Meldung und Detailfeld statt eines
  Log-Ringpuffers.
- Kein OIDC/Reverse-Proxy und kein Docker-Sidecar im Standard.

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
  ├── AdminAudit               │
  ├── Job-State + Executor     │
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

- **Ein Admin-Job gleichzeitig.** Das gilt auch für Preflight/Preview/Eval, weil
  sie dieselbe DB und denselben Index belasten. Ein zweiter Start wird mit
  HTTP 409 und Verweis auf den laufenden Job abgelehnt.
- Lange Aufgaben laufen auf virtuellen Threads; der HTTP-Request kehrt sofort zurück.
- `CANCELLED` ist kooperativ: Spring Batch über `JobOperator.stop`, der Rebuild
  prüft den Interrupt pro Batch, Ingest und Rebuild reagieren auf Stop/Interrupt.
  Backup und Eval können erst nach dem laufenden Schritt stoppen.
- Fehler werden als `FAILED` mit kurzer, sicherer Meldung gespeichert; Stacktraces
  bleiben im Log.
- `params_json` enthält nur die für den Typ erlaubten Schlüssel (Allowlist in
  `AdminJobService.PARAMETERS`). CSRF-Token, unbekannte Formularfelder und
  versehentlich mitgesendete Geheimnisse werden verworfen. `retry` parst die
  gespeicherten Parameter erneut und wendet dieselbe Allowlist an.
- Eine Job-Zeile, die nach einem unsauberen Shutdown noch `QUEUED`/`RUNNING`
  ist, kann über „Cancel“ in den Endzustand `CANCELLED` gebracht werden; ohne
  diesen Fallback bliebe sie dauerhaft als laufend sichtbar.

### Fortschritt und Abbruchgrenzen

- `INGEST` übernimmt den Fortschritt des `IngestProgressTracker` nur, wenn die
  `jobId` des Snapshots zur Spring-Batch-`execution_id` des Jobs passt.
- `REBUILD_INDEX` übernimmt nur einen Rebuild-Snapshot (`jobId == null`), der
  nach dem Start des Admin-Jobs begonnen hat. Ein parallel laufender Batch-Ingest
  wird dadurch nicht als Rebuild-Fortschritt angezeigt.
- `BACKUP`, `EVAL`, `RETRY_FAILED`, `PREFLIGHT`, `PREVIEW` und `SOURCE_TEST`
  liefern Statusmeldung und ggf. `detail`, aber keine Datei-/Byte-/Fragenzähler.
  Für diese Typen bleibt der Fortschrittsbalken leer.
- Abbruch ist kooperativ: `INGEST` wird über `JobOperator.stop` beendet,
  `REBUILD_INDEX` prüft das Interrupt-Flag. `BACKUP`, `EVAL`, `RETRY_FAILED` und
  Preflight können eine laufende Arbeitseinheit nicht unterbrechen. Sie werden
  sofort als `CANCELLED` markiert, halten den Ein-Job-Slot aber bis zum Ende der
  Operation; ein späteres `COMPLETED` überschreibt den Status nicht.
- Nach einem JVM-Absturz werden verwaiste `QUEUED`/`RUNNING`-Zeilen nicht
  automatisch bereinigt (siehe Cancel-Fallback oben); laufende Spring-Batch-
  Executions müssen wie bisher über die Batch-Metadaten geprüft werden.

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
- aktiver Job mit Phase, Fortschritt, ETA, Meldung und Cancel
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
- Fortschrittsbalken, Rate, ETA (Ingest/Rebuild); Backup/Eval zeigen Status
  und Meldung
- Meldung und Detailfeld (kein Log-Ringpuffer, keine beliebigen Dateipfade)
- Cancel-Button bei laufenden Jobs; bei Backup/Eval kooperativ und erst nach dem
  laufenden Schritt wirksam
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
- Verify anstoßen (Vorhandensein/Form prüfen)
- Restore und Restore-Drill bleiben CLI-only und brauchen einen gestoppten Job

### `/admin/evals`

- Set aus Allowlist wählen (`questions-ibm.yaml`, `questions-ibm-chunking.yaml`,
  `questions.yaml`)
- Modus (`keyword`, `hybrid`, `vector`), TopK
- Lauf starten, Status/Meldung verfolgen, Bericht/Diagnostics öffnen
- letzte Läufe mit Recall/MRR/p95

### `/admin/settings`

- read-only: DB-URL, Index-Pfad, Embedding-Modell, aktive Features
- Änderungen an sicherheitsrelevanten Einstellungen nur über Umgebungsvariablen
  und Neustart, nicht über die UI.

## 7. HTTP-Endpunkte

HTML:

```text
GET  /admin/login
POST /admin/login
POST /admin/logout
GET  /admin
GET  /admin/jobs
GET  /admin/jobs/{id}
POST /admin/jobs
POST /admin/jobs/{id}/cancel
POST /admin/jobs/{id}/retry
GET  /admin/sources
GET  /admin/sources/new
GET  /admin/sources/{id}
POST /admin/sources
POST /admin/sources/{id}/test
POST /admin/sources/{id}/ingest
GET  /admin/backups
POST /admin/backups
POST /admin/backups/{name}/verify
GET  /admin/evals
POST /admin/evals
GET  /admin/evals/{name}/report
GET  /admin/settings
```

Anlegen und Bearbeiten einer Quelle teilen sich `POST /admin/sources`; ein
vorhandenes `id`-Feld aktualisiert den Datensatz. Alle HTML-Formulare senden
`_csrf`; `POST /admin/backups/{name}/verify` antwortet nach dem
POST/Redirect/GET-Muster mit `302` zurück auf die Backup-Liste.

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
- `302 Found` (Spring `redirect:`) zurück auf die Detailseite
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
- Wenn Admin aktiviert ist und weder `KB_ADMIN_PASSWORD` noch
  `KB_ADMIN_PASSWORD_HASH` gesetzt ist, bricht der Start unabhängig von der
  Bindung ab.
- Für Nicht-Loopback-Betrieb gilt zusätzlich: Reverse Proxy mit TLS und Auth;
  der Compose-Port bleibt standardmäßig auf `127.0.0.1`.

Weitere Leitplanken:

- Audit-Log `kb.admin.audit` mit Benutzer, Aktion, Parameter, Ergebnis und Dauer
- keine Docker-Socket-Mounts im Standard
- keine freie Shell, kein `Runtime.exec`
- Eval-/Backup-Pfade nur aus Allowlist bzw. festen Verzeichnissen
- Restore bleibt CLI-only; Full Rescan erfordert eine bewusste Checkbox
- Logs redigieren Token, Passwörter, Authorization-Header

Noch offen (Phase 3): Login-/Job-Start-Rate-Limit, Audit-Ansicht in der UI und
OIDC/Reverse-Proxy-Integration. Full Rescan hat derzeit nur die Checkbox als
Bestätigung, keine zusätzliche Rückfrage.

## 9. Docker-UX

Ziel: `docker compose up -d` genügt.

Compose-Erweiterung:

```yaml
environment:
  KB_HOME: /data
  KB_MODE: serve
  KB_DB_URL: "${KB_DB_URL:-jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE}"
  KB_ADMIN_ENABLED: "true"
  KB_ADMIN_USER: "${KB_ADMIN_USER:-admin}"
  KB_ADMIN_PASSWORD: "${KB_ADMIN_PASSWORD:?set KB_ADMIN_PASSWORD}"
  KB_ADMIN_PASSWORD_HASH: "${KB_ADMIN_PASSWORD_HASH:-}"
  KB_MCP_HOST: "0.0.0.0"
  KB_MCP_TOKEN: "${KB_MCP_TOKEN:-}"
  KB_SESSION_TIMEOUT: "${KB_SESSION_TIMEOUT:-60m}"
ports:
  - "127.0.0.1:8080:8080"
volumes:
  - kb-data:/data
restart: unless-stopped
healthcheck:
  test: ["CMD", "curl", "-fsS", "http://127.0.0.1:8080/actuator/health"]
  interval: 30s
  timeout: 5s
  start_period: 120s
  retries: 5
```

`KB_ADMIN_PASSWORD_HASH` (BCrypt) wird von der Anwendung unterstützt, aber
Compose verlangt wegen der `:?`-Interpolation weiterhin `KB_ADMIN_PASSWORD`.
Für Hash-only-Betrieb `docker run` verwenden oder beide Variablen setzen; bei
gesetztem Hash gewinnt dieser.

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
  id              VARCHAR(36) PRIMARY KEY,
  type            VARCHAR(32) NOT NULL,
  status          VARCHAR(16) NOT NULL,
  params_json     VARCHAR(4000),
  execution_id    BIGINT,
  message         VARCHAR(1000),
  created_by      VARCHAR(200),
  created_at      TIMESTAMP NOT NULL,
  started_at      TIMESTAMP,
  finished_at     TIMESTAMP,
  processed       BIGINT NOT NULL DEFAULT 0,
  total           BIGINT NOT NULL DEFAULT 0,
  unit            VARCHAR(32),
  rate_per_second DOUBLE NOT NULL DEFAULT 0,
  eta_seconds     BIGINT,
  detail          VARCHAR(2000)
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

- Session-Timeout und Audit-Log (`kb.admin.audit`) umgesetzt; Login-Rate-Limit und eine
eigene Audit-Ansichtsseite offen.
- „Job wiederholen“ umgesetzt; Filter/Suche in Job-Historie offen.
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
- Regression: bestehende Testsuite (438 Tests, davon 1 opt-in PDF-Audit) bleibt grün.

## 13. Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Admin-UI ohne Auth öffentlich | Jeder kann Ingestion/Restore auslösen | Admin default aus, Security verpflichtend, Loopback-Bindung |
| Parallele Jobs auf Derby | Locks/Corruption-ähnliche Fehler | Ein Admin-Job, zentraler Lock |
| Lange Jobs blockieren HTTP | UI wirkt tot | Asynchron, Fortschritt pollen |
| Cancel bleibt hängen | Job läuft weiter | Kooperative Checks; Backup/Eval können den laufenden Schritt noch beenden |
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

Die Checkboxen beschreiben den dokumentierten Umfang. Bewusst nicht Teil der
DoD sind: Fortschritt pro Backup-Datei oder Eval-Frage, sofortiges Abbrechen
eines laufenden Backup-/Eval-Schritts, Restore aus der UI, eine Log-Ansicht und
Container-Start/-Stop aus der UI.
