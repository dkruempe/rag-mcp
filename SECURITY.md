# Security policy

## Supported versions

`main` is the only supported line. Releases are cut from tags on `main`; older tags
receive no backports unless a fix is explicitly cherry-picked.

## Reporting a vulnerability

Please report privately, not in a public issue:

- Use **Security → Report a vulnerability** in this repository
  (<https://github.com/dkruempe/rag-mcp/security/advisories/new>). GitHub keeps the
  advisory private until a fix is published.
- If private reporting is unavailable, open an issue that asks for a private channel and
  contains no details about the vulnerability.

This is a single-maintainer project without a paid support contract. Reports are handled
on a best-effort basis; there is no guaranteed response time. You will get an
acknowledgement and, if the report is accepted, a fixed release that credits you unless
you ask otherwise.

Never attach credentials, tokens, admin passwords, database files or copyrighted IBM
manual pages to a report. A redacted log excerpt and the affected mode or endpoint are
enough.

## Deployment assumptions

`kb` is built for a single trusted host:

- The web UI and MCP endpoint bind `127.0.0.1` by default. Exposing them to a network
  requires a reverse proxy, TLS and a decision about authentication.
- The admin console is **off** unless `KB_ADMIN_ENABLED=true`, and then requires a
  password (`KB_ADMIN_PASSWORD` or a BCrypt `KB_ADMIN_PASSWORD_HASH`).
- The MCP endpoint requires `KB_MCP_TOKEN` whenever it is bound to a non-loopback
  address: an empty token is a **startup error**, not a silent open endpoint. The explicit
  opt-out `kb.mcp.allow-unauthenticated=true` exists only for a trusted reverse proxy.
- Backups contain the database and raw documents; treat a backup like the live
  `KB_HOME` and encrypt the medium.
- There is no multi-tenancy, no per-user authorization and no rate limiting.
- Derby and Lucene are single-writer; running two processes on one `KB_HOME` is
  unsupported and can corrupt state.

## In scope

- Authentication or authorization bypass on `/admin`, `/api/admin/**` or `/mcp`
  (including CSRF gaps).
- Path traversal or arbitrary file read/write through the document, asset, source or PDF
  endpoints, through backup/import handling, or through connector configuration.
- Injection into the Lucene query, SQL, or rendered HTML (stored XSS through ingested
  content or document metadata).
- Memory-safety or denial-of-service issues in the PDF/HTML/AsciiDoc parsing paths that
  are reachable from an ingested document.
- Secrets committed to the repository or leaked through logs, health output or MCP
  responses.

## Out of scope

- Anything that requires an already-compromised host, shell access or a modified binary.
- Denial of service caused by deliberately huge documents on your own machine.
- The copyright status of IBM or other third-party content that you ingest; see the
  license notes in [`README.md`](README.md#license-and-text-notices).
- Findings in dependencies without a reachable path in this application — report those
  upstream as well.

## Hardening you can apply today

- Keep the default loopback binding; do not publish port 8080 on `0.0.0.0` without a
  proxy.
- Set `KB_MCP_TOKEN` whenever the MCP port is reachable by anything but your own client.
- Keep `KB_ADMIN_ENABLED=false` unless you actively use the console, and prefer
  `KB_ADMIN_PASSWORD_HASH` over the plaintext variable.
- Ingest only sources you trust; parsing untrusted documents is the largest input surface.
