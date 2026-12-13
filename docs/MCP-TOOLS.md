---
status: active
updated: 2026-12-13
supersedes: []
---

# MCP tool surface

`kb` exposes a small MCP surface over Streamable HTTP; the default is read-only. This page is the
human-readable contract used for MCP directories, M8ven/Tool Trust and the live
contract test. The running server is the source of truth; this table must stay in
sync with `KbToolCatalog`. `kb_search`, `kb_stats` and `kb_health` are read-only but
not byte-idempotent (timings, cache state, `checked_at`), so their
`idempotentHint` is `false`; the others return a stable payload. The default surface is
six tools. Two opt-in admin groups can extend it: runtime ingest (two tools) and eval
inspection/writes (three tools).

## Transport and endpoint

| Item | Value |
|---|---|
| Path | `/mcp` (configurable via `kb.mcp.path`) |
| Transport | Stateless Streamable HTTP |
| Local endpoint | `http://127.0.0.1:8080/mcp` |
| Authentication | `Authorization: Bearer <KB_MCP_TOKEN>` when a token is configured |
| OAuth (optional) | `kb.mcp.oauth.enabled=true`; discovery at `/.well-known/oauth-authorization-server` |
| stdio fallback | `--kb.mode=stdio --kb.mcp.transport=stdio` |
| Privacy | `/privacy` (canonical: `PRIVACY.md`) |
| Terms | `/terms` |
| Auth metadata | `/.well-known/oauth-protected-resource` |

An empty token is accepted only on loopback. A non-loopback bind without a token is
refused at startup unless `kb.mcp.allow-unauthenticated=true` is set explicitly (only
for a trusted reverse proxy or a deliberately public, read-only demo).

## Tools (default surface)

Admin ingest is disabled by default, so a standard server exposes exactly these six
tools:

| Tool | Purpose | readOnlyHint | destructiveHint | idempotentHint | openWorldHint |
|---|---|---:|---:|---:|---:|
| `kb_search` | Search the knowledge base with citation-bearing hits | true | false | false | false |
| `kb_get_document` | Read a document or resolve a chunk/line citation | true | false | true | false |
| `kb_list_documents` | Browse document metadata | true | false | true | false |
| `kb_list_sources` | List sources and products | true | false | true | false |
| `kb_stats` | Corpus, index and embedding statistics | true | false | false | false |
| `kb_health` | READY/DEGRADED/DOWN with reasons and next step | true | false | false | false |

With both `kb.admin.enabled=true` and `kb.admin.ingest-enabled=true`, two additional
state-changing tools appear:

| Tool | Purpose | readOnlyHint | destructiveHint | idempotentHint | openWorldHint |
|---|---|---:|---:|---:|---:|
| `kb_ingest` | Start an ingestion run in the serving JVM | false | false | false | true |
| `kb_ingest_status` | Read the runtime ingest job status | true | false | true | false |

`kb_ingest` is not part of the public/demo surface. Keep it disabled on any endpoint
that is reachable from the internet.

## Admin eval surface (opt-in)

`kb.admin.enabled=true` and `kb.admin.eval-enabled=true` add two read-only eval tools:

| Tool | Purpose | readOnlyHint | destructiveHint | idempotentHint | openWorldHint |
|---|---|---:|---:|---:|---:|
| `kb_eval_sets` | list eval YAML files and per-product tune/validate coverage | true | false | true | false |
| `kb_eval_questions` | return one set's questions, targets and coverage | true | false | true | false |

`kb.admin.eval-write-enabled=true` additionally requires a non-empty `KB_MCP_TOKEN` and
adds one write tool:

| Tool | Purpose | readOnlyHint | destructiveHint | idempotentHint | openWorldHint |
|---|---|---:|---:|---:|---:|
| `kb_eval_question_add` | append one validated gold question to a home eval set | false | false | false | false |

Flags:

| Property | Env variable | Default | Effect |
|---|---|---|---|
| `kb.admin.enabled` | `KB_ADMIN_ENABLED` | `false` | admin subsystem prerequisite |
| `kb.admin.eval-enabled` | `KB_ADMIN_EVAL_ENABLED` | `false` | exposes `kb_eval_sets`/`kb_eval_questions` |
| `kb.admin.eval-write-enabled` | `KB_ADMIN_EVAL_WRITE_ENABLED` | `false` | exposes `kb_eval_question_add` (also needs the token) |
| `kb.mcp.token` | `KB_MCP_TOKEN` | empty | required for the write tool; never log it |

Resulting surfaces: six tools by default, eight with ingest, eight with eval reads, nine
with eval reads plus writes, and eleven with both ingest and eval writes. The default
contract remains six tools.

Agent workflow:

1. `kb_eval_sets` — find a set and its product coverage (tune/validate, `eligible`,
   `exploratory`, `reason`).
2. `kb_list_documents` / `kb_get_document` — confirm the source and the exact
   `external_id` or title before adding a question.
3. `kb_eval_questions` — inspect existing questions and their targets; pass `product` to
   filter (`db2` covers both platforms).
4. `kb_eval_question_add` — append one question to `KB_HOME/eval/<file>`. The target must
   resolve to exactly one active document, the id must be unused, and every add is
   audited. `product` is stored as given and is not cross-checked against the target
   document's product; pass the document's own product (confirm it with `kb_get_document`)
   so the question stays retrievable under that filter.

Bundled classpath sets are always read-only, even when a home copy exists; create a new
set name for additions. For reads, a home file shadows a dev file, which shadows the
bundled classpath file. `dev` means `src/test/resources/eval` relative to the process
working directory; a packaged jar/install only sees Home and bundled sets. There is no
delete or repair tool: removing or rewriting
questions stays an admin/filesystem operation. The twelve bundled
`questions-*-coverage.yaml` sets (20 questions each, 10 tune / 10 validate) close the
products that had no eligible split; every product now has an optimizer-eligible set. They
are coverage-only and do not replace the measured benchmark sets.

`mcp-tools.json` marks these tools with `"surface": "admin-eval"`. `scripts/mcp-contract.sh`
still verifies the default six-tool surface; the admin-eval tools are covered by
`AdminEvalToolsTest` and the manifest filter test.

The HTTP transport is stateless: `initialize` and `tools/list` can be separate POSTs
without an `Mcp-Session-Id`. Directory scanners commonly work this way. The stdio
transport keeps one in-memory session per process.

## Live contract test

```bash
scripts/mcp-contract.sh
```

The script:

1. creates an isolated demo home,
2. ingests the bundled demo corpus,
3. starts `serve` on loopback with a generated bearer token,
4. performs `initialize` + `notifications/initialized` + `tools/list`,
5. asserts the six tool names and all four boolean annotation hints,
6. writes `target/mcp-tools.json`.

CI runs the same script. The JSON transcript is suitable as evidence for directory
reviews and for M8ven when its static Java parser cannot read SDK registrations.

Against an already running server:

```bash
scripts/mcp-probe.py --url http://127.0.0.1:8080/mcp \
  --token "$(rag-mcp config token)" --output target/mcp-tools.json
```

`mcp-tools.json` in the repository root is a machine-readable mirror of all eleven
tools (default, admin ingest and admin eval) with all four hints as explicit booleans. It
exists for scanners that cannot resolve the Java SDK builders; `scripts/mcp-contract.sh`
fails when the default surface and the manifest disagree. It is not part of the MCP
protocol and is never served by the running process.

## M8ven / directory checklist

- [ ] A publicly reachable Streamable HTTP endpoint exists and returns `tools/list`.
- [ ] `tools/list` contains the six default tools with all four hints.
- [ ] README names every tool exactly (README parity).
- [ ] `PRIVACY.md` is public and linked.
- [ ] `server.json` is generated for the public base URL and published to the MCP
      Registry.
- [ ] M8ven Pre-Flight (`https://m8ven.ai/preflight`) is green for the endpoint.
- [ ] The M8ven publisher dashboard points the listing at the live endpoint.
- [ ] The public endpoint is read-only: admin off, ingest off, demo corpus only,
      reverse-proxy rate limit, TLS.

## Public demo boundary

A public demo is a separate deployment, not the private knowledge base:

- demo corpus only (the pages created by `--kb.mode=init`);
- no IBM or internal documents;
- no admin UI, no ingest tools, no scheduler;
- TLS and rate limiting in front;
- no writes to a user's `KB_HOME`.

Do not expose a production instance with real documents to a directory scanner.

## OAuth and Claude/OpenAI directories

The default remains the static bearer token: `KB_MCP_TOKEN` is simplest for local and
self-hosted clients and needs no login. Claude and OpenAI directories additionally
require an OAuth 2.1 authorization server. That server is **optional and off by
default**; enable it only on the deployment that is actually listed:

```bash
KB_MCP_OAUTH_ENABLED=true \
KB_MCP_OAUTH_ISSUER=https://kb.example.org \
KB_OAUTH_PASSWORD='<operator password>' \
rag-mcp restart
```

When enabled, the same JVM acts as authorization server and resource server:

| Endpoint | Purpose |
|---|---|
| `/.well-known/oauth-authorization-server` | RFC 8414 metadata: endpoints, `code`, `S256`, scopes |
| `/.well-known/oauth-protected-resource` | RFC 9728 metadata with `authorization_servers` |
| `/oauth/authorize` | Consent page; operator password + PKCE `code_challenge` |
| `/oauth/token` | `authorization_code` and `refresh_token`, JSON responses |
| `/oauth/register` | RFC 7591 dynamic client registration (public and confidential clients) |

Properties:

| Setting | Default | Meaning |
|---|---|---|
| `kb.mcp.oauth.enabled` / `KB_MCP_OAUTH_ENABLED` | `false` | Master switch |
| `kb.mcp.oauth.issuer` / `KB_MCP_OAUTH_ISSUER` | request-derived | Public base URL in metadata; set it behind a proxy |
| `kb.mcp.oauth.password` / `KB_OAUTH_PASSWORD` | – | Required when enabled; consent-page password |
| `kb.mcp.oauth.scopes` | `[mcp:read]` | Advertised and accepted scopes |
| `access-token-seconds` / `refresh-token-seconds` / `code-seconds` | 3600 / 2592000 / 60 | TTLs (minimums 60/60/10) |

Security properties of the implementation:

- PKCE with **S256 only** (no `plain`), authorization codes are single-use and expire
  after 60 s, and a code is bound to client id and the exact registered redirect URI.
- Redirect URIs must be HTTPS or loopback HTTP; registration rejects fragments,
  wildcards and unknown `token_endpoint_auth_method` values.
- Client secrets and access/refresh tokens are stored as SHA-256 hashes; refresh tokens
  rotate on every use. The consent password is compared in constant time.
- Failed consent attempts are throttled per remote address (five per minute, fifteen
  minute lockout, process-local).
- OAuth does not bypass the bearer filter: with `KB_MCP_TOKEN` set, both credentials are
  accepted; with an empty token, only a valid OAuth access token is accepted.
- `/oauth/**` is exempt from the admin CSRF filter because those endpoints authenticate
  themselves and are called by non-browser clients.

Known limitations (open, deliberately not half-built):

- All OAuth state is **in memory**: restarting `serve` drops registered clients,
  refresh tokens and access tokens. Directory clients then re-register and re-authorize.
- No OpenID Connect layer: no `id_token`, no `openid`/`profile` scopes, no userinfo
  endpoint, no end-session/revocation endpoint.
- No per-user accounts or per-client consent revocation UI; one operator password
  authorizes any registered client.
- Authorization-server metadata is served at the root `/.well-known/` path only; an
  issuer with a path component (RFC 8414 path insertion) is not supported.
- Real-directory interoperability (Claude, OpenAI) has not been tested against their
  live registries from this repository.

`server.json` and the Registry template stay unchanged: they describe the remote MCP
endpoint, not the authorization server.
