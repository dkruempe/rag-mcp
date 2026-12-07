---
status: active
updated: 2026-12-07
supersedes: []
---

# MCP tool surface

`kb` exposes a small, read-only MCP surface over Streamable HTTP. This page is the
human-readable contract used for MCP directories, M8ven/Tool Trust and the live
contract test. The running server is the source of truth; this table must stay in
sync with `KbToolCatalog`. `kb_search`, `kb_stats` and `kb_health` are read-only but
not byte-idempotent (timings, cache state, `checked_at`), so their
`idempotentHint` is `false`; the others return a stable payload.

## Transport and endpoint

| Item | Value |
|---|---|
| Path | `/mcp` (configurable via `kb.mcp.path`) |
| Transport | Stateless Streamable HTTP |
| Local endpoint | `http://127.0.0.1:8080/mcp` |
| Authentication | `Authorization: Bearer <KB_MCP_TOKEN>` when a token is configured |
| stdio fallback | `--kb.mode=stdio --kb.mcp.transport=stdio` |
| Privacy | `/privacy` (canonical: `PRIVACY.md`) |
| Terms | `/terms` |
| Auth metadata | `/.well-known/oauth-protected-resource` (bearer only) |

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

The current server uses a bearer token, which is sufficient for local, self-hosted
clients and for M8ven's authenticated introspection. Claude and OpenAI directory
listings additionally require OAuth 2.1 + PKCE. That is a separate feature: an
authorization server/resource server with dynamic client registration, authorize,
token, refresh and discovery metadata. Do not claim directory readiness until it is
implemented and tested.
