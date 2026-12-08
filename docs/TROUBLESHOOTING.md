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
| `unsupported operating system` | An OS other than Linux, macOS or Windows | Use Docker/WSL2 there; the native installers cover Linux, macOS and Windows |
| `Java 21 or newer is required` | Older or missing JRE | Install Java 21 (the installer prints the package command) or use `--install-java` / `-InstallJava` |
| `SHA-256 mismatch` | Corrupted download or a modified release | Retry; if it persists, the release asset is wrong — do not install it |
| `download failed … 404` | Release predates the installer or wrong `--version` | Use v0.2.0+; check `gh release list` |
| `release archive is incomplete` | Broken/partial upload | Report it; install the previous release |
| `no supported service manager` | Container or minimal host | The installer leaves a working `rag-mcp start` background mode |
| `$BIN_DIR is not on PATH` | `~/.local/bin` not exported | Add it to `PATH` or use the full launcher path |
| `running scripts is disabled on this system` | Windows execution policy | Use `rag-mcp.cmd` or `powershell -ExecutionPolicy Bypass -File ...`; otherwise `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned`, or `Get-Content install.ps1 -Raw \| powershell -NoProfile -` |
| `winget` missing on Windows | Minimal Windows image | Install `EclipseAdoptium.Temurin.21.JRE` manually or from <https://adoptium.net/> |
| `refusing release base` (Windows) | `RAG_MCP_BASE_URL` uses plain `http://` | Use `https://` (or `file://` for an offline mirror); pin `RAG_MCP_SHA256` for mirrors |
| `could not restrict permissions` (Windows) | Config/data/logs are on a filesystem without ACLs (FAT32/exFAT) | Move `-Config`, `-Data` and `-Logs` to an NTFS path |

The installer is idempotent: re-running it replaces the program files and keeps the token,
configuration, data and a running instance is stopped and restarted. If an install fails
before the `current` switch, the previous version stays active.

## Service and startup

| Symptom | Check | Fix |
|---|---|---|
| `Refusing to start: … KB_MCP_TOKEN is empty` | `rag-mcp config` | `rag-mcp config token`; or bind `127.0.0.1`; or set `KB_MCP_ALLOW_UNAUTHENTICATED=true` only behind an authenticating proxy |
| `Admin UI is enabled but neither … is set` | environment | Set `KB_ADMIN_PASSWORD_HASH` or `KB_ADMIN_PASSWORD` |
| `another kb process is running` | `rag-mcp status`, `$KB_HOME/.kb.lock` | Stop the service; only one process may own a `KB_HOME` |
| Port already in use | `ss -ltnp` (Linux), `netstat -ano \| findstr :8080` (Windows) | Change `KB_MCP_PORT`/`--port`, reinstall or edit `application.yml` |
| Service active but health unreachable | `rag-mcp logs` | Wait for the ONNX self-test; check host/port; `rag-mcp doctor` |
| `DEGRADED` health | `rag-mcp doctor` | `rag-mcp ingest` or `--kb.mode=rebuild-index`; check skipped items |
| Update fails with a file lock (Windows) | The JVM or antivirus still holds `kb.jar` | Stop the service, close editors/scanners, retry `rag-mcp update`. `rag-mcp` already stops the process and retries |

On a non-loopback host, the guard is intentionally a hard failure. Do not work around it
by exposing an open endpoint; set a token or terminate authentication in a reverse proxy.

On Windows there is no SIGTERM: `rag-mcp stop` terminates the recorded JVM (and ends the
logon task if one is registered). Never stop the service while `ingest`,
`rebuild-index` or `eval` is running. After an interrupted run, use
`--kb.mode=rebuild-index` and then `--kb.mode=doctor` (see [OPERATIONS.md](OPERATIONS.md)).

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
