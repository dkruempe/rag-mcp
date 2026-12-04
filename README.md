# kb — local knowledge base (RAG)

`kb` makes technical documentation searchable for LLM clients: Spring, Db2, CICS, COBOL,
z/OS, Confluence and internal PDFs/HTMLs. Ingestion and search run locally on a single
machine; Apache Derby is the default system of record, H2 is optional, Apache Lucene the
derived search index, and an MCP server delivers evidence with verifiable citations.

[![CI](https://github.com/dkruempe/rag-mcp/actions/workflows/ci.yml/badge.svg)](https://github.com/dkruempe/rag-mcp/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://adoptium.net/)

## What is it for?

- **Questions with evidence:** "How do I lock a table explicitly in Db2?" → section
  `LOCK TABLE` with `[doc_id:Lx-Ly]`, for PDFs additionally with a page range
  (`S. 1764-1764`), not just a model claim.
- **Local alternative to cloud RAG:** no external vector DB, no cloud service, no
  data sharing.
- **Technical manuals:** exact identifiers (`SQLCODE -803`, `DFHENTER`, `EXEC CICS`),
  German questions over English IBM manuals, PDF outlines as heading path.
- **Work in the client:** OpenCode, Claude Desktop or IDE assistants call `kb_search`
  via MCP.

**Not intended as:** a chatbot with its own answer synthesis, a multi-tenant service, a CMS,
an OCR pipeline or a replacement for a full retrieval framework.

## Documentation

Full map: **[docs/README.md](docs/README.md)**.

| Document | Content |
|---|---|
| [docs/USAGE.md](docs/USAGE.md) | What it is for, quick start, sources, modes, UI, MCP, troubleshooting |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | System diagram, components, data flow, Derby/Lucene, data model, ADRs |
| [docs/SEARCH.md](docs/SEARCH.md) | Search modes, ranking, filters, citations, evaluation, tuning, measurements |
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | Build, tests, project structure, extension, debugging |
| [docs/OPERATIONS.md](docs/OPERATIONS.md) | Backup/restore, rebuild, logs, health, Docker |
| [docs/decisions/](docs/decisions/README.md) · [docs/plans/](docs/plans/README.md) · [docs/archive/](docs/archive/README.md) | Decisions, work in progress, completed artifacts |
| [PLAN.md](PLAN.md) | Target picture and history; on conflict, code and the reference docs win |

## Status

The vertical path is in place and measured:

- **Persistence:** Derby schema 8 (`chunk.presentation`, `source_line_*`,
  `document_asset`, `metric_snapshot`) stays the default; **H2 2.3.232 optional** via
  `KB_DB_URL` / `--kb.db.url` (`jdbc:h2:file:…;AUTO_SERVER=TRUE`).
  `DatabaseBootstrap` detects the product and uses `schema-h2.sql` for Spring Batch;
  the application schema is shared. No automatic Derby→H2 data migration.
- **Ingestion:** Git repos, HTML/PDF directories, Confluence Data Center/Server,
  IBM docs sitemaps, IBM PDF manuals, `PUBLIC_WEB` (sitemap) and Home Assistant;
  hash/ETag idempotency, deletion detection, `ingest-digest`.
- **Search:** BM25 + HNSW (`multilingual-e5-base`, 768 dim), RRF, heading-vector rerank,
  MMR, product anchors; cross-encoder active by default **only for `spring-batch`**
  (`kb.rerank.products`); measured negative for IBM.
- **MCP:** `kb_search`, `kb_get_document`, `kb_list_documents`, `kb_list_sources`, `kb_stats`, `kb_health`;
  `kb_ingest` for runtime ingestion in the `serve` JVM, disabled by default.
- **Evidence:** line range plus `pages` (`from`/`to`) for PDFs, in the UI `S. 1764-1764`;
  the schema is brought idempotently to version 8 at startup, existing databases
  are migrated additively.
- **UI:** website with the dashboard as landing page (`/`, `/dashboard`), status, search
  and document reader; shared responsive shell with local CSS/JS,
  light/dark theme and mobile navigation. With `KB_ADMIN_ENABLED=true` additionally
  `/admin` with login for ingestion, rebuild, backup, import, eval, sources,
  document activation and preflight.
- **Operations:** `status`/`doctor`/`probe`, backup/restore, rebuild, log rotation,
  preflight/preview; **Docker** (non-root, `/data` volume, healthcheck) and
  **GitHub Actions** for docs guards, tests, image build, tagged releases and a nightly
  ONNX run ([docs/DOCKER.md](docs/DOCKER.md)).
- **Quality:** IBM 160 after multi-page tables and a full re-ingest recall@10 **0,994** /
  MRR@10 **0,858** (strict 0,975/0,844); Spring 30 1,000/0,897;
  chunking regression set (29 questions) **1,000**/0,881. The earlier
  layout measurement stays 0,881/0,745
  ([docs/PDF-QUALITY.md](docs/PDF-QUALITY.md)).
- **Chunking phase 2:** WP1 active (page ranges); WP2 **multi-heading split active**
  (`kb.ingest.pdf-layout=true`, IBM 0,825/0,704 → 0,881/0,745); WP3 budget 500 without
  gain, not activated ([PDF quality](docs/PDF-QUALITY.md)).
- **Corpus hygiene:** 0 exact document duplicates, 0 cross-document chunk
  duplicates; 3 intra-document pairs in document 101 (`SNAPDB`) are legitimate
  repetitions. Near-duplicates across manuals are kept.
- **Tests:** 1645, 0 failures.

Details and measurements: [docs/SEARCH.md](docs/SEARCH.md), [PLAN.md](PLAN.md).

## Architecture in 60 seconds

```
Sources → Spring Batch (discover/fetch/parse/chunk) → Derby/H2 (SoT)
                                                   ↘ Lucene (BM25 + HNSW)
MCP/UI  ← SearchService (RRF, Heading-Rerank, MMR) ←┘
```

- **One JVM process:** embedded Derby tolerates only one access; serve and batch do not
  run in parallel on the same data directory. H2 with `AUTO_SERVER=TRUE` solves only the
  DB access, **not** the Lucene writer: it stays one `serve` process per
  `KB_HOME`.
- **Lucene is derivable:** rebuildable from Derby/H2 at any time via `--kb.mode=rebuild-index`.
- **No XA:** the DB commits first, Lucene is caught up via `PENDING` replay.
- **MCP delivers evidence:** no generative answer in the server; the LLM phrases it.
- **Docker:** one container, one `/data` volume; runtime ingestion via `kb_ingest` in
  the same JVM, no second `batch` container against the same index.

Full details: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Quick start in five minutes

```bash
mvn package

# 1) create layout, commented YAML and demo corpus (idempotent)
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-demo

# 2) ingest the demo corpus
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo --kb.mode=batch

# 3) start the server
java -jar target/kb.jar \
  --spring.config.additional-location=file:/tmp/kb-demo/application.yml \
  --kb.home=/tmp/kb-demo

# 4) check client snippets and health (second terminal)
java -jar target/kb.jar --kb.mode=connect --kb.home=/tmp/kb-demo
java -jar target/kb.jar --kb.mode=probe
```

Afterwards:

- UI: <http://127.0.0.1:8080/> (dashboard as landing page, `/status`, `/dashboard`,
  `/search`, `/document/{docId}`, page-wise PDF viewer under
  `/document/{docId}/pdf/view?page=N` with image/full view, original PDF under
  `/document/{docId}/pdf`; installable as an iOS web app with manifest and app icon)
- MCP: `http://127.0.0.1:8080/mcp`
- Health: `http://127.0.0.1:8080/actuator/health`

Prerequisites: JDK 21, Maven 3.9+. Optional for vector search:
`scripts/download-model.sh` (~266 MB).

### Docker (optional)

```bash
export KB_ADMIN_PASSWORD="$(openssl rand -base64 32)"   # Compose requires it
docker compose up -d --build
curl -fsS http://127.0.0.1:8080/actuator/health
```

Compose uses a `kb-data:/data` volume and **Derby as the container default**
(`KB_DB_URL=jdbc:derby:/data/derby/kb;create=true`), because only Derby is supported by
the dev→prod backup import. H2 stays optional via `KB_DB_URL`.
`KB_ADMIN_ENABLED=true`, host port only on loopback. Local PDFs/HTMLs live in
`./documents` and are mounted read-only as `/documents`; sources then use
`baseUri: /documents/...`. Without `KB_ADMIN_PASSWORD` Compose deliberately
aborts. The image contains no ONNX model; keyword search works immediately. One container
per volume, because Lucene has only one writer. Backup and the registry:
[docs/DOCKER.md](docs/DOCKER.md).

## Sources

| Source | `kind` | Speciality |
|---|---|---|
| Git repository | `GIT_REPO` | public HTTPS repos, AsciiDoc/Markdown/HTML/PDF |
| HTML/PDF directory | `HTML_DIR`, `PDF_DIR` | local manuals, sidecar metadata |
| Confluence Data Center/Server | `CONFLUENCE` | REST v1, PAT/basic, incremental |
| IBM Docs | `IBM_DOCS` | sitemap, HTML, respect bot rules |
| IBM PDF manuals | `PDF_DIR` | recommended stable IBM path |
| Public web documentation | `PUBLIC_WEB` | sitemap-based, HTML/PDF, respect bot/license rules ([`examples/public-web.yml`](examples/public-web.yml)) |
| Home Assistant | `GIT_REPO` | [`examples/home-assistant-docs.yml`](examples/home-assistant-docs.yml); branch `current`, CC BY-NC-SA 4.0, ~620 MB |

```yaml
kb:
  sources:
    - kind: PDF_DIR
      name: ibm-db2
      baseUri: ./data/ibm/db2
      licenseTag: IBM_COPYRIGHT
      configJson: '{"product":"db2-luw","version":"11.5","lang":"en","recursive":true}'
```

```bash
# try a source without writing
java -jar target/kb.jar --kb.mode=preflight --kb.source=ibm-db2 --kb.limit=5
java -jar target/kb.jar --kb.mode=preview --kb.source=ibm-db2 --kb.limit=2 --kb.preview-chunks=3

# ingestion (daemon stopped)
java -jar target/kb.jar --kb.mode=batch --kb.source=ibm-db2
```

Details, Confluence/IBM configuration and licenses: [docs/SOURCES.md](docs/SOURCES.md).

## Search

| Mode | Behaviour |
|---|---|
| `keyword` | BM25 + identifier boost; fallback without model |
| `hybrid` | BM25 + body KNN, RRF, heading rerank, MMR; **default** |
| `vector` | cosine KNN only |
| `deep` | `hybrid` + passage rerank cascade (cross-encoder), opt-in |

Every hit has `doc_id`, line range, `heading_path` and `citation` (`[docId:Lx-Ly]`);
for PDFs additionally `pages` with `from`/`to`, in the UI as `S. 1764-1764`.
Set `product` (`db2`, `cics`, `cobol`, `zos`, `spring-boot`) so that filters,
product anchors and the doc cap apply.

Current measurement (IBM 160, hybrid, top 10, multi-page tables, full re-ingest 2026-10-27):
**recall 0,994 / MRR 0,858**, strict 0,975/0,844, p95 133 ms; Spring 30:
1,000/0,897. The chunking regression set (29 questions on tables, code,
error codes, multi-page sections, syntax and headings) is at
**1,000/0,881**, p95 186 ms. The Spring decline compared with e5-small (0,933)
is a documented tradeoff.

The **pure layout measurement** before the gold hygiene stays **0,881/0,745** (strict
0,856/0,728); the gold hygiene changed only evaluation labels, no weights, no index and
no question. Details: [docs/archive/reports/2026-10-25-quality-report.md](docs/archive/reports/2026-10-25-quality-report.md),
[docs/SEARCH.md](docs/SEARCH.md#evaluation).

Chunking phase 2: page ranges are active; the **multi-heading split** is the default
(`kb.ingest.pdf-layout=true`) and raised IBM 160 from 0,825/0,704 to **0,881/0,745** as well
as the chunking MRR from 0,834 to **0,925**. The earlier single-heading split was flat
(0,911 → 0,910); budget 500 stayed without gain (0,911 → 0,911). Details:
[docs/PDF-QUALITY.md](docs/PDF-QUALITY.md),
[docs/archive/plans/2026-10-25-chunking-phase2.md](docs/archive/plans/2026-10-25-chunking-phase2.md#8-ergebnis-2026-10-25).

Chunking, boilerplate filter, layout extractor and the category measurements:
[docs/SEARCH.md](docs/SEARCH.md#chunking-and-parser-phase-12).

Ranking, filters, tuning and eval: [docs/SEARCH.md](docs/SEARCH.md).

## MCP-Tools

| Tool | Purpose |
|---|---|
| `kb_search` | search with query, top-k, mode, product/language/license/version; `offset`/`next_offset` for pagination |
| `kb_get_document` | read a document or resolve a citation exactly via `chunk_id`/`lines`; reports `truncated` and `next_section_ordinal` |
| `kb_list_documents` | browse document metadata without a query (`source`, `product`, `lang`, `status`, `limit`, `offset`) |
| `kb_list_sources` | discover sources/products |
| `kb_stats` | documents, chunks, index, embeddings, sources |
| `kb_health` | READY/DEGRADED/DOWN, reasons, next step; also checks embedding consistency |
| `kb_ingest` | runtime ingestion in the `serve` JVM; only with `kb.admin.enabled=true` |
| `kb_ingest_status` | admin, read-only: status, timings and counters of an ingestion run |

`kb_ingest` starts the batch job inside the running `serve` process: asynchronous, serialized
and with an audit log. That allows ingesting new content without stopping the service. Docker
sets `KB_ADMIN_ENABLED=true`; a parallel run is rejected, a second
`batch` container against the same Lucene index stays forbidden.

**OpenCode** (`opencode.json`):

```jsonc
{ "mcp": { "kb": { "type": "remote", "url": "http://127.0.0.1:8080/mcp" } } }
```

**Claude Desktop** (stdio fallback): `--kb.mode=stdio --kb.mcp.transport=stdio`, set
`KB_HOME`. In stdio mode stdout remains JSON-RPC only.

Client details: [docs/USAGE.md](docs/USAGE.md#connecting-clients).

## Modes

| Mode | Purpose |
|---|---|
| `serve` | MCP + HTTP daemon |
| `batch` | ingestion, ends with `ingest-digest` |
| `rebuild-index` | rebuild Lucene from Derby |
| `backup` | DB backup (Derby or H2); daemon stopped |
| `export` | portable backup bundle (ZIP) for the dev→prod import |
| `apply-import` | apply a pending bundle offline; normally in the entrypoint |
| `eval` | measure the golden set against the live index |
| `stdio` | MCP via stdin/stdout |
| `status`, `doctor` | state, reasons, diagnostics |
| `retry-failed` | `FAILED` → `PENDING` |
| `preflight`, `preview` | test a source read-only, inspect chunks |
| `load-test` | measure search-core capacity (read-only) |
| `duplicate-report` | report cross-source duplicates by title (read-only) |
| `init`, `connect`, `probe` | onboarding, client snippets, health |

Full table including exit codes: [docs/USAGE.md](docs/USAGE.md#modes).

## Configuration

[`application.yml`](src/main/resources/application.yml) is authoritative. Important values:

```yaml
kb:
  home: ./data
  db:
    url: ${KB_DB_URL:jdbc:derby:${kb.home}/derby/kb;create=true}   # H2 optional
  embedding:
    enabled: true
    model: multilingual-e5-base
    dim: 768
  search:
    mmr-lambda: 0.9
    heading-vector-boost: 14.0   # IBM-only; 0 = off
  ingest:
    chunk-tokens: 350
    drop-boilerplate: true      # skip IBM TOC/notices/index/preface
    pdf-layout: true            # multi-heading split; default, IBM 0,994/0,870
  rerank:
    enabled: true               # cross-encoder; only for kb.rerank.products
    products: spring-batch      # IBM stays off (measured negative)
  preflight:
    limit: 5
    preview-chunks: 3
```

**H2 instead of Derby:** `KB_DB_URL='jdbc:h2:file:/data/h2/kb;AUTO_SERVER=TRUE'` (or
`--kb.db.url=…`). The driver is derived from the URL; Derby stays the default. H2 needs
a fresh `KB_HOME` (no data migration) and currently runs without user/password.
`AUTO_SERVER` helps only with several DB processes; because of the single Lucene writer
it stays one `serve` process per home. Details:
[docs/decisions/2026-10-25-h2-vs-sqlite.md](docs/decisions/2026-10-25-h2-vs-sqlite.md), [docs/DOCKER.md](docs/DOCKER.md).

Full reference: [PLAN.md §9](PLAN.md#9-konfiguration),
[docs/SEARCH.md](docs/SEARCH.md).

## Operations

```bash
curl http://127.0.0.1:8080/actuator/health
java -jar target/kb.jar --kb.mode=status
java -jar target/kb.jar --kb.mode=doctor
```

Health checks Derby/H2, the Lucene reader, the watermark and chunk counts. On drift:
`--kb.mode=rebuild-index`. Backup without Lucene; after a restore rebuild the index. Derby
uses `SYSCS_BACKUP_DATABASE`, H2 `BACKUP TO` (archive `kb.zip`); the H2 restore drill is
still open. Docker backup via a stopped container and a volume snapshot:
[docs/DOCKER.md](docs/DOCKER.md#persistence-and-backup).

Runbook, backup/restore drill, logs: [docs/OPERATIONS.md](docs/OPERATIONS.md).

## Development

```bash
mvn test
mvn package
```

1646 tests, in-memory Derby and H2 schema/store tests, model smoke tests skip without
model files. Project structure, new connectors/parsers, schema migration, H2 tests and
Docker/GitHub Actions commands: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Known limits

- Vector search needs a manual model download; without a model BM25 remains.
- The cross-encoder is measured negative for IBM; active by default only for `spring-batch`.
- IBM live docs throttle; the PDF path is more stable for bulk imports.
- Confluence: REST v1, no attachments/images/comments; exotic macros are removed.
- AsciiDoc includes/partials are not resolved; Git only via HTTPS.
- Spring MRR 0,897 instead of 0,933 with e5-small (deliberate tradeoff).
- PDF layout is the default (`kb.ingest.pdf-layout=true`); the multi-heading split fills
  previously empty sections and raised IBM 160 to 0,881/0,745 (after gold hygiene and
  parser fix **0,994/0,862**). The earlier single-heading split was flat (0,911 → 0,910);
  budget 500 likewise without gain (0,911 → 0,911), the default stays 350. Analysis:
  [docs/PDF-QUALITY.md](docs/PDF-QUALITY.md).
- The ingest scheduler is **opt-in** (`kb.ingest.schedule.cron`, default empty/off); otherwise
  ingestion runs via `batch` or guarded `kb_ingest` in the `serve` JVM. A second
  `batch` process against the same Lucene index stays forbidden.
- H2 is optional and needs a fresh `KB_HOME`; there is no Derby→H2 data migration,
  no H2 credentials (user/password empty) and no H2 restore drill yet.
  `AUTO_SERVER=TRUE` solves only multi-process DB access, not the single Lucene writer.
- Docker is implemented; the CI `image` job builds the image on every push and pull
  request and smoke-tests it (runs as UID `10001`, `--kb.mode=init` succeeds). No image is
  pushed to a registry; `docs/DOCKER.md` describes how to add one.
- bge-m3 stays deferred (2,5–4× slower, p95 risk > 150 ms); not implemented.
- The admin UI is implemented but off by default; `jpackage` stays open. The
  read-only website is usable without login, `/admin` and `/api/admin/**` need login
  and CSRF.

## Contributing

Local loop, CI checks and release steps: [CONTRIBUTING.md](CONTRIBUTING.md).
Security reports go through the private advisory form, see [SECURITY.md](SECURITY.md).
Changes are listed in [CHANGELOG.md](CHANGELOG.md).

## License and text notices

IBM texts are copyrighted. Sources with `licenseTag: IBM_COPYRIGHT` are for internal
use only, do not redistribute. Takedown: deactivate the source, set the document to
`DELETED`, rebuild the index.

`kb` itself is distributed under the Apache-2.0 license; see [LICENSE](LICENSE) and
[NOTICE](NOTICE).
