---
status: active
updated: 2026-12-13
supersedes: []
---

# kb — Documentation

`kb` is a local knowledge base for technical documentation. Ingestion and search
run on one machine, without cloud and without external services. An MCP server provides
the search to LLM clients such as OpenCode, Claude Desktop or IDE assistants.

This is the **only** documentation hub. Every document is reachable from here or from the
README of its folder.

## The three questions

| Question | Short answer | In detail |
|---|---|---|
| **What do I need it for?** | So that an LLM answers questions about Spring, Db2, CICS, COBOL, HLASM, z/OS or internal manuals with verifiable citations instead of guessing. | [USAGE.md](USAGE.md#what-is-it-for) |
| **How do I use it?** | `init` → `batch` → `serve` → `connect`; afterwards `kb_search` in the client or the read-only interface at `http://127.0.0.1:8080/`. | [USAGE.md](USAGE.md) |
| **How does it work?** | Spring Batch fetches and chunks documents, Derby (or optionally H2) is the system of record, Lucene the derived search index, an MCP server delivers evidence. | [ARCHITECTURE.md](ARCHITECTURE.md) |

## Folders

| Folder | Content | Rule |
|---|---|---|
| `docs/` (flat) | Living reference: behavior that holds today | maintained, never archived |
| [decisions/](decisions/README.md) | Architecture and product decisions | immutable once accepted |
| [plans/](plans/README.md) | Open work with an exit criterion | open work only |
| [archive/](archive/README.md) | Completed plans, reviews, reports | immutable, dated |

## Reference

| Document | Content | Audience |
|---|---|---|
| [INSTALL.md](INSTALL.md) | One-line and versioned installation, Linux/macOS/Windows/Homebrew, service, paths, uninstall | Users, operations |
| [UPGRADING.md](UPGRADING.md) | Update flow, backup-before-update, rollback, schema migrations | Users, operations |
| [BACKUP.md](BACKUP.md) | Full backup (database + raw originals), verification, restore, drill, retention | Users, operations |
| [CONFIGURATION.md](CONFIGURATION.md) | Precedence, environment variables, MCP/admin/search/source settings, safe defaults | Users, operations |
| [MCP-TOOLS.md](MCP-TOOLS.md) | Tool surface, annotations, live contract test and MCP-directory checklist | Users, development |
| [TROUBLESHOOTING.md](TROUBLESHOOTING.md) | Install, service, startup, search, backup and update failures | Users, operations |
| [SECURITY.md](SECURITY.md) | Threat model, MCP/admin authentication, data-at-rest, supply chain | Operations, security |
| [USAGE.md](USAGE.md) | What it is for, prerequisites, quick start, connecting sources, modes, UI, MCP, configuration, troubleshooting | Users, operations |
| [ARCHITECTURE.md](ARCHITECTURE.md) | System diagram, components, data flow, Derby/Lucene consistency, data model, search pipeline, ADRs | Developers, architecture |
| [SOURCES.md](SOURCES.md) | Git, HTML/PDF directories, Confluence, IBM Docs/PDFs incl. `ibm-hlasm`, PUBLIC_WEB/sitemap, Home Assistant, change detection, license notices | Users, operations |
| [SEARCH.md](SEARCH.md) | Search modes, ranking, filters, citations, evaluation, tuning, current measurements | Users, development |
| [PDF-QUALITY.md](PDF-QUALITY.md) | PDF extraction, layout split, chunking, discarded variants, measurements | Development |
| [DEVELOPMENT.md](DEVELOPMENT.md) | Build, tests, project structure, schema migration, H2 tests, new connectors/parsers, debugging | Development |
| [FRONTEND_DEVELOPMENT.md](FRONTEND_DEVELOPMENT.md) | React/TypeScript/Vite toolchain, `/ui` integration, Playwright MCP, frontend skills, Maven profile | Development |
| [OPERATIONS.md](OPERATIONS.md) | Rebuild, logs, health, runtime ingestion, retention, schema upgrade | Operations |
| [DOCKER.md](DOCKER.md) | Build the image, Compose, H2 volume, healthcheck, registry deployment with GitHub Actions, limits | Operations, development |
| [SYNC.md](SYNC.md) | Dev→prod sync via backup bundle, admin upload, offline swap, rollback | Operations |
| [LATENCY.md](LATENCY.md) | Latency measurements per corpus and mode | Development |
| [ANNOTATION-GUIDE.md](ANNOTATION-GUIDE.md) | Label rules for answerability gold | Quality |
| [ANSWER-SYNTHESIS.md](ANSWER-SYNTHESIS.md) | Optional local answer synthesis, review harness and release gate | Operations, quality |

## Decisions, plans, archive

- [decisions/README.md](decisions/README.md) — what was decided and why
- [plans/README.md](plans/README.md) — what is running right now, with exit criterion and backlog
- [archive/README.md](archive/README.md) — what is completed, with the result in one line
- [../PLAN.md](../PLAN.md) — target picture and history (appendices A–J); on conflict, the
  code, `application.yml` and the reference docs above win

Dated artifacts are kept in German as the original engineering log; they are not
translated. That covers `decisions/`, `plans/` and `archive/`.

## Recommended reading paths

**I just want to use it**
1. [INSTALL.md](INSTALL.md) or the one-line installer
2. [USAGE.md → Quick start](USAGE.md#quick-start-in-five-minutes)
3. [USAGE.md → Connecting sources](USAGE.md#connecting-sources) or [SOURCES.md](SOURCES.md)
4. [SEARCH.md → Search modes and citations](SEARCH.md#search-modes)

**I want to operate it**
1. [INSTALL.md](INSTALL.md) and [UPGRADING.md](UPGRADING.md)
2. [CONFIGURATION.md](CONFIGURATION.md) and [SECURITY.md](SECURITY.md)
3. [BACKUP.md](BACKUP.md) and [OPERATIONS.md](OPERATIONS.md)
4. [TROUBLESHOOTING.md](TROUBLESHOOTING.md) or [DOCKER.md](DOCKER.md)

**I want to understand or extend it**
1. [ARCHITECTURE.md](ARCHITECTURE.md)
2. [SEARCH.md](SEARCH.md)
3. [DEVELOPMENT.md](DEVELOPMENT.md) (includes installer and release tests)
4. [decisions/README.md](decisions/README.md)

## Terms

| Term | Meaning |
|---|---|
| **Document** | A logical page or a manual (`document`). |
| **Section** | A heading node (`section`), e.g. "SQL Reference > LOCK TABLE". |
| **Chunk** | Search unit (`chunk`), 1..n per section. |
| **Line** | Normalized line in the chunk text (`line_start`/`line_end`) that citations and MCP use. For text-based sources additionally the 1-based original line of the file (`source_line_start`/`source_line_end`); for PDFs the page range (`page_from`/`page_to`) is verifiable. |
| **Serve** | Long-running web/MCP process (`--kb.mode=serve`). |
| **Batch** | One-off non-web process for ingestion, rebuild, backup or evaluation. |
| **Citation** | `[doc_id:Lx-Ly]`, resolvable via `kb_get_document` and `/document/{docId}#Lx-Ly`. |

## Current state

- Ingestion: Git, HTML/PDF directories, Confluence Data Center/Server, IBM Docs,
  IBM PDF manuals (`ibm-hlasm` with `product: hlasm`, MVS assembler services as
  `product: zos`/3.2), PUBLIC_WEB (sitemap) and Home Assistant.
- Persistence: Derby is the default (schema 10); H2 2.5.252 is optional via `KB_DB_URL`,
  without automatic Derby→H2 migration.
- Search: BM25 + HNSW, `multilingual-e5-base` (768 dim), RRF, heading-vector rerank,
  product anchors; cross-encoder active by default only for `spring-batch`; off for IBM.
- MCP: six read-only tools plus guarded `kb_ingest`/`kb_ingest_status` and opt-in
  `kb_eval_sets`/`kb_eval_questions`/`kb_eval_question_add`; runtime ingestion and eval
  writes are disabled by default.
- UI: website with dashboard as landing page, status, search and document reader;
  shared responsive shell with local CSS/JS, light/dark theme and mobile navigation.
  A React/TypeScript application serves all UI routes; the production jar includes it with
  `mvn -Pfrontend package` and remains one Spring Boot process.
  For text-based originals additionally the source viewer
  (`/document/{id}/source?line=N`, `#L<n>`, `/source/raw`) and images captured at ingest
  via `/document/{id}/asset?path=…`.
  With `kb.admin.enabled=true` additionally `/admin` with login for ingestion, rebuild,
  backup, eval, sources and preflight.
- Installation: one-line installers for Linux/macOS (`install.sh`) and Windows
  (`install.ps1`) with checksum verification, versioned
  program directories, systemd/launchd units or a Windows logon task, `rag-mcp` CLI, full
  backup/restore, update with rollback and Homebrew formula generation.
- Operations: Docker image (non-root, `/data`, healthcheck), Compose with Derby default, H2 optional,
  GitHub Actions for docs guards, tests, installer tests (Linux/macOS/Windows), image build,
  release and a nightly ONNX run.
- Quality: baseline and measurements are in [SEARCH.md](SEARCH.md).
- Tests: current count in `target/surefire-reports`; the number in the README is authoritative.

## Project

Rules for the repository itself live next to it, not in this hub:

| File | Content |
|---|---|
| [../CONTRIBUTING.md](../CONTRIBUTING.md) | Local loop, CI checks, conventions, release steps |
| [../SECURITY.md](../SECURITY.md) | Reporting, deployment assumptions, in-scope findings |
| [../PRIVACY.md](../PRIVACY.md) | Privacy policy for local operation and the optional public demo |
| [../CHANGELOG.md](../CHANGELOG.md) | Released and unreleased changes |
| [../CODE_OF_CONDUCT.md](../CODE_OF_CONDUCT.md) | Behavior in issues and pull requests |

## Maintaining the documentation

Rules, front matter, naming and lifecycle are explained in [AGENTS.md](../AGENTS.md#documentation).
Verify with `scripts/check-docs.sh`.
