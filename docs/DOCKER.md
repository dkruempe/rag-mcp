---
status: active
updated: 2026-11-07
supersedes: []
---

# Docker-Betrieb

Container-Image für `kb` inklusive Compose-Setup und Gitea-Registry-Deployment.
Maßgeblich bleiben [application.yml](../src/main/resources/application.yml) und der Code;
dieses Dokument beschreibt nur die Verpackung.

## Voraussetzungen

- Docker 24+ mit Compose-Plugin. Compose-Konfiguration und Entrypoint-Syntax wurden
  validiert; der lokale Build konnte in dieser Umgebung mangels `docker.sock`-Berechtigung
  nicht ausgeführt werden.
- Mindestens 4 GB freier Speicher für Image, Lucene und Modelle.
- `JAVA_OPTS`-Default im Image: `-Xms512m -Xmx3g -XX:+UseG1GC`. Der Entrypoint
  ergänzt Crash-Diagnose: `-XX:ErrorFile=$KB_HOME/logs/hs_err_pid%p.log`,
  `-XX:+HeapDumpOnOutOfMemoryError` und `-XX:HeapDumpPath=$KB_HOME/logs`.
- Das Image enthält **kein** ONNX-Modell. Ohne Modell startet `serve` weiterhin,
  Keyword-Suche funktioniert, Hybrid/Vector fällt auf Keyword zurück.

## Image bauen

```bash
SHA="$(git rev-parse --short HEAD)"
DIRTY="$([ -n "$(git status --porcelain)" ] && echo true || echo false)"
docker build -t kb:local \
  --build-arg KB_BUILD_SHA="$SHA" \
  --build-arg KB_BUILD_DIRTY="$DIRTY" \
  --build-arg KB_BUILD_BRANCH="$(git branch --show-current)" \
  --build-arg KB_BUILD_TIME="$(date -u +%Y-%m-%dT%H:%M:%SZ)" .
docker image inspect kb:local --format '{{.Size}}'
```

Der Docker-Build-Kontext enthält kein `.git`; ohne diese Build-Args melden
`/actuator/info`, `kb_health` und `kb_stats` bewusst `build_sha=unknown` und
`build_dirty=true`, damit `scripts/deploy-check.sh` den Build nicht als sauber
durchlässt. Das Maven-Plugin ist nur für lokale/CI-Builds mit `.git` zuständig.

Der Build läuft zweistufig: `maven:3.9-eclipse-temurin-21` baut `target/kb.jar`,
`eclipse-temurin:21-jre` liefert die Laufzeit. Tests laufen im Docker-Build **nicht**
mit (`-DskipTests`); `mvn test` gehört in CI oder vor den Build. Die Runtime läuft als
Benutzer `kb` (UID/GID `10001`), nicht als root.

## Einzelnen Container starten

Named Volume (empfohlen, keine Rechteprobleme auf dem Host):

```bash
docker volume create kb-data
docker run -d --name kb \
  --restart unless-stopped \
  -p 127.0.0.1:8080:8080 \
  -e KB_HOME=/data \
  -e KB_MODE=serve \
  -e KB_MCP_HOST=0.0.0.0 \
  -e KB_ADMIN_ENABLED=true \
  -e KB_ADMIN_PASSWORD='<long-unique-password>' \
  -v kb-data:/data \
  -v "$PWD/documents:/documents:ro" \
  kb:local
```

Ohne `KB_ADMIN_PASSWORD` (oder `KB_ADMIN_PASSWORD_HASH`) bricht der Start bei
aktiviertem Admin bewusst ab. Der Port bleibt auf Loopback. Für einen Zugriff aus
dem LAN bewusst `-p 8080:8080` verwenden, mindestens `KB_MCP_TOKEN` setzen und
einen TLS-Reverse-Proxy davorsetzen.

Bind-Mount stattdessen:

```bash
mkdir -p ./kb-data
sudo chown -R 10001:10001 ./kb-data
docker run -d --name kb -p 127.0.0.1:8080:8080 \
  -e KB_HOME=/data -e KB_MCP_HOST=0.0.0.0 \
  -v "$PWD/kb-data:/data" \
  -v "$PWD/documents:/documents:ro" \
  kb:local
```

Hier bleibt Admin aus (Default). Für `/admin` zusätzlich
`-e KB_ADMIN_ENABLED=true -e KB_ADMIN_PASSWORD='…'` setzen. Bei Bind-Mounts muss
das Host-Verzeichnis dem Container-UID `10001` gehören; sonst scheitert der
Entrypoint beim Anlegen von `logs/`, `lucene/` usw.

### Lokale Dokumente

Das Datenvolume enthält DB, Index, Modelle und Backups — **nicht** automatisch
deine PDFs. Für lokale Handbücher einen separaten, schreibgeschützten Ordner
einbinden:

```yaml
volumes:
  - kb-data:/data
  - ./documents:/documents:ro
```

Host-Layout:

```text
documents/
└── ibm/
    ├── db2/*.pdf
    ├── cics/*.pdf
    ├── cobol/*.pdf
    └── zos/*.pdf
```

Die Quelle zeigt dann auf den **Containerpfad**, nicht auf den Host-Pfad:

```yaml
- kind: PDF_DIR
  name: ibm-db2
  baseUri: /documents/ibm/db2
  licenseTag: IBM_COPYRIGHT
  configJson: '{"product":"db2-luw","version":"11.5","lang":"en","recursive":true}'
```

Fertige Vorlage: [`examples/ibm-manuals-docker.yml`](../examples/ibm-manuals-docker.yml).
Der Container braucht nur Leserechte; `chown 10001:10001` ist für `/documents`
nicht nötig, solange die Dateien für andere lesbar sind (`0644`).

Der Entrypoint legt außerdem einen Kompatibilitäts-Symlink `/app/data ->
KB_HOME` an. Damit funktionieren aus einem Dev-Checkout importierte relative
`baseUri`-Werte wie `./data/ibm/db2` auch im Container, obwohl das Arbeits-
verzeichnis `/app` ist. Für neue Quellen trotzdem absolute Pfade
(`/data/ibm/db2` oder `/documents/ibm/db2`) bevorzugen.

PDFs direkt in den Host-Ordner laden:

```bash
KB_HOME=./documents scripts/download-ibm-manuals.sh all
```

Das `zos`-Set enthält den SQLCODE-Katalog **Db2 12 for z/OS Codes**; das
Sidecar taggt ihn als `product=db2-zos`; `product=db2` bleibt nur Alias für beide Plattformen.

Der Entrypoint legt `derby/`, `h2/`, `lucene/`, `raw/`, `logs/`, `backup/` und `models/`
unter `KB_HOME` an, setzt `KB_MODE` auf `serve`, gibt einmal die effektive DB-URL auf
`stderr` aus und ersetzt sich per `exec` durch Java. `KB_LOG_DB_URL=false` unterdrückt
die Zeile. Argumente werden durchgereicht, z. B.
`docker run --rm -v kb-data:/data kb:local --kb.mode=status`.

### JVM-Crashlogs und ONNX-Grenzen

Ein nativer `SIGSEGV` in `libonnxruntime.so` ist aus Java nicht abfangbar. Der
Entrypoint setzt deshalb `-XX:ErrorFile=$KB_HOME/logs/hs_err_pid%p.log`,
`-XX:+HeapDumpOnOutOfMemoryError` und `-XX:HeapDumpPath=$KB_HOME/logs`; eigene Flags
dieser Art in `JAVA_OPTS` bleiben unverändert. Nach einem Crash liegen
`hs_err_pid*.log` (und bei OOM `java_pid*.hprof`) im Volume unter `/data/logs`.
Heapdumps können mehrere GB groß sein; nach der Analyse löschen.

Zusätzlich begrenzt der Code die ONNX-Werte hart: `threads` ≤ 2 und `batch-size` ≤ 8.
Höhere Werte werden mit einer WARN-Zeile geklemmt, nicht still übernommen. Der
Startup-Selbsttest embedded einen festen kurzen Satz; schlägt Laden oder Inferenz
fehl, fällt die Suche auf Keyword zurück und `/actuator/health`/`kb_health` melden
`DEGRADED` mit `embedding: fallback` statt den Start abzubrechen. Host-native Läufe
können dieselben `-XX`-Flags ergänzen, sind aber nicht davon abhängig.

### Modell nachinstallieren

Das Modell gehört auf das Volume, nicht ins Image:

```bash
docker compose up -d
docker compose cp scripts/download-model.sh kb:/tmp/download-model.sh
docker compose exec -e KB_HOME=/data kb bash /tmp/download-model.sh
```

Danach den Index neu bauen, damit die Vektoren entstehen:

```bash
docker compose stop kb
docker compose run --rm kb --kb.mode=rebuild-index
docker compose start kb
```

Alternativ auf dem Host mit Bind-Mount:

```bash
KB_HOME=./kb-data scripts/download-model.sh
sudo chown -R 10001:10001 ./kb-data/models
```

## Compose

```bash
KB_ADMIN_PASSWORD='<long-unique-password>' docker compose config  # Syntax/Environment
KB_ADMIN_PASSWORD='<long-unique-password>' docker compose up -d --build
docker compose ps
docker compose logs -f kb
docker compose down          # Volume kb-data bleibt erhalten
docker compose down -v       # löscht auch alle Daten inkl. Backup, bewusst!
```

`docker compose config` ohne `KB_ADMIN_PASSWORD` bricht wegen der
`:?`-Interpolation ab; das ist beabsichtigt.

`docker-compose.yml` verwendet standardmäßig:

| Einstellung | Wert |
|---|---|
| Image | `${KB_IMAGE:-kb:local}` |
| Port | `127.0.0.1:8080:8080` |
| Volume | `kb-data:/data` (enthält DB, Index, Modelle, Logs und Backups) |
| Documents | `./documents:/documents:ro` (lokale PDFs/HTMLs, optional) |
| `KB_HOME` | `/data` |
| `KB_MODE` | `serve` |
| `KB_MCP_HOST` | `0.0.0.0` (nur im Container; Host-Port bleibt Loopback) |
| `KB_ADMIN_ENABLED` | `true` (nötig für `kb_ingest` und `/admin`) |
| `KB_ADMIN_USER` | `admin` |
| `KB_ADMIN_PASSWORD` | Pflicht, wenn Admin aktiv ist (`:?`-Interpolation) |
| `KB_ADMIN_PASSWORD_HASH` | optional BCrypt; bei gesetztem Hash gewinnt dieser |
| `KB_SESSION_TIMEOUT` | `${KB_SESSION_TIMEOUT:-60m}` |
| `KB_DB_URL` | Derby unter `/data/derby/kb` (Default); H2 optional |
| `KB_MCP_TOKEN` | leer = keine Token-Prüfung |
| `restart` | `unless-stopped` |
| Healthcheck | `curl -fsS /actuator/health`, Intervall 30 s, Startphase 120 s |

Überschreiben ohne Dateiänderung:

```bash
export KB_ADMIN_PASSWORD="$(openssl rand -base64 32)"
KB_IMAGE=registry.example.org/team/kb:1.2.3 docker compose up -d
KB_MCP_TOKEN="$(openssl rand -hex 32)" docker compose up -d
```

`KB_ADMIN_PASSWORD` muss beim ersten Start gesetzt sein und sollte lang und
einmalig sein:

```bash
export KB_ADMIN_PASSWORD="$(openssl rand -base64 32)"
echo "Admin password: $KB_ADMIN_PASSWORD"   # sicher verwahren
docker compose up -d
```

Danach ist die Admin-Oberfläche unter `http://127.0.0.1:8080/admin` erreichbar.
Die Read-only-Website bleibt offen; nur `/admin` und `/api/admin/**` verlangen
Login und CSRF-Schutz. `KB_ADMIN_PASSWORD_HASH` (BCrypt) wird durchgereicht und
hat Vorrang; Compose verlangt trotzdem `KB_ADMIN_PASSWORD`, weil die
`:?`-Interpolation nicht „eines von zwei“ prüfen kann. Für Hash-only-Betrieb
`docker run` verwenden oder ein Dummy-Passwort setzen. BCrypt-Hashes enthalten
`$`; in Shell und `.env` daher single-quoten (`KB_ADMIN_PASSWORD_HASH='$2a$…'`).

## H2 oder Derby

`KB_DB_URL` wählt das Backend. Die Anwendung mappt die Umgebungsvariable auf
`kb.db.url`; ohne gesetzte Variable gilt der Default aus `application.yml` (Derby).

**Derby (Compose-Default, Import-kompatibel):**

```bash
KB_DB_URL='jdbc:derby:/data/derby/kb;create=true'
```

- Das ist der Default in `docker-compose.yml`.
- Nur Derby-Bundles werden vom Dev→Prod-Import unterstützt
  ([SYNC.md](SYNC.md)).
- Ein leeres `KB_DB_URL=` wird vom Entrypoint als unset behandelt; dann greift
  derselbe Derby-Default.

**H2 (optional, nicht import-kompatibel):**

```bash
KB_DB_URL='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE'
```

- Eine Datei unter dem Volume, `AUTO_SERVER=TRUE` erlaubt externen DB-Zugriff.
- Die H2-Unterstützung ist im Build enthalten (H2 2.3.232, Treiber, geteiltes Schema,
  `DatabaseBootstrap`-Erkennung, `BACKUP TO`).
- H2 braucht ein leeres/frisches `/data`; es gibt keine Derby→H2-Datenmigration, und
  Benutzer/Passwort sind derzeit leer.
- **Import-GUI:** Bei H2 zeigt `/admin/import` eine Warnung und lehnt Derby-Bundles
  ab. Der H2-Import ist noch nicht implementiert.

Ein Wechsel Derby ↔ H2 ist keine automatische Migration. Bestehende Daten müssen
neu ingestiert oder separat migriert werden.

## Persistenz und Backup

Alles Relevante liegt unter `/data`:

```
/data/
├── derby/ oder h2/   System of Record
├── lucene/           ableitbarer Index (per rebuild-index neu erzeugbar)
├── raw/              optionale Originaldateien
├── models/           ONNX-Modell und Tokenizer
├── logs/             kb.log, derby.log
├── import/           Uploads, pending.json, last-result.json
└── backup/
```

**Konsistentes App-Backup (Derby/H2):** Zwei Wege:

- **Offline über die CLI:** Container stoppen, dann der Backup-Modus. Ein laufender
  `serve` und ein CLI-Backup auf demselben Home schließen sich aus (Instanz-Lock).
- **Online über die Admin-UI:** `/admin/backups` startet denselben
  `BackupService.backup` im laufenden `serve`-JVM. Derby/H2 liefern dabei einen
  konsistenten DB-Snapshot; Lucene wird nicht mitgesichert und nach einem Restore
  per `rebuild-index` neu erzeugt. Das Backup landet unter `/data/backup/kb-<UTC>`.

Derby schreibt ein Verzeichnis-Backup, H2 ein `kb.zip` (`BACKUP TO`); ein
H2-Restore-Drill ist noch offen. Ein H2-In-Memory-Backend kann nicht per
`BACKUP TO` gesichert werden und zeigt in der UI einen `FAILED`-Job.

```bash
docker compose stop kb
docker compose run --rm kb \
  --kb.mode=backup --kb.backup-dir=/data/backup/manual-$(date -u +%Y%m%dT%H%M%SZ)
docker compose start kb
```

**Volume-Snapshot (backend-unabhängig):** nur bei gestopptem Container.

```bash
docker compose stop kb
mkdir -p backups
docker run --rm --user 0:0 \
  -e HOST_UID="$(id -u)" -e HOST_GID="$(id -g)" \
  -v kb-data:/data -v "$PWD/backups:/backup" alpine \
  sh -c 'tar -C /data -czf /backup/kb-$(date -u +%Y%m%dT%H%M%SZ).tgz . \
         && chown "$HOST_UID:$HOST_GID" /backup/*.tgz'
docker compose start kb
```

Restore in ein **leeres** Volume:

```bash
docker compose down
docker volume create kb-data
docker run --rm --user 0:0 \
  -v kb-data:/data -v "$PWD/backups:/backup" alpine \
  sh -c 'tar -C /data -xzf /backup/kb-<zeitstempel>.tgz && chown -R 10001:10001 /data'
docker compose up -d
```

Nach einem Restore oder Image-Upgrade `rebuild-index` laufen lassen und
`/actuator/health` auf `UP`/`READY` prüfen. Lucene muss nicht gesichert werden, ist
aber im Volume-Snapshot enthalten.

**Dev→Prod-Sync:** Auf der Entwicklung `--kb.mode=export` ausführen, das ZIP unter
`/admin/import` hochladen, „Apply on next restart“ wählen und den Container neu
starten. Der Entrypoint tauscht die DB vor dem JVM-Start, sichert die alte DB unter
`backup/pre-import-<UTC>` und baut Lucene neu. Details, Rollback und Grenzen:
[SYNC.md](SYNC.md).

```bash
# Entwicklung, serve gestoppt
docker compose run --rm kb --kb.mode=export \
  --kb.export-file=/data/backup/kb-backup-$(date -u +%Y%m%dT%H%M%SZ).zip

# Prod
docker compose restart kb
curl -fsS http://127.0.0.1:8080/actuator/health
```

## Admin-Weboberfläche

Bei `KB_ADMIN_ENABLED=true` startet `serve` zusätzlich die Admin-UI. Der Login
verwendet `KB_ADMIN_USER` und `KB_ADMIN_PASSWORD` (oder
`KB_ADMIN_PASSWORD_HASH` mit BCrypt). Fehlversuche werden pro Remote-Adresse und
Benutzername gedrosselt (5 pro Minute, 15 Minuten Lockout); alle HTML-Antworten
tragen eine strikte CSP ohne Inline-Styles/-Scripts. Über `/admin` lassen sich Ingestion,
Full Rescan, Index-Rebuild, Backup, Retry failed, Preflight/Preview, Eval,
Quellenverwaltung, Dokument-Aktivierung (`/admin/documents`) und den Import von
Backup-Bundles starten. Der aktive Job, Fortschritt, ETA, Meldung und Cancel
stehen unter `/admin/jobs`; die JSON-Sicht unter `/api/admin/**`.

Dokumente lassen sich im Admin gezielt deaktivieren: Sie bleiben in Derby, werden
aber aus Lucene entfernt und sind damit nicht mehr durchsuchbar. Aktivieren baut
den Index aus den vorhandenen Chunks neu auf. Quellen lassen sich getrennt davon
deaktivieren; bereits ingestierte Dokumente bleiben dann zunächst sichtbar.

Grenzen der UI:

- Ein Admin-Job gleichzeitig, auch Preflight/Preview/Eval; ein zweiter Start
  liefert HTTP 409.
- Cancel ist für Ingest/Rebuild kooperativ. Bei Backup/Eval kann der laufende
  Schritt noch zu Ende laufen.
- Backup/Eval zeigen Status und Meldung, keinen Fortschritt pro Datei oder Frage.
- Die Job-Seite zeigt Meldung und Detail, keinen Log-Ringpuffer.
- Restore und Restore-Drill bleiben CLI-only.
- Container-Start/-Stop/-Neustart macht Docker/Compose, nicht die UI.

Eval-Sets müssen unter `/data/eval/*.yaml` liegen oder im Jar enthalten sein
(`src/main/resources/eval`); die UI akzeptiert keine freien Pfade.

## Laufzeit-Ingestion über MCP

Neue Inhalte kommen im laufenden `serve`-Prozess über das MCP-Tool `kb_ingest` hinzu.
Das ist der einzige sichere Weg: der Job läuft im selben JVM, asynchron und
serialisiert; ein zweiter `batch`-Container auf demselben Lucene-Index ist verboten.

Voraussetzungen:

- `KB_ADMIN_ENABLED=true` (Compose setzt das).
- MCP-Client gegen `http://127.0.0.1:8080/mcp`.
- Bei gesetztem `KB_MCP_TOKEN`: `Authorization: Bearer <token>`.

Aufruf aus einem MCP-Client:

```json
{
  "name": "kb_ingest",
  "arguments": {
    "source": "ibm-db2",
    "full_rescan": false
  }
}
```

`source` weglassen, um alle aktivierten Quellen zu ingestieren. Die Antwort enthält
eine Spring-Batch-Execution-ID; Fehler und Start/Ende stehen im Audit-Log unter
`/data/logs/`. Ein paralleler Aufruf wird abgelehnt. Das Tool ist nur im
`serve`-Modus und nur bei aktiviertem Admin vorhanden.

Die Quellen selbst (`kb.sources`) müssen im Image bzw. per zusätzlicher
Spring-Konfiguration vorhanden sein. `examples/` ist bewusst nicht im Image; für
eigene Quellen eine YAML-Datei ins Volume legen und mit
`--spring.config.additional-location=file:/data/config/sources.yml` starten
(Compose: `command:` ergänzen).

## Ein Container pro Lucene-Index

Lucene hat genau einen Schreiber. Deshalb gilt:

- **Ein** `kb`-Container pro `kb-data`-Volume und damit pro Index.
- Kein separater `batch`-/`rebuild-index`-Container, während `serve` läuft.
- Für Offline-Arbeit den Dienst stoppen und `docker compose run --rm kb …` verwenden.
- Kein horizontales Skalieren mit `--scale kb=2` auf demselben Volume.
- `restart: unless-stopped` ist unkritisch, weil immer nur eine Instanz läuft.

Der `.kb.lock` im Home verhindert einen zweiten Prozess; Derby meldet zusätzlich
`XSDB6`.

## Registry-Deployment mit Gitea Actions

Workflow: [`.gitea/workflows/build-and-push.yml`](../.gitea/workflows/build-and-push.yml).

Registry-Host und Image-Name stehen als `env` im Workflow:

| Workflow-Env | Wert im Repo | Bedeutung |
|---|---|---|
| `REGISTRY` | `10.0.0.2:5000` | Registry-Host ohne `https://` und ohne Slash |
| `IMAGE_NAME` | `kb` | Image-Name |

Für Login/Push liest der Workflow zwei Repository-Variablen:

| Variable | Bedeutung |
|---|---|
| `REG_USER` | Registry-Benutzer (`vars.REG_USER`) |
| `REG_PASS` | Token/Passwort (`vars.REG_PASS`) |

Ablauf:

1. Push auf `main` oder ein Tag: `mvn test` → `mvn package -DskipTests` →
   Docker-Build → Login → Push.
2. Pull Request: nur Test, Package und Docker-Build, **kein** Login/Push.
3. Tags im Registry: `latest`, `sha-<7 Zeichen>` und – bei einem Git-Tag – der
   Tag-Name selbst.
4. Zugangsdaten liegen nicht im Repo, sondern in den Gitea-Variablen `REG_USER` und
   `REG_PASS`. Eine Änderung des Registry-Hosts erfordert eine Änderung des
   Workflow-`env`, nicht einer Repository-Variable.

Beispiel-Pull:

```bash
docker pull registry.example.org/team/kb:latest
docker tag registry.example.org/team/kb:latest kb:local
```

Der Runner braucht Docker, Buildx und Netzwerkzugriff auf Maven Central sowie die
Registry. Der Workflow nutzt die GitHub-kompatible Syntax
(`actions/checkout@v4`, `actions/setup-java@v4`, `docker/login-action@v3`,
`docker/build-push-action@v6`); Maven-Cache kommt über `setup-java`. Auf Runnern ohne
Buildx muss der letzte Schritt durch `docker build`/`docker push` ersetzt werden.
Gitea-Runner bringen Maven nicht immer mit; der Workflow installiert es deshalb
vor `setup-java` über `apt-get`, sofern `mvn` noch nicht im `PATH` liegt.

## Healthcheck und Diagnose

```bash
curl -fsS http://127.0.0.1:8080/actuator/health
docker inspect --format '{{.State.Health.Status}}' kb
docker compose logs --tail=100 kb
docker compose exec kb sh -c 'ls -la /data /data/logs'
```

Der Healthcheck ruft im Container `curl -fsS http://127.0.0.1:8080/actuator/health`
auf (Intervall 30 s, Startphase 90 s im Image bzw. 120 s via Compose, 5
Fehlversuche). `DEGRADED` heißt Index-Drift, `DOWN` heißt Derby/H2 oder Lucene
nicht erreichbar.

| Symptom | Ursache | Maßnahme |
|---|---|---|
| `unable to open database` / H2-Fehler | `KB_DB_URL` falsch, Volume alt/gesperrt oder Derby-Daten unter H2-URL | H2-frisches `/data` verwenden, Derby-URL setzen oder Volume prüfen |
| `XSDB6` / „another instance“ | zweiter Prozess auf demselben Volume | zweiten Container stoppen; nur ein `serve` |
| Ingest scheitert mit „An ingest job is already running“ | alte Spring-Batch-Execution nach Crash/Restart noch `STARTED` | Container mit aktuellem Image neu starten; `serve` markiert die verwaiste Execution als `FAILED` |
| Healthcheck `unhealthy` nach dem Start | Modell-Warmup, langsame Platte, Port belegt | `logs/kb.log`, Startphase abwarten, Port prüfen |
| `DOWN`, `derby: unreachable` | falsches Home, Lock, Rechte | `/data`-Owner `10001:10001`, `logs/derby.log` |
| `401 unauthorized` am MCP-Endpunkt | `KB_MCP_TOKEN` gesetzt | Bearer-Token im Client setzen |
| `DEGRADED` / `index_lag=true` | Derby/H2 und Lucene divergieren | Container stoppen, `--kb.mode=rebuild-index`, neu starten |
| kein Hybrid-Treffer | Modell fehlt | Modell ins Volume laden, `rebuild-index` |
| Permission denied unter `/data` | Bind-Mount gehört root | `chown -R 10001:10001 <host-dir>` |

Offline-Status (Container vorher stoppen):

```bash
docker compose stop kb
docker compose run --rm kb --kb.mode=status
docker compose run --rm kb --kb.mode=doctor
docker compose start kb
```

Exit-Codes: `0` READY, `1` DEGRADED, `2` DOWN/Fehler.

## Grenzen

- Kein Modell-Download im Image (Lizenzgröße, Build-Zeit, Offline-Reproduzierbarkeit).
- H2 ist optional implementiert. Ohne `KB_DB_URL` bleibt Derby der funktionierende Default;
  beide Backends brauchen ein jeweils frisches Volume, keine Migration.
- Der lokale Docker-Build konnte mangels `docker.sock`-Berechtigung nicht ausgeführt
  werden; `docker compose config` und Entrypoint-Syntax sind validiert.
- `KB_ADMIN_ENABLED=true` ist bequem, aber mächtig. Die Admin-UI ist durch Login,
  CSRF und das Login-Rate-Limit geschützt; ohne `KB_MCP_TOKEN` darf jeder lokale
  Prozess dennoch `kb_ingest` auslösen. Bindet der Server auf eine Nicht-Loopback-
  Adresse und ist `KB_MCP_TOKEN` leer, warnt der Start. Port nicht öffentlich
  exponieren.
- Keine automatische Migration Derby ↔ H2; H2-Backup ist `kb.zip`, der Restore-Drill fehlt.
- Backups liegen unter `/data/backup` im Volume `kb-data`; `docker compose down -v`
  löscht sie. Für Aufbewahrung außerhalb des Hosts kopieren.
- Die Admin-UI kann den Container nicht starten oder stoppen; dafür bleiben
  Docker/Compose bzw. die Plattform zuständig.
- Der Ingest-Scheduler ist opt-in (`KB_INGEST_SCHEDULE_CRON`, Default leer). Ohne ihn
  läuft Ingestion über `kb_ingest` oder mit
  gestopptem Dienst über einen einmaligen `run`.
- Kein Multi-Node-Betrieb: ein Volume, ein Schreiber, ein Index.
