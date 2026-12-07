---
status: active
updated: 2026-12-06
supersedes: []
---

# Installation

`kb`/`rag-mcp` runs as a single JVM on one Linux or macOS host. The installer keeps
program files, configuration, data and logs separate, verifies every download against a
published SHA-256 and never overwrites an existing knowledge base.

## Supported platforms

| Platform | Status | Installer |
|---|---|---|
| Linux x86_64 / arm64 | supported | `install.sh`, systemd user unit |
| macOS x86_64 / arm64 | supported | `install.sh`, LaunchAgent |
| Homebrew (macOS/Linuxbrew) | supported from v0.2.0 | `Formula/rag-mcp.rb` published with each release |
| Windows | not supported natively | use Docker or WSL2; the jar itself is portable |

The jar is architecture-independent; the checks exist to fail early on an untested
platform instead of leaving a half-working installation.

## Requirements

- **Java 21** (JRE is enough) on `PATH` or in `JAVA_HOME`.
- `curl` or `wget`, `tar`, and a SHA-256 tool (`sha256sum`, `shasum` or `openssl`).
- About 1 GB free disk for the program and an empty demo home; real manuals need more.
- No root for a per-user installation. Root is only required for `--system`.

If Java is missing or too old, the installer prints the command for the detected package
manager. With `--install-java` it runs that command (using `sudo` when needed).

## One-line install (recommended)

```bash
curl -fsSL https://raw.githubusercontent.com/dkruempe/rag-mcp/main/install/install.sh | bash
```

The script resolves the newest **stable GitHub release that contains the installer
assets** (never the development branch), downloads `kb-<version>.tar.gz`, verifies its
checksum and installs it under your home directory. v0.1.0 only published a jar and is
skipped automatically. It then initialises a demo home, generates an MCP bearer token and starts the
service.

Default layout:

| Purpose | Path |
|---|---|
| Program (versioned, `current` symlink) | `~/.local/share/rag-mcp` |
| Configuration (`application.yml`, `install.env`, token) | `~/.config/rag-mcp` |
| Data (`KB_HOME`: Derby/H2, Lucene, raw originals, backups) | `~/.local/share/rag-mcp/data` |
| Logs | `~/.local/state/rag-mcp/logs` |
| Launcher | `~/.local/bin/rag-mcp` |

All directories are created with owner-only permissions; the token and `install.env`
are `0600` (system install: `application.yml` and `install.env` are `0640 root:rag-mcp`,
`mcp.env` and the token stay `0600 root:root`). `XDG_DATA_HOME`, `XDG_CONFIG_HOME`, `XDG_STATE_HOME`, `--prefix`, `--config`,
`--data`, `--logs` and `--bin` override the defaults.

## Versioned install (change-controlled)

For a reproducible installation pin an exact release:

```bash
curl -fsSL https://raw.githubusercontent.com/dkruempe/rag-mcp/main/install/install.sh \
  | bash -s -- --version 0.2.0
```

The release assets are:

| Asset | Purpose |
|---|---|
| `kb-<version>.tar.gz` | `kb.jar`, `bin/rag-mcp`, `LICENSE`, `NOTICE`, `share/install.sh` |
| `kb-<version>.tar.gz.sha256` | checksum verified by the installer |
| `kb.jar`, `kb.jar.sha256` | plain jar for custom deployments |
| `rag-mcp.rb` | Homebrew formula for this release |

Every release is built only after `mvn verify` passes and is smoke-installed from the
published asset by CI. For an out-of-band checksum, set `RAG_MCP_SHA256=<hex>`; the
installer then verifies the archive against both the release file and the pinned value.
`RAG_MCP_BASE_URL` supports `file://` mirrors for air-gapped hosts; plain `http://`
mirrors produce a warning.

## Linux service

The installer writes a **systemd user unit** (`~/.config/systemd/user/rag-mcp.service`) and
enables it when a user session bus is available. It does not require root.

```bash
rag-mcp start
rag-mcp status
rag-mcp logs -f
rag-mcp restart
rag-mcp stop
```

The unit runs `rag-mcp __serve` in the foreground, restarts on failure and exchanges
buffers with systemd. Application logs stay in `~/.local/state/rag-mcp/logs/kb.log`; the
unit is additionally visible in `journalctl --user -u rag-mcp`. A user unit starts at
login; to start it at boot without an interactive session, run
`loginctl enable-linger "$USER"` once (or install with `--system`).

Without systemd (containers, minimal hosts) the same commands fall back to a background
process and a pid file under `$KB_HOME/run`.

### System-wide installation (optional)

```bash
sudo curl -fsSL .../install/install.sh | sudo bash -s -- --system
```

Defaults: `/opt/rag-mcp`, `/etc/rag-mcp`, `/var/lib/rag-mcp`, `/var/log/rag-mcp`,
`/usr/local/bin/rag-mcp`, system unit `/etc/systemd/system/rag-mcp.service`, dedicated
system user `rag-mcp`. Control it with `sudo rag-mcp ...` (the service control needs
root). Data and configuration are owned by the service user; `mcp.env` stays root-only
and systemd reads it before dropping privileges.

## macOS

The installer writes a LaunchAgent at
`~/Library/LaunchAgents/dev.dkruempe.rag-mcp.plist` and uses `launchctl`:

```bash
rag-mcp start        # launchctl bootstrap gui/$UID
rag-mcp status
rag-mcp logs -f
rag-mcp stop         # launchctl bootout
```

macOS ships no `sha256sum`; the installer uses `shasum -a 256` automatically. Java 21 can
be installed with `brew install --cask temurin@21` (or `--install-java`).

## Homebrew

The release workflow publishes a formula that installs the release archive, writes the
runtime layout under Homebrew's `var`/`etc` and registers a `brew services` definition.

```bash
brew tap dkruempe/rag-mcp https://github.com/dkruempe/rag-mcp
brew install rag-mcp
brew services start rag-mcp

rag-mcp status
rag-mcp config token
```

Paths under Homebrew: program in the Cellar with an `opt` symlink, data
`$(brew --prefix)/var/rag-mcp`, configuration `$(brew --prefix)/etc/rag-mcp`, logs
`$(brew --prefix)/var/log/rag-mcp`. `brew upgrade rag-mcp` replaces only the program;
data and configuration stay. `rag-mcp start|stop|restart|status|logs` also detects the
Homebrew-generated service unit; use `brew uninstall rag-mcp` (not `rag-mcp uninstall`)
to remove a Homebrew installation. If the formula is not yet in the tap, download
`rag-mcp.rb` from the release and install that file with `brew install ./rag-mcp.rb`.

Homebrew support starts with the first release that contains the native installer
(v0.2.0); v0.1.0 only published a jar.

## First steps

```bash
rag-mcp status                       # service + health
rag-mcp doctor                       # Java, paths, configuration, database
rag-mcp config token                 # Bearer token for remote MCP clients
rag-mcp connect                      # copy-paste snippets for OpenCode/Claude
```

Open <http://127.0.0.1:8080/>. The installer creates a small demo source; add your own
documents in the web UI or in `application.yml` and run:

```bash
rag-mcp ingest                       # stops serve, ingests, starts again
rag-mcp ingest --full                # full rescan after parser/chunker changes
```

Source configuration and supported formats: [SOURCES.md](SOURCES.md). Client wiring:
[USAGE.md](USAGE.md#connecting-clients).

## Updating and uninstalling

See [UPGRADING.md](UPGRADING.md) for the update, backup-before-update and rollback
procedure. In short:

```bash
rag-mcp update                 # latest release
rag-mcp update --version 0.3.0 # pinned release
rag-mcp uninstall              # remove the program, keep data and configuration
rag-mcp uninstall --purge      # additionally delete data/config/logs (asks for DELETE)
```

Updates never touch `KB_HOME`, `application.yml` or the token. The previous version stays
installed under `<prefix>/versions/` for rollback.

## Installation diagnostics

```bash
rag-mcp doctor
rag-mcp logs
rag-mcp version
```

Common failures and their fixes are in [TROUBLESHOOTING.md](TROUBLESHOOTING.md). The
installer is tested on Linux and macOS in CI, including repeated installs, wrong
checksums, updates, backups and uninstall with and without data removal.
