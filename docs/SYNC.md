---
status: active
updated: 2026-12-06
supersedes: []
---

# Dev → Prod Sync

Goal: move the corpus updated in development to `kb.example.org` in a controlled way,
without overwriting the running production DB or copying Lucene.

## Why no live copy

- **Derby has one writer.** A running `serve` process holds the DB and Lucene.
- **Lucene is derived.** After a DB restore the index is rebuilt from Derby.
- **Schema and foreign keys.** A raw file swap without a version check can leave an
  incompatible DB behind.
- **Rollback.** The old DB stays as a complete directory.

Therefore: **portable ZIP bundle + offline swap at container start**. No live import
inside the `serve` JVM.

## Bundle

`--kb.mode=export` produces a ZIP:

```text
manifest.json
derby/kb/...          # complete Derby backup incl. embeddings
raw/...               # raw originals, when present (content-addressed)
```

`manifest.json` holds the format, creation time, app version, schema version, DB product,
DB path, counters (Sources/Documents/Sections/Chunks/Embeddings), the source names and
`rawIncluded`. Lucene is **not** included. A bundle without `raw/` keeps the target's
existing raw tree; a bundle with `raw/` replaces it together with the database.

## Export in development

`serve` must be stopped (Derby/Lucene writer):

```bash
# local
java -jar target/kb.jar --kb.home=./data --kb.mode=export \
  --kb.export-file=/backup/kb-backup-$(date -u +%Y%m%dT%H%M%SZ).zip

# Docker
docker compose stop kb
docker compose run --rm kb --kb.mode=export \
  --kb.export-file=/data/backup/kb-backup-$(date -u +%Y%m%dT%H%M%SZ).zip
docker compose up -d kb
```

Next to the ZIP a `<file>.sha256` appears. The ZIP is ~400 MB for the current IBM/Spring
corpus (embeddings included).

## Import into production

1. Open `https://kb.example.org/admin/import` and log in.
2. Upload the ZIP. The upload only checks manifest, format, schema version, DB product and
   size; it swaps **nothing**.
3. Check the manifest (Documents/Chunks/Embeddings, schema, source).
4. Click **Apply on next restart**. The status becomes `PENDING`.
5. Restart the container:

```bash
cd "$KB_PROD_HOME"
docker compose restart kb
```

The entrypoint sees `import/pending.json`, calls `--kb.mode=apply-import`, moves the old
DB to `backup/pre-import-<UTC>/kb` and the old raw tree to `backup/pre-import-<UTC>/raw`,
copies the new DB to `derby/kb`, restores `raw/` when the bundle contains it, removes
`db.lck` and then runs `--kb.mode=rebuild-index`. Only after that does `serve` start.

6. Verify:

```bash
curl -fsS http://127.0.0.1:8080/actuator/health
# or in the admin UI: /admin/import → Last apply result
```

## Rollback

The previous DB stays complete:

```bash
cd "$KB_PROD_HOME"
docker compose stop kb

# new DB aside, old one back
mv data/derby/kb data/derby/kb.imported-$(date -u +%Y%m%dT%H%M%SZ)
cp -a data/backup/pre-import-<UTC>/kb data/derby/kb
rm -f data/derby/kb/db.lck
# restore the matching raw originals if the bundle replaced them
mv data/raw data/raw.imported-$(date -u +%Y%m%dT%H%M%SZ) 2>/dev/null || true
cp -a data/backup/pre-import-<UTC>/raw data/raw 2>/dev/null || true

docker compose run --rm kb --kb.mode=rebuild-index
docker compose up -d kb
```

## What gets replaced

The bundle is a **full snapshot**, not a merge. It replaces all DB content, including
`query_log`, `admin_job` and the Spring Batch metadata. Production logs and production job
history are lost in the process. If that is not acceptable, a logical JSONL import with
merge is needed later (not part of this variant).

## Prerequisites and limits

- **Derby only.** H2 bundles are rejected. The export can create H2, but `apply-import`
  checks `dbProduct=derby`. The shipped `docker-compose.yml` therefore uses **Derby as the
  default**. If the target still runs on H2, `/admin/import` shows a warning and disables
  the upload; set `KB_DB_URL` to Derby and restart.
- **Schema version:** bundle schema <= production jar schema. On a schema upgrade deploy
  the new jar first, then import.
- **Model:** the embeddings are in the DB. Hybrid search needs the embedding model on
  production under `$KB_HOME/models`; otherwise search falls back to keyword.
- **Raw paths:** the DB contains absolute URIs from development (`$KB_HOME/data/...`). The
  production Compose mounts the same paths read-only. For new sources in the container
  prefer `/documents/...` and mount `./documents:/documents:ro`; re-ingestion and import
  then work with the same path.
- **Downtime:** the swap runs at restart; the rebuild for 27k chunks takes about 25 s
  (without a model) up to a few minutes with embeddings.
- **Upload limit:** `KB_IMPORT_MAX_BYTES` (service) and `KB_IMPORT_MAX_FILE_SIZE` /
  `KB_IMPORT_MAX_REQUEST_SIZE` (multipart, default 4 GB) must match. Check Traefik/proxy
  limits separately.
- **No secrets in the bundle.** The ZIP contains documents, chunks, embeddings and logs,
  but no admin passwords or MCP tokens. IBM texts are copyrighted: store the ZIP
  internally only and delete it after a successful import.

## Admin UI and permissions

- `/admin/import` sits behind the existing admin login (`ROLE_ADMIN`) and CSRF. The
  multipart filter parses `_csrf` before the security filter.
- The import needs **no** password from a separate server config file; the session of the
  logged-in admin is enough. The tool reads no secret files.
- The GUI does **not** start its own container and gets no Docker socket. The restart
  stays a deliberate Docker/Compose action; that keeps the application unprivileged.
- After a successful apply the bundle can be deleted via the UI (`APPLIED` → Delete). A
  `PENDING` bundle is deliberately not deletable.
