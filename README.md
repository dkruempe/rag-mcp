# kb — your own documentation, searchable by LLM agents

`kb` turns a pile of technical manuals into a local knowledge base that an LLM client
can search with citations. It ingests PDFs, HTML, Git docs and Confluence, keeps them in
one directory on your machine, and answers through the Model Context Protocol (MCP) with
`[document:lines]` evidence instead of guesses.

Built for one workstation or a small team on modest hardware: no cloud, no external
vector database, no data leaving the machine.

[![CI](https://github.com/dkruempe/rag-mcp/actions/workflows/ci.yml/badge.svg)](https://github.com/dkruempe/rag-mcp/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://adoptium.net/)
[![M8ven Score](https://m8ven.ai/badge/mcp/dkruempe-rag-mcp-z2ey82?v=9eec1c12259bf9e312f715869ef938f5)](https://m8ven.ai/mcp/dkruempe-rag-mcp-z2ey82?s=readme)

[![Dashboard](docs/images/dashboard.png)](docs/images/dashboard.png)

## What it is

- **Evidence, not chat.** Answers point at a document, a heading path, a line range and —
  for PDFs — a page range. The MCP server returns passages; the LLM writes the answer.
- **Local by design.** Derby/H2 for storage, Lucene for search, ONNX embeddings on the
  CPU. One JVM, one data directory, no external services.
- **Made for real manuals.** IBM z/OS documentation (Db2, CICS, COBOL, HLASM), Spring
  docs, internal PDFs and HTML exports; exact identifiers such as `SQLCODE -803`,
  `DFHENTER` or `EXEC CICS` survive chunking and search.
- **Agent-ready.** `kb_search`, `kb_get_document` and friends over MCP; works in OpenCode,
  Claude Desktop or an IDE assistant.

## Who it is for — and who it is not for

**A good fit**

| Situation | Why |
|---|---|
| You work with IBM or Spring documentation and want it searchable offline | The PDF/HTML pipeline keeps headings, tables, code blocks and page numbers |
| One developer or a small team on one host | Single process, single data directory, no cluster to operate |
| A laptop, mini PC or small VM without a GPU | Embeddings run on the CPU (`multilingual-e5-base`, int8, ~266 MB) |
| You want your LLM client to cite instead of hallucinate | MCP returns passages with resolvable citations |
| You cannot send internal documents to a cloud | No outbound calls during search |

**A poor fit**

| Situation | Why | Better suited |
|---|---|---|
| Company-wide search for hundreds of users | One Lucene writer per home, embedded Derby, no horizontal scaling | OpenSearch/Elasticsearch, Vespa, a managed RAG service |
| Multi-tenant SaaS | No per-user authorization, no tenant isolation | A multi-tenant search platform |
| High availability or an SLA | Single JVM, no replication, no failover | A clustered search stack |
| Tens of concurrent queries with strict latency | Search is tuned for a handful of users; CPU embeddings are the bottleneck | A vector database with GPU/ANN infrastructure |

The architecture is deliberately a single process. Measured on a 4-core dev machine, a
hybrid query returns in roughly 100–250 ms p95; that is comfortable for interactive use,
not for a shared enterprise service. Details and numbers: [docs/SEARCH.md](docs/SEARCH.md)
and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Install (Linux, macOS and Windows)

```bash
curl -fsSL https://raw.githubusercontent.com/dkruempe/rag-mcp/main/install/install.sh | bash
rag-mcp status
```

```powershell
irm https://raw.githubusercontent.com/dkruempe/rag-mcp/main/install/install.ps1 | iex
rag-mcp status
```

From `cmd.exe` (same one-liner, still only Windows inbox tools):

```bat
powershell -NoProfile -ExecutionPolicy Bypass -Command "irm https://raw.githubusercontent.com/dkruempe/rag-mcp/main/install/install.ps1 | iex"
```

No `curl`, `tar`, `zip` or 7-Zip is required: the installer downloads with
`Invoke-WebRequest`, verifies with `Get-FileHash` and unpacks with `Expand-Archive`.

The installer resolves the newest **stable release with installer assets**, verifies its SHA-256, keeps program
files, configuration, data and logs separate, generates an MCP token and starts a systemd
user unit (Linux), a LaunchAgent (macOS) or a background process / logon task (Windows).
No root or admin required; `--system` is optional on Linux.
Updates, rollback and uninstall are one command:

```bash
rag-mcp update
rag-mcp backup /backup/kb-2026-12-06
rag-mcp uninstall          # keeps data and configuration
```

Full options, paths and manual installs: [docs/INSTALL.md](docs/INSTALL.md),
updates: [docs/UPGRADING.md](docs/UPGRADING.md), backup/restore:
[docs/BACKUP.md](docs/BACKUP.md). On Windows the installer uses PowerShell 5.1 (inbox),
a `.zip` release asset and ACLs instead of POSIX permissions; Docker and WSL2 remain
alternatives but are no longer required.

**Homebrew (macOS and Linuxbrew).** Releases from v0.2.0 also ship a formula:

```bash
brew tap dkruempe/rag-mcp https://github.com/dkruempe/rag-mcp
brew install rag-mcp
brew services start rag-mcp
```

Homebrew keeps the program in the Cellar, data under `$(brew --prefix)/var/rag-mcp` and
configuration under `$(brew --prefix)/etc/rag-mcp`; `brew upgrade rag-mcp` keeps both.
Without the tap, download `rag-mcp.rb` from the latest release and run
`brew install ./rag-mcp.rb`. Remove a Homebrew installation with
`brew uninstall rag-mcp`, not `rag-mcp uninstall`.

## Quick start from a source checkout

Prerequisites: **JDK 21** and **Maven 3.9+**. No GPU, no external database, no network at
search time.

```bash
git clone https://github.com/dkruempe/rag-mcp.git
cd rag-mcp
mvn -B -ntp -DskipTests package   # builds target/kb.jar
scripts/demo.sh                   # demo corpus + server on http://127.0.0.1:8080/
```

`scripts/demo.sh` creates `./demo-data`, ingests the bundled demo pages and starts the
server. Open <http://127.0.0.1:8080/>, then point it at your own documents in
[docs/USAGE.md](docs/USAGE.md#connecting-sources).

**Docker instead**

```bash
export KB_ADMIN_PASSWORD="$(openssl rand -base64 32)"   # Compose requires it
docker compose up -d --build
curl -fsS http://127.0.0.1:8080/actuator/health
```

The image builds locally (no registry push), runs as a non-root user with a `/data` volume
and keeps the port on loopback. Local PDFs go into `./documents`. Details:
[docs/DOCKER.md](docs/DOCKER.md).

**Vector search** (optional) needs the embedding model once. It must live inside the home
you serve — for the demo run:

```bash
KB_HOME=./demo-data scripts/download-model.sh   # ~266 MB, CPU, no GPU required
```

Without the model the server still works: search falls back to keyword (BM25). The Docker
image ships without models for the same reason; add them to the `/data` volume if you want
vectors there.

## Screenshots

Search keeps the manual's heading path, tables and code blocks and links to the exact
lines and PDF page:

[![Search results with citation](docs/images/search.png)](docs/images/search.png)

The document reader shows the outline, the cited chunk and the original PDF page:

[![Document reader](docs/images/document.png)](docs/images/document.png)

The interface is a normal responsive site; on a phone it collapses to a single column:

<img src="docs/images/mobile.png" alt="Mobile search" width="300">

## How it works

```
Sources → Spring Batch (discover/fetch/parse/chunk) → Derby/H2 (system of record)
                                                   ↘ Lucene (BM25 + HNSW)
MCP/UI  ← SearchService (RRF, heading rerank, MMR) ←┘
```

- **One JVM, one home.** Derby and Lucene each need a single writer; `serve` and `batch`
  never run on the same `KB_HOME` at the same time.
- **Lucene is derived.** Rebuild it from the database at any time with
  `--kb.mode=rebuild-index`.
- **No XA.** The database commits first; Lucene catches up through a replay queue.
- **The server does not write answers.** It returns passages; the agent phrases them.

Full picture: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Bring your own documents

The generic path is a folder or a Git repository: every file whose type has a parser is
ingested. The presets below are examples, not limits.

| What you have | `kind` | Notes |
|---|---|---|
| A mixed folder (PDF, HTML, Markdown, AsciiDoc) | `DOC_DIR` | the generic directory source |
| Only PDFs or only HTML | `PDF_DIR`, `HTML_DIR` | narrower variants with the same options |
| Documentation in Git | `GIT_REPO` | AsciiDoc, Markdown, HTML, PDF |
| A docs site with a sitemap | `PUBLIC_WEB` | HTML/PDF, respects robots ([example](examples/public-web.yml)) |
| Confluence Data Center/Server | `CONFLUENCE` | REST v1, PAT/basic auth, incremental |
| IBM product documentation | `IBM_DOCS`, `PDF_DIR` | preset for IBM's sitemap and manual sets |
| Home Assistant | `GIT_REPO` | [example](examples/home-assistant-docs.yml), CC BY-NC-SA 4.0 |

```yaml
kb:
  sources:
    - kind: DOC_DIR
      name: handbook
      baseUri: ./documents/handbook
      licenseTag: COMPANY_INTERNAL
      configJson: '{"product":"internal","version":"2026","lang":"en","recursive":true}'
```

Adding a **document type** is one entry in `ingest/DocumentTypes` plus a `DocumentParser`
bean; a new **connector** is one interface implementation and one `SourceKind` value. The
recipes are in [docs/SOURCES.md](docs/SOURCES.md#adding-a-document-type).

Try a source read-only before ingesting:

```bash
java -jar target/kb.jar --kb.mode=preflight --kb.source=ibm-db2 --kb.limit=5
java -jar target/kb.jar --kb.mode=preview --kb.source=ibm-db2 --kb.limit=2 --kb.preview-chunks=3
```

Configuration, licenses and connector details: [docs/SOURCES.md](docs/SOURCES.md).

## Search and evidence

| Mode | Behaviour |
|---|---|
| `keyword` | BM25 + identifier boost; works without the model |
| `hybrid` | BM25 + vector KNN, RRF, heading rerank, MMR; **default** |
| `vector` | cosine KNN only |
| `deep` | `hybrid` plus a passage rerank cascade (cross-encoder), opt-in |

Every hit carries `doc_id`, line range, heading path and a citation (`[docId:Lx-Ly]`); PDF
hits add a page range. Filters: `product`, `language`, `license`, `version`.

Quality is measured, not assumed — recall@10 and MRR per set, a negative probe set for the
answerability gate and a release gate against a stored baseline. Numbers and method:
[docs/SEARCH.md](docs/SEARCH.md), PDF behaviour: [docs/PDF-QUALITY.md](docs/PDF-QUALITY.md).

## MCP tools

| Tool | Purpose |
|---|---|
| `kb_search` | query with mode, product/language/license/version, pagination |
| `kb_get_document` | read a document or resolve a citation via `chunk_id`/lines |
| `kb_list_documents` | browse metadata without a query |
| `kb_list_sources` | discover sources and products |
| `kb_stats` | documents, chunks, index, embeddings |
| `kb_health` | READY/DEGRADED/DOWN with reasons and a next step |
| `kb_ingest` / `kb_ingest_status` | runtime ingestion in the serving JVM (admin, off by default) |
| `kb_eval_sets` | eval files plus per-product tune/validate coverage (admin, read-only) |
| `kb_eval_questions` | questions of one eval set with target and coverage (admin, read-only) |
| `kb_eval_question_add` | append one validated gold question to a home set (admin write, off by default) |

OpenCode:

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

The project-level `.opencode/opencode.json` declares the same endpoint as a disabled
`kb.local` entry; set `KB_MCP_TOKEN` and remove `disabled` to use it.

A standard server exposes six read-only tools (`kb_search`, `kb_get_document`,
`kb_list_documents`, `kb_list_sources`, `kb_stats`, `kb_health`), all with explicit
read-only/destructive/idempotent/open-world hints. `KB_ADMIN_INGEST_ENABLED=true` adds
`kb_ingest`/`kb_ingest_status` (eight tools). `KB_ADMIN_EVAL_ENABLED=true` adds the
read-only `kb_eval_sets`/`kb_eval_questions` (eight tools); with
`KB_ADMIN_EVAL_WRITE_ENABLED=true` and a non-empty `KB_MCP_TOKEN`, the write tool
`kb_eval_question_add` is added (nine tools; eleven with ingest as well). Bundled eval sets
are read-only; a home file with the same name shadows them for reads, and writes always go
to `KB_HOME/eval`. The twelve bundled `questions-*-coverage.yaml` sets close the remaining
optimizer gaps: every product now has an eligible (`>=10` tune / `>=10` validate) set, with
the older benchmark sets covering `cics`, `cobol`, `db2-luw`, `spring-boot` and `zos`; they
are coverage-only and do not replace the measured benchmark sets. The live contract is
verified with:

```bash
scripts/mcp-contract.sh   # starts an isolated demo, handshakes, asserts 6 tools + hints
```

The public demo boundary, M8ven/directory checklist and the distinction between the
bearer token and OAuth are in [docs/MCP-TOOLS.md](docs/MCP-TOOLS.md). Privacy:
[PRIVACY.md](PRIVACY.md).

Claude Desktop uses stdio: `--kb.mode=stdio --kb.mcp.transport=stdio` with `KB_HOME` set.
Client details: [docs/USAGE.md](docs/USAGE.md#connecting-clients).

## Modes and configuration

| Mode | Purpose |
|---|---|
| `serve` | MCP + HTTP server (default) |
| `batch` | ingestion, ends with an ingest digest |
| `rebuild-index` | rebuild Lucene from the database |
| `backup`, `export`, `apply-import` | database backup and portable bundles |
| `eval` | measure the gold sets against the live index |
| `status`, `doctor` | state, reasons, diagnostics (exit 0/1/2) |
| `preflight`, `preview` | test a source read-only |
| `init`, `connect`, `probe` | onboarding, client snippets, health |

The full table with exit codes is in [docs/USAGE.md](docs/USAGE.md#modes).
`src/main/resources/application.yml` is authoritative for configuration.

## Operations

```bash
curl http://127.0.0.1:8080/actuator/health
java -jar target/kb.jar --kb.mode=status
java -jar target/kb.jar --kb.mode=doctor   # on drift: rebuild-index
```

Backup, restore, logs and the Docker specifics:
[docs/BACKUP.md](docs/BACKUP.md) and [docs/OPERATIONS.md](docs/OPERATIONS.md).
The single most important rule: **one process per `KB_HOME`**.

## Development

```bash
mvn -B -ntp verify     # tests, PMD gate
mvn -B -ntp package    # target/kb.jar
```

2041 tests, in-memory Derby and H2, no network required.

Project structure, architecture decisions and extension points:
[docs/DEVELOPMENT.md](docs/DEVELOPMENT.md). Checks and conventions:
[CONTRIBUTING.md](CONTRIBUTING.md).

## Known limits

- Vector search needs a one-time model download; without it, keyword search only.
- Confluence: REST v1; Cloud via basic auth and cursor pagination. Attachments and
  comments are not fetched; unknown macros are dropped.
- AsciiDoc: local includes and Antora `partial$`/`example$`/`page$` references
  (also component-qualified, e.g. `reference:partial$dockerfile`) are resolved for
  directory and git sources. Remote includes are not; `tags=`/`lines=` attributes are
  ignored and the whole file is included. Git only over HTTPS.
- The MCP endpoint uses a bearer token by default. The optional OAuth 2.1 server is
  in-memory and re-registers clients after a restart.
- PDFs with unusual layouts can lose table structure; the audit and the measured state are
  in [docs/PDF-QUALITY.md](docs/PDF-QUALITY.md).
- H2 is optional and needs a fresh `KB_HOME`; there is no Derby→H2 migration.
- The admin UI is optional and off by default; the read-only site needs no login.
- No clustering, no horizontal scaling, no multi-tenancy — see the fit table above.

## Documentation

The hub is **[docs/README.md](docs/README.md)**. The most used pages:

| Document | Content |
|---|---|
| [docs/USAGE.md](docs/USAGE.md) | Quick start, sources, modes, UI, MCP clients, troubleshooting |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Components, data flow, Derby/Lucene consistency, data model |
| [docs/SEARCH.md](docs/SEARCH.md) | Modes, ranking, filters, evaluation and measurements |
| [docs/SOURCES.md](docs/SOURCES.md) | Connectors, configuration, licenses |
| [docs/INSTALL.md](docs/INSTALL.md) | Installer for Linux/macOS/Windows/Homebrew, service, paths |
| [docs/UPGRADING.md](docs/UPGRADING.md) | Updates, rollback, schema migrations |
| [docs/BACKUP.md](docs/BACKUP.md) | Full backup, verification, restore, drill |
| [docs/CONFIGURATION.md](docs/CONFIGURATION.md) | Environment variables, precedence, safe defaults |
| [docs/TROUBLESHOOTING.md](docs/TROUBLESHOOTING.md) | Install, service, search and backup failures |
| [docs/SECURITY.md](docs/SECURITY.md) | Threat model, MCP/admin auth, data at rest |
| [docs/OPERATIONS.md](docs/OPERATIONS.md) | Rebuild, logs, health, retention, schema upgrade |
| [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md) | Build, tests, installer tests, PMD gate, extension points |

## Contributing

Local loop, CI checks and release steps: [CONTRIBUTING.md](CONTRIBUTING.md). Security
reports go through the private advisory form: [SECURITY.md](SECURITY.md). Changes:
[CHANGELOG.md](CHANGELOG.md).

## License and text notices

IBM texts are copyrighted. Sources with `licenseTag: IBM_COPYRIGHT` are for internal use
only and are not redistributed. Takedown: deactivate the source, mark the document
`DELETED`, rebuild the index.

`kb` itself is Apache-2.0; see [LICENSE](LICENSE) and [NOTICE](NOTICE).
