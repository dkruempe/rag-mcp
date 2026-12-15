---
status: active
updated: 2026-12-07
supersedes: []
---

# Backup and restore

A backup is only complete when it contains everything a restore cannot reconstruct.
Lucene is derived, but the database **and** the raw originals are not:

| Item | In the backup | Why |
|---|---|---|
| Derby database (`derby/kb`) | yes | Sources, documents, sections, chunks, embeddings, query log, batch metadata |
| H2 database (`h2/kb.zip`) when configured | yes | Same content |
| Raw originals (`raw/`) | yes | PDF/HTML bytes for the page viewer and re-parsing without a new download |
| `manifest.json` | yes | Format, schema version, counts, per-file checksums |
| Lucene (`lucene/`) | no | Rebuilt from the database |
| Logs, models, config, token | no | Not user content; keep configuration separately if needed |

## Create a backup

Native installation:

```bash
rag-mcp backup /backup/kb-2026-12-06
# default target: $KB_HOME/backup/kb-<UTC>
```

`rag-mcp backup` briefly stops a running service, runs `--kb.mode=backup`, and starts it
again. The command fails if the target already exists, so a backup never overwrites
another one.

From a source checkout:

```bash
scripts/kb-backup.sh /backup/kb-2026-12-06
# or directly
java -jar target/kb.jar --kb.home=./data --kb.mode=backup \
  --kb.backup-dir=/backup/kb-2026-12-06
```

Online backup through the admin UI (`/admin/backups`) uses the same service inside the
running `serve` JVM. It is consistent for the database; raw blobs are content-addressed
and immutable, so copying them while serving is safe.

Bundle layout:

```
kb-2026-12-06/
├── manifest.json
├── database/
│   ├── kb/            # Derby (service.properties, seg0, ...)
│   └── kb.zip         # H2 alternative
└── raw/
    └── <ab>/<sha256>
```

The bundle directory is created owner-only (`0700`). A backup contains internal
documents; copy it to an encrypted medium and protect it like the live `KB_HOME`.

## Verify a backup

```bash
java -jar target/kb.jar --kb.mode=verify-backup \
  --kb.restore-from=/backup/kb-2026-12-06
```

This checks:

- the manifest format and the schema version (a newer schema is refused),
- every database file against its recorded SHA-256,
- the presence and shape of the database payload,
- the raw tree against the recorded path/size digest.

A deep check additionally re-hashes every raw blob and verifies that its file name is
its SHA-256:

```bash
java -jar target/kb.jar --kb.mode=verify-backup --kb.restore-deep-verify=true \
  --kb.restore-from=/backup/kb-2026-12-06
```

## Restore

The service must be stopped. `restore` takes the instance lock and refuses to run while
another `kb` process owns `KB_HOME`.

```bash
rag-mcp stop
java -jar target/kb.jar --kb.home=./data --kb.mode=restore \
  --kb.restore-from=/backup/kb-2026-12-06
java -jar target/kb.jar --kb.home=./data --kb.mode=rebuild-index
java -jar target/kb.jar --kb.home=./data --kb.mode=doctor
rag-mcp start
```

What the restore does:

1. verify the bundle (same checks as above),
2. copy the current database and raw originals to
   `$KB_HOME/backup/pre-restore-<UTC>` before changing anything,
3. replace the database (Derby directory or H2 archive) and, when the bundle contains
   them, the raw originals,
4. delete the derived Lucene index so it cannot reference old chunk ids,
5. print the next steps.

A failure during the swap rolls back to the pre-restore copy. The command never
overwrites the live database without that copy. A restore does **not** rewrite
configuration: a Derby bundle needs the default Derby URL, an H2 bundle needs
`KB_DB_URL` to point at the restored H2 home. The other backend is moved aside so the
configuration cannot silently use stale data. A legacy DB-only bundle (no manifest) is
still accepted by `scripts/kb-verify-restore.sh` for drills, but the restore mode requires
a manifest so that checksums are actually verified.

If `raw/` is missing from an old backup, the database is restored but PDF/page endpoints
return 404 until the documents are ingested again. Keep full bundles for disaster
recovery.

## Restore drill

Run this monthly; a backup that has never been restored is not a verified backup.

```bash
scripts/kb-verify-restore.sh /backup/kb-2026-12-06
# database readability only, without an index rebuild:
KB_DRILL_REBUILD=false scripts/kb-verify-restore.sh /backup/kb-2026-12-06
```

An H2 bundle is restored the same way; the drill reads `dbProduct` from the manifest,
exports `KB_DB_URL` for the temporary home and fails if the restored database does not
report `h2: up`:

```bash
# KB_DB_URL is derived from the manifest; no manual export is needed
scripts/kb-verify-restore.sh /backup/kb-2026-12-06-h2

# after a real restore, start serve with the same URL:
export KB_DB_URL="jdbc:h2:file:$KB_HOME/h2/kb;AUTO_SERVER=TRUE"
rag-mcp start
```

There is no Derby→H2 migration. `KB_DB_URL` only selects H2 on a **fresh** `KB_HOME`;
to move an existing corpus, ingest it again under the H2 home (or export/import a
bundle). The CI job `H2 backup and restore drill` runs backup + drill on every build.

The drill restores into a temporary home, checks `status`, rebuilds Lucene and requires
`READY`. Real data is never touched; the temporary home is removed on exit. An empty
backup is reported as a warning, not as proof of a non-empty restore.

## Retention and off-site copies

- Keep at least 7 daily and 4 weekly copies; a release update creates an additional
  `pre-update-*` bundle.
- **Backup age is a doctor finding.** `--kb.mode=doctor` reports `backup-current` when
  the newest manifest bundle is ≤ 7 days old, `backup-stale` above 7 days, and
  `backup-missing` when no manifest bundle exists (a legacy directory without
  `manifest.json` is not a backup). Wire the doctor warning into the operator routine.
- Suggested schedule: one full backup per day after the last ingest, one weekly copy
  off-host, and a `verify-backup` + restore drill per week. The current corpus bundle is
  about 2.1 GB (database + raw originals; Lucene is rebuilt and not backed up), so plan
  roughly 15 GB for 7 daily + 4 weekly copies before compression.
- Copy backups outside `KB_HOME` (another disk, NAS or object store). The
  `backup/` directory inside the home is a staging area, not a disaster-recovery plan.
- After a restore, run `doctor` and check the document/chunk counts and the corpus
  fingerprint before trusting search results.

## Docker

```bash
docker compose down
docker compose run --rm -v "$PWD/backups:/backups" kb \
  --kb.mode=backup --kb.backup-dir=/backups/kb-2026-12-06
docker compose up -d
```

Restore into an empty volume with the same `--kb.mode=restore` command and the bundle
mounted read-only. Details: [DOCKER.md](DOCKER.md#persistence-and-backup).
