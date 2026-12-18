# AGENTS.md

## What this is

`kb` is a local RAG service: Spring Batch 6 ingestion into Derby/H2, Apache Lucene as a
derived index, a read-only web UI and an MCP server. Single Java 21 / Spring Boot 4.2
application, packaged as **`target/kb.jar`**. No Gradle, no Maven wrapper. The existing
server-rendered assets `src/main/resources/static/assets/app.{css,js}` are hand-written;
a React/TypeScript/Vite application lives in `frontend/`, owns every UI route and is
packaged into `target/kb.jar` with `-Pfrontend`.

Start with `docs/README.md` (documentation hub), then `docs/ARCHITECTURE.md`,
`docs/SEARCH.md`, and `docs/DEVELOPMENT.md`.
When prose and code/scripts disagree, trust the code/scripts.

## Build and test

```bash
mvn -B -ntp test                    # full suite; currently 2190 tests
mvn -B -ntp -Dtest=LuceneSearchIndexTest test
mvn -B -ntp -Dtest=LuceneSearchIndexTest#searchesIdentifiersAndFiltersByProduct test
mvn -B -ntp package                 # tests + target/kb.jar
mvn -B -ntp -DskipTests package     # jar only
mvn -B -ntp -DskipTests package && bash install/tests/run.sh  # installer tests
KB_PACKAGE_ZIP=1 scripts/package-release.sh 0.2.0  # tarball + zip + checksums
pwsh -NoProfile -File install/tests/run.ps1 -ReleaseDir target/release  # Windows tests
bash scripts/kb-verify-restore.sh <bundle>  # restore drill (temp home)
scripts/mcp-contract.sh              # live MCP handshake: 6 tools + annotation hints
```

- `python3 ~/.config/opencode/skills/quality-gates/scripts/quality-check.py fast|standard|full` (or `/quality
  fast|standard|full`) is the global quality entry point; it detects this repository. `fast` compiles and typechecks;
  `standard` runs the Maven verify/PMD gate, docs checks, test-count gate, and frontend check; `full` adds eval
  fixtures, ShellCheck/Actionlint when installed, and E2E when `RUN_E2E=1`.
- Run from the repo root. Eval/config paths are filesystem-relative.
- Real-PDF and ONNX tests are skipped when `data/ibm` or model files are absent; no test
  needs network.
- All modes append to `$KB_HOME/logs/kb.log`; tests write there too. Error lines can be
  test fixtures, not the running process. Native JVM crashes go to `hs_err_pid*.log`.
- `PdfFooterAuditTest` is opt-in: `mvn -Dtest=PdfFooterAuditTest -Dkb.audit.pdf=true test`.
- `CorpusCatalogChunkingAuditTest` is opt-in against the live index:
  `mvn -Dtest=CorpusCatalogChunkingAuditTest -Dkb.audit.corpus=true test`; it is red until
  a `--kb.full-rescan=true` has rebuilt the chunking.
- `SqlCodeReachabilityAuditTest` is opt-in:
  `mvn -Dtest=SqlCodeReachabilityAuditTest -Dkb.audit.reachability=true test`.
- `TableIntentLabelTest` is opt-in (cheap prefilter labels, no index):
  `mvn -Dtest=TableIntentLabelTest -Dkb.audit.intent=true test`; labels are in
  `src/test/resources/table-eval/intent-labels.tsv`.
- `target/` and `data/` are gitignored. Never commit `data/`, model files, logs, or
  `hs_err_pid*.log`.
- `scripts/check-docs.sh` validates documentation links, front matter and lifecycle
  rules. Run it after touching `docs/`, `README.md`, or `PLAN.md`; CI runs it too.
- `scripts/check-anchors.sh` resolves every relative `file.md#heading` link against the
  headings and explicit `<a id=...>` anchors of the target file.
- `scripts/check-eval-fixtures.sh` compares the `*.yaml` question sets between
  `src/main/resources/eval` and `src/test/resources/eval`.
- `scripts/check-test-count.sh` compares the Surefire total with the number in
  `README.md` and this file; both are authoritative and must be updated together.
- The version has one source: `pom.xml` reaches the runtime as the Jar manifest and
  `META-INF/maven/.../pom.properties`, read by `BuildInfo.version()`. Do not hardcode a
  version string in MCP, eval or snapshot code.
- `scripts/download-test-models.sh` fetches the e5-small model and tokenizer the ONNX
  tests need (`data/models`); the nightly workflow caches them.
- `scripts/mcp-contract.sh` starts an isolated demo server and performs the real
  `initialize`/`tools/list` handshake. `scripts/mcp-probe.py` is the dependency-free
  probe; `docs/MCP-TOOLS.md` is the directory/M8ven contract. The default surface is six
  tools; `KB_ADMIN_INGEST_ENABLED` adds the ingest pair, `KB_ADMIN_EVAL_ENABLED` adds the
  read-only `kb_eval_sets`/`kb_eval_questions`, and `KB_ADMIN_EVAL_WRITE_ENABLED` plus a
  non-empty `KB_MCP_TOKEN` adds `kb_eval_question_add` (eleven with ingest).
- `install/tests/run.sh` builds local releases, serves them through `file://`, and covers
  fresh/idempotent install, checksum refusal, old Java, unsupported OS, backup, update and
  uninstall. It needs `target/kb.jar` but no network and no root.
- `install/tests/run.ps1` is the Windows counterpart and needs `target/release` with
  `kb-<version>.zip` for 0.2.0 and 0.2.1 (`KB_PACKAGE_ZIP=1 scripts/package-release.sh`);
  it derives broken archives and checksums at runtime.
- `scripts/package-release.sh` builds `target/release/kb-<version>.tar.gz` deterministically
  (sorted entries, fixed mtime) and, when `zip` exists or `KB_PACKAGE_ZIP=1`, a
  `kb-<version>.zip` with the same tree; `scripts/render-homebrew-formula.sh` pins the
  tarball SHA-256.
- `mvn verify` runs PMD 7 with `config/pmd/ruleset.xml`; priority 1-2 findings fail the
  build. Suppress a single finding inline with `// NOPMD - <why>` or
  `@SuppressWarnings("PMD.RuleName")`, never by weakening a category without a comment in
  the ruleset.

## Framework versions (Boot 4)

- Spring Batch 6 moved types: `Job`, `JobInstance`, `JobExecution` live in
  `org.springframework.batch.core.job`, parameters in `...core.job.parameters`, listeners
  in `...core.listener`, `Step`/`StepExecution` in `...core.step`, `JobExplorer` in
  `...core.repository.explore`, and `ItemReader`/`ItemWriter`/`ItemProcessor`/`Chunk`/
  `RepeatStatus` in `org.springframework.batch.infrastructure.*`. `JobExecution` takes
  `(long id, JobInstance, JobParameters)` and `getId()` returns a primitive `long`.
- Boot 4 uses Jackson 3: `tools.jackson.databind.*` and
  `tools.jackson.dataformat.yaml.*`, mappers are built with `JsonMapper.builder()` /
  `YAMLMapper.builder()`, and `JacksonException` is unchecked. The
  `com.fasterxml.jackson.annotation.*` annotations stay.
- Boot 4 split the test auto-configuration: the MockMvc annotations live in
  `org.springframework.boot.webmvc.test.autoconfigure` and need the
  `spring-boot-starter-webmvc-test` test dependency.
- `spring.batch.jdbc.initialize-schema` no longer exists (Boot 4 `BatchProperties`). The
  Batch metadata schema is created by `DatabaseBootstrap` from the classpath DDL.
- Spring Security 7 redirects relatively, and the admin login rotates the session id
  explicitly in `AdminLoginSuccessHandler`.

## CI and repository settings

- `.github/workflows/ci.yml`: `docs` (structure, anchors, eval fixtures), `build`
  (`mvn -B -ntp verify`, test-count gate, Jar + SHA-256, installer archives + zip),
  `frontend` (Node 24, typecheck, lint, Vitest, Vite build, packaged-jar Playwright E2E),
  `installer` (Ubuntu), `installer-macos`, `installer-windows` (PowerShell 5.1 and 7),
  `installer-system`, `installer-homebrew`, `scripts` (ShellCheck, Actionlint, PowerShell
  syntax/ASCII), and `image` (Compose check, image build, container smoke).
  `docs` and `build` are the required checks on `main`.
- `.github/workflows/release.yml` runs on `v*` tags and refuses a tag that does not equal
  the non-SNAPSHOT `pom.xml` version; it publishes the Jar, the installer tarball **and
  zip**, their checksums and the Homebrew formula, after smoke-installing the artifact
  locally and again from the published release (tarball on Linux, zip on Windows).
- `.github/workflows/nightly.yml` runs the ONNX tests with cached models; the PDF and
  model-dependent suites stay out of pull requests.
- `.gitea/workflows/deploy.yml` belongs to the internal Gitea instance on the `deploy`
  branch. Never merge `deploy` into `main` and never push `.gitea/` to GitHub.

## Runtime model and commands

- `serve` is the default mode and the only web mode. UI + MCP share
  `127.0.0.1:8080` (`kb.mcp.host`/`kb.mcp.port`, also `server.address/port`).
- **One process per `KB_HOME`.** `serve`, `batch`, `rebuild-index`, `eval`, `rerank-eval`,
  `preflight`, `preview`, `status`, `doctor`, `backup`, `export`, `retry-failed`,
  `restore` all take `$KB_HOME/.kb.lock`. Stop `serve` before any of them. Only `init`,
  `connect`, `probe`, `version`, `verify-backup` and `pi-report` are lock-free.
- Derby is the default system of record. H2 is optional via `KB_DB_URL`; no Derby→H2
  migration. `AUTO_SERVER=TRUE` fixes DB access only — Lucene still has one writer.
- Lucene is derived and rebuildable with `--kb.mode=rebuild-index`; it is not a source
  of truth.
- `doctor`, `rebuild-index` and a completed `batch` prune orphaned embedding-cache rows;
  `kb_health` reports `orphaned_embeddings` (expected 0 afterwards). Retention is
  implemented as `--kb.mode=retention`: dry-run by default (`kb.retention.apply=false`),
  grace period, reference/backup/active-job/fraction guards and an audit JSONL; it never
  deletes a referenced blob or a backup. A productive apply stays an explicit operator
  decision.
- The ingest scheduler is opt-in via `kb.ingest.schedule.cron` (empty = off). It never sets
  `full-rescan=true` and skips while another admin/ingest job is active.
- Schema version is 12; `DatabaseBootstrap` keeps an ordered list of idempotent
  `MigrationStep`s and records every applied version exactly once in `schema_version`.
  Add a step at the end and bump `CURRENT_SCHEMA_VERSION`; never edit an existing step.
  `metric_snapshot` stores persisted dashboard/status values. Do not add per-source tables
  for JUnit/HomeAssistant; use `source`/`scope`/`metric` rows.
- `backup` writes a full bundle (`database/` + `raw/` + `manifest.json` with checksums).
  `restore` copies the current DB/raw to `backup/pre-restore-<UTC>` before swapping and
  deletes Lucene; `rebuild-index` follows. `verify-backup` is lock-free.
- `KbApplication` handles `init`, `connect`, `probe`, `version`, `restore`,
  `verify-backup`, and `apply-import` before Spring.
  Pass `--kb.home=...` explicitly when using an extra YAML file: pre-Spring lock/log
  setup reads flags/`KB_HOME`, not YAML.
- `stdio` requires both `--kb.mode=stdio --kb.mcp.transport=stdio`.
- `status`/`doctor` exit 0 = READY, 1 = DEGRADED, 2 = DOWN.

Useful dev-data commands:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.source=ibm-zos --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

`scripts/reload-and-eval.sh` is the guarded full-rescan + doctor + 4-eval path; it
refuses to run while a `serve` PID is alive and uses the safe 2/8 embedding settings.

**ONNX rescan safety:** use `--kb.embedding.threads=2 --kb.embedding.batch-size=8`.
`threads=4`/`batch-size=16` caused a native `SIGSEGV` in `libonnxruntime.so` (see
`hs_err_pid*.log`). After a crash, run `--kb.mode=rebuild-index` and then `doctor`.
The code now clamps `threads` to ≤ 2 and `batch-size` to ≤ 8 in
`OnnxEmbeddingModel`/`OnnxCrossEncoderModel` and logs a WARN instead of silently
accepting higher values. A fixed-text startup self-test leaves `serve` running on
keyword fallback and reports `embedding: fallback` (`DEGRADED`) instead of aborting.
The Docker entrypoint writes `hs_err_pid*.log` and heap dumps to `$KB_HOME/logs`.
Never wrap `batch`, `rebuild-index`, `eval`, or `rerank-eval` in a hard timeout that
kills the JVM: a SIGTERM during `OrtSession.run` can still produce a native SIGSEGV.
Run long embedding/index jobs in the background without a timeout, and do not stop
`serve` or restart its container while an ingest/index step is active. `close()` now
waits for in-flight inference, but SIGKILL cannot be handled. After a killed run,
rerun `--kb.mode=rebuild-index` (embeddings resume from the cache), then
`--kb.mode=doctor`. Keep `--kb.embedding.threads=2 --kb.embedding.batch-size=8`.

## Sources and ingestion

- `kb.sources[]` in YAML is **bootstrap-only**. Once a source row exists in Derby,
  the database is authoritative; YAML edits/removals for existing sources are ignored.
  Change config via the admin source editor (name/kind immutable) or a new source name.
- Incremental ingestion still discovers/fetches every active document; it only skips
  unchanged raw bytes by SHA-256 (and honors connector 304s). `--kb.full-rescan=true`
  bypasses the hash skip, not 304s.
- **Parser, chunker, or page-metadata changes require `--kb.full-rescan=true`.**
  `rebuild-index` reuses stored chunks; it does not re-parse or re-chunk.
- Source discovery deletes upstream-missing documents when the connector reports
  complete discovery or supplies an ID sweep (`Discovery.allExternalIds`). Only when
  neither is available (incomplete discovery without an ID set) are deletions skipped.
- A new file type is one entry in `ingest/DocumentTypes` plus a `DocumentParser` bean;
  `DOC_DIR` is the generic directory source for mixed folders. Do not add per-type
  switches to connectors.
- `SITE_CRAWL` is the sitemap-less fallback: same-origin BFS with `maxDepth`/`maxPages`,
  include/exclude globs and `robots.txt`. Discovery fetches each page once for links and
  the ingest step fetches it again; keep the scope small. Link resolution ignores
  `<base href>` on purpose.
- Directory sidecar metadata can override title/product/version/lang, but the source
  row's `licenseTag` wins.
- Skips become `FAILED` + `skipped_item`; `--kb.mode=retry-failed` resets/resolves them.
- Raw originals are content-addressed under `$KB_HOME/raw/<2>/<sha256>`; the DB stores
  `raw_path` relative to that directory. Backups/exports are DB-oriented; after a restore
  that omits `raw/`, the PDF endpoints return 404 until blobs are copied or docs are
  re-ingested.

## PDF specifics

- `kb.ingest.pdf-layout=true` is default. `PdfLayoutExtractor` detects two-column pages
  and reads left column top-to-bottom, then right column. Full-width lines are bands.
- Section page ranges can span hundreds of pages. **Chunk `pageFrom/pageTo` come from
  the contributing blocks**, not the section range; citations and PDF links must use the
  chunk pages.
- Never send a huge PDF to the browser-native viewer for scrolling. Doc 113 has 1414
  pages and hangs/crashes full-document PDF viewers.
  - Full original/vector PDF: `/document/{id}/pdf`
  - One physical page: `/document/{id}/pdf/page/{n}`
  - Page-wise HTML viewer (default UI links): `/document/{id}/pdf/view?page=N`
- The page viewer embeds one extracted page in a same-origin iframe. Security uses
  `X-Frame-Options: SAMEORIGIN`; do not restore `DENY`.
- `PdfPageService` caches 32 rendered pages and page counts; first access to a page still
  parses the full PDF with PDFBox.
- COBOL syntax diagrams are small-font (8 pt) multi-row blocks; they are
  classified as `PdfBlockKind.SYNTAX` and rendered as `syntax-block` preformatted
  text, never joined into prose.
- Malformed LZW images in IBM PDFs make PDFBox log a `WARN`/EOF stack, but PDFBox
  still returns a partially decoded image and the extractor keeps it. The expected
  warning is suppressed in `logback-spring.xml`; only hard decode failures are skipped.
- JPX/JPEG2000 images need `jai-imageio-jpeg2000` on the classpath. Without it PDFBox
  logs `Cannot read JPEG2000 image` and omits the raster from page renders and image
  assets; vector paths and text are unaffected.
- PDF chunks get a pre-rendered `chunk.presentation` at ingest via
  `PdfChunkPresentationRenderer` and the shared `ChunkBodyRenderer`: code keeps
  indentation, tables keep columns, lists become real lists, and prose keeps paragraphs.
  Extracted PDF raster images live in `document_asset` and are shown lazily under the
  chunk; the PDF page viewer remains the place for original layout and vectors. Old rows
  without `presentation` are rendered by the same shared `ChunkBodyRenderer` (not
  byte-identical to the pre-refactor reader); changes require `--kb.full-rescan=true`,
  not `rebuild-index`.
- Vector diagrams are detected in the same ingest pass by
  `ingest.diagram.VectorDiagramDetector` (paths via `PDFGraphicsStreamEngine` + text
  lines, min. 3 paths/2 lines, >=80x40 pt, <=90 % of the page, no page rules or table
  grids, max 4 per page). `PdfDiagramExtractor` renders each at 300 DPI, crops to the
  bbox and stores a PNG under `document_asset` as
  `pdf/diagram/page-<n>/<ordinal>.png` (4 MB/image, 50 MB/document, SHA-256 dedupe;
  failures are non-fatal). The reader shows it inline as
  `<figure class="diagram-figure">` under the chunk whose page range contains the page.
  Chunk text, chunk hash, embeddings, Lucene and `chunk.presentation` are untouched;
  existing PDFs need `--kb.full-rescan=true`, not `rebuild-index`.

## Text/AsciiDoc specifics

- `AsciiDocParser` records 1-based source line ranges per block; `StructureAwareChunker`
  propagates them to `ChunkDraft.sourceLineStart`/`sourceLineEnd` (min/max of the
  contributing blocks). `chunk.line_start`/`line_end` stay the normalized citation lines.
- `AsciiDocPresentationRenderer` pre-renders `chunk.presentation` at ingest; search and
  reader only consume the stored HTML. Do not parse AsciiDoc or scan raw files in the
  search/reader hot path, and never emit unescaped source HTML.
- Mixed chunks (plain prose + styled code) must give the plain segments an
  `InlineSpan.plain(text)` entry in `StructureAwareChunker.spans()`; otherwise the
  span/text verification fails and the whole chunk silently loses its formatting.
- `SourceAssetService` captures local `image::...[]` references from git/directory sources
  into the blob store and records them in `document_asset`. Only raster images
  (`png`, `jpg/jpeg`, `gif`, `webp`) up to 10 MB are served; SVG and remote URLs are out.
  `/document/{id}/asset?path=...` is a lookup in `document_asset`, never a filesystem path.
- Source viewer: `/document/{id}/source?line=N` (line-numbered, `#L<n>`, `?highlight=Lx-Ly`),
  `/document/{id}/source/raw` (`text/plain`). Limits: 16 MB and 20,000 lines for the HTML
  viewer.
- **Parser source-line, chunker propagation, presentation, or asset changes require
  `--kb.full-rescan=true`.** `rebuild-index` reuses stored chunks and does not re-parse.
  Old rows keep `source_line_*`/`presentation` as `NULL` and `document_asset` empty; the
  UI falls back to the previous snippet/prose rendering.

## Search and evaluation

- Modes: `keyword` (BM25), `vector` (KNN), `hybrid` (BM25 + KNN → RRF → heading rerank →
  MMR). `deep` resolves to hybrid and forces the passage-rerank cascade per request; it
  falls back to hybrid when the rerank model is missing. Missing/invalid query vectors
  silently degrade to keyword.
- `QueryExpander` runs before retrieval: German→English glossary (`term_alias`) plus
  product-scoped canonical rules. The alias cache reloads after
  `kb.search.glossary-refresh-seconds` (default 300, `0` = never); the seed file itself is
  only re-applied at startup, so editing `src/main/resources/db/seed-term-alias.sql`
  still needs a restart.
- Product filters matter: `db2`, `cics`, `cobol`, `zos`, `spring-boot`, `spring-batch`.
  IBM products use OR BM25; IBM reranks are product-scoped. Spring Batch has its own
  heading/title anchors and BM25 weight.
- Cross-encoder rerank is **on by default for `spring-batch` only**
  (`kb.rerank.products`), hybrid-only, top-N-only. Measured: Spring Batch MRR
  0.854 → 0.941 at p95 284 ms; IBM 0.858 → 0.843 at p95 370 ms, so IBM stays out.
- Fusion is weighted per scope: product-filtered `rrf-bm25-weight=1.0` (IBM/Spring Batch
  5.0), unfiltered `3.0` with `rrf-vector-weight-unscoped=0.4`. The lexical anchor only
  applies unfiltered and only when the vector branch does not corroborate the BM25 top-1.
- `total_matches` counts hits reachable after the per-document cap and is
  window-independent; `candidate_matches` is the raw pre-cap count.
- `product=db2` is an alias for `db2-luw` and `db2-zos`; a page that mixes both sets
  `platform_ambiguous`. Hits carry `chunk_kind`/`section_ordinal`/`score_raw`/
  `score_boost`; `kb_search` marks `snippets_are_excerpts` — parser/duplicate judgments
  require `kb_get_document`. Chunk reads include neighbours by default unless disabled.
- `kb_search` returns `answerable`/`confidence`/`answerability_reason`; off-corpus
  questions must come back `answerable=false`. Do not replace it with a score threshold:
  BM25, RRF and Lucene's `(1+cos)/2` are not comparable. The verdict is page-bound:
  an empty page past the last hit is `offset_exhausted`, never `answerable=true`.
- Gate quality is measured, not assumed: `eval/answerability-negatives.yaml` (303
  probes) plus `--kb.eval.negatives=<file>` reports FPR and TPR in the same eval
  run. `kb.search.answerability-rule=strict` is the default; v1/v2/mixed/calibrated
  remain selectable, and `--kb.search.answerability-v2=true` is an opt-in precision
  mode.
- Queries should be English: the corpus is English and free-form German ranks
  measurably worse (MRR 0.68 vs 0.86). The glossary expands common German terms,
  and `kb_search` tells callers to translate before searching.
- Query text is escaped before it reaches Lucene; malformed operator runs return
  `invalid_query` instead of a provider error. Per hit, `keyword_rank`/`vector_rank`
  explain the fusion order; `min-lexical-overlap` (default 0; 1 drops vector-only hits
  with zero query tokens).
- `kb_get_document` continues a truncated focus read with `next_chunk_id`; unknown
  `section_ordinal` values are structured `unknown_section` errors.
- Eval reports carry a corpus fingerprint; `scripts/eval-gate.sh` refuses to compare
  different corpora (exit 2) unless `--allow-corpus-drift` is passed.
- Eval sets exist identically in `src/main/resources/eval/` and
  `src/test/resources/eval/`. Update both when changing gold questions. The twelve
  `questions-*-coverage.yaml` sets are additive coverage-only sets (20 questions, 10 tune /
  10 validate) so every product is optimizer-eligible; `EvalSetCoverageTest` enforces
  that, and `EvalQuestionResolvabilityAuditTest` (`-Dkb.audit.eval=true`, live `./data`)
  checks target resolution. Existing benchmark sets and their published metrics are
  unchanged.
- CLI eval takes a filesystem path and defaults to
  `src/test/resources/eval/questions.yaml`; default mode is `keyword`, so pass
  `--kb.eval.mode=hybrid` for the documented metrics.
- Baseline and current corpus live in `docs/SEARCH.md`. The 2026-10-29 round-4 table
  was measured on 35 371 chunks; the 2026-11-01 dev index has 35 837 chunks; the
  2026-10-28 snapshot had 34 791. Do not compare numbers across those corpora.
  Round-4: IBM 162 `0.988/0.858`,
  strict `0.969/0.845`; chunking 29 `1.000/0.899`; Spring 33 `1.000/0.902`
  (30 unscoped `0.967/0.662`); Spring Batch 22 `1.000/0.941` with rerank
  (0.854 without; unscoped `0.909/0.675`); mixed unscoped `0.850/0.662`.

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10
```

## Web, citations, security

- Read-only pages are public. Admin is optional (`KB_ADMIN_ENABLED=true`) and requires
  `KB_ADMIN_PASSWORD` or `KB_ADMIN_PASSWORD_HASH`; `/admin/**` and `/api/admin/**` need
  ADMIN. MCP has its own bearer token (`KB_MCP_TOKEN`). An empty token is only accepted
  on loopback; `McpExposureGuard` refuses to start otherwise unless
  `kb.mcp.allow-unauthenticated=true` is set explicitly. `McpTokenFilter` hashes both
  sides and compares with `MessageDigest.isEqual`; never log the token.
- `ConfigDiagnostics` (`doctor`) reports unsafe exposure, short tokens, plaintext admin
  passwords, a non-writable/world-writable home and H2 selected over existing Derby.
- `?chunk=<id>` focuses/highlights the exact chunk; `?lines=Lx-Ly` is the legacy fallback.
  Invalid chunks fall back rather than 404. Sectionless chunks render standalone.
- Search/reader PDF links point at the page viewer, not the full PDF. Keep the full-PDF
  link for printing/zoom only.
- CSRF stays enabled even when admin is disabled (except `/mcp`). No inline scripts or
  CDN; use `app.js` progressive enhancement.

## Documentation

Single hub: `docs/README.md`. Everything else is either reachable from it or from the
README of its folder. No second doc index in `README.md` or `PLAN.md`.

Layout:

| Path | Holds | Lifecycle |
|---|---|---|
| `docs/*.md` (flat) | Living reference for behavior that is true today | maintained, never archived |
| `docs/decisions/` | Architecture/product decisions | immutable once accepted |
| `docs/plans/` | Open work with an exit criterion | removed when closed |
| `docs/archive/{plans,reviews,reports}/` | Closed, dated artifacts | immutable, never edited |
| `PLAN.md` (root) | Target picture and history (appendices A–J) | not authoritative |

Rules:

1. **Dated artifacts never go into `docs/` root.** Plans, reviews, audits and reports
   belong in `plans/` or `archive/`. The `PLAN-`/`REVIEW-`/`AUDIT-`/`DECISION-` prefixes
   are banned
   in the docs root; `scripts/check-docs.sh` fails on them.
2. **Naming.** Decisions: `ADR-NNNN-slug.md`. Plans/reviews/reports:
   `YYYY-MM-DD-slug.md` so `ls` sorts chronologically. Reference docs keep a stable
   topic name. `plans/OPTIMIZATION-LOOP.md` is the only allowed permanent plan.
3. **Front matter is mandatory** for every `docs/**/*.md`:
   `status` (`active`, `accepted`, `proposed`, `superseded`, `archived`), `updated`
   (`YYYY-MM-DD`), `supersedes: []`, optional `superseded_by`.
4. **Archive only after transfer.** Open items move to the backlog in
   `docs/plans/README.md` first; valid facts move into the reference docs. Archived files
   are not corrected afterwards — a correction is a new file that `supersedes` the old one.
5. **One source of truth.** Behavior and config: code plus `src/main/resources/application.yml`,
   described in `docs/USAGE.md`/`docs/ARCHITECTURE.md`. Metrics and baseline:
   `docs/SEARCH.md`. Do not duplicate either table in a plan or in `README.md`.
6. **Every new doc is linked** from `docs/README.md` or from the README of its folder,
   otherwise the checker fails. Add the row in the same commit as the file.
7. **Verify with `scripts/check-docs.sh`** before committing (`exit 0` and the
   `docs check OK` line). CI runs the same script.

## Knowledge base

Use the local `kb.intern` corpus for documented product behavior before answering from memory. Load the
`kb-intern` skill for the workflow.

- Relevant products: `spring-boot` (4.0), `spring-batch` (6.0), `maven`, `junit`, `postgresql`, `docker`,
  `kubernetes`, and `typescript`.
- Query in English, pass the product filter, check `answerable`, and resolve every citation with
  `kb_get_document` before citing `[doc_id:Lx-Ly]`.
- The KB documents the product; this repository's POM, source, CI, and test output win for project state. Check the
  hit version against the POM before applying version-specific advice.
- The full active catalog is `~/.config/opencode/docs/kb-intern-catalog.md`.

## Repository map

- `KbApplication` / `KbRuntime` / `config/ModeRunner`: pre-Spring modes, lock, dispatch.
- `ingest/batch`: discover → fetch → parse → chunk → index. `ingest/connector`,
  `ingest/parse`, `ingest/chunk`.
- `store` + `store/jdbc`: Derby/H2 repositories. `index`: Lucene + ranking/rerank.
- `search`: `SearchService`, `QueryExpander`, `DocumentService`.
- `web`: read-only UI, citations, PDF endpoints/viewer. `admin`: authenticated jobs/UI.
- `mcp`: tool catalog and auth. `progress`: CLI batch progress server (port 0 = off).
- `frontend`: optional React/TypeScript/Vite workspace served at `/ui`; Node is build-only.

## Known stale docs

Do not blindly trust prose metrics or old roadmap/status sections:

- `README.md` still reports older IBM metrics; use `docs/SEARCH.md`.
- The registry deployment described in `docs/DOCKER.md` is an optional extension, not a
  shipped feature: `.github/workflows/ci.yml` builds and smoke-tests the image but pushes
  nothing, so the `REG_USER`/`REG_PASS` variable names are a template only.
- `docs/ARCHITECTURE.md`/`PLAN.md` PENDING-replay descriptions are older than the current
  catch-up code.
- Everything under `docs/archive/` is historical by definition. Never cite an archived
  plan, review or report as current behavior or current metrics.

## Frontend (React under `/ui`)

- Read `docs/FRONTEND_DEVELOPMENT.md` before the first frontend change in a session.
- Load the matching skills: `rag-mcp-frontend` always, plus `frontend-design`,
  `react-typescript`, `frontend-architecture`, `accessibility`, `playwright-testing` or
  `frontend-performance` for the task at hand.
- The production contract is unchanged: one JVM, one Spring Boot process, one local
  `KB_HOME`, no Node server, no external database. Node is development/test/build only.
- React owns every user-facing route (`/`, `/dashboard`, `/search`, `/documents`,
  `/status`, `/document/**`, `/admin/**`). `FrontendRouteFilter` forwards those GETs to
  `index.html`; `kb.ui.enabled=true` is the default. Technical endpoints (`/api/**`,
  `/assets/**`, `/mcp`, `/oauth`, `/actuator`, PDF/source bytes) stay in Spring.
- Old renderers/controllers are reachable only with `kb.ui.enabled=false` for legacy
  controller tests. They are not a supported UI. See
  `docs/plans/2026-12-09-react-ui-migration.md` for the parity matrix and remaining cleanup.
- Never bypass Spring Security or CSRF for UI convenience. `/admin/**` and
  `/api/admin/**` stay server-protected. Never put credentials, session ids or CSRF tokens
  in `localStorage`.
- Do not change MCP schemas, retrieval, ranking, ingestion or evaluation for a pure UI task.
- Build the default jar without Node: `mvn -B -ntp -DskipTests package`. Build the jar with
  the React bundle: `mvn -B -ntp -Pfrontend -DskipTests package`.
- Frontend checks: `cd frontend && npm run typecheck && npm run lint && npm test && npm run
  build && npm run test:e2e`.
- After every frontend change, verify the actual page in a real browser with Playwright MCP:
  console errors, the changed interaction, and a screenshot at desktop and 375 px. Unit
  tests alone are not acceptance.
- E2E tests use `scripts/e2e-server.sh` with a temporary `KB_HOME` and port 18080; they never
  touch `./data`. A disposable admin password is a test fixture, not a real credential.
- `data/`, `frontend/node_modules/`, `frontend/dist/`, `frontend/test-results/` and
  `frontend/playwright-report/` are git-ignored.
