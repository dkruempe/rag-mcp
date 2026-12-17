---
status: active
updated: 2026-12-09
supersedes: []
---

# Architecture

**References:** [PLAN.md](../PLAN.md) · [README.md](../README.md) · [Documentation hub](README.md) · [PDF-QUALITY.md](PDF-QUALITY.md)

## 1. System diagram

```
Sources                    kb-daemon (one JVM, JDK 21)
───────                    ──────────────────────────────────────────────
Spring Docs   ─┐           ┌─────────────────┐      ┌──────────────────┐
IBM Docs      ─┤           │ Spring Batch    │      │ MCP server       │
Confluence    ─┼──────────▶│ discover        │      │ Streamable HTTP  │
PDF directory  ┤           │ fetch/parse     │      │ 127.0.0.1:8080   │
HTML directory ┘           │ chunk           │      │ /mcp             │
                           │ embed/index     │      └────────┬─────────┘
                           └────────┬────────┘               │
                                    │                        ▼
                           ┌────────▼────────┐      ┌──────────────────┐
                           │ JDBC Writer     │      │ SearchService    │
                           └────────┬────────┘      │ BM25 + HNSW + RRF│
                                    │               └────────┬─────────┘
                                    ▼                        ▼
                           ┌─────────────────┐      ┌──────────────────┐
                           │ Derby/H2 (SoT)  │      │ Lucene index     │
                           │ data/derby|h2   │      │ data/lucene      │
                           └─────────────────┘      └──────────────────┘
                                    │
                                    ▼
                           data/raw (content-addressed Blobs)
```

One process, two stores: **Derby is the default system of record**, **H2 2.5.252 is
optional** (`KB_DB_URL`/`--kb.db.url`), **Lucene is a search index that can be rebuilt at any time**.
There is no external vector DB, no second service and no cloud dependency. The
DB switch does not migrate any data; H2 needs a fresh `KB_HOME`.

## 2. Components

| Package | Task |
|---|---|
| `config` | Properties, runtime bootstrap, Derby system properties (only with a Derby URL), H2 detection/schema bootstrap, mode dispatch, health, instance lock |
| `domain` | Records/enums for documents, chunks, sections, hits and the normalized intermediate format |
| `store` | Repository ports and JDBC adapters (`JdbcClient`) for Derby/H2 |
| `index` | Lucene adapter (`LuceneSearchIndex`), query factory, RRF, MMR, snippets, heading rerank, post-fusion boosts (`LuceneBoostPolicy`), index catch-up |
| `embed` | ONNX model, tokenizer, embedding cache, vector codec |
| `rerank` | optional cross-encoder (default: only `spring-batch`, top N) |
| `ingest` | Connectors, blob store, parsers (incl. layout extractor), chunker with `CatalogStructure` predicates, batch steps, preflight/preview, digest |
| `search` | `SearchService` (orchestration, retrieval, paging, telemetry), `AnswerabilityGate` (v1/v2/mixed/strict/calibrated decision), query expansion, document service, stats |
| `eval` | Gold set loader, hit matching, metrics, report |
| `mcp` | Tool catalog, HTTP/stdio transport, constant-time token filter, startup exposure guard, guarded admin ingest |
| `web` | read-only website: shared shell (`PageChrome`), dashboard, status, search, document; local assets |
| `frontend/` | React/TypeScript UI for every user route; Node is build-only, the bundle is packaged by `-Pfrontend` |
| `ops` | Full backup bundle (`BackupBundle`: DB + raw + manifest), restore/verify CLI, metrics, log rotation |

## 3. Ingestion

```
discoverStep → ingestStep (fetch → hash → parse → chunk → persist) → indexStep
```

- **discover** enumerates candidates of the source, creates/updates `document` rows and
  marks active documents as `PENDING`. A complete ID sweep detects deletions
  and sets them to `DELETED`.
- **ingest** fetches the document (HTTP with `If-None-Match`/`If-Modified-Since`, files via
  the content hash), parses, chunks and writes document, sections and chunks in one
  transaction. Every chunk carries `page_from`/`page_to` from the pages of its blocks;
  if the block pages are missing, it falls back to the section range. Unchanged
  ⇒ no `rev` bump.
- **Chunking:** `StructureAwareChunker` cuts into 350-token chunks, without splitting
  code blocks. Every `NormBlock.CatalogEntry` (SQLCODE catalog titles such as `-917 BIND PACKAGE
  FAILED`) starts a new chunk; the following body stays with the title, and an
  overflow chunk repeats the title as a breadcrumb (section-local). If the title still
  stands alone, the first body part stays with it even with a slight budget overflow,
  so that no title-only chunk arises; entry chunks are also never merged into neighbouring prose.
  Only a caps heading **immediately** after the title counts as a wrapped
  title line; `SQLSTATE`/`SQLCODE` and other body labels stay in the body. A
  layout `NormBlock.Heading` that does **not** match the outline title of its section
  (e.g. `ROUNDED phrase`) stays as its own, bold-rendered paragraph in the chunk text;
  only the duplicate of the section heading is discarded. A heading is never separated from the
  following body. A very
  short, headerless table (≤ 12 tokens, ≤ 3 rows) inside an entry is a
  keyword list fragment and stays in the entry prose; real IBM tables stay
  atomic. End headings such as `Related reference`/`Related links` flush the
  entry chunk; the link prose gets its own chunk without a title breadcrumb.
  For IBM products, `kb.ingest.drop-boilerplate` (default on) discards
  contents, notices, trademarks, index, preface, about this book, bibliography and TOC-like
  sections beforehand; in phase 1 the chunks thereby fell from 30 382 to 28 613, without changing the
  IBM 160 measurement. After the parser-fix re-ingest it is **27 497
  chunks, of which 26 665 with a page range**; the rest stays `NULL` (among others HTML without
  page metadata).
- **PDF layout (on by default):** `PdfLayoutExtractor` reconstructs blocks from PDFBox font size,
  bold and X/Y position (`HEADING`, `CATALOG_ENTRY`, `PROSE`, `CODE`, `TABLE`,
  `LIST`, `CAPTION`). A `CATALOG_ENTRY` is an SQLCODE catalog title (single or
  multi-line), detected as bold, at most body size (+ 0,75 pt), not monospaced,
  `^[−-]\d{3,5}\b`; continuation lines only with the same font size (± 0,3 pt) and
  line spacing ≤ 1,6 × median. The title is limited to
  12 lines/400 characters; multi-line it may be sentence case, single-line it needs
  ≥ 25 % capitals. Caps title lines running across page/column breaks are
  merged. Real table blocks are detected first; for two-cell bold
  code tables a separate guard prevents the entry detection. After that the
  entry detection runs before the bold-body heuristic. Running IBM footers of the form
  `<page> <title> (Last updated: YYYY-MM-DD)` are removed by the `PdfDocumentParser`
  as page furniture. After section assignment it splits chapters at
  `NormBlock.CatalogEntry` boundaries into entry sections; `section_ordinal` and
  `heading_path` thereby become entry-accurate. The title stays one block, so that
  title and explanation are not separated. Two-column pages it detects by a recurring centered
  line edge and reads them column by column (left completely, then right), so that
  SQLCODE catalogs are not interleaved line by line. `kb.ingest.pdf-layout=true`
  is the default since `5a0169a`. `NormBlock.Heading`
  and `PdfOutlineParser` split a page at **every** outline heading that begins on it;
  text before the first heading stays with the previous section. The earlier
  single-heading split (deepest match only) was flat (**0,911 → 0,910**); the
  multi-heading variant fills the previously empty sibling sections and raises IBM 160
  to **0,881/0,745**. Cause of the empty sections: the old page-wise assignment gave
  the whole page to the deepest resp. last outline section. The parser follow-up fix
  removes running headers/footers also in the layout path and uses absolute
  PDFBox page numbers; the product-scoped CICS alias `concurrent tasks → MXT`
  closes the last vocabulary gap. After re-ingest IBM 160 stands at **0,994/0,870**.
  Details:
  [PDF-QUALITY.md](PDF-QUALITY.md).
- **Text sources (AsciiDoc):** `AsciiDocParser` remembers the 1-based
  source line per block; the `StructureAwareChunker` takes minimum/maximum as
  `source_line_start`/`source_line_end`. `AsciiDocPresentationRenderer` creates from it at
  ingest a safe HTML fragment (`presentation`); `SourceAssetService` copies local
  `image::…[]` images into the blob store and records them in `document_asset`. Chunk text,
  hash, embeddings and Lucene analysis stay unchanged.
- **index** catches Lucene up: upserts, deletions, missing embeddings, commit and
  watermark.

Failures are handled skip-tolerant: `FAILED` + `skipped_item`, `retry-failed` resets them.
At the end `--kb.mode=batch` prints an `ingest-digest` line with candidates,
changed/unchanged/deleted documents, skips and status counts.

Details: [SOURCES.md](SOURCES.md), [PLAN.md §6](../PLAN.md#6-ingestion-spring-batch).

## 4. Derby ↔ Lucene

The coupling applies to both DB backends. There is **no XA** between database and
search index. The rule is deliberately simple:

1. The DB commits first (including `document.rev` from `document_rev_seq`).
2. Lucene is caught up afterwards per upsert/delete; commit in the batch interval.
3. At startup `IndexCatchUpRunner` replays all `PENDING` documents.
4. `index_state` holds `derby_rev`, `lucene_gen` and `chunk_count`.
5. A full rebuild (`--kb.mode=rebuild-index`) writes into a new directory and
   swaps it in via rename.

`DatabaseBootstrap` detects the product: the application schema is shared, for Spring Batch
it chooses `schema-derby.sql` or `schema-h2.sql`. `KbRuntime` sets Derby system properties
only for Derby URLs. `BackupService` uses `SYSCS_BACKUP_DATABASE` resp. H2 `BACKUP TO`.

The watermark is **not gap-free**; the truth for replay is `status='PENDING'`,
not `rev > watermark`. Details: [PLAN.md §7.4](../PLAN.md#74-konsistenz-derby--lucene).

## 5. Data model

| Table | Purpose |
|---|---|
| `source` | Source (Git, Confluence, PDF/HTML directory, IBM Docs), license, configuration |
| `document` | One logical page/one manual, content hash, `rev`, status |
| `section` | Heading hierarchy, `heading_path`, page range |
| `chunk` | Search unit with text, normalized line range, page range (`page_from`/`page_to`), optional source line range (`source_line_start`/`source_line_end`), pre-rendered display HTML (`presentation`), kind and hash |
| `document_asset` | Locally captured images of text-based sources, extracted PDF raster graphics and detected vector diagrams (`doc_id`, `logical_path` in the `raw/` blob store, `mime`, `size`); the logical path is only a lookup key. Diagrams live under `pdf/diagram/page-<n>/<ordinal>.png` |
| `embedding` | Deduplicated vector cache `(chunk_hash, model)`; heading vectors with suffix `#heading` |
| `index_state` | Coupling Derby ↔ Lucene |
| `query_log` | Search queries, mode, top document, latency, answerability decision (`answerable`, `confidence`, `answerability_method`, `product`, `top_chunk_id`, `expanded_query`, `top_score`, `result_mode`) as well as since v8 stage timings (`resolve_ms`, `embedding_ms`, `lucene_ms`, `passage_rerank_ms`, `cross_encoder_ms`, `answerability_ms`, `cache_hit`, `coalesced`, `attempts`); old rows stay `NULL` |
| `term_alias` | Glossary German → English |
| `skipped_item` | Failed documents with reason and retry counter |
| `admin_job` | Web-triggered admin jobs, status, progress and history |
| `metric_snapshot` | Persisted status/metric values (`source`, `scope`, `metric`, `value`, `text_value`, `attributes`); dashboard/status read the last run, future sources (JUnit, HomeAssistant) write the same model |
| `schema_version` | Schema version (currently 12), idempotent v1→v12 migration with backfill, additive `query_log` columns (incl. stage timings), v5 source lines/`presentation`/`document_asset`, v6 `metric_snapshot`, v7 diagram texts (`document_asset.description`), v8 query-log stage timings, v9 per-product ranking profiles (`ranking_profile`), v10 optimizer policies/runs/candidates, v11 persisted PDF page count/bookmarks (`document.page_count`, `document_outline`) and v12 the query-log timestamp index (`ix_query_log_ts` on `query_log(ts)`), fail-fast only on a newer version |

Full schema: [PLAN.md §5](../PLAN.md#5-datenmodell-derby).

## 6. Search

```
Query
  → Normalisierung + Glossar
  → Produkt-Evidenz (nur unscoped, klare Mehrheit) → optionaler Produktfilter
  → BM25 (Top 50) ─┐
  → Body-KNN (Top 50) ─┼→ RRF → Heading-Token-Rerank → Heading-Vektor-Rerank (IBM)
  → Table-BM25 (Top 10) ┘        → MMR → Snippets → Zitation
```

- **Product evidence** (`ProductEvidence`) scopes an unscoped query only when the
  per-product term document frequencies show a clear majority. The statistics are exact
  posting-list intersections against the single-valued product field, cached per Lucene
  generation; weak/ambiguous/conflicting evidence stays unscoped. Enabled by default
  (holdout 0.758/0.603 versus 0.700/0.524).
- **BM25** is the always available baseline, with identifier boost and product-specific
  phrase anchors.
- **HNSW/Body-KNN** is additive; without a model `hybrid` falls back to `keyword`.
- **RRF** fuses ranked lists without making scores comparable.
- **Table branch:** for lookup-shaped queries (`TableIntent`) an
  additional BM25 search with `chunk_kind=table` runs as a third RRF list. The
  heading vector rerank is disabled for this query; the top 1 of the
  table branch is cap-exempt. `table_rank` marks the hit in the
  MCP response. Details: [SEARCH.md](SEARCH.md).
- **Heading vector rerank** compares the query with the stored heading vector,
  normalized per document and only affects IBM products.
- **MMR** reduces near-duplicates; the doc cap limits chunks per document.
- **Answerability** is decided after retrieval by `AnswerabilityGate`: it evaluates the
  v1/v2/mixed/strict/calibrated rules over the reachable head, so `top_k` and `offset`
  cannot change the verdict. `SearchService` owns paging, caching, coalescing, query log
  and stage timings.
- **Post-fusion boosts** (document authority, table kind, source penalties) live in
  `LuceneBoostPolicy`; they multiply fused scores and keep `rawScore`/`scoreBoost`
  meaningful.

Details, formulas and measurements: [SEARCH.md](SEARCH.md), [PLAN.md §7](../PLAN.md#7-suche-und-index).

## 7. MCP and UI

- **MCP security:** an empty token on a non-loopback bind is a startup error
  (`McpExposureGuard`), not a warning. The token is hashed and compared in constant time.
- **MCP** (Streamable HTTP or stdio) provides six public read tools: `kb_search`,
  `kb_get_document`, `kb_list_documents`, `kb_list_sources`, `kb_stats`, `kb_health`.
  `kb_ingest` and
  `kb_ingest_status` are optional and only registered with `kb.admin.enabled=true` in
  `serve` mode.
- Every hit contains `doc_id`, chunk ID, line range, `heading_path`, `citation` and
  for PDFs `pages` (`from`/`to` or `null`); the UI shows the range as `S. 1764-1764`.
  `pages` is computed per chunk from the block pages, not from the section span.
- `kb_search` paginates via `offset`/`next_offset` and optionally filters by
  product version; `kb_get_document` resolves a citation via `chunk_id` or `lines` exactly
  and explicitly reports truncation (`truncated`, `next_section_ordinal`).
- `kb_health` additionally compares the embedding cache size with the active chunks and
  reports drift as reason; `kb_ingest_status` answers the progress of a run without
  guessing via `kb_stats`.
- **UI** is a React application with a shared, responsive shell: dashboard as
  landing page (`GET /`, `/dashboard`), status (`/status`), search (`/search`),
  document reader (`/document/{docId}`), page-wise PDF viewer
  (`/document/{docId}/pdf/view?page=N`) and original PDF (`/document/{docId}/pdf`).
  The viewer embeds exactly one page (`/document/{docId}/pdf/page/N`) in a
  same-origin iframe, so that even very large PDFs stay scrollable; the full
  PDF stays linked for printing and zoom.
  The reader jumps via `?chunk=<id>#chunk-<id>` exactly to the cited chunk; the
  original PDF keeps layout, graphics and vectors byte-exact.
  For text-based originals (AsciiDoc, Markdown, `text/plain`) the source viewer
  `/document/{docId}/source?line=N` shows the raw file with line numbers and `#L<n>` anchors;
  `?highlight=Lx-Ly` highlights a range, `/document/{docId}/source/raw` delivers the
  file as `text/plain`. Search hits link "Open ASCII source at line N", the reader
  per chunk "Source Lx-Ly" (in each case only with set source lines).
  Images captured during ingest come exclusively via
  `/document/{docId}/asset?path=<logicalPath>`; the path is only a lookup key in
  `document_asset` and is never resolved directly in the file system.
  Search and reader render `chunk.presentation` when it is set. AsciiDoc delivers
  the source presentation, PDF chunks a structure derived from `kind`, text and optional
  inline spans (code, tables, lists, paragraphs, bold/italic/
  monospaced, metadata header). Mixed prose/code chunks keep their
  monospace spans; COBOL examples with two spaces are detected as code,
  and small COBOL syntax diagrams are rendered as their own syntax block with
  preserved lines and token spacing. Raster graphics from PDFs are
  extracted as `document_asset` and shown lazily under the chunk. In addition
  `ingest.diagram.VectorDiagramDetector` detects vector diagrams during ingest from
  `PDFGraphicsStreamEngine` paths and text lines (min. 3 paths, min. 2 text lines,
  bbox min. 80×40 pt, max. 90 % of the page, without page frame and table grid).
  `PdfDiagramExtractor` renders them with `PDFRenderer` at 300 DPI, crops to the
  bbox and writes PNGs under `pdf/diagram/page-<n>/<ordinal>.png` into the
  blob store/`document_asset`; original layout, vectors and non-renderable
  diagrams stay in the page-wise PDF viewer.
  Lines without presentation (older data/index) are rendered by the same shared
  `ChunkBodyRenderer` as fallback; the snippet path stays for non-renderable
  hits. `GET /assets/app.css`
  and `GET /assets/app.js` deliver the local assets; there are no external fonts,
  no CDN and no build.
  Light/dark theme, sticky header, mobile navigation, cards, badges, tables and
  copy buttons are progressive enhancement; the pages work without JavaScript.
- **Admin UI** (`/admin`) is optional and only active with `kb.admin.enabled=true`. It
  uses Spring Security (form login, CSRF), an `AdminJobService` with a single-job lock
  and the existing services for ingest, rebuild, backup, eval, preflight,
  `retry-failed` and source management. The history lives in `admin_job`; Spring
  Batch remains the detail source for ingestion. One admin job runs at a time
  in the same JVM; the Docker container is still started/stopped by Docker.
  React renders text as text; ingest-time presentation HTML is the only trusted HTML
  inserted into the DOM. Public routes are read-only; admin mutations use the
  session/CSRF-protected `/api/admin/**` JSON API. Search and document reader use the same
  services as CLI and MCP.

## 8. Operating topology

| Mode | Start | Requirement |
|---|---|---|
| `serve` | `java -jar kb.jar` | no other process on DB and Lucene in the same home |
| `batch`, `rebuild-index`, `backup`, `eval` | own process | daemon stopped |
| `stdio` | own process | `--kb.mcp.transport=stdio` |
| `status`, `doctor` | own process | daemon stopped |
| `preflight`, `preview` | own process | daemon stopped, read-only |
| `init`, `connect`, `probe` | before Spring | no DB/lock; `probe` works with a running `serve` too |

Embedded Derby tolerates only one process (`db.lck`, `XSDB6`). The single-JVM rule is not a
bug but the consequence of the Derby decision. With H2 and `AUTO_SERVER=TRUE` several
**DB** processes are possible; **Lucene still has exactly one `IndexWriter`**, and the
instance lock protects the home. For running operation it therefore stays at one
`serve` process per `KB_HOME`. Details:
[PLAN.md ADR-2](../PLAN.md#adr-2-ein-jvm-prozess-embedded-derby-verträgt-nur-einen),
[H2-SPIKE.md](decisions/2026-10-25-h2-vs-sqlite.md).

**Docker:** one container (`kb`) with a `/data` volume for DB, Lucene, models, logs and
backups. The host port stays loopback; `KB_ADMIN_ENABLED=true` allows runtime ingestion
via `kb_ingest` in the same JVM. No separate `batch` container and no `--scale` on
the same volume. Details: [DOCKER.md](DOCKER.md).

## 9. Architecture decisions (summary)

| ADR | Decision | Consequence |
|---|---|---|
| 1 | Derby = default system of record, H2 optional, Lucene = derived index | Lucene can be rebuilt from the DB at any time; no Derby→H2 data import |
| 2 | One JVM process per home | serve and batch not in parallel; H2 `AUTO_SERVER` solves only DB access, not the Lucene writer |
| 3 | Official MCP Java SDK instead of Spring AI | independent of Spring AI/Boot 4 coupling |
| 4 | Hybrid search with RRF | BM25 baseline + additive vector search |
| 5 | Multilingual embeddings, e5-base 768 dim | cross-lingual questions; rollback to e5-small possible |
| 6 | Lucene is a library, not a service | no port, no daemon, no extra administration |
| 7 | BM25 is baseline, vectors additive | operation possible without a model too |

Full ADRs: [PLAN.md §2](../PLAN.md#2-zentrale-architekturentscheidungen).

## 10. Non-goals

- No multi-tenancy, no user management, no cloud dependency.
- No generative answer synthesis in the server: the server delivers evidence, the LLM formulates.
- No external vector DB, no operation as a distributed system.
- No `jpackage` package and no container control from the admin UI; Docker/Compose
  starts and stops the process.
