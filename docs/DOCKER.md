---
status: active
updated: 2026-12-09
supersedes: []
---

# Running with Docker

Container image for `kb` including the Compose setup and a registry deployment sketch that
is not configured in this repository. [application.yml](../src/main/resources/application.yml)
and the code remain authoritative; this document only describes the packaging.

## Prerequisites

- Docker 24+ with the Compose plugin. The Compose configuration and the entrypoint
  syntax were validated; the local build could not run in this environment because of
  missing `docker.sock` permission.
- At least 4 GB of free space for the image, Lucene and models.
- `JAVA_OPTS` default in the image: `-Xms512m -Xmx3g -XX:+UseG1GC`. The entrypoint adds
  crash diagnostics: `-XX:ErrorFile=$KB_HOME/logs/hs_err_pid%p.log`,
  `-XX:+HeapDumpOnOutOfMemoryError` and `-XX:HeapDumpPath=$KB_HOME/logs`.
- The image contains **no** ONNX model. Without a model `serve` still starts, keyword
  search works, hybrid/vector falls back to keyword.

## Building the image

```bash
scripts/docker-build.sh kb:local
docker image inspect kb:local --format '{{.Size}}'
```

The script reads SHA, branch and dirty state from the worktree and passes them as build
args. The Docker build context contains no `.git`; a bare `docker build .` therefore
deliberately reports `build_sha=unknown` and `build_dirty=true`, so that
`scripts/deploy-check.sh` does not accept the build as clean. The `image` job in
`.github/workflows/ci.yml` builds the image on every push and pull request with
`github.sha`, `github.ref_name` and the build time, then smoke-tests it
(`id -u` must be `10001`, `--kb.mode=init` must succeed). It never logs in to a registry
and never pushes.
`docker compose build` reads the values from `KB_BUILD_SHA`, `KB_BUILD_DIRTY`,
`KB_BUILD_BRANCH` and `KB_BUILD_TIME`; without them the build stays fail-closed.

The build has three stages: `node:24-bookworm-slim` builds the React bundle under
`frontend/dist`, `maven:3.9-eclipse-temurin-21` copies it into `target/kb.jar` with
`-Pfrontend -Dfrontend.npm.skip=true`, and `eclipse-temurin:21-jre` provides the runtime.
The image therefore serves both the server-rendered pages and `/ui` without Node at
runtime. Tests do **not** run in the Docker build (`-DskipTests`); `mvn test` belongs in CI
or before the build. The runtime runs as user `kb` (UID/GID `10001`), not as root.

## Starting a single container

Named volume (recommended, no permission problems on the host):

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

Without `KB_ADMIN_PASSWORD` (or `KB_ADMIN_PASSWORD_HASH`) the start deliberately aborts
when admin is enabled. The port stays on loopback. For access from the LAN, use
`-p 8080:8080` on purpose, set at least `KB_MCP_TOKEN` and put a TLS reverse proxy in
front.

Bind mount instead:

```bash
mkdir -p ./kb-data
sudo chown -R 10001:10001 ./kb-data
docker run -d --name kb -p 127.0.0.1:8080:8080 \
  -e KB_HOME=/data -e KB_MCP_HOST=0.0.0.0 \
  -v "$PWD/kb-data:/data" \
  -v "$PWD/documents:/documents:ro" \
  kb:local
```

Here admin stays off (default). For `/admin` additionally set
`-e KB_ADMIN_ENABLED=true -e KB_ADMIN_PASSWORD='…'`. With bind mounts the host directory
must belong to container UID `10001`; otherwise the entrypoint fails while creating
`logs/`, `lucene/` and so on.

### Local documents

The data volume holds the DB, index, models and backups — **not** your PDFs
automatically. For local manuals, mount a separate read-only directory:

```yaml
volumes:
  - kb-data:/data
  - ./documents:/documents:ro
```

Host layout:

```text
documents/
└── ibm/
    ├── db2/*.pdf
    ├── cics/*.pdf
    ├── cobol/*.pdf
    └── zos/*.pdf
```

The source then points at the **container path**, not the host path:

```yaml
- kind: PDF_DIR
  name: ibm-db2
  baseUri: /documents/ibm/db2
  licenseTag: IBM_COPYRIGHT
  configJson: '{"product":"db2-luw","version":"11.5","lang":"en","recursive":true}'
```

Ready-made template: [`examples/ibm-manuals-docker.yml`](../examples/ibm-manuals-docker.yml).
The container only needs read permission; `chown 10001:10001` is not needed for
`/documents` as long as the files are readable for others (`0644`).

The entrypoint also creates a compatibility symlink `/app/data -> KB_HOME`. That makes
relative `baseUri` values imported from a dev checkout, such as `./data/ibm/db2`, work in
the container even though the working directory is `/app`. For new sources prefer
absolute paths anyway (`/data/ibm/db2` or `/documents/ibm/db2`).

Download PDFs directly into the host directory:

```bash
KB_HOME=./documents scripts/download-ibm-manuals.sh all
```

The `zos` set contains the SQLCODE catalog **Db2 12 for z/OS Codes**; the sidecar tags it
as `product=db2-zos`; `product=db2` remains only an alias for both platforms.

The entrypoint creates `derby/`, `h2/`, `lucene/`, `raw/`, `logs/`, `backup/` and
`models/` under `KB_HOME`, sets `KB_MODE` to `serve`, prints the effective DB URL once on
`stderr` and replaces itself with Java via `exec`. `KB_LOG_DB_URL=false` suppresses the
line. Arguments are passed through, for example
`docker run --rm -v kb-data:/data kb:local --kb.mode=status`.

### JVM crash logs and ONNX limits

A native `SIGSEGV` in `libonnxruntime.so` cannot be caught from Java. The entrypoint
therefore sets `-XX:ErrorFile=$KB_HOME/logs/hs_err_pid%p.log`,
`-XX:+HeapDumpOnOutOfMemoryError` and `-XX:HeapDumpPath=$KB_HOME/logs`; own flags of this
kind in `JAVA_OPTS` stay untouched. After a crash `hs_err_pid*.log` (and `java_pid*.hprof`
on OOM) lie in the volume under `/data/logs`. Heap dumps can be several GB; delete them
after the analysis.

In addition the code clamps the ONNX values hard: `threads` ≤ 2 and `batch-size` ≤ 8.
Higher values are clamped with a WARN line, not silently accepted. The startup self-test
embeds a fixed short sentence; if loading or inference fails, search falls back to keyword
and `/actuator/health`/`kb_health` report `DEGRADED` with `embedding: fallback` instead of
aborting the start. Host-native runs can add the same `-XX` flags but do not depend on
them.

### Installing the model afterwards

The model belongs on the volume, not in the image:

```bash
docker compose up -d
docker compose cp scripts/download-model.sh kb:/tmp/download-model.sh
docker compose exec -e KB_HOME=/data kb bash /tmp/download-model.sh
```

Then rebuild the index so the vectors appear:

```bash
docker compose stop kb
docker compose run --rm kb --kb.mode=rebuild-index
docker compose start kb
```

Alternatively on the host with a bind mount:

```bash
KB_HOME=./kb-data scripts/download-model.sh
sudo chown -R 10001:10001 ./kb-data/models
```

## Compose

```bash
KB_ADMIN_PASSWORD='<long-unique-password>' docker compose config  # check syntax/environment
KB_ADMIN_PASSWORD='<long-unique-password>' docker compose up -d --build
docker compose ps
docker compose logs -f kb
docker compose down          # the kb-data volume is kept
docker compose down -v       # also deletes all data incl. backup, on purpose!
```

`docker compose config` without `KB_ADMIN_PASSWORD` aborts because of the `:?`
interpolation; that is intentional.

`docker-compose.yml` uses by default:

| Setting | Value |
|---|---|
| Image | `${KB_IMAGE:-kb:local}` |
| Port | `127.0.0.1:8080:8080` |
| Volume | `kb-data:/data` (holds DB, index, models, logs and backups) |
| Documents | `./documents:/documents:ro` (local PDFs/HTMLs, optional) |
| `KB_HOME` | `/data` |
| `KB_MODE` | `serve` |
| `KB_MCP_HOST` | `0.0.0.0` (container only; the host port stays on loopback) |
| `KB_ADMIN_ENABLED` | `true` (needed for `kb_ingest` and `/admin`) |
| `KB_ADMIN_USER` | `admin` |
| `KB_ADMIN_PASSWORD` | required when admin is enabled (`:?` interpolation) |
| `KB_ADMIN_PASSWORD_HASH` | optional BCrypt; when set, it wins |
| `KB_SESSION_TIMEOUT` | `${KB_SESSION_TIMEOUT:-60m}` |
| `KB_DB_URL` | Derby under `/data/derby/kb` (default); H2 optional |
| `KB_MCP_TOKEN` | empty = no token check |
| `restart` | `unless-stopped` |
| Healthcheck | `curl -fsS /live`, interval 30 s, start period 120 s (liveness only) |
| Shutdown | graceful, `spring.lifecycle.timeout-per-shutdown-phase=20s`; Docker `stop_grace_period: 30s` |

Override without changing the file:

```bash
export KB_ADMIN_PASSWORD="$(openssl rand -base64 32)"
KB_IMAGE=registry.example.org/team/kb:1.2.3 docker compose up -d
KB_MCP_TOKEN="$(openssl rand -hex 32)" docker compose up -d
```

`KB_ADMIN_PASSWORD` must be set on the first start and should be long and unique:

```bash
export KB_ADMIN_PASSWORD="$(openssl rand -base64 32)"
echo "Admin password: $KB_ADMIN_PASSWORD"   # keep it safe
docker compose up -d
```

After that the admin UI is reachable at `http://127.0.0.1:8080/admin`. The read-only site
stays open; only `/admin` and `/api/admin/**` require login and CSRF protection.
`KB_ADMIN_PASSWORD_HASH` (BCrypt) is passed through and takes precedence; Compose still
requires `KB_ADMIN_PASSWORD`, because the `:?` interpolation cannot check one of two
values. For hash-only operation use `docker run` or set a dummy password. BCrypt hashes
contain `$`; therefore single-quote them in the shell and in `.env`
(`KB_ADMIN_PASSWORD_HASH='$2a$…'`).

## H2 or Derby

`KB_DB_URL` selects the backend. The application maps the environment variable to
`kb.db.url`; without the variable the default from `application.yml` (Derby) applies.

**Derby (Compose default, import compatible):**

```bash
KB_DB_URL='jdbc:derby:/data/derby/kb;create=true'
```

- That is the default in `docker-compose.yml`.
- Only Derby bundles are supported by the dev→prod import ([SYNC.md](SYNC.md)).
- An empty `KB_DB_URL=` is treated as unset by the entrypoint; then the same Derby default
  applies.

**H2 (optional, not import compatible):**

```bash
KB_DB_URL='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE'
```

- One file under the volume, `AUTO_SERVER=TRUE` allows external DB access.
- H2 support is part of the build (H2 2.5.252, driver, shared schema, `DatabaseBootstrap`
  detection, `BACKUP TO`).
- H2 needs an empty/fresh `/data`; there is no Derby→H2 data migration, and user/password
  are currently empty.
- **Import GUI:** with H2, `/admin/import` shows a warning and rejects Derby bundles. The
  H2 import is not implemented yet.

A switch Derby ↔ H2 is not an automatic migration. Existing data must be re-ingested or
migrated separately.

<a id="persistenz-und-backup" name="persistenz-und-backup"></a>
## Persistence and backup

Everything relevant lives under `/data`:

```
/data/
├── derby/ or h2/     System of Record
├── lucene/           derivable index (rebuildable via rebuild-index)
├── raw/              optional original files
├── models/           ONNX model and tokenizer
├── logs/             kb.log, derby.log
├── import/           uploads, pending.json, last-result.json
└── backup/
```

**Consistent app backup (Derby/H2):** two ways:

- **Offline via the CLI:** stop the container, then the backup mode. A running `serve` and
  a CLI backup on the same home exclude each other (instance lock).
- **Online via the admin UI:** `/admin/backups` starts the same `BackupService.backup` in
  the running `serve` JVM. Derby/H2 provide a consistent DB snapshot; the content-addressed
  `raw/` originals are immutable and are copied too. Lucene is not part of the backup and
  is recreated with `rebuild-index` after a restore. The bundle lands under
  `/data/backup/kb-<UTC>` as `database/` + `raw/` + `manifest.json`.

Derby writes a directory backup, H2 a `kb.zip` (`BACKUP TO`); both are covered by the
restore drill (the script selects the H2 URL for the temporary home). An H2 in-memory
backend cannot be backed up via `BACKUP TO` and shows a `FAILED` job
in the UI. Verification, restore and retention are documented in [BACKUP.md](BACKUP.md).

```bash
docker compose stop kb
docker compose run --rm kb \
  --kb.mode=backup --kb.backup-dir=/data/backup/manual-$(date -u +%Y%m%dT%H%M%SZ)
docker compose start kb
```

**Volume snapshot (backend independent):** only with a stopped container.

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

Restore into an **empty** volume:

```bash
docker compose down
docker volume create kb-data
docker run --rm --user 0:0 \
  -v kb-data:/data -v "$PWD/backups:/backup" alpine \
  sh -c 'tar -C /data -xzf /backup/kb-<zeitstempel>.tgz && chown -R 10001:10001 /data'
docker compose up -d
```

After a restore or image upgrade run `rebuild-index` and check `/actuator/health` for
`UP`/`READY`. Lucene does not need to be backed up but is part of the volume snapshot.

**Dev→prod sync:** run `--kb.mode=export` in development, upload the ZIP under
`/admin/import`, choose "Apply on next restart" and restart the container. The entrypoint
swaps the DB before the JVM starts, saves the old DB under `backup/pre-import-<UTC>` and
rebuilds Lucene. Details, rollback and limits: [SYNC.md](SYNC.md).

```bash
# development, serve stopped
docker compose run --rm kb --kb.mode=export \
  --kb.export-file=/data/backup/kb-backup-$(date -u +%Y%m%dT%H%M%SZ).zip

# prod
docker compose restart kb
curl -fsS http://127.0.0.1:8080/actuator/health
```

## Admin web UI

With `KB_ADMIN_ENABLED=true` `serve` also starts the admin UI. The login uses
`KB_ADMIN_USER` and `KB_ADMIN_PASSWORD` (or `KB_ADMIN_PASSWORD_HASH` with BCrypt). Failed
attempts are throttled per remote address and user name (5 per minute, 15 minute lockout);
all HTML responses carry a strict CSP without inline styles/scripts. `/admin` starts
ingestion, full rescan, index rebuild, backup, retry failed, preflight/preview, eval,
source management, document activation (`/admin/documents`) and the import of backup
bundles. The active job, progress, ETA, message and cancel are under `/admin/jobs`; the
JSON view under `/api/admin/**`.

Documents can be deactivated on purpose in the admin UI: they stay in Derby but are
removed from Lucene and are therefore no longer searchable. Activating rebuilds the index
from the existing chunks. Sources can be deactivated separately; documents already
ingested then stay visible at first.

Limits of the UI:

- One admin job at a time, including preflight/preview/eval; a second start returns
  HTTP 409.
- Cancel is cooperative for ingest/rebuild. Backup/eval may still finish the running step.
- Backup/eval show status and message, no per-file or per-question progress.
- The job page shows message and detail, no log ring buffer.
- Restore and restore drill stay CLI-only.
- Docker/Compose starts and stops the container, not the UI.

Eval sets must live under `/data/eval/*.yaml` or be contained in the jar
(`src/main/resources/eval`); the UI accepts no arbitrary paths.

## Runtime ingestion through MCP

New content arrives in the running `serve` process through the MCP tool `kb_ingest`. That
is the only safe way: the job runs in the same JVM, asynchronously and serialized; a
second `batch` container on the same Lucene index is forbidden.

Prerequisites:

- `KB_ADMIN_ENABLED=true` (Compose sets this).
- MCP client against `http://127.0.0.1:8080/mcp`.
- With `KB_MCP_TOKEN` set: `Authorization: Bearer <token>`.

Call from an MCP client:

```json
{
  "name": "kb_ingest",
  "arguments": {
    "source": "ibm-db2",
    "full_rescan": false
  }
}
```

Omit `source` to ingest all activated sources. The response contains a Spring Batch
execution ID; errors and start/end are in the audit log under `/data/logs/`. A parallel
call is rejected. The tool exists only in `serve` mode and only with admin enabled.

The sources themselves (`kb.sources`) must exist in the image or via an additional Spring
configuration. `examples/` is deliberately not in the image; for your own sources put a
YAML file on the volume and start with
`--spring.config.additional-location=file:/data/config/sources.yml` (Compose: add to
`command:`).

## One container per Lucene index

Lucene has exactly one writer. Therefore:

- **One** `kb` container per `kb-data` volume and therefore per index.
- No separate `batch`/`rebuild-index` container while `serve` runs.
- For offline work stop the service and use `docker compose run --rm kb …`.
- No horizontal scaling with `--scale kb=2` on the same volume.
- `restart: unless-stopped` is harmless because only one instance ever runs.

The `.kb.lock` in the home prevents a second process; Derby additionally reports `XSDB6`.

<a id="registry-deployment-mit-gitea-actions" name="registry-deployment-mit-gitea-actions"></a>
<a id="registry-deployment" name="registry-deployment"></a>
## Registry deployment (optional, not configured)

This repository builds and tests the image but does **not** publish it:
[`.github/workflows/ci.yml`](../.github/workflows/ci.yml) runs `mvn -B -ntp verify`, builds
`kb:ci`, checks that the container runs as UID `10001` and that `--kb.mode=init` succeeds.
There is no login, no push and no repository variable for a registry.

If you want a registry of your own, add a separate workflow. Keep the credentials out of
the repository and out of the workflow file.

Registry host and image name belong as `env` in that deployment workflow:

| Workflow env | Example value | Meaning |
|---|---|---|
| `REGISTRY` | `registry.example.org:5000` | Registry host without `https://` and without a slash |
| `IMAGE_NAME` | `kb` | Image name |

For login and push that workflow reads two repository variables:

| Variable | Meaning |
|---|---|
| `REG_USER` | Registry user (`vars.REG_USER`) |
| `REG_PASS` | Token/password (`vars.REG_PASS`) |

Flow:

1. Push to `main` or a tag: `mvn -B -ntp verify` → Docker build → login → push.
2. Pull request: test and image build only, **no** login/push.
3. Tags in the registry: `latest`, `sha-<7 characters>` and — for a git tag — the tag name
   itself.
4. Credentials do not live in the repo but in the repository variables `REG_USER` and
   `REG_PASS`. Changing the registry host requires changing the workflow `env`, not a
   repository variable.

Example pull:

```bash
docker pull registry.example.org/team/kb:latest
docker tag registry.example.org/team/kb:latest kb:local
```

Such a runner needs Docker, Buildx and network access to Maven Central as well as the
registry. The usual actions are `actions/checkout@v4`, `actions/setup-java@v4`,
`docker/login-action@v3` and `docker/build-push-action@v6`; the Maven cache comes from
`setup-java`. On runners without Buildx the last step is replaced by `docker build` /
`docker push`.

## Healthcheck and diagnostics

```bash
curl -fsS http://127.0.0.1:8080/live
curl -fsS http://127.0.0.1:8080/ready
docker inspect --format '{{.State.Health.Status}}' kb
docker compose logs --tail=100 kb
docker compose exec kb sh -c 'ls -la /data /data/logs'
```

The container healthcheck calls `curl -fsS http://127.0.0.1:8080/live` (interval 30 s,
start period 90 s in the image or 120 s via Compose, 5 retries). `/live` only proves the
process answers HTTP, so a slow corpus rebuild cannot make a healthy container
`unhealthy`. Use `/ready` for store/index consistency (503 only on DOWN) and
`/actuator/health` for the full diagnostic view. `DEGRADED` means index drift or
embedding fallback; `DOWN` means Derby/H2 or Lucene unreachable.

| Symptom | Cause | Action |
|---|---|---|
| `unable to open database` / H2 error | `KB_DB_URL` wrong, volume old/locked or Derby data under an H2 URL | use a fresh H2 `/data`, set the Derby URL or check the volume |
| `XSDB6` / "another instance" | second process on the same volume | stop the second container; only one `serve` |
| ingest fails with "An ingest job is already running" | old Spring Batch execution still `STARTED` after a crash/restart | restart the container with the current image; `serve` marks the orphaned execution as `FAILED` |
| healthcheck `unhealthy` after start | model warmup, slow disk, port taken | `logs/kb.log`, wait for the start period, check the port |
| `DOWN`, `derby: unreachable` | wrong home, lock, permissions | `/data` owner `10001:10001`, `logs/derby.log` |
| `401 unauthorized` on the MCP endpoint | `KB_MCP_TOKEN` set | set the bearer token in the client |
| `DEGRADED` / `index_lag=true` | Derby/H2 and Lucene diverge | stop the container, `--kb.mode=rebuild-index`, start again |
| no hybrid hit | model missing | load the model into the volume, `rebuild-index` |
| Permission denied under `/data` | bind mount owned by root | `chown -R 10001:10001 <host-dir>` |

Offline status (stop the container first):

```bash
docker compose stop kb
docker compose run --rm kb --kb.mode=status
docker compose run --rm kb --kb.mode=doctor
docker compose start kb
```

Exit codes: `0` READY, `1` DEGRADED, `2` DOWN/error.

## Limits

- No model download in the image (license footprint, build time, offline reproducibility).
- H2 is optionally implemented. Without `KB_DB_URL` Derby stays the working default; both
  backends need a fresh volume each, no migration.
- The local Docker build could not run because of missing `docker.sock` permission;
  `docker compose config` and the entrypoint syntax are validated.
- `KB_ADMIN_ENABLED=true` is convenient but powerful. The admin UI is protected by login,
  CSRF and the login rate limit; without `KB_MCP_TOKEN` any local process can still
  trigger `kb_ingest`. If the server binds to a non-loopback address and `KB_MCP_TOKEN` is
  empty, startup fails. Do not expose the port publicly.
- No automatic Derby ↔ H2 migration; an H2 backup is `kb.zip` inside the full bundle and
  is covered by the restore drill.
- Backups live under `/data/backup` in the `kb-data` volume; `docker compose down -v`
  deletes them. Copy them elsewhere for retention.
- The admin UI cannot start or stop the container; Docker/Compose or the platform stays
  responsible.
- The ingest scheduler is opt-in (`KB_INGEST_SCHEDULE_CRON`, default empty). Without it
  ingestion runs through `kb_ingest` or, with the service stopped, through a one-off
  `run`.
- No multi-node operation: one volume, one writer, one index.
