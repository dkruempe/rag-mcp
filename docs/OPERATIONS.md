---
status: active
updated: 2026-12-01
supersedes: []
---

# Operations

Short runbook for the local knowledge library. `application.yml` and the code are
authoritative; the target picture is in [PLAN.md](../PLAN.md) §11. All paths refer to
`KB_HOME` (default `./data`). Derby is the default; H2 is optional via `KB_DB_URL`.

## See also

- [ARCHITECTURE.md](ARCHITECTURE.md) – components and DB/Lucene consistency
- [USAGE.md](USAGE.md) – modes and troubleshooting
- [DOCKER.md](DOCKER.md) – container, volume backup, healthcheck
- [H2-SPIKE.md](decisions/2026-10-25-h2-vs-sqlite.md) – H2 decision and open points
- [SEARCH.md](SEARCH.md) – evaluation and tuning

## Ground rules

- **One process per `KB_HOME`.** Embedded Derby and Lucene cannot tolerate a second
  writer. `KbRuntime` keeps `.kb.lock` for this; a second start ends with a clear
  message (Derby code `XSDB6`). H2 with `AUTO_SERVER=TRUE` allows several DB processes,
  but **not** several Lucene writers; the lock stays.
- **Stop the daemon before** `batch`, `backup`, `rebuild-index` and `retry-failed`. `serve`
  is the only long-running mode. Exceptions: runtime ingestion through `kb_ingest`
  and online backup through `/admin/backups` run in the same `serve` JVM.
- **Scheduler opt-in.** `kb.ingest.schedule.cron` enables an in-JVM run (default
  empty/off); alternatively schedules run externally (for example systemd timers) while
  `serve` is stopped; alternatively `kb_ingest` in the running service.
- After every restore or upgrade: `rebuild-index`, then `status` or `doctor`.

## Directories, logs, health

```
$KB_HOME/
├── derby/kb/       System of Record (Derby, default)
├── h2/kb.mv.db     System of Record (H2, optional; with `KB_DB_URL`)
├── lucene/         derived index, rebuildable from the DB at any time
├── raw/            optional original blobs (re-parsing without a new download)
├── logs/kb.log     application log, rotating
├── logs/derby.log  Derby diagnostics
├── logs/hs_err_pid*.log  native JVM crash (ONNX/libonnxruntime)
├── logs/java_pid*.hprof  heap dump on OutOfMemoryError
├── backup/         default for backup targets
├── models/         ONNX model and tokenizer
└── instance.json   PID/mode of the running process (only with `serve`/`stdio`)
```

- `logs/kb.log` rotates daily or at 100 MB per file, **7 days** retention,
  total cap 700 MB, old files as `.gz`. `stdout` stays pure JSON-RPC in stdio mode;
  logs always go to `stderr` and to the file.
- Under systemd, `stderr`/`stdout` additionally end up in the journal
  (`journalctl -u kb -f`).
- For host-native runs the same crash protection as in the container is recommended:
  `-XX:ErrorFile=$KB_HOME/logs/hs_err_pid%p.log -XX:+HeapDumpOnOutOfMemoryError
  -XX:HeapDumpPath=$KB_HOME/logs`. A native `SIGSEGV` cannot be caught from Java;
  the file is the only diagnostic.
- ONNX is hard-limited: `threads` ≤ 2, `batch-size` ≤ 8. Higher configurations
  are clamped and logged as WARN. The startup self-test embeds a fixed
  sentence; on failure the service stays up, search falls back to keyword and
  `kb_health` reports `embedding: fallback` with `DEGRADED`. A missing model,
  by contrast, remains the deliberate keyword-only operation (`embedding: unavailable`, `READY`).
- Health: `curl -fsS http://127.0.0.1:8080/actuator/health` (`serve` only).
  `DEGRADED` means index drift; `DOWN` means the database (Derby/H2) or Lucene is not
  reachable. The details contain `index_lag`, `reasons`, `derby`, `documents`, `chunks`,
  `indexed_chunks`, `derby_rev`, `max_document_rev` and `next_step`.

### Embedding metrics (since 2026-10)

`kb_health` (and `/actuator/health`) distinguishes **vectors** from **covered
chunks**. That is no contradiction: identical chunk text shares one cache entry
(SHA-256), so `embedded_vectors` is normally smaller than `chunks`.

| Field | Meaning |
|---|---|
| `embedded_vectors` | distinct rows in the embedding cache (body model) |
| `covered_chunks` | active chunks for which a vector exists in the cache |
| `embedding_coverage_ratio` | `covered_chunks / chunks`, 0…1, rounded to 4 digits |
| `orphaned_embeddings` | cache rows without a matching chunk; informational only, not an error |
| `embedding_lag` | set only when `covered_chunks < chunks` |

- **Assessment:** `DEGRADED` with reason `Embedding coverage is incomplete: …` only
  when coverage is missing. Orphans alone (`orphaned_embeddings > 0`) leave the status
  `READY`; they only cost space and are cleaned up by `doctor`/`rebuild-index`/`batch`.
- **Deprecated (one release):** `embedded_chunks` = alias for `embedded_vectors`,
  `embedded_coverage` = alias for `covered_chunks`. Do not use them for new evaluations.
- `kb_stats` is the one aggregate view: `documents`, `chunks`, `indexed_chunks`,
  `embedded_vectors`, `embedding_coverage_ratio`, `covered_chunks`, `failed_documents`,
  `unresolved_skipped_items`, `query_count` and per source `documents`/`chunks`/`versions`.
  `kb_list_sources` remains the pageable source list, `kb_health` the status light.
  The online percentiles (`latency_p50_ms`/`latency_p95_ms`) use the
  last 20 000 `query_log` rows with latency, so the overview does not get more
  expensive as the history grows. `search_p50/p95_ms` names the same search core
  explicitly; stage percentiles come from the schema v8 columns, MCP/HTTP/provenance
  percentiles come from the in-memory ring and are empty after a restart. `n` is
  in `*_sample_count`/`latency_sample_count` respectively.
  `kb_stats`/`kb_health` are read-through cached (`KbReadCache`): the first
  call computes, subsequent hits read the cache. Index/corpus changes
  (`derbyRev`, `luceneGen`, `chunkCount`) or TTL start a
  background refresh; the caller sees the old value with `cache_stale=true`.
  TTLs: `kb.cache.stats-ttl-seconds` (30), `kb.cache.health-ttl-seconds` (60).
  The structural table branch (`kb.search.table-branch-*`) runs only for
  lookup queries and only in the hybrid path with a query vector. `table_rank` is missing
  outside the branch; a set `KB_SEARCH_TABLE_BOOST>0` disables
  the branch at startup (`TableBranchConfigGuard`, WARN in the log).
- `kb_ingest_status` additionally delivers, besides status/timings, the Spring Batch counters
  `read_count`, `write_count`, `commit_count`, `read_skip_count`, `write_skip_count`,
  `filter_count`, `failed_count`, `exit_code`, `start_time` and `end_time`.
- The same view without HTTP:

  ```bash
  java -jar target/kb.jar --kb.home=./data --kb.mode=status
  java -jar target/kb.jar --kb.home=./data --kb.mode=doctor
  ```

  Exit codes: `0` = READY, `1` = DEGRADED, `2` = DOWN/error.

`/status` and `/dashboard` share a **10-second snapshot** of the same
status/statistics values. After expiry the GUI first reads the last persisted
`metric_snapshot` run (`source=kb`, `scope=instance`, max. 120 s old) and only then
recomputes live; the new run is written. A run older than 30 s is marked
`STALE`. A click therefore does not repeat the expensive Derby queries; the
page keeps showing `checked_at` from the snapshot. The GUI snapshot skips
the ANN probe (`ann_recall: not_checked`); `/actuator/health`, `doctor`, `status` and
`kb_health` still measure it. The `metric_snapshot` table is deliberately
source-agnostic: JUnit or HomeAssistant adapters write `source`/`scope`/
`metric` and need no schema upgrade.

### Expected PDFBox warnings

Some IBM PDFs contain LZW-compressed images without a clean EOD ending. PDFBox reports
`Premature EOF in LZW stream` with a stack trace but then delivers a partially
decoded image; the extractor keeps it as long as decoding does not fail
hard. The batch continues. The logger
`org.apache.pdfbox.filter.LZWFilter` is therefore set to `ERROR` so this expected
case does not flood the operational logs. Real PDFBox errors remain visible.

### Web-Security

All HTML responses carry `Content-Security-Policy` without `unsafe-inline` for styles
or scripts, `frame-ancestors 'self'` (the PDF page iframe stays same-origin),
`Referrer-Policy: same-origin` and `X-Content-Type-Options: nosniff`. The admin login
throttles failed attempts per remote address and user name (5/minute, 15 minutes
lockout, HTTP 429 with `Retry-After`). On a non-loopback bind with an empty
`KB_MCP_TOKEN` the start logs a warning.

### ANN self-recall (since 2026-10)

Coverage only counts **that** a vector exists. The ANN probe checks whether the
approximate HNSW graph also finds it again: `n` sampled chunk vectors are
each used as their own KNN query (k=3, unfiltered). A hit counts when
the sampled chunk is in its own top-3. Vectors come from the
Lucene vector data (not from the embedding cache), i.e. exactly the values with which
the graph was built; the probe is purely read-only.

| Field | Meaning |
|---|---|
| `ann_recall` | `hits / samples` (0…1) or `disabled`/`unavailable`/`not_checked` (GUI) |
| `ann_recall_hits` | hits among the completed samples |
| `ann_recall_samples` | samples actually measured (may be below the configuration) |
| `ann_recall_ci_low` / `ann_recall_ci_high` | Wilson 95 % interval |
| `ann_recall_duration_ms` | runtime of the probe |

- Property `kb.health.ann-recall-samples` (env `KB_HEALTH_ANN_RECALL_SAMPLES`, default
  `200`, `0` = off). At `0` `kb_health`/`doctor` reports `ann_recall: disabled` and
  does **not** degrade.
- Time cap: 1,5 s per probe. If it is reached, the probe stops and
  `ann_recall_samples` reports the `n` reached (the default 200 on 35k chunks is
  clearly below that).
- `k=3` is deliberately strict: Lucene searches the HNSW graph with beam width `k`, while
  productive vector search runs with `kb.search.vector-top-k` (default 50).
  A low value here therefore means "the graph does not find the vector at small k",
  not "the vector is missing".
- Threshold: `ann_recall < 0.98` ⇒ `DEGRADED` with reason `ann_recall_below_target: …`.
  The exit codes of `doctor` stay unchanged (`0`/`1`/`2`); the probe only adds
  another DEGRADED reason. `rebuild-index` is the next step.
- A probe failure (for example a closed index) is informational:
  `ann_recall: unavailable`, no status change.
- Reference measurement 2026-10-30 (35 371 chunks, `multilingual-e5-base`, 1 segment):
  `ann_recall=0.835` (167/200, Wilson 95 % CI 0.7773–0.88), 118–243 ms. At `k=50`
  (productive width) self-recall is 0.99. The default `doctor` therefore reports
  `DEGRADED` for this index; that is the measurement, not a defect of the vectors.

## MCP-Sessions

Streamable HTTP sessions live **only in memory** of the `serve` process
(`HttpServletStreamableServerTransportProvider`). After a restart – deployment,
upgrade, crash – every `Mcp-Session-Id` held by a client is invalid. The server
then answers with HTTP **404**; the message is (JSON-RPC code `-32603`):

```
Session not found: <alte-session-id>
```

This is neither a routing nor an auth error. The body is the serialized `McpError`
(field `jsonRpcError` with code `-32603`, plus stack trace); the client recognises the case by
HTTP 404 **and** the message `Session not found: <alte-session-id>`. A retry with
the same ID cannot succeed; the client must send a **new `initialize`** and
repeat the original call **once**. With `KB_MCP_TOKEN` set, the
bearer token also applies to the new `initialize`. Old IDs need no cleanup.

| Property | Env | Default | Meaning |
|---|---|---|---|
| `kb.mcp.keep-alive-seconds` | `KB_MCP_KEEP_ALIVE_SECONDS` | `30` | Ping interval per session; keeps healthy but idle clients inside the sweep window. `0` = off |
| `kb.mcp.session-sweep-seconds` | `KB_MCP_SESSION_SWEEP_SECONDS` | `1800` | Sessions without a request and without an open stream are discarded after this window. `0` = off |

The sweep is pure memory hygiene; it does not replace a client reconnect. On a 404 with
a sent `Mcp-Session-Id`, a filter additionally sets `Mcp-Session-Invalid: true` and
`Retry-After: 0` – status, content type and body stay unchanged.

Retry pattern for a simple HTTP client:

```js
// pseudocode: initialize returns the new ID in the response header.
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
    return reconnectAndRetry(url, token, payload); // exactly once
  }
  return res;
}
// reconnect: POST initialize without Mcp-Session-Id, read the new ID from the header,
// then send notifications/initialized and the failed call with the new ID.
```

```bash
# new session (without Mcp-Session-Id); take the ID from the response header.
SID=$(curl -si -X POST http://127.0.0.1:8080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"curl","version":"0"}}}' \
  | tr -d '\r' | awk -F': ' 'tolower($1)=="mcp-session-id"{print $2}')

# the previously failed call, now with the new ID.
curl -sS -X POST http://127.0.0.1:8080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -H "Mcp-Session-Id: $SID" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'
```

## Metrics

Micrometer is available through Actuator; no additional dependency. Reachable under
`/actuator/metrics/<name>`:

| Metric | Type | Tags | Meaning |
|---|---|---|---|
| `kb.search.latency` | Timer | `mode`, `outcome` | search including embedding and Lucene |
| `kb.search.hits` | Counter | `mode` | delivered hits |
| `kb.ingest.duration` | Timer | `outcome` | runtime of the batch job |
| `kb.index.catchup.duration` | Timer | `outcome` | Derby→Lucene catch-up |
| `kb.index.catchup.chunks` | Counter | – | chunks written during it |

Alerting: `index_lag=true` for longer than 10 minutes, `status=DOWN` or repeated
`outcome=failed` timings.

## Deployment-Preflight

Before an rsync/deployment of both homes (source and target), stop `serve` and
compare the provenance:

```bash
scripts/deploy-check.sh "$KB_HOME" "$KB_PROD_HOME"
```

The script runs `doctor` for both homes and aborts with exit 1 if
`build_dirty=true`, if a build SHA is missing or differs, or if the
`corpus_fingerprint` (`chunk_count:document_count:max_document_rev:sha256`)
is not identical. A build from a dirty worktree is therefore never let through as a
clean deployment.

## Backup

Prerequisite: `serve` is stopped, `target/kb.jar` is built (`mvn package`).

```bash
scripts/kb-backup.sh /backup/kb-2026-10-24
# or without a target: $KB_HOME/backup/kb-<UTC-timestamp>
```

The script checks the jar, the DB directory and a running instance, and calls
`--kb.mode=backup --kb.backup-dir=…`. For Derby it checks `service.properties` and
`seg0` in the target; for H2 a ZIP archive is created. On errors the partial target
remains for diagnosis.

Manually (without the script):

```bash
java -jar target/kb.jar --kb.home=./data \
  --kb.mode=backup --kb.backup-dir=/backup/kb-2026-10-24
```

**Derby:** `SYSCS_UTIL.SYSCS_BACKUP_DATABASE` writes the directory backup.
**H2:** `BackupService` uses `BACKUP TO` and places `kb.zip` in the target. An H2 restore
drill is **not tested yet**; the existing `kb-verify-restore.sh` covers Derby. Until then
additionally keep a volume snapshot of the whole `KB_HOME` with the service stopped for H2.

**Online backup through the admin UI:** with admin enabled,
`/admin/backups` starts the same `BackupService.backup` in the running `serve` JVM and places
the backup under `KB_HOME/backup/kb-<UTC>`. That is a consistent DB snapshot
without Lucene; no restart is needed afterwards. An H2 in-memory backend fails with
a visible `FAILED` job. Verify only checks presence/shape, not a
restore.

Rules:

- **Do not back up Lucene.** After a restore the index is rebuilt from the DB.
- `raw/` is optional. Without `raw/` only the normalized text is present in
  the DB after a restore.
- Retention: 7 daily, 4 weekly copies. Copy backups outside `KB_HOME` or
  to another medium.
- A backup is only usable after a successful restore drill.

**Docker:** back up the `kb-data` volume only with the container stopped. Either the
app backup mode (`docker compose run --rm kb --kb.mode=backup …`) or a
`tar` snapshot of the volume; for an online DB backup with a running container
use `/admin/backups`. Commands and restore into an empty volume are in
[DOCKER.md](DOCKER.md#persistence-and-backup).

## Dev→Prod-Sync

For the regular path from development data to `kb.example.org` there is a
portable backup bundle (`--kb.mode=export`) and the admin upload under
`/admin/import`. The actual swap runs offline in the container entrypoint;
the previous DB stays under `backup/pre-import-<UTC>`. Procedure, rollback and
limits: [SYNC.md](SYNC.md).

## Restore drill (monthly)

The drill copies the backup into a temporary home, checks Derby with `status`, rebuilds
Lucene and finally requires `READY`. Real data is only read; the
temporary home is removed by `trap`. **H2 is currently not part of the drill.**

```bash
scripts/kb-verify-restore.sh /backup/kb-2026-10-24
# Derby readability only, without a rebuild:
KB_DRILL_REBUILD=false scripts/kb-verify-restore.sh /backup/kb-2026-10-24
```

Expectation: `derby: up`, plausible `documents`/`chunks`, then
`restore drill OK`. An empty backup is reported as a warning, not as the success of a
non-empty restore. On errors the script names the step; the temporary directory
is removed on exit (start with `bash -x` for a deeper diagnosis).

## Restore in an emergency

1. Stop `serve` and check that no `kb` process is still running.
2. Move the current Derby directory aside:
   `mv "$KB_HOME/derby/kb" "$KB_HOME/derby/kb.broken-$(date -u +%Y%m%dT%H%M%SZ)"`.
3. `cp -a /backup/kb-2026-10-24/kb "$KB_HOME/derby/kb"` (or the subfolder that
   contains `service.properties`) and remove any existing `db.lck`.
4. Optionally copy `raw/` back from the backup.
5. `java -jar target/kb.jar --kb.home=./data --kb.mode=rebuild-index`
6. `java -jar target/kb.jar --kb.home=./data --kb.mode=doctor` → `READY`.
7. Start `serve` and check `/actuator/health`.

## Runtime ingestion

New content in the running `serve` process arrives through the MCP tool `kb_ingest`.
Two switches control this; **both** must be `true`, otherwise `kb_ingest` and
`kb_ingest_status` are missing from `tools/list` and cannot be called:

| Property | Env variable | Default | Effect |
|---|---|---|---|
| `kb.admin.enabled` | `KB_ADMIN_ENABLED` | `false` | admin subsystem: `/admin`, admin jobs, ingest service in the `serve` JVM |
| `kb.admin.ingest-enabled` | `KB_ADMIN_INGEST_ENABLED` | `false` | additionally exposes `kb_ingest`/`kb_ingest_status` through MCP |

- **Shared deployments** (for example `kb.example.org`) set `KB_ADMIN_INGEST_ENABLED=false`.
  The MCP server then offers only the six read-only tools (`kb_search`,
  `kb_get_document`, `kb_list_documents`, `kb_list_sources`, `kb_stats`, `kb_health`).
- **Ingestion only on the dedicated admin host:** there `KB_ADMIN_ENABLED=true` and
  `KB_ADMIN_INGEST_ENABLED=true` (eight tools). A full rescan blocks the index for
  several minutes and must not be triggerable by arbitrary MCP clients.
- The admin UI (`/admin`) still depends only on `kb.admin.enabled`; the new flag
  affects only the MCP tools.
- Prerequisites for a run: an MCP client against `http://127.0.0.1:8080/mcp` and,
  with `KB_MCP_TOKEN` set, the bearer token.
- The job runs in the same JVM, asynchronously and serialized; start/end/errors are in the
  audit log under `$KB_HOME/logs/`.
- A parallel call and unknown sources are rejected.
- An aborted run (container restart, OOM, native crash) leaves a
  Spring Batch execution in status `STARTED`. `serve` marks such executions as `FAILED` at
  startup and before every `kb_ingest`; otherwise "An ingest job is already
  running" would block every further run forever. The reason is in `logs/kb.log`.
- No separate `batch` process against the same Lucene index, not even with H2.
- Omit `source` to process all enabled sources; `full_rescan` forces
  a complete run.

## Rebuilding the index

Needed after a restore, a dimension change of the embedding model, a Lucene error or
drift (`index_lag`). Stop the daemon first.

```bash
java -jar target/kb.jar --kb.home=./data --kb.mode=rebuild-index
```

The rebuild reads chunks and cached embeddings from the database (Derby or H2) and
swaps the Lucene directory atomically. Without an available model it indexes without
vectors; keyword search stays complete, hybrid falls back to keyword.

## Ingest-Scheduler (opt-in)

Without `kb.ingest.schedule.cron` there is no scheduler. If a cron is set, `serve`
starts the same guarded ingest job as `kb_ingest`: one job at a time, no
`full-rescan`, abort after `kb.ingest.schedule.max-runtime-minutes` (default 120).
Freshness and errors appear as `last_ingest_*`/`next_run` in `status`, `kb_health`,
`/actuator/health` and `/status`. Prerequisite is `kb.admin.enabled=true`; without it
the run is recorded as `SKIPPED`. Alternative: an external timer plus
`--kb.mode=batch` (then `serve` must be stopped for the run).

## Retention and garbage collection

> **State 2026-11-08:** The `--kb.retention.*` flags are in this build
> **not implemented**. `doctor` currently reports no raw GC/query-log
> retention, and the following commands are the target picture, not current
> behavior. Only `metric_snapshot` has a retention. See
> [SEARCH.md](SEARCH.md#online-metrics).

Raw blobs are content-addressed and are not overwritten on re-ingest; without GC
`$KB_HOME/raw` grows monotonically. `doctor` therefore computes the reference reconciliation against
`document.raw_path` (all statuses) and `document_asset.blob_path` and additionally reports
`query_log` age and size. The default is dry-run:

```bash
# report (read-only)
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor

# apply the raw GC
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor --kb.retention.raw-dry-run=false

# apply query-log retention (default window 180 days)
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor \
  --kb.retention.query-log-dry-run=false --kb.retention.query-log-days=180
```

Safety rules: blobs within the grace period (`raw-grace-hours`, default 24) are
never deleted; `DELETED`/`DISABLED` documents keep their blobs for a restore; with an
empty document table deletion is refused. `query-log-days=0` disables
retention. After deletion `kb_stats` and the online percentiles describe only the
retained window. Details and flags: [USAGE.md](USAGE.md#retention-and-garbage-collection).

<a id="quellen-name-bereinigen" name="quellen-name-bereinigen"></a>
## Cleaning up a duplicate source name

`source.name` is the public key for `--kb.source`, admin jobs and MCP; names
must therefore be globally unique. The DB constraint stays `(kind,name)`. Legacy
data with two rows of the same name is no longer silently selected:
`findByName` reports the ambiguous state with a pointer here.

1. Stop all modes on the affected `KB_HOME` (`serve`, `batch`, `rebuild-index`, …).
2. Create a backup, see [Backup](#backup).
3. Check the affected rows with Derby `ij` against `$KB_HOME/derby/kb` and rename one row:

   ```bash
   ij
   ij> connect 'jdbc:derby:/path/to/data/derby/kb';
   ij> SELECT id, kind, name FROM source WHERE name = 'docs';
   ij> UPDATE source SET name = 'docs-html' WHERE id = 42;
   ij> exit;
   ```

4. Restart `serve` or the next mode.

Afterwards the name is unique again. The rename changes the public key:
scripts, schedules and jobs that use the old name must be adjusted. For
H2 the same procedure applies through the H2 console; the application checks uniqueness
independently of the backend.

## Schema-Upgrade

`schema_version` is at **8**. On every start additive, idempotent
`ensure*` steps run: they add missing tables and columns (`admin_job`,
`skipped_item`, the `query_log` answerability columns, `chunk.source_line_*`/
`presentation`, `document_asset` including `description` for diagram text and
`metric_snapshot`); missing page ranges (`chunk.page_from`/`page_to`) are
filled in. `schema_version` then records **8**.
A general migration tool for future
versions is still missing; `DatabaseBootstrap` aborts **fail-fast** when the stored
version is newer than the binary.

1. Stop the daemon and create a backup (see above).
2. Deploy the new jar.
3. Run `status`/`doctor`. With a newer version the application does not start and names
   the expected/found version.
4. On failure: roll back the old jar and the backup; no manual schema changes.
5. After a successful start: `rebuild-index` if parser, chunker or
   embedding dimension have changed. For already present chunk page fields
   `rebuild-index` is enough (no re-ingest, no re-embedding).

## Single instance and diagnostics

| Symptom | Cause | Action |
|---|---|---|
| `XSDB6` / boot error "another instance is running" | second process on the same `KB_HOME` | stop the other process; do not delete `instance.json` and `.kb.lock` manually while the process is alive |
| `DEGRADED`, `index_lag=true` | DB and Lucene diverge | `rebuild-index`; for `PENDING` documents run `batch` first |
| `DOWN`, `derby: unreachable` | wrong path, broken DB, lock | check `kb.db.url`/`KB_HOME`, `logs/derby.log`, single instance |
| H2 file locked / `Database may be already in use` | second process on the same home | stop the other `serve`/`batch`; `AUTO_SERVER` does not replace a Lucene writer |
| H2 empty after the switch | `KB_DB_URL` points to a new home | ingest H2 from scratch; there is no Derby→H2 migration |
| `DOWN`, `lucene: unreachable` | index path/disk | `logs/kb.log`, `rebuild-index` |
| Search returns less than expected | hybrid without a model | `kb_stats`/log for `embedding_available`, install the model if needed and `rebuild-index` |
| Backup refused | the daemon is still running | stop the process, start the backup again |

## Schedule (external)

While `serve` is stopped, via systemd timer or cron:

```
daily 02:00         Confluence incremental (batch)
weekly Sun 03:00    public docs (hash-based, mostly a no-op)
monthly             restore drill + manual IBM offline import
```

A running daemon and a batch run exclude each other. For ingestion with a running
daemon use `kb_ingest` in the same JVM; the daemon does not need to be stopped for that.
A separate `batch` process remains excluded.

### ANN self-recall and deleted vectors

A full rescan deletes and replaces chunks; the old vectors remain in the vector field
until the segment merge. The probe therefore samples **only live documents**
(`LiveDocs` check per leaf). Without this filter a freshly rescanned
index falsely reports ~0,81 instead of 0,99, because deleted chunks can never
return themselves. Measured after the `ibm-zos` rescan: 0,81 → 1,00.

## Capacity

Read-only measurement of the search core with `--kb.mode=load-test`: several threads call the
real `SearchService` in-process (top-8, snippet budget 300, default `hybrid`),
warmup 5 queries, then `kb.load.queries` searches distributed over `kb.load.clients`
threads. The mode takes the normal instance lock, writes
`$KB_HOME/eval/load-test.md` and changes no defaults, thread counts or
cache sizes. Attention: every measurement call goes through the real `SearchService` and
writes a `query_log` row (plus 5 warmup rows). A load test therefore distorts
`query_count`, the verdict fill rate and every later `pi` sample; for
clean measurements use a separate `KB_HOME`.

```bash
KB_HOME=/path/to/data java -jar target/kb.jar \
  --kb.mode=load-test --kb.load.clients=8 --kb.load.queries=40
```

Measurement 2026-10-31, IBM corpus in the dev data directory (`multilingual-e5-base`,
ONNX threads 2, query cache 256, 4-core host). Three runs per variant; the median is
given, the range in parentheses.

| Run | distinct questions | qps | p50 | p95 | p99 | Errors | Embedding share |
|---|---|---|---|---|---|---|---|
| Default list (8 questions, cyclic) | 8 | **51,8** (48,7–53,8) | 79 ms (79–90) | 337 ms (320–344) | 400 ms (371–415) | 0 | 20–24 % |
| 40 IBM gold questions (`--kb.load.query-file`) | 40 | **25,7** (23,8–32,6) | 268 ms (215–302) | 503 ms (382–520) | 528 ms (423–569) | 0 | 48–51 % |

The single run of the command above (last run) yielded 50,57 qps, p50 86 ms, p95 342 ms,
p99 365 ms, 0 errors, embedding share 21 %. Raw report:
`$KB_HOME/eval/load-test.md` (each run overwrites it).

### Interpretation

- **The audit value is not reproducible in-process.** The observation from outside
  (8 parallel MCP calls, wall 2,9 s, p95 2,5–2,9 s, ~2,7 qps) contrasts with 24–33 qps
  (cold) and 49–54 qps (warm) and p95 ≤ 0,52 s in the search core.
- **No single bottleneck.** With 40 distinct questions the time splits roughly in
  half: query embedding (ONNX) 48–51 %, rest (Lucene, answerability, query log)
  49–52 %. Neither ONNX nor Lucene dominates alone.
- **Repeated questions are cheaper.** The 256-entry query vector cache lowers the
  embedding share to 20–24 % and doubles throughput (25,7 → 51,8 qps).
  Cold inference costs, but is not the only cause.
- **The gap lies outside `SearchService`.** The load test measures neither
  MCP JSON rendering nor highlight/snippet building nor HTTP. The next step
  would be measuring that layer, not optimizing the search core.

### Limit

- Defensible statement: **8 concurrent clients, ~26 qps cold / ~52 qps warm,
  p95 ≤ 0,52 s, 0 errors** on this host. That is the measured capacity of the
  search core, not a promise for the MCP path.
- Above 8 clients and for the MCP/HTTP path there is no measurement; a
  queue with 503 is not implemented.
- For cold measurements use a query file with at least as many distinct questions
  as searches (`--kb.load.query-file`); otherwise the query cache kicks in.
