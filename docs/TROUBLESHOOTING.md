---
status: active
updated: 2026-12-06
supersedes: []
---

# Troubleshooting

Start with:

```bash
rag-mcp status
rag-mcp doctor
rag-mcp logs -f
```

## Installation

| Symptom | Cause | Fix |
|---|---|---|
| `unsupported operating system` | Windows or an untested OS | Use Docker/WSL2 on Windows; Linux and macOS are supported natively |
| `Java 21 or newer is required` | Older or missing JRE | Install Java 21 (the installer prints the package command) or use `--install-java` |
| `SHA-256 mismatch` | Corrupted download or a modified release | Retry; if it persists, the release asset is wrong — do not install it |
| `download failed … 404` | Release predates the installer or wrong `--version` | Use v0.2.0+; check `gh release list` |
| `release archive is incomplete` | Broken/partial upload | Report it; install the previous release |
| `no supported service manager` | Container or minimal host | The installer leaves a working `rag-mcp start` background mode |
| `$BIN_DIR is not on PATH` | `~/.local/bin` not exported | Add it to `PATH` or use the full launcher path |

The installer is idempotent: re-running it replaces the program files and keeps the token,
configuration, data and a running instance is stopped and restarted. If an install fails
before the `current` switch, the previous version stays active.

## Service and startup

| Symptom | Check | Fix |
|---|---|---|
| `Refusing to start: … KB_MCP_TOKEN is empty` | `rag-mcp config` | `rag-mcp config token`; or bind `127.0.0.1`; or set `KB_MCP_ALLOW_UNAUTHENTICATED=true` only behind an authenticating proxy |
| `Admin UI is enabled but neither … is set` | environment | Set `KB_ADMIN_PASSWORD_HASH` or `KB_ADMIN_PASSWORD` |
| `another kb process is running` | `rag-mcp status`, `$KB_HOME/.kb.lock` | Stop the service; only one process may own a `KB_HOME` |
| Port already in use | `ss -ltnp` | Change `KB_MCP_PORT`/`--port`, reinstall or edit `application.yml` |
| Service active but health unreachable | `rag-mcp logs` | Wait for the ONNX self-test; check host/port; `rag-mcp doctor` |
| `DEGRADED` health | `rag-mcp doctor` | `rag-mcp ingest` or `--kb.mode=rebuild-index`; check skipped items |

On a non-loopback host, the guard is intentionally a hard failure. Do not work around it
by exposing an open endpoint; set a token or terminate authentication in a reverse proxy.

## Data and search

| Symptom | Cause | Fix |
|---|---|---|
| Results empty after a restore | Lucene was deliberately not restored | `--kb.mode=rebuild-index` |
| PDF pages return 404 after a legacy restore | The backup had no `raw/` originals | Re-ingest the documents; use full bundles next time |
| Chunk text looks old after a parser/chunker update | `rebuild-index` reuses stored chunks | `--kb.mode=batch --kb.full-rescan=true` |
| `schema version N is newer than this binary` | Old binary against a migrated database | Install the matching release or restore a pre-update backup |
| Search silently keyword-only | Embedding model missing or failed self-test | `rag-mcp doctor`; download the model or accept keyword fallback |
| Very slow first query | Model load / cold cache | Wait; check `doctor` latency and logs |

## Backup and restore

| Symptom | Cause | Fix |
|---|---|---|
| `Refusing to overwrite existing backup` | Target directory exists | Choose a new target or move the old one |
| `backup is not usable` | Checksum/tree mismatch | Do not restore it; create a new backup or use an older verified one |
| `restore: another kb process is running` | Service not stopped | `rag-mcp stop`, then retry |
| Restore succeeded but search is empty | Index intentionally deleted | `--kb.mode=rebuild-index` |
| Need the previous state after a bad restore | Pre-restore copy | It is under `$KB_HOME/backup/pre-restore-<UTC>` |

A backup is only proven by a restore drill; see [BACKUP.md](BACKUP.md).

## Updates

`rag-mcp update` rolls back automatically when the new version fails `doctor` or the
health check. The previous version stays under `<prefix>/versions/`, and the pre-update
bundle stays under `$KB_HOME/backup/pre-update-<UTC>`. See [UPGRADING.md](UPGRADING.md).

## Configuration diagnostics

`rag-mcp doctor` reports:

- unsafe or unauthenticated MCP exposure,
- tokens shorter than 16 characters,
- plaintext admin passwords,
- a missing or non-writable `KB_HOME`,
- a world-writable home,
- H2 selected while a Derby database exists.

Findings do not change the READY/DEGRADED/DOWN exit code by themselves; the startup
guards already refuse the dangerous combinations.

## Collecting a report

```bash
rag-mcp version
rag-mcp doctor
rag-mcp status
rag-mcp logs > /tmp/rag-mcp-logs.txt
java -version
```

Redact the token and document contents before sharing. Never paste `mcp-token`,
`application.yml` secrets or full log lines containing queries into a public issue.
