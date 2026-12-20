---
status: active
updated: 2026-12-20
supersedes: []
---

# Configuration reference

`src/main/resources/application.yml` is the authoritative list of keys and defaults. This
page documents the environment variables, precedence and the settings an operator usually
changes. Values in code and `application.yml` win over prose.

## Precedence

1. CLI flags (`--kb.…`) — highest.
2. Environment variables.
3. `$CONFIG_DIR/application.yml` (native install) or `--spring.config.additional-location`.
4. Bundled `application.yml` defaults.

`--kb.home` is special: the pre-Spring lock, log setup and Derby system properties read it
before Spring. Pass it explicitly whenever an extra YAML file is used; a `home:` value in
YAML alone is not enough for those early steps.

## Native installation paths

| File | Purpose |
|---|---|
| `$CONFIG_DIR/application.yml` | User configuration, never overwritten by updates |
| `$CONFIG_DIR/install.env` | Paths, version, host/port, service mode (generated) |
| `$CONFIG_DIR/mcp-token` | Bearer token, `0600` |
| `$CONFIG_DIR/mcp.env` | `KB_MCP_TOKEN` for systemd/launchd |
| `$KB_HOME/` | Database, Lucene, raw originals, models, backups |

`rag-mcp config` prints the effective paths. `rag-mcp config edit` opens the YAML in
`$EDITOR`. `rag-mcp config token` prints the token.

## Core settings

| Environment | Default | Meaning |
|---|---|---|
| `KB_HOME` | `./data` (source) / install data dir | Database, Lucene, raw, logs, backups |
| `KB_MODE` | `serve` | `serve`, `batch`, `rebuild-index`, `status`, `doctor`, … |
| `KB_DB_URL` | Derby under `$KB_HOME/derby/kb` | Set an H2 URL to switch backends on a fresh home |
| `KB_LOG_FILE` | `$KB_HOME/logs/kb.log` | Rotating application log; the installer points it at the state dir |
| `KB_EMBEDDING_ENABLED` | `true` | `false` = keyword-only search |
| `KB_EMBEDDING_THREADS` | auto, clamped to 2 | ONNX intra-op threads; do not raise above 2 |
| `KB_EMBEDDING_BATCH_SIZE` | auto, clamped to 8 | ONNX batch size; do not raise above 8 |
| `KB_FULL_RESCAN` | `false` | `--kb.full-rescan=true` bypasses the SHA-256 skip |
| `KB_INGEST_SCHEDULE_CRON` | empty (off) | In-JVM ingest schedule |
| `KB_HEALTH_STATUS_CACHE_TTL_MS` | `2000` | Short-TTL cache for `/ready` and `/actuator/health` status scans (`0` disables; the ANN-probe and no-ANN variants are cached separately) |

## MCP

| Environment | Default | Meaning |
|---|---|---|
| `KB_MCP_TRANSPORT` | `streamable-http` | `stdio` for a local client fallback |
| `KB_MCP_HOST` | `127.0.0.1` | Bind address; also `server.address` |
| `KB_MCP_PORT` | `8080` | Port; also `server.port` |
| `KB_MCP_TOKEN` | empty | Bearer token for `/mcp`; empty is only accepted on loopback |
| `KB_MCP_ALLOW_UNAUTHENTICATED` | `false` | Explicit opt-out from the non-loopback guard |
| `KB_MCP_KEEP_ALIVE_SECONDS` | `30` | Ignored (stateless HTTP); accepted for compatibility |
| `KB_MCP_OAUTH_ENABLED` | `false` | Optional OAuth 2.1 server for directory clients |
| `KB_MCP_OAUTH_ISSUER` | empty (request-derived) | Public base URL in OAuth metadata; set behind a proxy |
| `KB_OAUTH_PASSWORD` | empty | Consent-page password; required when OAuth is enabled |
| `KB_MCP_SESSION_SWEEP_SECONDS` | `1800` | Ignored (stateless HTTP); accepted for compatibility |

An empty token on a non-loopback address is a startup error, not a warning. Set a token
(`openssl rand -base64 32`) or bind to `127.0.0.1`. `--kb.mcp.allow-unauthenticated=true`
is only for a trusted reverse proxy that authenticates every caller. Token comparison is
constant-time and the token is never logged.

`stdin`/`stdout` in stdio mode carry JSON-RPC only; logs go to stderr and the log file.

## Admin UI

| Environment | Default | Meaning |
|---|---|---|
| `KB_UI_ENABLED` | `true` | React UI owns the user routes; `false` is a legacy-test compatibility path |
| `KB_ADMIN_ENABLED` | `false` | Enables `/admin` and `/api/admin` |
| `KB_ADMIN_USER` | `admin` | Login name |
| `KB_ADMIN_PASSWORD_HASH` | empty | BCrypt hash; preferred |
| `KB_ADMIN_PASSWORD` | empty | Plaintext password; encoded at startup, reported by `doctor` |
| `KB_ADMIN_INGEST_ENABLED` | `false` | Exposes `kb_ingest` in the serving JVM |
| `KB_ADMIN_EVAL_ENABLED` | `false` | Exposes read-only `kb_eval_sets`/`kb_eval_questions` |
| `KB_ADMIN_EVAL_WRITE_ENABLED` | `false` | Exposes `kb_eval_question_add`; also needs `KB_MCP_TOKEN` |
| `KB_SESSION_TIMEOUT` | `60m` | Admin session lifetime |

Enabling admin without a credential is a startup error. CSRF stays enabled; the admin
login rotates the session id and failed logins are rate-limited per remote address/user.

## Search

The YAML keys under `kb.search` are documented in `application.yml`; the measured
baseline and per-product tuning live in [SEARCH.md](SEARCH.md). Frequently changed:

| Key | Default | Meaning |
|---|---|---|
| `kb.search.mode` | `hybrid` | `keyword`, `vector`, `hybrid`, `deep` per request |
| `kb.search.answerability-rule` | `strict` | `v1`, `v2`, `mixed`, `strict`, `calibrated` |
| `kb.search.result-cache-size` | see YAML | Cached retrieval results per index generation |
| `kb.search.coalesce-timeout-millis` | `30000` | Max wait for a coalesced identical search; on expiry the waiter computes its own retrieval (`0` = unbounded) |
| `kb.search.rerank-products` | `[spring-batch]` | Products with cross-encoder rerank |
| `kb.search.passage-rerank.enabled` | false | Heavier passage cascade (`deep` forces it) |
| `kb.search.auto-scope` | true | Apply a single product named by the query (including concrete Db2 platforms and the other indexed products) |
| `kb.search.product-evidence-enabled` | true | Infer an unnamed product from per-product term document frequency (only a clear majority scopes; holdout 0.758/0.603) |
| `kb.search.unscoped-canonical-rules-enabled` | true | Append product-scoped canonical terms (e.g. `EXPLAIN`, `truncate table`, `savepoint`, `listagg`) for unscoped questions without filtering; with WP2/WP3 measured PostgreSQL R@10 0.900 / MRR 0.747 and IBM unscoped R@10 0.926 / MRR 0.802 |
| `kb.search.unscoped-heading-token-rerank-enabled` | true | Apply IBM heading-token overlap rerank to unscoped English questions; measured IBM unscoped MRR 0.650→0.671 in phase 2 and MRR 0.802 with WP3, chunking R@10 0.897 |
| `kb.search.postgres-heading-token-rerank-enabled` | true | Apply PostgreSQL heading-token overlap rerank to unscoped English questions; measured PostgreSQL R@10 0.80→0.90 on top of canonical rules (current PG unscoped R@10 0.900 / MRR 0.747) |
| `kb.search.postgres-heading-token-boost` | `1.0` | Heading-overlap coefficient for unscoped PostgreSQL candidates; 1.5 and 2.0 experiments were rejected and reset |
| `kb.search.postgres-scoped-heading-token-rerank-enabled` | false | Opt-in heading-token overlap rerank for product-scoped PostgreSQL requests |
| `kb.search.cics-identifier-heading-rerank-enabled` | false | Opt-in CICS EXEC CICS identifier heading rerank; improves IBM CICS rank but measurably demotes valid chunking questions, so not default |
| `kb.search.evidence-product-diversity-enabled` | false | Opt-in head diversity for WEAK/AMBIGUOUS evidence products; measured marginal IBM recall gain with small cross-set MRR regressions, so not default |
| `kb.search.multi-product-scope-enabled` | true | Guarantee an early slot for each product named in a multi-product question; measured cross-product recall@10 0.750 -> 1.000, MRR@10 0.364 -> 0.424 |
| `kb.search.multi-query-enabled` | false | Run targeted query variants (identifier, product-scoped) and fuse them with RRF; measured neutral-to-negative, so opt-in |
| `db2-zos` coverage | codes only | The product holds the Db2 12 for z/OS Codes manual; the label and `coverage` field say so |
| `kb.search.unscoped-product-prior-weight` | `0.0` | Lift a dominant product in the unscoped candidate head (off after measurement) |
| `kb.search.unscoped-heading-rerank` | false | Apply the IBM heading rerank unscoped (off: broad use regressed the mixed set) |
| `kb.answer.provider` | `none` | `none` or `ollama`; only a configured provider exposes `kb_answer` |
| `kb.answer.model` / `endpoint` / `timeout-seconds` | empty / `http://127.0.0.1:11434` / `30` | Local provider settings; no cloud default |
| `kb.concurrency.max-in-flight` / `queue-capacity` | `8` / `32` | Bounded POST `/mcp`; over capacity returns HTTP 429 |

## Sources and ingestion

Sources are bootstrapped from YAML once. After the first run the database is authoritative;
edit an existing source in the admin UI or create a new source name. See
[SOURCES.md](SOURCES.md) for connectors, `DOC_DIR`, PDF/AsciiDoc specifics and license
tags. `kb.ingest.document-types` adds file extensions without Java code.

## Logs and diagnostics

- `rag-mcp logs -f` or `tail -f $LOG_DIR/kb.log`.
- `rag-mcp doctor` prints configuration findings (unsafe MCP exposure, short token,
  plaintext admin password, non-writable home, H2/Derby mix) plus database state.
- Native crashes (`hs_err_pid*.log`) and heap dumps go to the log directory.
- `--kb.mode=status` and `--kb.mode=doctor` exit 0 = READY, 1 = DEGRADED, 2 = DOWN.
- **Accepted but unused:** `kb.ingest.max-parallel-fetches` and
  `kb.index.refresh-interval-ms` are present in `application.yml`/`KbProperties` but no
  code reads them; changing them has no effect today.

## Health and readiness caching

`/ready` and `/actuator/health` read `RuntimeStatusService.status(false)` and share a
short-TTL cache (`kb.health.status-cache-ttl-ms`, default `2000`, `0` disables). The
cache key is the ANN-probe flag, so the with-ANN variant used by CLI `status`,
`doctor` and `kb_health` is cached separately from the fast no-ANN variant. A cached
`DOWN` result is served for the TTL like any other status result. The dashboard also
caches its backup and retention scans for 30 s; job, progress and status views stay
live.

## Safe production defaults

The shipped defaults are safe for a local workstation:

- loopback bind, no admin, no ingest tools, no schedule;
- CSRF enabled, no inline scripts, no CDN;
- error responses without exception text or stack traces;
- one process per `KB_HOME` enforced by `.kb.lock`;
- backup directories owner-only.

For a shared host, additionally set `KB_MCP_TOKEN`, keep `KB_ADMIN_ENABLED=false` unless
needed, put a TLS reverse proxy in front and read [SECURITY.md](SECURITY.md).
