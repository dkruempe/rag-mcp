---
status: active
updated: 2026-12-13
supersedes: []
---

# Usage

**See also:** [README.md](../README.md) · [documentation hub](README.md) · [SOURCES.md](SOURCES.md) · [SEARCH.md](SEARCH.md)

## What is it for?

`kb` answers questions about technical documentation **with verifiable evidence**. An
LLM client such as OpenCode or Claude Desktop asks the MCP server, the server returns
sections with `doc_id`, line range and, for PDFs, page range; the answer stays with the
client.

Typical cases:

- „Wie sperre ich in Db2 eine Tabelle explizit?“ → SQL Reference, section `LOCK TABLE`.
- „Wie funktioniert `EXEC CICS LINK`?“ → CICS Developing Applications/Intercommunication.
- „Was bedeutet SQLCODE -803?“ → Db2 SQL Reference.
- „Wie initialisiere ich eine COBOL-Struktur?“ → Language Reference, `INITIALIZE statement`.
- Search internal Confluence pages, PDF manuals and HTML documentation.
- Trace in the client **where** a statement is, instead of only getting an answer.

**Not** intended as: cloud search, a multi-tenant service, a chatbot with its own
answer synthesis, a replacement for a full CMS or for OCR scans without a text layer.

## Prerequisites

- Either the native installer ([INSTALL.md](INSTALL.md)), or JDK 21 + Maven 3.9+ for a
  source checkout.
- Optional: ~266 MB ONNX model for vector search (`rag-mcp` installs without it;
  `scripts/download-model.sh` for a checkout).
- A local machine; no external services at runtime.

## Quick start in five minutes

Native installation (Linux/macOS):

```bash
curl -fsSL https://raw.githubusercontent.com/dkruempe/rag-mcp/main/install/install.sh | bash
rag-mcp status
```

Source checkout:

```bash
mvn package

# 1) create layout, commented YAML and demo corpus
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-demo

# 2) ingest the demo corpus (the init command prints the exact call)
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo --kb.mode=batch

# 3) start the server (terminal 1)
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo

# 4) check client snippets and health (terminal 2)
java -jar target/kb.jar --kb.mode=connect --kb.home=/tmp/kb-demo
java -jar target/kb.jar --kb.mode=probe
```

After that:

- UI: <http://127.0.0.1:8080/> (dashboard as landing page; `/status`, `/search`,
  `/document/{docId}`)
- MCP: `http://127.0.0.1:8080/mcp`
- First search in the client: "How do I configure a Spring Boot application?"

`init` is idempotent and does not overwrite an existing file. It creates `derby/`, `lucene/`,
`raw/`, `logs/`, `backup/`, `models/`, three demo HTML pages and a commented
`application.yml`.

An existing database is brought to **schema 12** automatically and idempotently at startup:
additive, idempotent steps add missing tables and columns — `admin_job`, `skipped_item`,
the answerability columns in `query_log`,
`chunk.source_line_start`/`source_line_end`/`presentation`, `document_asset` including
`description` for diagram text, `metric_snapshot`, `ranking_profile` for per-product
ranking overrides, the optimizer history tables, persisted PDF page counts/bookmarks
(`document.page_count`, `document_outline`) and the query-log timestamp index
(`ix_query_log_ts`); missing page ranges are backfilled from `section`. `schema_version`
then records 12. Chunk hashes
and embeddings stay unchanged; for the display in the Lucene index run
`--kb.mode=rebuild-index` afterwards. Source lines, presentation, assets and diagram text
are created while parsing and need `--kb.full-rescan=true` once for existing documents.

## Docker (optional)

```bash
export KB_ADMIN_PASSWORD="$(openssl rand -base64 32)"   # Compose requires it
docker compose up -d --build
curl -fsS http://127.0.0.1:8080/actuator/health
```

Compose starts exactly one `serve` container with `kb-data:/data`, loopback port
`127.0.0.1:8080`, `KB_ADMIN_ENABLED=true` and Derby as default. H2 is optional:

```bash
KB_DB_URL='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE'
```

Without `KB_DB_URL` it stays on Derby. A second container on the same volume is forbidden
because of the Lucene writer; for offline work stop the service and use
`docker compose run --rm kb --kb.mode=…`. Model, backup and registry:
[DOCKER.md](DOCKER.md).

## Database: Derby or H2

Derby remains the default. For H2 set the URL, either as an environment variable or as a
CLI flag:

```bash
KB_DB_URL='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE' java -jar target/kb.jar
java -jar target/kb.jar --kb.db.url='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE'
```

- The driver is derived from the URL; no further properties are needed.
- H2 needs a **fresh `KB_HOME`**. Switching Derby ↔ H2 does not migrate any data.
- User/password are currently empty; the protection is file/volume access.
- `AUTO_SERVER=TRUE` allows several DB processes but **not** several Lucene writers.
  It stays one `serve` process per `KB_HOME`.
- Backup: H2 uses `BACKUP TO` and writes `kb.zip` inside the full bundle; `restore`
  extracts it and the drill sets the H2 URL for the temporary home
  ([H2-SPIKE.md](decisions/2026-10-25-h2-vs-sqlite.md), [BACKUP.md](BACKUP.md)).

## Connecting sources

Sources are registered declaratively under `kb.sources[]`. The full reference is in
[SOURCES.md](SOURCES.md). In short:

```yaml
kb:
  sources:
    - kind: HTML_DIR
      name: interne-handbuecher
      baseUri: $KB_HOME/handbuecher
      licenseTag: COMPANY_INTERNAL
      configJson: '{"product":"internal","lang":"de","recursive":true}'
```

```bash
# Ingestion; the daemon must be stopped
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-local.yml \
  --kb.mode=batch --kb.source=interne-handbuecher
```

Supported sources:

| Source | `kind` | Details |
|---|---|---|
| Git repository | `GIT_REPO` | public HTTPS repos, AsciiDoc/Markdown/HTML/PDF |
| HTML/PDF directory | `HTML_DIR`, `PDF_DIR` | local manuals, optional sidecar metadata |
| Confluence Data Center/Server | `CONFLUENCE` | REST v1, PAT/basic, incremental |
| IBM Docs | `IBM_DOCS` | sitemap-based, HTML |
| IBM PDF manuals | `PDF_DIR` | recommended stable IBM route |
| Public web documentation | `PUBLIC_WEB` | sitemap-based, HTML/PDF, observe bot/licence rules ([`examples/public-web.yml`](../examples/public-web.yml)) |
| Home Assistant | `GIT_REPO` | [`examples/home-assistant-docs.yml`](../examples/home-assistant-docs.yml); branch `current`, CC BY-NC-SA 4.0, ~620 MB |

Several include/exclude patterns per source: `includeGlobs`/`excludeGlobs` are JSON arrays;
the singular fields `includeGlob`/`excludeGlob` remain as a fallback. Details and examples
are in [SOURCES.md](SOURCES.md).

Test before writing:

```bash
java -jar target/kb.jar --kb.mode=preflight --kb.source=ibm-db2 --kb.limit=5
java -jar target/kb.jar --kb.mode=preview --kb.source=ibm-db2 --kb.limit=2 --kb.preview-chunks=3
```

`preflight` and `preview` only read, parse and chunk; they write neither Derby/H2 nor
blobs nor Lucene. They need the database and therefore a **stopped**
`serve` daemon.

## Ingestion and digest

```bash
# Normal ingestion
java -jar target/kb.jar --kb.mode=batch --kb.source=meine-quelle

# force a parser/chunker change
java -jar target/kb.jar --kb.mode=batch --kb.source=meine-quelle --kb.full-rescan=true
```

At the end there is a line like:

```
ingest-digest: candidates=42 deleted=1 changed=6 unchanged=35 failed=0 skipped=0 active=112 failed_docs=0 pending=0 deleted_docs=1
```

Meaning: `candidates` = discovered documents, `changed`/`unchanged` = written or skipped in
this run, `deleted`/`deleted_docs` = disappeared upstream,
`failed`/`skipped` = errors in this run or open `skipped_item` rows.

Retry failed documents:

```bash
java -jar target/kb.jar --kb.mode=retry-failed
java -jar target/kb.jar --kb.mode=retry-failed --kb.source=meine-quelle
```

### Admin web UI

With `kb.admin.enabled=true` (Docker: `KB_ADMIN_ENABLED=true`) the same
`serve` process also starts the admin UI under `/admin`. Login via
`KB_ADMIN_USER` and `KB_ADMIN_PASSWORD` (or `KB_ADMIN_PASSWORD_HASH`).
Failed attempts are throttled per remote address and user name (5 per minute,
15 minute lockout); HTML responses carry a strict CSP without inline styles or
inline scripts.

The UI can start ingestion, full rescan, index rebuild, backup, retry failed,
preflight/preview, evaluations, source management and document activation.
Under `/admin/sources` local `PDF_DIR`/`HTML_DIR` sources can be created
with path, product, version, language and `recursive` and tested via preflight.
Under `/admin/documents` individual documents can be deactivated
(they disappear from Lucene but stay in Derby) and activated again.
Jobs run
asynchronously in the same JVM, one admin job at a time (including preflight/eval).
Progress, rate and ETA exist for ingest/rebuild; backup/eval show status
and message. Cancel is cooperative for ingest/rebuild, for backup/eval the
running step may still complete. The job page shows message and detail, no
log view. The JSON view is under `/api/admin/**`. Eval sets must live under
`KB_HOME/eval/*.yaml` or be packaged in the jar. Restore and
container start/stop remain CLI or Docker/Compose only.

### Runtime ingestion via `kb_ingest`

New content can be ingested through the MCP tool `kb_ingest` in the running
`serve` process without stopping the service. The job runs in the same JVM,
asynchronously and serialised; start, end and errors land in the audit log. A
prerequisite is `kb.admin.enabled=true` **and** `kb.admin.ingest-enabled=true`
(Docker Compose sets both), with a set `KB_MCP_TOKEN` additionally the bearer token.

```json
{
  "name": "kb_ingest",
  "arguments": {
    "source": "ibm-db2",
    "full_rescan": false
  }
}
```

Omit `source` to process all activated sources. A parallel call is
rejected. A separate `batch` process against the same Lucene index remains forbidden — also
with H2.

### Live progress and ETA

`batch` and `rebuild-index` start **no HTTP server** by default. For a
small read-only progress server set the port explicitly:

```bash
java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.progress-port=8081
```

Then `http://127.0.0.1:8081/` shows phase, progress, rate and approximate remaining time.
The server only reads the in-memory tracker; it opens neither Derby nor Lucene. It
binds via `--kb.progress-bind=127.0.0.1` (default), is disabled via
`KB_PROGRESS_PORT=0`.

In the running `serve` mode the same progress appears in the dashboard when the job
was started via `kb_ingest`. The JSON view is under
`/api/dashboard/progress`. During the index phase the following holds: search keeps using
the old index until the final Lucene commit; the dashboard shows that
explicitly.

Embedded Derby still allows **no** parallel `serve` and `batch` process
on the same `KB_HOME`. Live progress in batch mode therefore comes from the
optional mini server, not from the normal dashboard.

## Measuring search (chunking eval)

In addition to the IBM 160 set there is a 29-question regression set for tables, code,
error codes, multi-page sections, syntax and headings:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval \
  --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid
```

Currently (multi-heading split, parser fix, default index, 350-token chunks,
boilerplate filter, e5-base): **0,966 recall / 0,888 MRR**, p95 216 ms. The earlier
phase 1 baseline was 0,966/0,834. After chunker/parser changes ingest with
`--kb.full-rescan=true` and rebuild the index. Details:
[SEARCH.md](SEARCH.md#chunking-and-parser-phase-12), [PDF-QUALITY.md](PDF-QUALITY.md).

IBM 160 (hybrid, top 10) stands at **0,994/0,870** after gold hygiene, parser fix, CICS alias and group fixes,
strict 0,975/0,856. The pure layout measurement before that remains **0,881/0,745**; the 19
corrected gold labels changed neither index nor weights, only the scoring.
Categories: identifier 1,000/0,910, en-natural 0,988/0,829, de-paraphrase
1,000/0,917. Spring 30 remains 1,000/0,903. Details: [PDF-QUALITY.md](PDF-QUALITY.md),
[QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md), [SEARCH.md](SEARCH.md).

Phase 2 enabled the chunk page ranges (`S. 1764-1764` in the UI, `pages` in
`kb_search`) and the **multi-heading split** as default (`kb.ingest.pdf-layout=true`):
IBM 160 0,825/0,704 → **0,881/0,745**, chunking MRR 0,834 → **0,925**, Spring unchanged.
Parser fix and group fixes raised IBM to **0,994/0,870**; chunking recall
stayed 0,966, MRR is 0,888 after rank changes. The 500-token budget brought no
gain (0,911 → 0,911) and is not activated. Details:
[CHUNKING-PHASE2.md](archive/plans/2026-10-25-chunking-phase2.md#8-ergebnis-2026-10-25).

## Server and UI

```bash
java -jar target/kb.jar
```

- MCP: `http://127.0.0.1:8080/mcp` (Streamable HTTP)
- Health: `http://127.0.0.1:8080/actuator/health`
- Dashboard/landing page: `/` and `/dashboard`
- Status: `/status`
- Search: `/search?q=lock%20table&product=db2`
- Document: `/document/108#L3583-L3583`, `/document/108?lines=L3583-L3583` or exactly
  `/document/108?chunk=<chunkId>&lines=L3583-L3583#chunk-<chunkId>`
- PDF viewer: `/document/108/pdf/view?page=1764` (physical PDF page, by default as a
  rendered page image for good readability on iOS)
  - `?mode=image` (default): one page as PNG, with zoom (fit/+/−) and full view
  - `?mode=pdf`: the extracted single page in the browser-native PDF viewer
  - `?full=1`: full view without site header/footer; `?full=0` leads back
- Original PDF: `/document/108/pdf` (full PDF for printing, zoom or download)

All pages are React routes served from the same Spring Boot process. They share a responsive
shell, light/dark theme, sticky header and mobile navigation. Public pages are read-only;
admin mutations use the session/CSRF-protected JSON API. No external fonts or CDN are used.

The shell is prepared as an iOS web app: `apple-mobile-web-app-*` meta tags,
`/assets/manifest.webmanifest`, a 180×180 Apple touch icon and PNG/SVG favicons.
"Add to Home Screen" starts the app in standalone mode; safe-area insets,
44px touch targets and 16px form fields prevent notch overlaps and iOS auto zoom.

Search groups hits per document, shows rank chips and query transparency
(original/expanded query, requested vs. effective mode, effective product scope and its
reason, answerability status/reason, confidence basis, calibration fallback, total and
truncated) and copies the citation. Confidence copy names its basis
(`term_coverage_v1`, `identifier_anchor`, `calibrated_probability`) rather than claiming
a probability of a correct answer; when `deep` is requested but no passage rerank model
is available the UI says so instead of claiming a rerank ran. Partial multi-product
evidence is an MCP aggregate (`partial_evidence`, `primary_answerable`,
`sub_questions_with_hits`); the single-result web search shows the status/heading without
inventing an aggregate. Negative answerability statuses are `no_match` (nothing
retrieved), `query_too_generic`, `offset_exhausted`, `conflicting_evidence` and
`insufficient_evidence` (including `low_coverage`); `partial_evidence` marks a
multi-product question where only some products have answerable evidence. Product,
language and licence tag are dropdowns with the actually indexed values (plus known
products such as Spring Boot/Spring Batch). Every hit has "Open document" and the
exact chunk link (`?chunk=…`); for PDFs additionally the physical page
(`/document/{id}/pdf/view?page=N`). The document reader shows a sticky outline,
section cards and page/line ranges; `?lines=` remains available as a fallback. A
`#Lx-Ly` or `#chunk-<id>` hash is mapped to that focus and, when the citation cannot be
resolved, the reader says so instead of silently showing the full document. "Open PDF
viewer" and "Original source" keep the focused chunk's page and source-line context.
For exact PDF pages a full rescan is required after parser/chunk changes.

### PDF structure in search hits

IBM PDF chunks are also pre-rendered as `chunk.presentation` at ingest.
Search hits and the reader therefore show:

- code with preserved indentation (`<pre>`), also COBOL examples with only two
  spaces when the monospace font marks them as code,
- tables as a real table or as a column-preserving `<pre>` fallback,
- lists as real lists instead of one text line,
- paragraphs and mixed prose/lists cleanly separated,
- mixed prose/code chunks keep their block boundaries,
- COBOL syntax diagrams are rendered as their own `<pre class="code-block syntax-block">`;
  lines and token spacing stay separate,
- **inline** bold/italic/monospaced from the PDF fonts,
- a compact metadata header with heading path, page range and product/version.

Raster graphics are additionally extracted as `document_asset` at ingest and shown lazily in the
reader under the chunk as a `<figure>` (page range of the chunk,
max. 50 MB per document). Vector diagrams (frames, arrows and text clusters, not only
COBOL syntax) are detected in the same ingest pass and stored as a 300 DPI PNG under
`pdf/diagram/page-<n>/<ordinal>.png`. The reader shows them inline under
the matching chunk as `<figure class="diagram-figure">` with `loading="lazy"` and
a page caption; if the asset is missing, the previous text rendering remains. Caps: 4
diagrams per page, 4 MB per image, 50 MB per document; dedupe via SHA-256.
Detection changes no chunk text, hash or vector; for existing PDF documents
`--kb.full-rescan=true` is needed once after this update. Original layout,
vectors and non-extractable graphics remain in the existing PDF viewer
(`/document/{id}/pdf/view?page=N`).

### Source viewer (AsciiDoc)

For text-based sources the source viewer leads to the original; for AsciiDoc additionally
directly to the cited line:

- Search hits: "Open ASCII source at line N" →
  `/document/{id}/source?line=N#L<N>` (only when `source_line_start` is set).
- Reader: per chunk "Source Lx-Ly", in the document header "Open original ASCII source".
- Direct: `/document/108/source?line=120#L120`; `?highlight=L120-L140` highlights a range.
  Every line has its own `#L<n>` anchor, also without JavaScript.
- Raw file: `/document/108/source/raw` (`text/plain`).

The document header also opens the viewer for other text-based originals (Markdown,
`text/plain`), then without a line jump. The HTML viewer processes files up to 16 MB; beyond
20.000 lines it truncates and points to the raw file. At ingest, local
`image::…[]` images from git/directory sources are copied into the BlobStore and served via
`/document/{id}/asset?path=…`. This version only serves raster images (`png`,
`jpg/jpeg`, `gif`, `webp`) up to 10 MB; SVG and external URLs are excluded.

Source lines, presentation and assets are created while parsing. For already ingested
documents `--kb.full-rescan=true` is therefore needed once; `rebuild-index` alone
is not enough. Old rows stay `NULL`, and the UI renders them via the shared
`ChunkBodyRenderer` as a fallback.

## Connecting clients

**OpenCode** (`opencode.json`):

```jsonc
{
  "mcp": {
    "servers": {
      "kb": {
        "type": "remote",
        "url": "http://127.0.0.1:8080/mcp",
        "oauth": false,
        "headers": {
          "Authorization": "Bearer {env:KB_MCP_TOKEN}"
        }
      }
    }
  }
}
```

When `kb.mcp.token` is set, `KB_MCP_TOKEN` must be set in the environment OpenCode starts
from and match it; on loopback with no token, the empty bearer is accepted. The
project-level `.opencode/opencode.json` in this repository declares the same server as
`kb.local` with `"disabled": true`; set `KB_MCP_TOKEN` and remove `disabled` to connect.
Use either that entry or the `kb` entry above, not both.

**Claude Desktop** (stdio fallback):

```jsonc
{
  "mcpServers": {
    "kb": {
      "command": "/usr/bin/java",
      "args": [
        "-jar", "/opt/kb/kb.jar",
        "--kb.mode=stdio",
        "--kb.mcp.transport=stdio",
        "--kb.home=/var/lib/kb"
      ]
    }
  }
}
```

`--kb.mode=connect` prints both snippets with resolved host/port/token; its OpenCode output
uses the V2 `mcp.servers` layout, matching the block above. It writes no client
configuration. In stdio mode stdout remains JSON-RPC only.

## MCP-Tools

| Tool | Purpose |
|---|---|
| `kb_search` | search with `query`, `top_k`, `mode`, `product`, `lang`, `license_tag`, `version`, `offset`, `include_highlights` |
| `kb_get_document` | deepen a document/section, resolve a citation exactly (`chunk_id` or `lines`), report truncation and the following section |
| `kb_list_documents` | browse the corpus without a query (`source`, `product`, `lang`, `status`, `limit`, `offset`); metadata only, no text |
| `kb_list_sources` | discover sources, products and their versions |
| `kb_stats` | documents, chunks, index, embeddings, sources, online metrics from `query_log` |
| `kb_health` | READY/DEGRADED/DOWN with reasons and next step, incl. embedding consistency |
| `kb_ingest` | admin ingestion in `serve` mode, only with `kb.admin.enabled=true` and `kb.admin.ingest-enabled=true` |
| `kb_ingest_status` | admin, read-only: status/timings/counters of an ingestion run |
| `kb_eval_sets` | admin, read-only: eval files plus per-product tune/validate coverage |
| `kb_eval_questions` | admin, read-only: questions, targets and coverage of one eval set |
| `kb_eval_question_add` | admin write: append one validated question to a home eval set |

Every hit contains a citation `[doc_id:Lx-Ly]`, the chunk ID (`id`) and for PDFs
`pages` (`from`/`to` or `null`). Lookup queries with an active table branch additionally
carry `table_rank` (1-based); outside the branch the key is missing. `score_raw`
contains the table RRF contribution, `candidate_matches` is then the union including the
table branch. The client should back every claim with it.
`chunk_id` is the exact anchor; `lines` is best effort across re-ingests. `kb_get_document`
marks a non-exact resolution with `line_range_alignment: "overlap"`,
`unaligned_range: true`, `resolved_citation` and `line_range_warning` and returns
`doc_rev`, `content_hash`, `chunk_hash`, `index_generation` as well as `indexed_at`.

`kb_stats` additionally reports `chunks_by_kind`, `zero_hit_rate`, `answerable_rate`, `latency_p50_ms` and
`latency_p95_ms` from `query_log`, globally and per product in `query_metrics_by_product`.
`kb_stats` and `kb_health` are cached internally: the first call computes,
further calls read the cache. Index/corpus changes and TTLs
(`kb.cache.stats-ttl-seconds`/`health-ttl-seconds`) refresh it in the
background; there is no `refresh` parameter. Responses name
`cache_age_ms`, `cache_stale` and `cached_at`.
Additionally: `search_p50/p95_ms` (alias), stage percentiles (`embedding_*`, `lucene_*`,
`passage_rerank_*`, `cross_encoder_*`, `answerability_*`, `resolve_*`),
`mcp_search_tool_p50/p95_ms`, `mcp_http_post_p50/p95_ms`,
`stats_refresh_p50/p95_ms` and `*_sample_count`. `latency_*` remains the
search core and is a mixed population over the last 20 000 rows.
(`unscoped` stands for rows with a NULL product). `zero_hit_rate` divides by all queries,
`answerable_rate` only by rows with a verdict; without a denominator the value is `null`, not 0.

**Pagination:** `kb_search` returns `total_matches`, `returned`, `offset` and `next_offset`.
As long as `next_offset` is not `null` there are further hits; the same query with
`offset=<next_offset>` returns the next page (at most 200 hits deep, `top_k` stays
1–20). `truncated` means "there are more hits than this page", not "the query was
bad".

**Browsing the corpus:** `kb_list_documents` lists documents without a search query, sorted by
title. All filters are optional: `source` (name from `kb_list_sources`), `product`
(`db2` covers `db2-luw` and `db2-zos`), `lang` and `status` (default `ACTIVE`, `ALL`
lists every status). `limit` is 1–50, `offset` 0–5000; as long as `truncated` holds,
`offset=next_offset` leads to the next page. The response contains only metadata
(`doc_id`, `title`, `uri`, `product`, `version`, `lang`, `status`, `chunks`, `source`);
the text is delivered by `kb_get_document(doc_id=...)`.

**Resolving a citation:** `kb_get_document` with `chunk_id=<id from the hit>` (or
`lines=L10889-L10896`) returns the cited chunk, even if it lies far beyond the
default budget, plus by default the neighbouring chunks (as long as the
token budget allows); `include_neighbors=false` returns the bare chunk, a
`section_ordinal` read stays without neighbours. The response always contains `truncated`,
`next_section_ordinal` or `next_chunk_id`, `returned_chunks` and `total_chunks`; a
`next_section_ordinal` is the follow-up request for the rest of the document.
`include_highlights=false` saves `highlight_spans` in the payload.
Details: [SEARCH.md](SEARCH.md), [PLAN.md §8](../PLAN.md#8-mcp-server).

## Modes

| Mode | Invocation | Behaviour |
|---|---|---|
| `serve` | `java -jar kb.jar` | MCP + HTTP; scheduler opt-in (`kb.ingest.schedule.cron`); admin off by default |
| `batch` | `--kb.mode=batch --kb.source=<name>` | one ingestion run, digest at the end |
| `rebuild-index` | `--kb.mode=rebuild-index` | rebuild Lucene from Derby, atomic swap |
| `backup` | `--kb.mode=backup --kb.backup-dir=/backup/kb` | full backup (database + raw originals + manifest); daemon stopped |
| `retention` | `--kb.mode=retention` | dry-run plan for expired `query_log` rows and unreferenced raw blobs; apply only with `KB_RETENTION_APPLY=true` |
| `duplicate-report` | `--kb.mode=duplicate-report` | read-only duplicate/boilerplate report with a keep/drop/disable/investigate review plan |
| `answer-eval` | `--kb.mode=answer-eval` | 50-answer review package; refuses without a reachable local provider |
| `verify-backup` | `--kb.mode=verify-backup --kb.restore-from=<dir|zip>` | checksum/schema verification, no lock |
| `restore` | `--kb.mode=restore --kb.restore-from=<dir|zip>` | restore database + raw after a pre-restore copy; daemon stopped |
| `export` | `--kb.mode=export [--kb.export-file=<zip>]` | portable ZIP bundle for the admin import |
| `apply-import` | `--kb.mode=apply-import` | apply a pending bundle offline; entrypoint call |
| `eval` | `--kb.mode=eval [--kb.eval.file=<yaml>]` | measure the golden set against the live index |
| `stdio` | `--kb.mode=stdio --kb.mcp.transport=stdio` | MCP over stdin/stdout |
| `status` | `--kb.mode=status` | status/details; exit 0/1/2 |
| `doctor` | `--kb.mode=doctor [--kb.retention.*]` | status, diagnostic hints and retention report; read-only by default |
| `retry-failed` | `--kb.mode=retry-failed [--kb.source=<name>]` | `FAILED` → `PENDING` |
| `preflight` | `--kb.mode=preflight --kb.source=<name> [--kb.limit=5]` | read-only discovery/fetch/parse/chunk |
| `preview` | `--kb.mode=preview --kb.source=<name> [--kb.preview-chunks=3]` | preflight plus chunk preview |
| `load-test` | `--kb.mode=load-test [--kb.load.clients=8] [--kb.load.queries=40]` | read-only capacity measurement of the search core, writes `$KB_HOME/eval/load-test.md` |
| `duplicate-report` | `--kb.mode=duplicate-report` | group ACTIVE documents by title, write `${kb.home}/eval/duplicate-report.md`; read-only |
| `init` | `--kb.mode=init [--kb.home=<dir>]` | layout, YAML, demo corpus |
| `connect` | `--kb.mode=connect` | print client snippets |
| `probe` | `--kb.mode=probe` | check health over HTTP |
| `version` | `--kb.mode=version` | print the Jar version without Spring, Derby or the lock |

**One-JVM rule:** `serve` and most non-web modes must not access the same
database directory at the same time. With Derby a second process fails with
`XSDB6`. H2 with `AUTO_SERVER=TRUE` does allow several DB processes, but Lucene has
still only one `IndexWriter`; the instance lock remains. Exceptions: `init`, `connect`,
`probe`, `version` and `verify-backup` run before Spring or without the lock; `probe`
also works while `serve` is running. `restore` takes the lock and refuses while `serve`
runs.

### Automatic ingestion (opt-in)

`serve` can schedule ingestion itself. The scheduler is off by default and
only becomes active when a cron is set:

```yaml
kb:
  ingest:
    schedule:
      cron: "0 0 3 * * *"          # empty = off
      zone: "UTC"
      max-runtime-minutes: 120
```

The run uses the same guarded path as `kb_ingest` (one job at a time), never sets
`full-rescan=true`, aborts after `max-runtime-minutes` and reports
`scheduler_last_started_at`/`finished_at`/`status`/`error` plus `next_run` in `status`,
`kb_health` and `/status`. The `last_ingest_*` keys next to them come from the latest
Spring Batch execution, so a `batch` or `kb_ingest` run is visible even after a restart.
A prerequisite is `kb.admin.enabled=true`; otherwise the run is recorded as `SKIPPED` with
a reason.

## Retention and garbage collection

`--kb.mode=retention` is implemented and dry-run by default (`kb.retention.apply=false`).
It reports a complete breakdown for `query_log` rows (`checked`, `deletable`, `not_due`)
and for `raw/` files (`checked`, `deletable`, `not_due`, `protected_files`,
`referenced_paths`, `referenced_missing`, `skipped`), plus the inspected backup root and
all guards. A destructive run needs a usable manifest backup under `kb.backup-root` /
`${KB_HOME}/backup`, stays below the fraction guard, and is blocked by an active job.
See [OPERATIONS.md](OPERATIONS.md#retention-and-garbage-collection).

`$KB_HOME/raw` contains content-addressed originals; backups protect them and retention
only removes unreferenced blobs older than the configured age plus grace period.

## Configuration

The authoritative source is [`src/main/resources/application.yml`](../src/main/resources/application.yml).
The most important values:

| Property | Default | Meaning |
|---|---|---|
| `kb.home` | `./data` | data directory |
| `kb.db.url` | `jdbc:derby:${kb.home}/derby/kb;create=true` | DB URL; H2 optional via `KB_DB_URL`/`--kb.db.url`, driver from the URL |
| `kb.mcp.host` / `port` | `127.0.0.1` / `8080` | MCP/HTTP binding |
| `kb.mcp.token` | empty | bearer token for `/mcp`; empty is only accepted on loopback |
| `kb.mcp.allow-unauthenticated` | `false` | explicit opt-out from the non-loopback startup guard |
| `kb.admin.enabled` | `false` | enables `/admin` and the admin jobs; the MCP ingest tools need `kb.admin.ingest-enabled` as well |
| `kb.admin.ingest-enabled` | `false` | `KB_ADMIN_INGEST_ENABLED`; exposes `kb_ingest`/`kb_ingest_status` over MCP, effective only together with `kb.admin.enabled` |
| `kb.admin.eval-enabled` | `false` | `KB_ADMIN_EVAL_ENABLED`; exposes the read-only `kb_eval_sets`/`kb_eval_questions`, effective only together with `kb.admin.enabled` |
| `kb.admin.eval-write-enabled` | `false` | `KB_ADMIN_EVAL_WRITE_ENABLED`; exposes `kb_eval_question_add`, additionally needs a non-empty `KB_MCP_TOKEN` |
| `kb.admin.user` | `admin` | admin login |
| `kb.admin.password` / `password-hash` | empty | password or BCrypt hash; required when admin is enabled |
| `KB_SESSION_TIMEOUT` | `60m` | admin session timeout |
| `kb.embedding.enabled` | `true` | vector search; automatically off without model files |
| `kb.embedding.model` | `multilingual-e5-base` | cache key and model name |
| `kb.embedding.dim` | `768` | must match the ONNX output |
| `kb.embedding.threads` / `batch-size` | `0` (AUTO) / `8` | ONNX threads: `0` = `min(2, max(1, CPUs/2))`, explicit `1`/`2` apply, higher values are clamped to 2 (warning). Batch effectively ≤ 8 |
| `kb.rerank.threads` / `batch-size` | `0` (AUTO) / `5` | same AUTO rule as `kb.embedding.threads`; effectively hard-capped at ≤ 2 / ≤ 8 |
| `kb.search.mmr-lambda` | `0.9` | MMR diversity; `1.0` = pure fusion |
| `kb.search.heading-vector-boost` | `14.0` | IBM-only heading rerank; `0` = off |
| `kb.search.table-branch-enabled` | `true` | structural table branch for lookup queries; `table-boost>0` disables it at startup |
| `kb.search.table-branch-top-k` | `10` | width of the table branch |
| `kb.search.table-branch-weight` | `-1` | `-1` = product BM25 weight, `0` = table mode off |
| `kb.search.table-branch-weight-unscoped` | `1.0` | weight without a product filter |
| `kb.search.table-intent-max-doc-freq-ratio` | `0.002` | rarity threshold for cell-shaped tokens; lower bound 10 chunks |
| `kb.index.heading-vector-encoding` | `float16` | stored encoding of the heading vector in the Lucene index; `float16` halves the field (768·2 instead of 768·4 bytes) and needs `--kb.mode=rebuild-index`; Derby stays float32, the reader detects the width per document. On the 35.803-chunk corpus all five eval sets ranked identically; the compact index shrank from 214 MB to 175 MB. `float32` remains as an opt-out |
| `kb.ingest.drop-boilerplate` | `true` | discard IBM TOC/notices/trademarks/index/preface/about this book/bibliography before chunking |
| `kb.ingest.pdf-layout` | `true` | PDF blocks from font/position data; multi-heading split fills empty sections. `false` is the rollback (IBM 160 0,994/0,870 with `true`) |
| `kb.rerank.enabled` | `true` | cross-encoder; `kb.rerank.products` limits it (default `spring-batch`) |
| `kb.preflight.limit` | `5` | candidates per source in `preflight`/`preview` |
| `kb.progress.port` | `0` | optional read-only progress server for `batch`/`rebuild-index`; `0` = off |
| `kb.progress.bind` | `127.0.0.1` | bind address of the progress server |
| `kb.eval.mode` | `keyword` | eval mode (`keyword`, `hybrid`, `vector`) |

### Eigene Dateitypen (`kb.ingest.document-types`)

Markdown, HTML, AsciiDoc, PDF und Confluence sind eingebaut. Weitere Textformate
brauchen keinen Java-Code, sondern einen Eintrag — der Parser wird über den MIME-Typ
gewählt:

```yaml
kb:
  ingest:
    document-types:
      - extensions: [".txt", ".log"]
        parser: plain-text        # eingebaute Parser: plain-text, markdown, html, asciidoc, pdf
      - extensions: [".rst"]
        mime: text/x-rst          # eigener MIME-Typ, wenn ein passender Parser existiert
```

- Endungen werden mit oder ohne führenden Punkt akzeptiert und case-insensitiv
  verglichen.
- `plain-text` fasst Absätze als Prosa auf; `#`-Zeilen bleiben Text und werden **nicht**
  zu Überschriften.
- Ein unbekannter `parser`-Name oder ein Eintrag ohne `mime`/`parser` bricht den Start mit
  einer klaren Meldung ab.
- Für Binärformate ohne eingebauten Parser bleibt ein `DocumentParser`-Bean nötig (siehe
  [`SOURCES.md`](SOURCES.md#adding-a-document-type)).

### Eigene Produkte tunen (`kb.products`)

Jede Quelle trägt ein `product` (z. B. `my-wiki`). Die Suche funktioniert ohne weitere
Konfiguration; ein Profil ist nur nötig, wenn die Dokumentation eigene Übersichtsseiten
oder eigenes Wording hat:

```yaml
kb:
  products:
    my-wiki:
      bm25-operator: OR          # AND (Default) oder OR
      rrf-bm25-weight: 2.0       # Default 1.0; höher gewichtet BM25 stärker
      max-chunks-per-doc: 4      # Default 2
      anchors:
        - when-any: ["install", "setup"]
          text: "installation"   # Titel-Anker; Einzelwort wird automatisch ein Term
        - when: ["brightness", "light"]
          unless: ["bind"]
          text: "options in yaml"
          heading-boost: 40      # nur Heading; ohne Feldangabe Titel-Boost 20
      canonical-rules:
        - when-any: ["execution plan", "ausführungsplan"]
          append: "EXPLAIN"
```

- `when` verlangt alle Begriffe, `whenAny` mindestens einen, `unless` keinen; der Vergleich
  ist ein case-insensitiver Teilstring der Frage.
- `anchors` heben `title` (Default 20) oder `heading-path` an; `term: true` erzwingt einen
  Einzelwort-Boost.
- `canonical-rules` hängen den Begriff an die Anfrage an (übersprungen, wenn er schon
  vorkommt).
- Vorrang: Profil > `kb.search.rrf-bm25-weights` > globaler Wert. Ein Produkt ohne Profil
  behält die Defaults (AND, 1.0, 2 Chunks).
- Die eingebauten Profile `maven` und `docker` in `application.yml` sind die gemessene
  Referenz; weitere Produkte bleiben vorerst im Code.

### Ranking pro Produkt in der Admin-Oberfläche

`Admin → Ranking` zeigt für jedes Produkt die effektiven Werte und die Herkunft
(`GLOBAL`, `YAML`, `DB`). Ein gespeichertes Profil ist ein **sparse Override**: nur die
gesetzten Felder überschreiben YAML/global, fehlende Felder erben weiter. Die Änderung
wirkt beim nächsten Suchrequest ohne Neustart; ein `Reset` löscht die DB-Zeile.

Editierbar sind unter anderem:

- `bm25Operator` (AND/OR), RRF-BM25-/Vektor-Gewicht, Chunk-Cap;
- Table-Branch (an/aus/Gewicht), Table-Boost und dessen Query-Terme;
- Heading-Token-/Vektor-Rerank, MMR-Lambda, Cross-Encoder (an/Top-N), Passage-Rerank;
- Doc-Authority, Navigation-/Appendix-Penalty;
- Anker und Canonical Rules.

`tableBoost > 0` und ein aktiver Table-Branch werden zusammen abgelehnt (sie würden
stacken). Profil-JSON mit unbekannten Feldern wird ebenfalls abgelehnt. Die Profilzeilen
liegen in Derby (`ranking_profile`, Schema 11) und werden mit dem Backup gesichert.
Die globale Konfiguration auf `Admin → Settings` bleibt read-only.

### Which products can be optimized

The optimizer evaluates one product per run against the selected eval set. Eligibility uses
the same tune/validate split as the run:

- Default: at least **10 questions per split** (`quality.minQuestionsPerSplit`, default 10).
- `quality.allowSmallSets=true` lowers the floor by two, to **8–9 per split** for the
  default policy (the floor is `max(1, minQuestionsPerSplit - 2)`).
- A split below `quality.exploratoryBelow` (default 20) is marked `EXPLORATORY`, including
  8–9 with `allowSmallSets=true`. The recommendation is still manual; nothing is applied
  automatically.
- `quality.minScoreGain` (default 0.005) is the minimum improvement over the baseline
  full-tune score. If no feasible candidate clears it, the run completes without a
  recommendation.
- Apply accepts only a feasible `VALIDATE` finalist; the `BASELINE`, `SCREEN` and `FULL`
  rows are not applicable via the API.
- Table knobs (`tableBranchEnabled`, `tableBranchWeight`, `tableBoost`,
  `tableBoostQueryTerms`) are not screened when the baseline eval has no table targets
  (`table.targetTotal == 0` in both the tune and validate reports); table gold with zero
  baseline hits keeps the knobs screened.
- `GET /api/admin/optimizer/coverage?evalFile=&policy=` returns one row per product with
  `tune`, `validate`, `eligible`, `exploratory` and a `reason`. The UI shows this as a
  Coverage table and disables Start for a `BLOCKED` product.
- `POST /api/admin/ranking/optimize` re-checks eligibility and rejects an ineligible
  product synchronously with the tune/validate counts; no run and no job is created.

When a product has no negative probes or no positive rows, the answerability gate is shown
as an advisory in the candidate note (`not measured (0 probes)` /
`not measured (0 positive rows)`); a missing or unreadable probe file still fails the run.

### Eval sets for agents and the optimizer

Twelve additive coverage sets close the optimizer gaps for the products that had no eligible split:

`questions-{clean-code,db2-zos,docker,gradle,hlasm,home-assistant,junit,kubernetes,maven,postgresql,spring-batch,typescript}-coverage.yaml`

Each has 20 questions (exactly 10 tune / 10 validate) and is present in both
`src/main/resources/eval/` and `src/test/resources/eval/`. Every product now has at least
one optimizer-eligible set (`>=10` tune and `>=10` validate): the twelve new sets cover the
products that had none, while `cics`, `cobol`, `db2-luw`, `spring-boot` and `zos` continue
to be covered by the older benchmark sets (`db2` is an alias for the two db2 products).
Under the default `quality.exploratoryBelow=20` they are
`EXPLORATORY` but eligible.
Existing benchmark sets and their published metrics are unchanged. The single-document
products (`clean-code`, `db2-zos`) are coverage-only/degenerate: they make the product
optimizable, not a quality benchmark.

Agents reach these sets through three opt-in MCP tools:

- `kb_eval_sets` (read) lists files and per-product coverage.
- `kb_eval_questions` (read) returns one set's questions and targets.
- `kb_eval_question_add` (write) appends one validated question to `KB_HOME/eval`.

Enable reads with `KB_ADMIN_ENABLED=true` and `KB_ADMIN_EVAL_ENABLED=true`; the write tool
additionally needs `KB_ADMIN_EVAL_WRITE_ENABLED=true` and a non-empty `KB_MCP_TOKEN`.
Bundled classpath sets are read-only; a home file with the same name shadows dev/bundled
for reads, and writes always go to the home set. `dev` means `src/test/resources/eval`
relative to the process working directory; a packaged jar/install only sees Home and
bundled sets. There is no delete or repair tool.

Checks:

```bash
mvn -B -ntp -Dtest=EvalSetCoverageTest test
mvn -B -ntp -Dtest=EvalQuestionResolvabilityAuditTest -Dkb.audit.eval=true test
```

The audit is opt-in, reads the live `./data` Derby store and must run with `serve`
stopped so the Derby file lock is released (AUTO_SERVER uses its own port).

Full reference: [PLAN.md §9](../PLAN.md#9-konfiguration), [SEARCH.md](SEARCH.md).

## Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `XSDB6: Another instance of Derby ...` | A `serve` process is running. Stop the daemon or use a different `kb.home`. |
| **H2 file locked / second writer** | Lucene and the instance lock allow only one `serve` per home, also with `AUTO_SERVER=TRUE`. Stop the second process. |
| **H2 driver error / empty DB** | Check `KB_DB_URL`; H2 needs a fresh `KB_HOME`, no Derby data migration. |
| **0 hits, index empty** | Check `kb status`/`kb_health`; ingest sources; `--kb.mode=batch`. |
| **Hybrid returns keyword only** | Embedding model missing/disabled; `scripts/download-model.sh`, `--kb.mode=rebuild-index`, check `kb_stats.embedding_available`. |
| **DEGRADED / `index_lag`** | `--kb.mode=rebuild-index`; then `status`. |
| **Hits without `pages`** | Chunk without page metadata (e.g. HTML) or Lucene index before schema v2: `--kb.mode=rebuild-index`; check `count(page_from)` in Derby. |
| **stdio client hangs** | Both flags are needed: `--kb.mode=stdio --kb.mcp.transport=stdio`; stdout must be pure JSON-RPC. |
| **Port in use** | `--kb.mcp.port=<free>` or stop the process on 8080. |
| **Spring MRR lower than before** | Deliberate e5-base tradeoff (0,903 instead of 0,933); rollback to e5-small in [PLAN.md appendix F](../PLAN.md). |
| **Unknown source** | Check `--kb.mode=preflight --kb.source=<name>`; the name must exist in `kb.sources[]` or Derby. |

Further operational diagnosis: [OPERATIONS.md](OPERATIONS.md),
[CONFIGURATION.md](CONFIGURATION.md) and [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

## FAQ

**Do I need the embedding model?**
No. Without the model `keyword` (BM25) runs stably. `hybrid` and `vector` visibly fall back to
`keyword`. `deep` additionally needs the rerank model; if it is missing, the request
continues as `hybrid` (`requested_mode=deep`, `mode=hybrid`, `passage_reranked=false`).

**Can I ingest several sources at the same time?**
Yes, without `--kb.source` all activated sources are processed. The digest sums the
numbers.

**Where do the citations come from?**
From `doc_id`, chunk ID and line range of the chunk. `kb_get_document` and
`/document/{docId}?chunk=<chunkId>#chunk-<chunkId>` (or the legacy
`/document/{docId}#Lx-Ly` / `?lines=Lx-Ly` fallback) resolve them exactly; the target
chunk is marked and focused. If a requested chunk or line range does not exist, the
reader reports that the citation was not found instead of pretending it highlighted one.
For PDFs `kb_search` additionally returns `pages` (`from`/`to`);
`/document/{docId}/pdf/view?page=N` opens the
physical original page in the page-wise viewer with preserved structure and graphics;
the full PDF remains under `/document/{docId}/pdf`. An existing database is
migrated automatically to the current schema version (12) at startup; missing page
ranges are backfilled from `section` in the process.

**Why does a low-coverage result say `insufficient_evidence` and not `no_match`?**
`no_match` is reserved for a genuinely empty result set. When passages were retrieved but
share too little of the question's vocabulary, the reason is `low_coverage` and the
status is `insufficient_evidence`, so status and reason never contradict each other.
Same-scope conflicting values additionally downgrade an otherwise answerable verdict to
`conflicting_evidence`. Multi-product questions use `partial_evidence` when at least one
product has answerable evidence but not all sub-questions do.

**Can I test search without a server?**
Yes: `--kb.mode=eval` against a golden set, `--kb.mode=preflight`/`preview` for sources.

**Why is the cross-encoder only on for Spring Batch?**
On the IBM 160 set it stayed below 0,705 MRR or above the p95 budget. For Spring
Batch it raises MRR 0,854 → 0,941 at p95 284 ms; therefore it is on by default there on
the top N (`kb.rerank.products=spring-batch`). Details:
[SEARCH.md](SEARCH.md#cross-encoder-option-b).
