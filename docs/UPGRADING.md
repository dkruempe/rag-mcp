---
status: active
updated: 2026-12-06
supersedes: []
---

# Upgrading

## What an update does

`rag-mcp update` performs the same steps for a native installation and is safe to repeat:

1. resolve the target version (latest release, or `--version X.Y.Z`),
2. stop the service if it is running,
3. write a full pre-update backup to `$KB_HOME/backup/pre-update-<UTC>`
   (database plus raw originals, with a checksum manifest),
4. download `kb-<version>.tar.gz` (Linux/macOS) or `kb-<version>.zip` (Windows) and verify
   its SHA-256,
5. install the new files under `<prefix>/versions/<version>` and switch the `current`
   symlink,
6. run `--kb.mode=doctor` with the new jar (schema migration, database and index checks),
7. restart the service and wait for `/actuator/health`,
8. keep the previous version installed and print the backup path.

If the doctor check or the health check fails, the `current` symlink is switched back to
the previous version, the old version is started again and the command exits non-zero.
The backup is never deleted automatically.

```bash
rag-mcp update
rag-mcp update --version 0.3.0
rag-mcp update --no-start          # install only; start later
rag-mcp update --force             # reinstall the current version
```

Updates never overwrite `application.yml`, the MCP token or `$KB_HOME`. Database
migrations are additive and run automatically on the first start of the new binary; the
previous binary must not be used against a newer schema (the bootstrap refuses it with a
clear error).

### Windows

`rag-mcp update` behaves the same on Windows; it stops the background process or the logon
task, writes the same pre-update backup, installs `kb-<version>.zip` and switches
`current.txt`. Because Windows has no SIGTERM, stopping the service is a hard
termination: never run `update` (or `uninstall`) while an ingest, `rebuild-index` or
`eval` run is active. If a run was interrupted, execute
`rag-mcp ingest` or `java -jar <prefix>\versions\<version>\kb.jar --kb.mode=rebuild-index` and then
`rag-mcp doctor` before using the new version.

## Manual update from a source checkout

```bash
git pull
mvn -B -ntp verify
mvn -B -ntp -DskipTests package

rag-mcp stop
# keep a full backup first
java -jar target/kb.jar --kb.home="$KB_HOME" --kb.mode=backup \
  --kb.backup-dir="$KB_HOME/backup/pre-manual-$(date -u +%Y%m%dT%H%M%SZ)"
# replace only the program files; data stays
cp target/kb.jar <prefix>/current/kb.jar
java -jar <prefix>/current/kb.jar --kb.home="$KB_HOME" --kb.mode=doctor
rag-mcp start
```

## Schema migrations

The schema version is stored in the `schema_version` table (currently 12). Every step is
additive and idempotent, and each applied version is recorded exactly once:

| Version | Change |
|---|---|
| 1 | Initial schema (`db/schema.sql`) |
| 2 | Per-chunk page ranges, backfilled from the section |
| 3 | Admin job history |
| 4 | Answerability columns on `query_log` |
| 5 | Source line locators, presentation and `document_asset` |
| 6 | `metric_snapshot` |
| 7 | Document asset descriptions |
| 8 | Query-log stage timings |
| 9 | Per-product ranking profiles (`ranking_profile`) |
| 10 | Optimizer policies, runs and candidate history |
| 11 | Persisted PDF page count (`document.page_count`) and bookmark table (`document_outline`) |
| 12 | Query-log timestamp index (`ix_query_log_ts` on `query_log(ts)`) |

Rules:

- A newer database than the binary is refused at startup
  (`Database schema version N is newer than this binary`). Restore a matching backup or
  install the newer release; do not edit the table by hand.
- A crash during migration is healed by the next start because every step checks for the
  object before creating or altering it.
- `rebuild-index` reuses stored chunks and does not re-parse. Parser, chunker,
  presentation or page-metadata changes need `--kb.mode=batch --kb.full-rescan=true`.

## Rollback

```bash
rag-mcp stop
# current points at versions/<old>; switch back explicitly
ln -sfn versions/<old> ~/.local/share/rag-mcp/current
rag-mcp start
```

If the restored database is needed too, restore the pre-update bundle with
`--kb.mode=restore --kb.restore-from=<bundle>` while the service is stopped, then run
`rebuild-index`. Details: [BACKUP.md](BACKUP.md).

## Docker

Pull the new image and recreate the container; the `/data` volume keeps the database,
raw originals and configuration. Before upgrading a production volume, create a full
backup with the container stopped:

```bash
docker compose down
docker compose run --rm kb --kb.mode=backup --kb.backup-dir=/data/backup/pre-update
docker compose pull
docker compose up -d
docker compose exec kb java -jar /app/kb.jar --kb.home=/data --kb.mode=doctor
```

`docker compose down -v` deletes the volume and is not part of an update.

## Version and build provenance

`rag-mcp version` prints the installed release and the Jar version. `kb_health` and
`kb_stats` report `build_sha`, `build_branch`, `build_dirty` and `build_time` from the Jar
manifest. The public actuator exposes only the health status by default. A dirty build is marked as such; releases are built
from the tagged commit by CI.
