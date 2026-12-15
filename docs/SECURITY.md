---
status: active
updated: 2026-12-07
supersedes: []
---

# Security model

`kb` is a local-first service. It is not a multi-tenant system and it does not implement
per-user or per-document authorization. The security model is therefore about keeping the
host, the network boundary and the data directory under the operator's control.

Reporting a vulnerability: [../SECURITY.md](../SECURITY.md).

## Assets

| Asset | Sensitivity |
|---|---|
| Ingested documents and raw originals | Usually internal; may contain trade secrets |
| Database (`derby/`, `h2/`) | Full text, metadata and query log |
| MCP bearer token | Grants read access and, when enabled, ingestion |
| Admin password/hash | Grants ingestion, backup, import and configuration access |
| Backups | A complete copy of the data, often copied off-host |

## Network exposure

- The default bind is `127.0.0.1`; the default admin is disabled; runtime ingestion is
  disabled.
- An **empty** `KB_MCP_TOKEN` on a non-loopback host is refused at startup. The process
  exits with a message that names the host and the three safe options. The explicit
  escape hatch is `kb.mcp.allow-unauthenticated=true` and must only be used behind a
  reverse proxy that authenticates every caller.
- Bearer comparison hashes both sides and uses `MessageDigest.isEqual`, so the comparison
  is constant-time and does not leak the token length. The token is never logged.
- The server speaks plain HTTP. Terminate TLS in a reverse proxy; do not expose the port
  directly to an untrusted network. Set
  `server.servlet.session.cookie.secure=true` when the admin UI is reached through that
  proxy, and enable forwarded-header handling explicitly
  (`server.forward-headers-strategy=native` plus
  `server.tomcat.remoteip.internal-proxies=<proxy CIDR>`). It is off by default because
  the servlet container cannot distinguish a real proxy from any other client.
- `rag-mcp doctor` repeats the exposure check (as a finding) and warns about short tokens.

## Admin UI

- Optional (`KB_ADMIN_ENABLED=true`) and refuses to start without a credential.
- Prefer `KB_ADMIN_PASSWORD_HASH` (BCrypt). A plaintext password is accepted for
  convenience, encoded at startup and reported as a warning by `doctor`.
- Form login, session fixation protection (session id rotation), logout invalidation,
  `HttpOnly`/`SameSite=Lax` cookies and CSRF on every state-changing request except the
  separately token-protected `/mcp`.
- Failed logins are rate-limited per remote address and user name; state is process-local.
- The admin UI is not a public site. Put it behind a TLS reverse proxy with its own access
  control when it is reachable beyond loopback.

## OAuth (optional)

`kb.mcp.oauth.enabled=true` adds an in-process OAuth 2.1 authorization server for
directory clients. It is off by default; the bearer token is unchanged.

- **Consent is operator-controlled.** The authorize page requires
  `KB_OAUTH_PASSWORD`; without it the application refuses to start in OAuth mode.
  Failed attempts are throttled per remote address in memory (five per minute, fifteen
  minute lockout).
- **PKCE S256 only.** Authorization codes are single-use, short-lived (60 s) and bound
  to client id plus the exact registered redirect URI. `plain` challenges are rejected.
- **Redirect validation.** Registration accepts HTTPS and loopback HTTP only, rejects
  fragments and unknown client-auth methods. The authorize endpoint redirects an error
  only to an already registered URI, which prevents an open redirect.
- **Hashed secrets.** Client secrets, access tokens and refresh tokens are stored as
  SHA-256 hashes; refresh tokens rotate on use. Tokens and the consent password are never
  logged.
- **No bypass.** OAuth mode does not disable the bearer filter. With an empty
  `KB_MCP_TOKEN`, an MCP call still needs a live OAuth access token.
- **Process-local state.** Registrations and tokens live in memory and disappear on
  restart. There is no account model, no revocation endpoint and no OIDC layer yet.
- **TLS still terminates outside the JVM.** Publish `kb.mcp.oauth.issuer` with the
  public HTTPS URL and configure forwarded headers, otherwise metadata advertises the
  internal address.

## Data at rest

- The installer creates configuration, data and log directories owner-only (`0700`);
  `application.yml`, `install.env`, `mcp-token` and `mcp.env` are `0600`. On Windows the
  same paths get an ACL for the current user and `SYSTEM` only, with inheritance disabled.
- Backups are owner-only directories but contain the full corpus. Encrypt the medium and
  apply the same access rules as the live home.
- Logs contain queries, document titles and error messages. Restrict log access and
  rotate them (default 7 days, 700 MB total).
- The system-wide installation keeps `mcp.env` root-only; systemd reads it before dropping
  to the `rag-mcp` service user.

## Application hardening

- No inline scripts, no CDN, no external calls during search. The web UI uses local
  assets and progressive enhancement.
- Error responses never include exception messages, stack traces or internals
  (`server.error.include-* = never/false`).
- PDF and asset endpoints resolve through the content-addressed blob store and reject
  paths outside `raw/`; the page viewer is same-origin framed only.
- CSRF stays enabled even when the admin UI is disabled.
- One process per `KB_HOME` via an OS file lock prevents two writers from corrupting
  Derby or Lucene.
- SQL uses bound parameters; the few dynamic identifiers are fixed table names.

## Supply chain and releases

- Release artifacts are built by CI only after `mvn verify` (tests and PMD) passes.
- The installer and updater verify a published SHA-256 before extraction; a mismatch
  aborts. The Homebrew formula pins the same checksum.
- The sibling `.sha256` is a corruption check against the same origin, not a signature:
  a compromised mirror can replace both files. Pin `RAG_MCP_SHA256` for mirrors. The
  Windows installer only accepts `https://` and `file://` release bases.
- Both installers reject absolute, parent-relative and symlink members (PowerShell
  normalises `\` and `/`, and also rejects reserved device names and trailing-dot/spaces)
  and cap the extracted entry count and size before extracting a release archive.
- The Windows installer refuses to install configuration, data or logs when their ACLs
  cannot be restricted to the current user and `SYSTEM` (for example on FAT32/exFAT);
  move `-Config`/`-Data`/`-Logs` to NTFS.
- Dependabot watches Maven, GitHub Actions and Docker dependencies; dependency review
  blocks high-severity changes on pull requests.
- The HTTP transport is stateless; there is no server-side MCP session state to expire.

## Known limitations

- No built-in TLS, no per-user accounts, no tenant isolation, no audit trail beyond the
  query log and application log.
- The admin rate limiter is per process and resets on restart.
- A local user who can read `KB_HOME` can read the corpus; file permissions are the
  boundary, not encryption at rest.
- Docker runs as a non-root user but the volume permissions are the operator's
  responsibility.
