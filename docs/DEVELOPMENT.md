---
status: active
updated: 2026-12-20
supersedes: []
---

# Development

**See also:** [Documentation hub](README.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [PLAN.md](../PLAN.md)

## Build and tests

```bash
mvn package                 # compiles and builds target/kb.jar
mvn test                    # full test run (1 opt-in PDF audit is normally skipped)
scripts/pdf-footer-audit.sh # opt-in audit over real IBM PDFs (data/ibm)
mvn -Dtest=LuceneSearchIndexTest test
mvn -Dtest='Admin*Test,AdminIngestToolTest' test  # focused admin UI/job tests
mvn -B -ntp -DskipTests package && bash install/tests/run.sh  # installer/update/backup
KB_PACKAGE_ZIP=1 scripts/package-release.sh 0.2.0   # tarball + zip + checksums
pwsh -NoProfile -File install/tests/run.ps1 -ReleaseDir target/release  # Windows installer tests
```

Requirements: JDK 21, Maven 3.9+. The tests run with in-memory Derby plus H2
schema/bootstrap/store tests and need no running server. Model smoke tests
are skipped when the ONNX files are missing.

The scripts under `scripts/` and the Unix installer are Bash and stay Unix-only. The
Windows installer, CLI and their tests are PowerShell (`install/*.ps1`); they run on
Windows 10/11 with PowerShell 5.1+ or on PowerShell 7 anywhere. Building from source with
`mvn` works on Windows; run the PowerShell test suite after
`KB_PACKAGE_ZIP=1 scripts/package-release.sh` (Bash/Git Bash) so a `kb-<version>.zip`
exists in `target/release`.

```bash
# start a single mode locally
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-dev
java -jar target/kb.jar --kb.home=/tmp/kb-dev --spring.config.additional-location=file:/tmp/kb-dev/application.yml
```

### Framework versions

Spring Boot 4.2 brings three breaking changes that show up in almost every change:

- **Spring Batch 6** moved its types. `Job`, `JobInstance` and `JobExecution` live in
  `org.springframework.batch.core.job`, parameters in `...core.job.parameters`, listeners
  in `...core.listener`, `Step`/`StepExecution` in `...core.step`, `JobExplorer` in
  `...core.repository.explore`, and item/repeat support in
  `org.springframework.batch.infrastructure.*`. `JobExecution` is constructed as
  `(long, JobInstance, JobParameters)` and `getId()` is a primitive `long`.
- **Jackson 3** is the default: `tools.jackson.databind.*` and
  `tools.jackson.dataformat.yaml.*`. Mappers are configured through
  `JsonMapper.builder()` / `YAMLMapper.builder()`; `JacksonException` is unchecked, so a
  `catch (IOException)` around parsing no longer compiles. The
  `com.fasterxml.jackson.annotation.*` annotations are unchanged.
- **Test auto-configuration is split per technology.** The MockMvc annotations live in
  `org.springframework.boot.webmvc.test.autoconfigure` and require the
  `spring-boot-starter-webmvc-test` test dependency; `spring-boot-starter-test` no longer
  brings them.

`spring.batch.jdbc.initialize-schema` no longer exists; `DatabaseBootstrap` creates the
Batch metadata schema from the classpath DDL. Spring Security 7 redirects with relative
locations and does not rotate the session id for the admin chain, so
`AdminLoginSuccessHandler` calls `request.changeSessionId()` explicitly.

### Static analysis (PMD)

`mvn verify` runs PMD 7 with the ruleset in `config/pmd/ruleset.xml`. Priority 1-2
findings fail the build; priority 3-5 findings are reported only until the backlog is
empty. The ruleset covers `errorprone`, `bestpractices`, `multithreading` and selected
`performance`/`design` rules; codestyle is not a gate.

```bash
mvn -B -ntp -DskipTests pmd:check                      # same check as CI, fast
mvn -B -ntp -DskipTests pmd:pmd                        # HTML report in target/site
mvn -B -ntp -DskipTests -Dpmd.analysisCache=false pmd:check   # ignore the cache
```

To silence a finding, either fix it or suppress it inline with a reason:
`// NOPMD - <why>` for a line, `@SuppressWarnings("PMD.RuleName")` for a type (for
example the separate audit logger in `AdminIngestService`). Do not add a rule to the
ruleset excludes just because one class trips it — add the reason next to the rule in
`config/pmd/ruleset.xml` and keep the exclude as narrow as possible.

Known backlog (reported, not failing): `GuardLogStatement` was excluded because SLF4J
parameterised logging makes guards noise; it should return as a narrower rule that only
flags expensive arguments.

## Testing H2 locally

Derby stays the default. H2 runs through the same application but needs a fresh home:

```bash
java -jar target/kb.jar --kb.mode=init --kb.home=/tmp/kb-h2
KB_DB_URL='jdbc:h2:file:/tmp/kb-h2/h2/kb;AUTO_SERVER=TRUE' \
  java -jar target/kb.jar --kb.home=/tmp/kb-h2 \
  --spring.config.additional-location=file:/tmp/kb-h2/application.yml --kb.mode=batch
KB_DB_URL='jdbc:h2:file:/tmp/kb-h2/h2/kb;AUTO_SERVER=TRUE' \
  java -jar target/kb.jar --kb.home=/tmp/kb-h2 --kb.mode=status
```

`DatabaseBootstrap` detects the product and picks `schema-h2.sql` for Spring Batch; the
application schema `schema.sql` is shared. `KbRuntime` sets Derby properties only for
Derby URLs, `BackupService` uses H2 `BACKUP TO`. No Derby→H2 data migration, no
H2 credentials (empty user/password). The restore drill detects `dbProduct=h2` and sets
`KB_DB_URL` for the temporary home; it was exercised on 2026-12-06. Tests:
`DatabaseBootstrapTest`, `H2BootstrapTest` (including the JDBC job repository sequences),
store/batch smoke tests on H2. Details:
[H2-SPIKE.md](decisions/2026-10-25-h2-vs-sqlite.md).

## Docker and GitHub Actions

```bash
docker build -t kb:local .
KB_ADMIN_PASSWORD=test docker compose config   # check syntax/environment
docker compose up -d --build
docker compose ps
docker compose logs -f kb
docker compose down            # the kb-data volume stays
```

`docker compose up` additionally needs `KB_ADMIN_PASSWORD` (compose `:?`).

The build is two-stage (`maven:3.9-eclipse-temurin-21` → `eclipse-temurin:21-jre`),
runs as UID/GID `10001`, uses `/data` and port 8080 with a healthcheck. Compose sets Derby
as default, `KB_ADMIN_ENABLED=true` and binds the host port to loopback. H2 is optional. One
container per volume, because Lucene has exactly one writer. A local build needs Docker
socket access; on hosts without it, the `image` job of the CI workflow performs the same
build. `.github/workflows/ci.yml` runs `docs` (structure, anchors, eval
fixtures), `build` (`mvn -B -ntp verify`, documented test count, Jar plus SHA-256 as
artifact), `scripts` (ShellCheck and Actionlint) and `image` (Compose validation, image
build, container smoke test) on every push, plus `dependency-review` on pull requests.
Nothing logs in to a registry or pushes an image.
`.github/workflows/release.yml` publishes a tagged `v*` build, and
`.github/workflows/nightly.yml` runs the ONNX tests with cached models. Details:
[DOCKER.md](DOCKER.md).

## Project structure

```
src/main/java/io/github/dkruempe/kb/
├── KbApplication.java      Web start and pre-Spring modes
├── config/                 Properties, Runtime (Derby properties only with Derby), Schema, ModeRunner, Health
├── domain/                 Records/Enums, domain/norm
├── store/                  Repository ports + JDBC adapters (Derby/H2)
├── index/                  Lucene, QueryFactory, RRF, MMR, Rerank, Catch-up
├── embed/                  ONNX-e5, Tokenizer, embedding cache
├── rerank/                 optional cross-encoder (default: spring-batch only)
├── ingest/
│   ├── connector/          Git, IBM Docs, Confluence, PDF/HTML
│   ├── fetch/              BlobStore
│   ├── parse/              PDF, PdfLayoutExtractor (HEADING/PROSE/CODE/TABLE/LIST/CAPTION),
│   │                       HTML, AsciiDoc, Markdown, Confluence
│   ├── chunk/              StructureAwareChunker (incl. IBM boilerplate filter), HeadingPaths
│   ├── present/            AsciiDoc/PDF chunk presentation, SourceAssetService
│   ├── preflight/          read-only preflight/preview
│   └── batch/              Steps, Reader/Processor/Writer, Digest
├── search/                 SearchService, QueryExpander, DocumentService, Stats
├── eval/                   Gold set, matcher, metrics, report
├── mcp/                    Tool catalog, HTTP/stdio, token, admin ingest
├── admin/                  Admin UI, AdminJobService, Security, source/backup/eval pages
├── progress/               IngestProgressTracker, optional batch progress server
├── web/                    PageChrome, read-only dashboard/status/search/document,
│                           DocumentSourceController/-Renderer, DocumentAssetController
├── ops/                    Backup, metrics, ingest listeners
└── util/                   Hashes, UrlRedaction
```

The server-rendered website lives under `src/main/resources/static/assets/` (`app.css`,
`app.js`); both are local, without CDN and without an npm build. `app.js` is progressive
enhancement (theme, mobile navigation, copy buttons, progress polling), the pages also work
without JavaScript. The React application under `frontend/` owns every user route, is built with Vite and is
packaged by `-Pfrontend`; see [FRONTEND_DEVELOPMENT.md](FRONTEND_DEVELOPMENT.md).

## Where do I change what?

| Task | Where |
|---|---|
| New connector | `ingest/connector/`, `SourceKind`, `ConnectorRegistry` |
| HTTP helper (body limit, `Retry-After`, origin comparison) | `ingest/connector/HttpSupport` |
| Display/redaction of URLs and remotes | `util/UrlRedaction` (`safe`) |
| New parser | `ingest/parse/` (automatic registration as a `DocumentParser` bean) |
| Chunking/heading logic | `ingest/chunk/StructureAwareChunker`, `HeadingPaths`; IBM boilerplate via `kb.ingest.drop-boilerplate` |
| PDF layout | `ingest/parse/PdfLayoutExtractor`, `PdfBlock`, `PdfBlockKind`; default `kb.ingest.pdf-layout=true` |
| New search signal | `index/LuceneQueryFactory`, `LuceneSearchIndex`, `KbProperties.Search` |
| Embedding/model | `embed/OnnxEmbeddingModel`, `EmbeddingService` |
| Rerank | `rerank/`, `KbProperties.Rerank`, `SearchService` |
| MCP tool | `mcp/KbToolCatalog`, if needed `McpHttpConfiguration` |
| UI page | `web/`, `PageChrome`, `src/main/resources/static/assets/app.css`, `app.js` |
| Admin UI/jobs | `admin/AdminJobService`, `AdminPageController`, `AdminSecurityConfiguration`, `admin_job` |
| Ingest progress/ETA | `progress/IngestProgressTracker`, `progress/BatchProgressServer`, `ops/IngestProgressListener`, `DashboardPageRenderer` |
| Mode/CLI | `config/ModeRunner`, `config/KbRuntime`, `KbApplication` |
| Schema | `resources/db/schema.sql`, `DatabaseBootstrap` |
| DB backend | `config/DatabaseBootstrap` (product/schema), `KbRuntime` (Derby properties only), `ops/BackupService` (Derby/H2) |
| Chunk page ranges | `ChunkDraft`, `ChunkRecord`, `StructureAwareChunker`, `DocumentIngestWriter`, `JdbcChunkRepository`, `LuceneFields`, `SearchHit` |
| Source lines/presentation/assets | `AsciiDocParser`, `StructureAwareChunker`, `DocumentIngestProcessor`, `ingest/present/AsciiDocPresentationRenderer`, `PdfChunkPresentationRenderer`, `present/ChunkBodyRenderer`, `SourceAssetService`, `document_asset`, `DocumentSourceController` (`/document/{id}/source`, `/document/{id}/source/raw`), `DocumentAssetController` (`/document/{id}/asset`) |
| Glossary | `resources/db/seed-term-alias.sql`, `QueryExpander` |

## Schema-Migration

`DatabaseBootstrap` owns an ordered, append-only list of `MigrationStep`s; the last step
is `CURRENT_SCHEMA_VERSION` (**10**). Each step is an idempotent additive action and runs on
every start, which heals a migration interrupted by a crash. Every version that has not
been seen yet is inserted into `schema_version` exactly once, so the table is a real
history instead of a single high-water mark. A stored version **newer** than the binary
fails fast.

Steps: 1 initial schema/skipped items, 2 chunk page ranges + backfill, 3 admin jobs,
4 query-log answerability columns, 5 source locators/presentation/document assets,
6 metric snapshots, 7 asset descriptions, 8 per-stage query-log timings,
9 per-product ranking profiles (`ranking_profile`),
10 optimizer policies/runs/candidates (`optimizer_policy`, `optimizer_run`,
`optimizer_candidate`).

No chunk hash change, no re-embedding. After the migration run `--kb.mode=rebuild-index`
so that the Lucene stored fields contain the pages. The new source lines, presentations
and assets, however, are only created during parsing: for existing documents
`--kb.full-rescan=true` is additionally required; `rebuild-index` alone does not re-parse.
Tests: `DatabaseBootstrapTest` (fresh DB records every step once, backfill, repeated
migration, newer-version refusal), `H2BootstrapTest`, `JdbcChunkRepositoryTest`,
`LuceneSearchIndexTest`, `KbToolCatalogContractTest`.

## Connecting a new source

1. **Kind and connector.** Extend `SourceKind`, implement `SourceConnector`
   (`kind`, `discover`, `fetch`); optionally override the conditional
   `fetch(source, candidate, previous)` for HTTP validators. Register it as a
   Spring bean; `ConnectorRegistry` finds it automatically.
2. **Configuration.** Add new fields to `SourceConfig` (JSON in `configJson`) and default
   them in the compact constructor. Provide multiple globs as
   `includeGlobs`/`excludeGlobs` (lists), the singular fields as fallback.
3. **MIME and parser.** In the connector map the extension to a MIME type and skip
   unsupported extensions; implement or extend the matching `DocumentParser`. Parsers are
   registered automatically as `DocumentParser` beans; do not edit `ParserRegistry`.
4. **Discovery semantics.** Call `Discovery.complete(candidates)` only on complete
   discovery; otherwise `Discovery.partial(candidates, allExternalIds)`. The ID sweep runs
   as soon as `allExternalIds` is present — exactly how partial and incremental runs
   propagate deletions. It is skipped only when discovery is incomplete **and** no ID set
   exists (log: "partial discovery without id sweep"). `allExternalIds` must pass the same
   filters (e.g. globs) as the candidates. There is no `nextCursor`.
5. **Tests.** Use a fixture directory or a local HTTP server
   (`com.sun.net.httpserver.HttpServer`); no network in unit tests.
6. **Dry run.** `--kb.mode=preflight --kb.source=<name>` checks discovery, fetch, parse
   and chunk without DB/blob/Lucene write access; `--kb.mode=preview` shows heading and
   text start.
7. **Example and docs.** Add an example YAML under `examples/`, let
   `ExampleSourcesTest` bind it where possible, and extend [SOURCES.md](SOURCES.md).
8. **Scope and eval (optional).** Add product filter/`ProductScope` patterns, store
   `questions-<source>.yaml` in `src/main/resources/eval/` **and**
   `src/test/resources/eval/`; extend `AdminEvalService` only after validated
   `external_id`s.
9. **Full rescan.** Parser/chunker changes change chunk text and hashes: existing
   sources need `--kb.full-rescan=true`; `rebuild-index` does not re-parse.

Eval authoring through MCP: with `KB_ADMIN_EVAL_ENABLED=true` (and
`KB_ADMIN_EVAL_WRITE_ENABLED=true` plus `KB_MCP_TOKEN` for writes), an agent can list sets
and coverage with `kb_eval_sets`, inspect targets with `kb_eval_questions`, and append one
validated question with `kb_eval_question_add`. The write path accepts only a safe
`*.yaml` name under `KB_HOME/eval`, rejects bundled classpath names, requires a known
source, an unused id and exactly one active document, and preserves existing comments. The
twelve `questions-*-coverage.yaml` sets are the additive 10/10 coverage baseline; the
canonical per-product sets (`questions-docker.yaml`, `questions-junit.yaml`, …) were
extended to the same 10/10 split on 2026-12-13. `EvalSetCoverageTest` enforces that every
product stays optimizer-eligible, and the opt-in `EvalQuestionResolvabilityAuditTest`
checks live target resolution for both set families:

```bash
mvn -B -ntp -Dtest=EvalSetCoverageTest test
mvn -B -ntp -Dtest=EvalQuestionResolvabilityAuditTest -Dkb.audit.eval=true test
```

The audit reads `./data`, so stop `serve` first so the Derby file lock is released
(AUTO_SERVER uses its own port).

Shared HTTP helpers (body limit, `Retry-After`, origin comparison, URL redaction) belong
in `ingest/connector/HttpSupport` rather than in the individual connector. Public output
shows URLs only through `UrlRedaction.safe` (dashboard, `kb_list_sources`/`kb_stats`); in
the admin form the full value is preserved.

## Adding a parser

1. Add the extension and MIME to `ingest/DocumentTypes`, then implement
   `DocumentParser` (`supports`, `parse`) and register it as a `@Component`; automatic
   bean detection picks the first matching parser.
2. Return `NormDoc`/`NormSection`/`NormBlock`; do not cut code blocks.
3. Tests with a small fixture; for PDFs, use `PdfOutlineParserTest` as a model.
4. Layout blocks run through `PdfLayoutExtractor` and `kb.ingest.pdf-layout` (default
   `true`); the multi-heading split (`NormBlock.Heading`) is the successful phase-2
   variant. The earlier single-heading split was flat. Analysis:
   [PDF-QUALITY.md](PDF-QUALITY.md).

## Chunking-Eval

The 29-question regression set covers tables, code, errors, multi-page sections, syntax
and headings. It runs against the live index:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval \
  --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid \
  --kb.eval.diagnostics=true
```

### Full reload + eval

After parser, chunker or corpus changes:

```bash
mvn package
scripts/reload-and-eval.sh
scripts/eval-summary.sh
```

The script loads the IBM PDFs, starts a full rescan with reduced
embedding parallelism, checks `doctor`, and stores IBM, Spring, Spring Batch,
chunking and de-freeform reports under `data/eval/reload-<UTC>/`. It refuses
the run while a `kb` process is still running on the home. The evaluation stays local
(`data/` is gitignored); stable metrics are recorded in
[SEARCH.md](SEARCH.md).

### Release-Gate

Ranking regressions should show up before the release, not after the next
corpus update. The gate runs on the host against the real index; CI has
neither an index nor `data/`, so the GitHub Actions workflow stays at `mvn -B -ntp verify`.

```bash
# once: store a reviewed measurement as the baseline
cp -a data/eval/reload-<UTC> data/eval/baseline

# before a release
scripts/reload-and-eval.sh
scripts/eval-gate.sh data/eval/reload-<UTC> data/eval/baseline

# or both together, including unit tests:
KB_RELEASE_EVAL=1 scripts/release-check.sh

# table retrieval (blind/natural/fresh12), pin + 80 % threshold:
scripts/table-gate.sh --set=blind --accept --report=<run>/eval-report.json
scripts/table-gate.sh --set=natural --accept --report=<run>/eval-report.json
scripts/table-gate-selftest.sh
```

`release-check.sh` always runs `mvn test`. With `KB_RELEASE_EVAL=1` it additionally
checks that no `serve` process holds the index, starts
`reload-and-eval.sh`, takes the newest `reload-*` report and compares it with
`KB_EVAL_BASELINE` (default `data/eval/baseline`).

`eval-gate.sh` maps the reports via the basename of `evalFile` and compares
`recallAtK` and `mrrAtK` per set. Every new report additionally carries a
`corpus` fingerprint (documents, chunks, sections, index generation, watermark, schema,
models, optionally commit/version) plus an explicit content-only identity:
`corpus.contentSha` (and top-level `corpus_content_sha256`), computed once from the same
corpus snapshot as the counts. Build and index-state metadata stay in `corpus` for
provenance; the gate compares the content SHA directly, together with `eval_file_sha256`,
`topK`, `mode`, `ignoreProduct`, valid/total question counts, and the `runConfig` block
(`split`, `splitSeed`, `productFilter`, question counts, selected-question hash and
`configHash` over the ranking/search flags) when both reports carry it. A corpus or
content-SHA mismatch is refused with exit 2; `--allow-corpus-drift` forces only the
corpus comparison deliberately, while a report-contract/config mismatch is always
refused. Reports that predate the fingerprint (both sides without `corpus`) remain
legacy-compatible with a warning; reports with a corpus but without `contentSha` are
refused instead of silently passing. A regression is baseline minus new greater than
the threshold; the default is 0,02 for both, overridable via
`KB_EVAL_MAX_MRR_DROP` and `KB_EVAL_MAX_RECALL_DROP`. Output is a table with
set, recall old/new/delta, MRR old/new/delta and status. Exit 0 = green, 1 =
regression, 2 = missing/broken report, contract mismatch or corpus drift. The script only
reads; it writes neither into the run nor into the baseline. Without a second argument it
uses `$KB_HOME/eval/baseline`. `scripts/eval-gate-selftest.sh` checks the exit cases
(including contentSha drift, contract mismatches and `--allow-corpus-drift`) with synthetic
reports in a temporary directory.

`EvalReport` also serializes `recallAt1`/`recallAt5` (plus strict variants), a per-question
scope provenance (`effectiveProduct`, `scopeStrategy`, `scopeReason`), the `scope` summary
with explicit false-positive denominators, and the `runConfig` provenance block. The scope
false-positive rate uses labelled valid questions (gold product present) as denominator;
questions with a null gold product are excluded and reported separately as
`goldNullQuestions`/`goldNullWithEffectiveProduct`. An explicit product request reports
`effectiveProduct` as explicit and never counts as a false positive; the `db2` alias covers
`db2-luw` and `db2-zos`.

Eval fixtures exist twice (`src/main/resources/eval` and `src/test/resources/eval`);
`scripts/check-eval-fixtures.sh` compares all `*.yaml` recursively by relative path,
including both `eval/holdout/questions-holdout.yaml` and
`eval/holdout/questions-holdout-new.yaml`. `scripts/check-holdout.sh` verifies the
frozen holdout SHA manifest (both YAML entries) and runs in the docs CI job.
`scripts/holdout-independence-check.py` also runs in that job and validates the
independent holdout schema, product quotas, uniqueness, mirror bytes and zero
ID/text overlap with development sets and the historical holdout. `HoldoutFreezeTest`
enforces the same data contract in every Maven build without a corpus (5 tests:
both manifests, byte-identical mirror, schema/quotas/categories, zero dev ID/text
overlap, historical shape).

`questions-holdout-new.yaml` is the frozen 160-question **independent holdout**
(SHA-256 `292701a76b4a3da4d2c9f509ec1447441f9b5f276303f835d6fb3878a6033203`, 17
product quotas, 10 German paraphrases, zero ID/text overlap). Measured once on the
isolated frozen corpus in WP0: Recall@10 0.875, MRR@10 0.765; strict answerability
FPR 1.65 % (5/303), TPR@hit10 90.0 % (126/140), gate GRÜN; see
[`audit/implementation-next/wp0-metric-sheet.md`](../audit/implementation-next/wp0-metric-sheet.md).
The WP1 retrieval pass (2026-12-18) used the one Holdout measurement on a
heading-token-rerank candidate: it improved MRR@10 to 0.794 and Recall@1 to
0.744, but strict TPR@hit10 fell to 89.3 % (125/140) and the gate turned ROT, so
the candidate was rejected and the defaults remain the WP0 baseline; details in
[`audit/implementation-next/39_wp1_retrieval_quality.md`](../audit/implementation-next/39_wp1_retrieval_quality.md).
Until a fresh independent holdout is frozen, any further default change has no
independent confirmation.

### WP1 German unscoped retrieval (2026-12-19)

Added missing glossary aliases and German imperative verbs (the later CICS alias
cleanup is recorded in WP3). Measured on `questions-de-freeform.yaml` (35 questions,
hybrid, top-10, `ignoreProduct=true`): Recall@1 0.486 → 0.571, Recall@5 0.771 → 0.857,
Recall@10 0.800 → 0.914, MRR@10 0.576 → 0.667, Scope FP 2/35 → 1/35.
All protected baselines maintained. Answerability gate GRÜN on the larger runs.

### WP2 PostgreSQL section mapping (2026-12-19)

Extended `ProductScope` with the strong signal `exclusive mode` and PostgreSQL weak
signals (`log_statement`, `set session`, `create database`). Added the
`LuceneQueryFactory` unscoped PostgreSQL anchor: for `product=null` queries carrying a
PostgreSQL-only signal (`pg_*`, `log_statement`, `autovacuum*`, `mvcc`,
`deadlock_detected`, `sqlstate <code>`, `EXPLAIN`) with no other detected product,
PostgreSQL code boosts apply without scoping the request. Existing PostgreSQL
canonical rules and unscoped heading-token rerank stay unchanged;
`kb.search.postgres-heading-token-boost` defaults to 1.0 and the scoped PostgreSQL
heading rerank stays opt-in (`false`). Measured on `questions-postgresql.yaml`
(20 questions, hybrid, top-10, `ignoreProduct=true`): Recall@1 0.450 → 0.650,
Recall@5 0.800 → 0.850, Recall@10 0.900 (target met), MRR@10 0.604 → 0.747
(+0.143, target 0.70 met), Scope FP 0/20. All protected baselines maintained.
The strict answerability gate is GRÜN on the larger IBM/holdout runs; the 20-question
PostgreSQL run alone has only 18 positives with hit (TPR 83.3 %, FPR 2.0 %) and is
too small for a standalone TPR verdict.

### WP3 IBM unscoped residual gaps (2026-12-19)

Extended `ProductScope` with IBM-specific weak signals (Db2/z/OS, CICS, z/OS, extended
COBOL uppercase keywords) and fixed precedence so weak signals yield to any strong
signal while still accumulating among themselves. Added canonical rules for Db2
(`MERGE`, `LOCK TABLE`, `SAVEPOINT`, `CREATE INDEX`, `TRUNCATE TABLE`) and COBOL
(`SEARCH ALL`, `UPPER-CASE LOWER-CASE`, `DECLARATIVES`, `PERFORM`, `WRITE`,
`REDEFINES`), plus German aliases (with redundant CICS aliases removed).
Measured on `questions-ibm.yaml` (162 questions, hybrid, top-10,
`ignoreProduct=true`): Recall@1 0.735 → 0.753, Recall@5 0.858 → 0.877,
Recall@10 0.901 → 0.926, MRR@10 0.783 → 0.802 (+0.019, target 0.80 met),
Scope FP 0/162. IBM scoped MRR 0.863 → 0.869 at unchanged Recall@10 0.982.
Internal 240-question unscoped validation subset MRR 0.695 → 0.719. All protected
baselines maintained; frozen independent holdout unchanged (0.765 MRR, Recall@10
0.875) and strict gate GRÜN (FPR 2.0 %, TPR 90.0 %).

### WP4 evidence trust — stratified gate (2026-12-19)

`scripts/answerability-gate.sh` now also stratifies FPR by product (`byProduct`) and
language (`byLang`) from `answerability.json`. A bucket with at least
`KB_ANSWERABILITY_MIN_BUCKET_PROBES` (default 20) probes must stay within
`KB_ANSWERABILITY_MAX_FPR`; smaller buckets are reported as `INFO` and never block.
`scripts/answerability-gate-selftest.sh` covers green, red and small-bucket cases.
The independent holdout remains FPR 2.0 % (6/303), TPR@hit10 90.0 %, gate GRÜN.
All product/language buckets stay within threshold or are `INFO`; details in
[`audit/implementation-next/43_wp4_evidence_trust.md`](../audit/implementation-next/43_wp4_evidence_trust.md).

### WP5 reliability — bounded coalesced waits (2026-12-19)

Identical concurrent searches still coalesce on one leader, but a waiter now stops
waiting after `kb.search.coalesce-timeout-millis` (default 30000, `0` = unbounded)
and computes its own retrieval instead of hanging on a stalled leader.
`SearchServiceTest::coalescedWaiterComputesIndependentlyWhenLeaderStalls` covers the
fallback. Details:
[`audit/implementation-next/44_wp5_reliability.md`](../audit/implementation-next/44_wp5_reliability.md).

### WP6 UX — canonical search URLs (2026-12-19)

`SearchPage` canonicalizes its query string on load: default values (`mode=auto`,
`top_k=8`, `page=1`) and empty filters are dropped, `q` is trimmed, invalid values
fall back to defaults, and the URL is rewritten with `replace` without a history
entry. `searchPage.test.tsx` covers canonicalization, parameter order and invalid
values, and fixes a test that matched the live-region duplicate of the reason text.
Details: [`audit/implementation-next/45_wp6_ux_urls.md`](../audit/implementation-next/45_wp6_ux_urls.md).

`questions-holdout.yaml` is the historical 240-question **internal validation subset**,
not independent: all 240 IDs also occur in top-level development sets (265 overlapping
entries across 20 files). `scripts/check-eval-overlap.sh` is a read-only report of that
overlap (exit 0) and runs non-blocking in CI.

A run with `--kb.eval.negatives=...` writes, next to `answerability-audit.md`, a
machine-readable `answerability.json` (FPR/TPR of the configured rule plus the
paired rows `v1`, `v2`, `mixed`, `strict`, `calibrated`). It reports explicit
denominators: `positivesTotal`, `positivesWithHit`, `answerableAll`, `answerableWithHit`,
`tprAll` (end-to-end over all valid positives) and `tprGivenHit10` (conditioned on a top-10
hit). Legacy keys `supportAt1`/`supportAt5` remain as deprecated aliases for `tprAll` and
`tprGivenHit10`; `truePositiveRate` is also `tprGivenHit10`. Positive and negative rows share one
request contract (`requestContract`: mode, topK, snippetTokens); positive rows honor
`ignoreProduct` for their gold product, while a negative probe keeps its declared
`product` scope when present (wrong-product probes are only negative under that scope)
and is unscoped otherwise. Both policies and `modelNote` (whether the calibrated
row/CV describe an out-of-fold refit or the shipped classpath model) are recorded in
both outputs.

```bash
scripts/answerability-gate.sh data/eval/reload-<UTC> data/eval/baseline
```

`answerability-gate.sh` checks absolute **FPR ≤ 10 %** and **TPR ≥ 90 %**
(`KB_ANSWERABILITY_MAX_FPR`, `KB_ANSWERABILITY_MIN_TPR`) on the row
`--rule=<name>` (default `strict`) and stratifies FPR by product (`byProduct`)
and language (`byLang`): any bucket with at least
`KB_ANSWERABILITY_MIN_BUCKET_PROBES` (default 20) probes must also stay within
`KB_ANSWERABILITY_MAX_FPR`. With a baseline it additionally compares the
corpus fingerprint from `eval-report.json`; drift and missing/broken
artefacts end with exit 2, `--allow-corpus-drift` forces the comparison.
`scripts/answerability-gate-selftest.sh` covers the exit cases.

Phase-1 baseline (default index, 350-token chunks, boilerplate filter, e5-base):
0,966 recall / 0,834 MRR, p95 216 ms. Current after multi-page tables
(2026-10-27): **1,000/0,881**, p95 186 ms. After chunker/parser changes, ingest with
`--kb.full-rescan=true` and rebuild the index, otherwise the run measures old chunks.
Categories, boilerplate filter, layout extractor and the PDF analysis:
[SEARCH.md](SEARCH.md#chunking-and-parser-phase-12),
[PLAN.md §7.6](../PLAN.md#76-chunking-und-parser-phase-1-2026-10-25),
[PDF-QUALITY.md](PDF-QUALITY.md).

### Phase 2 A/B (Db2 subset and full IBM run)

The Db2 subset consists of the 10 `product: db2-luw` questions of the chunking set
(`src/test/resources/eval/questions-ibm-chunking.yaml`, selected by the per-question
`product: db2-luw` field; `db2` is a query alias covering `db2-luw` and `db2-zos`;
the extracted subset file is not in the repo) and was first measured as keyword.
After every ingest change: re-ingest, `rebuild-index`, then eval.

```bash
# current path: multi-heading split (default true)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true --kb.ingest.pdf-layout=true
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/layout-all-chunking

# rollback: single-heading split was 0,911 → 0,910 (Db2, keyword)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true --kb.ingest.pdf-layout=false
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

# WP3: budget 500 (rejected)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.source=ibm-db2 --kb.full-rescan=true --kb.ingest.chunk-tokens=500
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
```

> **Rescan note:** run large jobs with `--kb.embedding.threads=2
> --kb.embedding.batch-size=8`. `threads=4`/`batch-size=16` triggered a native
> `SIGSEGV` in `libonnxruntime.so` during the Db2 rescan on 2026-10-27; after the
> crash, `--kb.mode=rebuild-index` helps (the doctor checks
> `derby_rev`/`max_document_rev`).

Result: single-heading split 0,910 (Db2 keyword); **multi-heading split 0,966/0,925**
(chunking 29, hybrid); budget 500 0,911 (Db2 keyword). The multi-heading split is the
default, WP3 is not. Afterwards re-ingest with `pdf-layout=true` and `chunk-tokens=350` and
run `rebuild-index`.

## Tests

| Level | Examples |
|---|---|
| Unit | chunker, parser, normalisation, RRF, MMR, VectorCodec, QueryFactory, `AsciiDocPresentationRenderer`, `SourceAssetService` |
| Store | in-memory Derby, CRUD, upsert, `rev` monotonicity; schema migration including backfill (`DatabaseBootstrapTest`), `document_asset`/`description`, `metric_snapshot` |
| H2 | product detection, shared `schema.sql`, `schema-h2.sql` for Spring Batch, H2 store/batch smoke, H2 `BACKUP TO` |
| PDF layout | `PdfLayoutExtractorTest`: headers/tables/code/lists from font and position data, fixtures at runtime; `PdfOutlineParserTest` checks the multi-heading split (several starts per page), text before the first heading and the fallback. |
| Index | `LuceneSearchIndexTest`, heading rerank, fallbacks, page fields in the hit |
| Batch | `KbIntegrationTest`, `IngestFailureIntegrationTest`, digest |
| MCP | tool handler, contract tests (`pages` present/`null`), citation resolution |
| Eval | loader, metrics, hit matcher, live eval; `questions-ibm-chunking.yaml` covers the categories table/code/error/multi-page/syntax/heading; `EvalSetCoverageTest` keeps every product optimizer-eligible through the 12 coverage sets; opt-in `EvalQuestionResolvabilityAuditTest` (`-Dkb.audit.eval=true`) checks live target resolution |
| UI | MockMvc for dashboard/status/search/document, source viewer (`DocumentSourceControllerTest`), assets (`DocumentAssetControllerTest`), shared shell (`PageChrome`), static assets, routes, escaping |
| Preflight | `PreflightServiceTest`, `PreflightPrinterTest` |
| Backup | `BackupBundleTest`: manifest/checksum/tamper detection, restore replaces DB+raw, pre-restore copy, verify does not touch the home |
| Security | `McpExposureGuardTest`, `McpTokenFilterTest`, `ConfigDiagnosticsTest` |
| Installer | `install/tests/run.sh`: fresh/idempotent install, checksum and missing-asset refusal, old Java, unsupported OS, backup, update with pre-update bundle and rollback artefacts, uninstall with/without purge, systemd unit rendering |

Rules:

- A new ranking change only with a measurement against the gold set; record the numbers in
  the commit/plan.
- No real network access in unit tests. The installer tests build a local release and
  use a `file://` base URL.
- Skip model smoke tests with `assumeTrue` when the files are missing.
- Always HTML-escape UI output; no writing endpoints.

## Quality rounds

The quality history is in [PLAN.md appendix D–F](../PLAN.md#anhang-d-qualitätsrunden-2026-10-24):

- Round 1: 10-question smoke → 160-question gold, identifier/heading.
- Round 2: glossary, stemming, doc cap, eval matcher.
- Round 3: heading vector rerank (0,668).
- Round 4: e5-base + product anchor (0,705), cross-encoder negative.
- Phase 1 chunking/parser: 29-question regression set, IBM boilerplate filter, layout
  extractor (later default); details in [PLAN.md appendix H](../PLAN.md#anhang-h-chunking-und-website-2026-10-25).
- Phase 2 chunking/parser: WP1 chunk page ranges active (schema v2, then 26 785/27 617
  chunks; currently 26 665/27 497 after the parser fix); WP2 **multi-heading split active**
  (IBM 0,881/0,745, chunking MRR 0,925); the earlier single-heading split was flat
  (0,911 → 0,910), WP3 budget 500 without gain. Details in
  [PLAN.md appendix I](../PLAN.md#anhang-i-chunkingparser-phase-2-2026-10-25) and
  [PDF-QUALITY.md](PDF-QUALITY.md).
- Parser fix and alias round: headers/footers in the layout path and absolute page numbers;
  re-ingest 27 497 chunks, CICS alias `concurrent tasks → MXT`, IBM 160
  **0,994/0,870**, chunking 0,966/0,888. Details in
  [PDF-QUALITY.md §10.4](PDF-QUALITY.md#104-result-after-re-ingest-2026-10-25-current-baseline).
- Group fixes: option-qualified CICS identifiers as SHOULD, canonical
  terms (TRUNCATE/SAVEPOINT/LISTAGG/EXTERNAL/nested), targeted heading terms,
  gold label `cobol-nat-nested-if` on EVALUATE and outline prose fallback for
  `RETURN IMMEDIATE`. Result: IBM 160 **0,994/0,870**, chunking 0,966/0,888.
- Platform/quality round: gold hygiene (19 labels, IBM 0,881/0,745 → **0,913/0,802**,
  0 questions removed), duplicate report (0 exact corpus duplicates), optional H2
  implementation, Docker/GitHub Actions. Details in
  [PLAN.md appendix J](../PLAN.md#anhang-j-plattform--und-qualitätsrunde-2026-10-25),
  [QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md), [PLATFORM-PLAN.md](archive/plans/2026-10-25-platform.md).
- Multi-page tables + full re-ingest (2026-10-27): IBM 160 **0,994/0,858**
  (strict 0,975/0,844), Spring 30 **1,000/0,897**, chunking **1,000/0,881**;
  35.143 active chunks, 113 documents including Db2 z/OS Codes (sidecar `product=db2-zos`).
  Reports: `data/eval/final-2026-10-27-v3/`.

Every round documents: starting point, action, measurement, decision, rollback.

## Debugging

```bash
# status and concrete hints
java -jar target/kb.jar --kb.mode=status
java -jar target/kb.jar --kb.mode=doctor

# test a source without writing
java -jar target/kb.jar --kb.mode=preflight --kb.source=<name> --kb.limit=5
java -jar target/kb.jar --kb.mode=preview --kb.source=<name> --kb.limit=2

# eval with top-k diagnostics
java -jar target/kb.jar --kb.mode=eval --kb.eval.mode=hybrid \
  --kb.eval.diagnostics=true
```

Logs: `data/logs/kb.log`, rollover 7 days/100 MB. Health:
`http://127.0.0.1:8080/actuator/health`. Metrics:
`/actuator/metrics/kb.search.latency` etc. (the metrics endpoint is not exposed by default; add `metrics` to `management.endpoints.web.exposure.include` for a local profiling run).

## Conventions

- Conventional Commits (`feat`, `fix`, `docs`, `test`, `refactor`).
- Docs and code in the same commit when a change touches both.
- Document public APIs/records; no silent fallbacks without log/warning.
- Derby stays the default system of record, H2 is optional; never treat Lucene as the truth.
- `application.yml` is authoritative for operation; update the plan on deviations.
