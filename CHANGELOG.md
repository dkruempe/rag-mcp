# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.4.0] - 2026-12-24

### Reliability phase — evidence, maintainability and operations (2026-12-24)

- Added a second independent frozen holdout (`questions-holdout-second.yaml`, 228
  questions, 17 products, 8 categories) with 30 companion negative probes, SHA-256
  manifest, `scripts/holdout-second-check.py` guard and a CI docs-job step. Hybrid
  top-10: Recall@10 **0.851**, MRR@10 **0.692**, nDCG@10 **0.731**; the existing
  frozen 160-question holdout still measures 0.875 / 0.765. Both existing holdout
  manifests are unchanged.
- Decomposed `AnswerabilityGate.evaluatePage` into cohesive helpers (PMD cognitive
  complexity 49 violation removed; PMD priority 1–2 remains 0) and added 11
  characterization tests. Recorded the full audit (`audit/next-phase/00`–`09`):
  retrieval failure analysis, answerability evaluation (strict FPR 2.0 % /
  TPR@hit10 92.5 %, AUROC 0.9496), performance measurements under 2 CPU/4 GB and
  4 CPU/8 GB cgroups, short soak and recovery drills. Groundedness and a 24 h soak
  remain explicitly blocked.
- Dependency updates: Spring Boot 4.2.1, H2 2.6.260, Lucene 10.6.1, MCP SDK 2.2.1,
  DJL 0.41.0, git-commit-id 10.1.1, exec-maven-plugin 3.8.0; `actions/setup-node` v7.
- Fixed the flaky `MutationCoordinatorTest.directIngestAndAdminJobCannotBothActivate`
  race so CI on `main` is deterministic.

### Evaluation integrity — WP0 (2026-12-18)

- Replaced the invalid synthetic `questions-holdout-new.yaml` with a frozen
  160-question independent holdout generated from the frozen corpus (SHA-256
  `292701a76b4a3da4d2c9f509ec1447441f9b5f276303f835d6fb3878a6033203`): 17 product
  quotas, 110 identifier / 40 English natural / 10 German paraphrase questions,
  section/heading-disjoint targets, zero ID/text overlap with 846 development IDs
  and the historical 240-question holdout. Kept `questions-holdout.yaml` unchanged
  as the overlapping historical validation subset.
- Extended `holdout.sha256` and the test-resource mirror to both YAMLs; added
  `scripts/holdout-independence-check.py` and a CI docs-job step; extended
  `HoldoutFreezeTest` to guard both manifests, mirror bytes, schema/quotas/
  categories and zero dev ID/text overlap.
- Measured the independent holdout on the isolated frozen corpus (`kb-wp0-home`,
  content SHA `a20a203e…ff464a`, schema 12): Recall@10 **0.875**, MRR@10 **0.765**,
  p50/p95 83/291 ms; strict answerability gate **FPR 1.65 % (5/303), TPR@hit10 90.0 %
  (126/140), GRÜN**. Recorded the one-page metric sheet and raw reports under
  `audit/implementation-next/wp0-*`; corrected false holdout/metric/readiness claims
  in audit reports 32, 33 and 38. No production ranking/answerability code changed
  (WP1 not started).

### Retrieval quality pass — WP1 (2026-12-18)

- Measured four heading-token-rerank variants (unscoped all-product, scoped
  all-product at coefficient 1.0, scoped tie-breaker at 0.05/0.10, and a
  seven-product allowlist at 0.10) on the development sets. The allowlist
  variant improved 12 scoped development sets with no regression, but the single
  independent-holdout measurement showed Recall@1 0.700 -> 0.744, MRR@10 0.765 ->
  0.794 and strict TPR@hit10 dropping from 126/140 (90.0 %) to 125/140 (89.3 %)
  at unchanged FPR 1.65 % (5/303), turning `answerability-gate.sh` from GRÜN to
  ROT. Rejected under the pre-registered gate; no production/default code change.
  Details: `audit/implementation-next/39_wp1_retrieval_quality.md`.

### German unscoped retrieval — WP1 (2026-12-19)

- Added missing glossary aliases for free-form German questions: `Port` → `server.port`,
  `Konfigurationswerte` → `externalized configuration`, `Integrationstest` → `@SpringBootTest`,
  `flatfile` → `FlatFile`, `kopierte datenstruktur` → `COPY`, `sortierbereich` → `sort heap`.
- Extended `ProductScope` with German imperative verbs (`starte`, `beende`, `konfiguriere`, …).
- Measured on `questions-de-freeform.yaml` (35 questions, hybrid, top-10, `ignoreProduct=true`):
  Recall@1 **0.486 → 0.571**, Recall@5 **0.771 → 0.857**, Recall@10 **0.800 → 0.914**
  (+0.114), MRR@10 **0.576 → 0.667** (+0.091), Scope FP **2/35 → 1/35**.
  All protected baselines maintained or improved. Details:
  `audit/implementation-next/40_wp1_german_retrieval.md`.

### PostgreSQL section mapping — WP2 (2026-12-19)

- Extended `ProductScope` with the strong signal `exclusive mode` and PostgreSQL weak
  signals (`log_statement`, `set session`, `create database`).
- Added the unscoped PostgreSQL anchor in `LuceneQueryFactory`: for `product=null`
  queries with a PostgreSQL-only signal (`pg_*`, `log_statement`, `autovacuum*`, `mvcc`,
  `deadlock_detected`, `sqlstate <code>`, `EXPLAIN`) and no other detected product,
  PostgreSQL code boosts apply without scoping the request.
- Existing PostgreSQL canonical rules and unscoped heading-token rerank stay unchanged;
  `kb.search.postgres-heading-token-boost` defaults to **1.0** (1.5/2.0 experiments
  rejected), and `kb.search.postgres-scoped-heading-token-rerank-enabled` stays opt-in
  (`false`).
- Measured on `questions-postgresql.yaml` (20 questions, hybrid, top-10,
  `ignoreProduct=true`): Recall@1 **0.450 → 0.650**, Recall@5 **0.800 → 0.850**,
  Recall@10 **0.900** (target met), MRR@10 **0.604 → 0.747** (+0.143, target 0.70 met),
  Scope FP **0/20**. Key fixes: `pg-lock-exclusive` 5→1, `pg-explain-plan-de` 2→1,
  `pg-sqlstate-40p01` 3→1, `pg-relation-size` 2→1, `pg-create-database-4` 9→2.
  Remaining gaps: `pg-set-session` rank 9, `pg-log-statement` miss.
  All 16 protected baselines unchanged or improved. The strict answerability gate is
  GRÜN on the larger IBM/holdout runs; the 20-question PostgreSQL run alone has 18
  hit-positives (TPR 83.3 %, FPR 2.0 %) and is too small for a standalone TPR verdict.
  Details: `audit/implementation-next/41_wp2_postgresql_retrieval.md`.

### IBM unscoped residual gaps — WP3 (2026-12-19)

- Extended `ProductScope` with IBM-specific weak signals: Db2/z/OS and Db2/LUW (`dbrm`, `rebind`, `package cache`, `runstats`, `reorg`, `load utility`), CICS (`commarea`, `channel`, `link`, `xctl`, `return`, `getmain`, `free_main`, `dp`, `function shipping`, `transaction routing`, `ceda`, `ceci`, `dfhcsdup`, `mxt`, `akpfreq`, `sos`, `dsa`, `eib`, `dfh`, `resource definition`, `program control table`), z/OS (`ksds`, `esds`, `rrds`, `idcams`, `catalog`, `dataset naming`, `qualifier`, `generation data group`, `program object`, `link pack`, `binder`, `linkage editor`, `pdse`, `pds`, `sms`, `storage management subsystem`), COBOL (extended uppercase keywords: `REDEFINES`, `BINARY`, `SEARCH`, `SET`, `ADD`, `SUBTRACT`, `MULTIPLY`, `DIVIDE`, `IF`, `ELSE`, `END-IF`, `END-PERFORM`, `END-EVALUATE`). Weak signals now yield to all strong signals (explicit names + product patterns) while accumulating among themselves.
- Added canonical rules for IBM unscoped queries: Db2 (`MERGE`, `LOCK TABLE`, `SAVEPOINT`, `CREATE INDEX`, `TRUNCATE TABLE`), COBOL (`SEARCH ALL`, `DECLARATIVES`, `PERFORM`, `WRITE`, `REDEFINES`, `UPPER-CASE/LOWER-CASE`). `WRITE` requires write/add/insert/append intent; `RENAME TABLE` and `LINKAGE SECTION` are not part of the rule set.
- Added missing German glossary aliases for CICS, COBOL, Db2 and z/OS free-form questions and removed the redundant CICS aliases `sichere`→`secure` and `ressourcen`→`resources` (global `ressourcen`→`resource` remains).
- Measured on `questions-ibm.yaml` (162 questions, hybrid, top-10, `ignoreProduct=true`):
  Recall@1 **0.735 → 0.753**, Recall@5 **0.858 → 0.877**, Recall@10 **0.901 → 0.926**
  (+0.025), MRR@10 **0.783 → 0.802** (+0.019, target 0.80 met), Scope FP 0/162.
  IBM scoped MRR **0.863 → 0.869** at unchanged Recall@10 0.982. All protected
  baselines unchanged or improved. Internal 240-question unscoped validation subset
  MRR 0.695 → 0.719; frozen independent holdout unchanged (MRR 0.765, Recall@10
  0.875) with strict gate GRÜN (FPR 2.0 % (6/303), TPR 90.0 % (126/140)). Details:
  `audit/implementation-next/42_wp3_ibm_unscoped.md`.

### Evidence trust — WP4 (2026-12-19)

- `scripts/answerability-gate.sh` now stratifies FPR by product (`byProduct`) and
  language (`byLang`) from `answerability.json`. A bucket with at least
  `KB_ANSWERABILITY_MIN_BUCKET_PROBES` probes (default 20) must stay within the
  absolute FPR threshold; smaller buckets are reported as `INFO` and never block.
- `scripts/answerability-gate-selftest.sh` covers green, red and small-bucket cases.
  The independent holdout stays GRÜN: FPR 2.0 % (6/303), TPR@hit10 90.0 %.
  Details: `audit/implementation-next/43_wp4_evidence_trust.md`.

### Reliability edge cases — WP5 (2026-12-19)

- Added `kb.search.coalesce-timeout-millis` (`KB_SEARCH_COALESCE_TIMEOUT_MILLIS`,
  default 30000, `0` = unbounded). A waiter on a coalesced identical search now
  stops waiting after the bound and computes its own retrieval instead of hanging on
  a stalled leader.
- Added `SearchServiceTest::coalescedWaiterComputesIndependentlyWhenLeaderStalls`.
  Details: `audit/implementation-next/44_wp5_reliability.md`.

### UX and accessibility polish — WP6 (2026-12-19)

- `SearchPage` canonicalizes its query string on load: default values
  (`mode=auto`, `top_k=8`, `page=1`), empty filters and invalid values are dropped,
  `q` is trimmed, and the URL is replaced without adding a history entry.
- Fixed a pre-existing ambiguous `searchPage.test.tsx` assertion that matched both
  the visible answerability reason and its live-region announcement; scoped it to the
  visible section. Added canonicalization tests (13 frontend test files, 44 tests).
  Details: `audit/implementation-next/45_wp6_ux_urls.md`.

### Retrieval phase 2 (2026-12-16)

- German unscoped retrieval: evidence-only glossary expansion (including product-scoped aliases as evidence hints), symmetric light German stemming/compound matching against existing glossary entries, and unscoped canonical rules. Measured German 35 R@10/MRR 0.657/0.507 -> 0.800/0.576.
- PostgreSQL section mapping: explicit PostgreSQL technical product signals (autovacuum, MVCC, execution plan) and unscoped canonical term expansion plus heading-token rerank. Measured PostgreSQL 20 0.350/0.241 -> 0.900/0.604, with product separation preserved (0 false-positive scope decisions on the set).
- IBM unscoped retrieval: uppercase COBOL statement signals, Db2/z/OS technical vocabulary, unscoped canonical rules, and unscoped IBM heading-token rerank (English only; scoped behavior unchanged). Measured IBM unscoped 162 0.802/0.647 -> 0.901/0.783; IBM scoped 0.969/0.852 -> 0.981/0.863. HADR/PL-SQL cursor/CICS FILE resources product-scoped anchors added.
- New feature flags: `kb.search.unscoped-canonical-rules-enabled` (default true), `kb.search.unscoped-heading-token-rerank-enabled` (default true), `kb.search.postgres-heading-token-rerank-enabled` (default true), opt-in `kb.search.cics-identifier-heading-rerank-enabled` (default false), `kb.search.evidence-product-diversity-enabled` (default false).
- Frozen holdout 240 confirmed once: 0.850/0.694 (prior recorded 0.767/0.618). Answerability gate thresholds unchanged; strict negative FPR 1.7 % (298/303 rejected).
- Evaluation capture now records effective scope, expanded query and top-hit provenance for failure analysis (eval-only, no runtime contract change). Test suite 2,066 tests.



### Added

- Deterministic query plan now exposes platforms, versions, document-type hints,
  `troubleshoot` intent and a query-level scope strategy; `kb_search` returns the actual
  `scope_strategy` / `scope_reason` next to `effective_product`.
- Automatic product recognition covers the other indexed products (PostgreSQL, Docker,
  Kubernetes, Maven, Gradle, JUnit, TypeScript, Clean Code) and concrete Db2 platform
  spellings (`db2-luw`, `db2-zos`) without treating shared `SQLSTATE` as unambiguous
  Db2; the filter dropdown and MCP known-product list include them.
- Multi-product head coverage (`kb.search.multi-product-scope-enabled`, default on):
  a product named in a multi-product question gets an early slot when the unscoped head
  is dominated by the other product. Measured cross-product recall@10 0.750 -> 1.000,
  MRR@10 0.364 -> 0.424; IBM, mixed, German and Spring sets unchanged.
- Web search defaults to `mode=auto`, supports `auto` in the legacy server-rendered
  page, displays the effective automatic scope and per-result product/version, and
  preserves the search URL when returning from a document. README/AGENTS test count
  2061.
- `kb_get_document` supports `format=structured|text|both` (default `both`), caps the
  brief section overview for focused reads, and rejects malformed numeric arguments.

### Fixed

- Product-mismatch answerability reads the reachable ranked head, so paging cannot flip
  the verdict between offsets.
- Multi-product partial evidence is reported as `partial_evidence` even when the primary
  result is answerable, text output no longer contradicts the structured verdict, an
  explicit product filter disables automatic multi-product expansion, failed sub-searches
  get a retry-oriented follow-up, and product follow-ups are classified as `set_product`
  and prioritized within the six-item cap.
- Evidence clusters compare leaf headings across product/version prefixes, classify
  value conflicts from the actual differing peers, and extract percentage claims.
- The CI server-manifest example derives its version from `pom.xml` instead of a fixed
  value.

## [0.3.0] - 2026-12-15

### Added

- React 19/TypeScript/Vite application now serves every user-facing route: dashboard,
  search, documents, document/source/PDF viewers, status, admin login, jobs, sources,
  documents, backups, import, evaluation lab and settings. The server-rendered pages are
  no longer the default UI; `kb.ui.enabled=false` remains a compatibility path for legacy
  controller tests.
- JSON APIs for the React app: public dashboard/status/search/documents/reader/source/PDF
  metadata, session/CSRF/logout, and the full admin job/source/document/backup/import/eval
  surface. Admin mutations use the existing session and CSRF protection.
- Fixed Spring Batch job creation on a fresh Derby schema: the repository now detects the
  Batch 6 `BATCH_*_SEQ` tables instead of falling back to the non-existent legacy
  `JOB_SEQ`, so admin ingestion works out of the box.
- Playwright Test and Playwright MCP setup, Vitest/Testing Library/axe checks, project
  frontend skills and `docs/FRONTEND_DEVELOPMENT.md`.
- Live dashboard progress over server-sent events
  (`GET /api/dashboard/progress/stream`) with a visibility-aware polling fallback; the
  dashboard also shows zero-hit and answerability rates, p50/p95 search latency, failed
  documents, unresolved skips and embedding coverage.
- Evaluation Lab: structured test-case editor (plus raw YAML), eval-set rename and delete,
  derived nDCG/error/citation/term rates and PDF extraction metrics in the report view.
- Ingest wizard steps for source test, chunk preview and ingest start; source lists show
  the document count per source.
- `mcp-tools.json` at the repository root mirrors all eleven MCP tools with all four
  hints as explicit booleans. Scanners with a limited Java reader (M8ven) can read it
  without running the SDK builders; `scripts/mcp-contract.sh` fails on drift.
- Opt-in MCP eval surface: `kb_eval_sets` and `kb_eval_questions` (read-only) plus
  `kb_eval_question_add` (write), gated by `kb.admin.enabled` + `kb.admin.eval-enabled`
  (reads) and `kb.admin.eval-write-enabled` + a non-empty `KB_MCP_TOKEN` (write). The
  default surface stays six tools; admin ingest and eval can raise it to eleven. Twelve
  additive `questions-*-coverage.yaml` sets (20 questions, 10 tune / 10 validate) make
  every product optimizer-eligible, including the `db2` alias; existing benchmark sets are
  unchanged by that commit.
- The canonical per-product eval sets now reach the optimizer's 10/10 tune/validate split:
  52 curated questions were appended on 2026-12-13 (`clean-code` 6, `docker` 3, `gradle` 7,
  `home-assistant` 6, `junit` 8, `kubernetes` 7, `maven` 8, `postgresql` 1,
  `spring-batch` 1, `typescript` 5). Each was validated against the live corpus (top-10
  hybrid hit in the declared section, declared terms present, exactly one active target),
  and `EvalQuestionResolvabilityAuditTest` now covers the extended sets. The per-product
  Recall@10/MRR@10 rows in `docs/SOURCES.md` were re-measured on 2026-12-13 after the
  extension.
- Optional OAuth 2.1 authorization server for MCP directory clients
  (`KB_MCP_OAUTH_ENABLED=true`): discovery metadata, authorization-code flow with PKCE
  `S256`, refresh-token rotation, dynamic client registration and a throttled operator
  consent page. The static bearer token stays the default; OAuth state is in memory and
  is recreated after a restart.
- Confluence Cloud support: `auth: basic` with account email + API token, `_links.next`
  cursor pagination, clearer 401/403 hints, and same-origin, loop-checked pagination.
  Attachments and comments remain deliberately unsupported.
- AsciiDoc includes are resolved for directory and git sources: relative paths,
  repo-relative paths and Antora `partial$`/`example$`/`page$` references — including
  component-qualified IDs such as `reference:partial$dockerfile` — bounded by depth and
  size. Include attributes (`tags=`, `lines=`) are ignored and the whole file is
  included; remote includes stay dropped.

### Changed

- Evaluation Lab: eval questions are grouped by product with active-document counts and a
  visible gap when a product has no question; the launcher uses a real dropdown and links
  to the read-only ranking settings. The packaged jar discovers all `eval/*.yaml`
  resources instead of five hardcoded names.
- Source configuration replaces the raw JSON textarea with kind-specific fields (globs,
  crawl depth, pagination, Confluence, git) and keeps the raw JSON as an editable fallback.
- Search hits link back to the original source: PDF hits open the page viewer at the parsed
  page, AsciiDoc hits open the source viewer at the parsed line.
- Confluence page size is clamped to 100 (Cloud limit) and the metadata sweep expands
  only `version`. A pagination run that exceeds the safety bound now fails instead of
  publishing a truncated ID sweep that would delete live documents.

### Fixed

- Ranking optimizer: eligibility is now a synchronous preflight. A new
  `GET /api/admin/optimizer/coverage?evalFile=&policy=` returns tune/validate counts per
  product, `POST /api/admin/ranking/optimize` rejects an ineligible product with HTTP 400
  instead of queueing a job that fails later, and the UI disables Start from the coverage
  table. `allowSmallSets` (8–9 per split) and `exploratoryBelow` are honoured, the baseline
  is checked against the table and answerability gates, strict/v1 answerability uses the
  validate split, and a FAILED run shows the job's failure message plus actionable
  rejection reasons instead of "No feasible recommendation". When a product has no negative
  probes or no positive rows, the answerability gate is reported as
  `not measured (0 probes)` / `not measured (0 positive rows)` instead of silently passing.
  A recommendation must now beat the baseline full-tune score by `quality.minScoreGain`
  (default 0.005); table knobs are skipped when the baseline eval has no table targets;
  legacy policies without `quality.minScoreGain` keep parsing with the default; and a run
  that fails before `RUNNING` still records `startedAt`. Table evidence is based on table
  targets (`table.targetTotal`), not successful hits; `answerability.rule` accepts
  `strict`, `v1`, `v2`, `mixed` and `calibrated` (non-strict values use the v1 counts for
  compatibility); the `BASELINE` candidate carries the full-tune score; and a table-only
  policy with no table targets fails fast with "No screenable knobs ...". `apply` is
  restricted to a feasible `VALIDATE` finalist, the validate budget selects feasible
  finalists first, and the run view caches the coverage per run.
- The admin job JSON now includes `percent` and `running`, so the React job monitor renders
  real progress and stops polling when a job finishes.
- The dashboard progress stream and `/api/dashboard/progress` also serialize `percent` and
  `running`; the last-ingest card no longer shows an indeterminate bar that keeps moving
  after the run has completed.
- Evaluation jobs report per-question progress (`processed`/`total`) instead of staying at
  0 % for the whole run.
- The Evaluation Lab only offers files with a top-level `questions:` list and defaults to
  `questions.yaml`; probe sets such as `answerability-negatives.yaml` are no longer started
  as a normal eval run and failing immediately.
- A cached statistics snapshot is labelled "Stats N s old" instead of a misleading
  `STALE` badge next to the current `READY` status.
- Toast ids use a per-provider counter instead of `crypto.randomUUID`, which is undefined
  in a non-secure context. On a plain-HTTP LAN deployment the thrown error aborted the
  action after the request had succeeded, so starting a job looked like nothing happened.
- Enabling OAuth no longer turns an empty `KB_MCP_TOKEN` endpoint into a pass-through:
  without a static token, MCP calls require a live OAuth access token.
- Confluence exotic macros (`jira`, `widget`, `include`, user mentions) are dropped
  without losing the surrounding prose.
- Native Windows support. `install/install.ps1` and `install/rag-mcp.ps1` mirror the Bash
  installer and CLI on PowerShell 5.1 and PowerShell 7: checksum-verified `kb-<version>.zip`,
  versioned program directories behind `current.txt`, `%LOCALAPPDATA%`/`%APPDATA%` layout,
  owner-only ACLs, optional Task Scheduler logon task (`-Service`), `-NoPath`, and
  install/update/rollback/backup/uninstall with the same commands and exit codes.
  `install/rag-mcp.cmd` is the `cmd.exe` entry point.
- `scripts/package-release.sh` also emits `kb-<version>.zip` and its SHA-256 (identical
  payload to the tarball) and verifies that both archives contain the same tree. The zip
  is built when `zip` is available or `KB_PACKAGE_ZIP=1` is set.
- CI job `installer-windows` runs the full installer/update/uninstall suite plus a real
  start/ingest/search/reinstall/stop smoke test on `windows-latest` under PowerShell 5.1
  and 7; the release workflow publishes the zip and installs the published asset on
  Windows. The Windows installer only accepts `https://`/`file://` release bases, caps
  archive size/entry count, rejects Windows path aliases and reserved device names, and
  fails closed when configuration, data or logs cannot be restricted to the current user
  and `SYSTEM`.

## [0.2.0] - 2026-12-07

### Added

- Native installer for Linux and macOS: `curl -fsSL .../install/install.sh | bash` resolves a
  published release, verifies its SHA-256, separates program/config/data/logs, generates an
  MCP token, installs a systemd user unit or LaunchAgent and supports `--system`,
  `--no-service`, `--no-start`, `--install-java` and `--dry-run`. Program versions live in
  `<prefix>/versions/<v>` behind a `current` symlink.
- `rag-mcp` CLI: `start`, `stop`, `restart`, `status`, `logs`, `doctor`, `backup`,
  `update`, `uninstall`, `config`, `version`, `connect`, `ingest` and `init`. Updates take a
  full pre-update backup, run `doctor`, restart and roll back on failure; uninstall keeps
  data/config unless `--purge --yes` is given.
- Release packaging (`scripts/package-release.sh`) with a deterministic tarball, checksum
  and a generated Homebrew formula (`Formula/rag-mcp.rb`); CI tests the installer on Ubuntu
  and macOS and smoke-installs both the local and the published release asset.
- Full backup bundle: database **and** raw originals plus `manifest.json` with per-file
  checksums, `--kb.mode=verify-backup` and `--kb.mode=restore` with a pre-restore copy,
  automatic rollback and Lucene invalidation. `scripts/kb-backup.sh` and
  `scripts/kb-verify-restore.sh` use the new format (legacy DB-only bundles still drill).
- `--kb.mode=version`: lock-free version query for the CLI and installer.
- `ConfigDiagnostics` in `doctor`: unsafe MCP exposure, short tokens, plaintext admin
  passwords, non-writable/world-writable `KB_HOME` and H2-over-Derby findings.
- Documentation: `INSTALL.md`, `UPGRADING.md`, `BACKUP.md`, `CONFIGURATION.md`,
  `TROUBLESHOOTING.md`, `SECURITY.md`, `MCP-TOOLS.md`, `PRIVACY.md`, plus a reworked
  README entry point and doc hub.
- MCP discoverability: dependency-free `scripts/mcp-probe.py`, live
  `scripts/mcp-contract.sh`, and `scripts/render-server-json.sh` for an MCP Registry
  remote listing. The contract proves six tools and all four annotation hints.
- The MCP HTTP transport is stateless, so directory scanners can send `tools/list`
  without retaining `Mcp-Session-Id`. `/privacy`, `/terms` and
  `/.well-known/oauth-protected-resource` are served for submission checks; the
  volatile read-only tools (`kb_search`, `kb_stats`, `kb_health`) now declare
  `idempotentHint:false` to match their timing/cache payloads.

### Changed

- `SearchService` delegates all answerability decisions to `AnswerabilityGate`; retrieval,
  paging, cache coalescing, query log and stage timings stay in the service.
- `LuceneSearchIndex` delegates post-fusion multipliers to `LuceneBoostPolicy`.
- `StructureAwareChunker` delegates catalogue/boilerplate/heading predicates to
  `CatalogStructure`.
- `DatabaseBootstrap` records an ordered, idempotent `MigrationStep` history instead of a
  single high-water row; fresh and upgraded databases record every applied version once.
- `KB_LOG_FILE` is honoured by the pre-Spring runtime, so packaged installs keep logs in
  the state directory instead of `KB_HOME/logs`.
- `--kb.mode=export` bundles now include `raw/` when present; the offline import replaces
  the raw tree together with the database and keeps the previous one under `pre-import-*`.
- `backup`/`export` refuse an existing target instead of overwriting a previous backup.

### Security

- An empty `KB_MCP_TOKEN` on a non-loopback bind is now a **startup error**; the explicit
  opt-out is `kb.mcp.allow-unauthenticated=true`. The token filter hashes both sides and
  compares with `MessageDigest.isEqual`; blank tokens disable the filter only where the
  guard allows it.
- Installer paths are owner-only; `application.yml`, `install.env`, `mcp-token` and
  `mcp.env` are `0600`. Backups are created owner-only and contain the full corpus.
- The admin UI still refuses to start without a credential and reports plaintext passwords
  as a doctor warning.

### Fixed

- H2 batch metadata: `BatchRepositoryConfiguration` now recognises H2's
  `BATCH_*_SEQ` sequences instead of falling back to the legacy Derby names. A real
  H2 ingestion and restore drill pass.
- Repeated installs and updates switch the `current` symlink correctly instead of moving a
  temporary symlink into the old version directory.
- A refused `uninstall --purge` no longer removes the program before asking for
  confirmation.
- Full backups no longer lose raw originals, so a restore keeps PDF/page endpoints
  resolvable.


- Screenshots of the dashboard, search, document reader and mobile shell under
  `docs/images/`, embedded in the README.
- `scripts/demo.sh`: one command that builds the jar if needed, creates a demo home,
  ingests the bundled pages and serves them on a configurable port.
- The bundled demo corpus is English, matching the public documentation.
- `DOC_DIR`: a directory source for mixed folders (PDF, HTML, Markdown, AsciiDoc). The
  extension table is centralised in `ingest/DocumentTypes`, so a new document type is one
  table entry plus one parser bean.
- Example sources and gold sets for developer documentation: PostgreSQL manual
  (`examples/postgresql.yml`, 19 questions, 1.000 / 0.868) and Docker docs
  (`examples/docker-docs.yml`, 17 questions, 1.000 / 1.000).
- Product-scoped canonical query rules for PostgreSQL and Docker, mapping everyday wording
  ("execution plan", "running queries", "back up a database") to the manual's terms.
- Home Assistant: the existing 14-question gold set was measured for the first time
  (0.571 recall / 0.393 MRR on the full site); the duplicate core-docs source from the
  pilot was removed again.
- Home Assistant ranking: **0.571 / 0.393 → 1.000 / 0.821**. The product uses the OR BM25
  operator, product-scoped title/section anchors for the canonical page and section,
  `rrf-bm25-weights.home-assistant: 10.0` and a per-document cap of 6. One gold heading
  ("Examples" → "YAML example") was stale.
- TypeScript handbook source (`examples/typescript-handbook.yml`, CC-BY-4.0) with a
  15-question gold set: 1.000 recall / 0.956 MRR.
- `SITE_CRAWL`: a same-origin, robots-aware crawler for sitemap-less documentation sites
  (`maxDepth`, `maxPages`, include/exclude globs).
- JUnit (`examples/junit.yml`, EPL-2.0, 12 questions, 1.000 / 0.778) and Maven
  (`examples/maven.yml`, Apache-2.0, 12 questions, 1.000 / 0.833) sources.
- Clean Code source (`examples/clean-code.yml`, locally supplied PDF, 14 questions) with a
  `clean-code` product profile; **1.000 / 0.833**.
- Kubernetes concepts (`examples/kubernetes.yml`, CC-BY-4.0, `docs/concepts/**`, 189 pages,
  13 questions, 1.000 / 0.846) and the Gradle user guide (`examples/gradle.yml`,
  Apache-2.0, `current/userguide/**`, 339 pages, 13 questions, 1.000 / 0.817).
- Product-scoped title anchors for the Gradle detail pages and the Kubernetes concept
  overviews, plus a Maven "Installation" term anchor.

### Changed

- Configurable file types (`kb.ingest.document-types`): `.txt`, `.log` and similar text
  formats work without Java via the new `PlainTextParser` and `DocumentTypeRegistry`.
  An unknown parser name fails at startup with a clear message.
- Product search profiles (`kb.products.<name>`): BM25 operator, fusion weight, per-document
  chunk cap, title/heading anchors and canonical rules are now configuration instead of
  Java. Maven and Docker are migrated as the measured reference; a product without a profile
  keeps the defaults, so custom sources work without tuning. See `docs/USAGE.md`.

- Page/section anchors for PostgreSQL, Docker, JUnit and TypeScript:
  PostgreSQL 0.681 → **0.868**, Docker 0.744 → **1.000**, JUnit 0.778 → **1.000**,
  TypeScript 0.791 → **0.956**. Docker's volume anchor is skipped for bind-mount questions;
  the JUnit conditional question anchors the user-guide section, not the identically named
  extension page. `rrf-bm25-weights.junit: 3.0`.
- Two gold headings were stale and are fixed: JUnit/TypeScript "JS Programmers" →
  "JavaScript Programmers", Home Assistant "Examples" → "YAML example".

- The README now opens with what the tool is, who it fits — and who it does not — plus a
  two-command quick start, before the reference material.
- README and SOURCES describe the generic document path first; IBM and Spring presets are
  examples. The screenshots use Apache-2.0 Spring content instead of copyrighted IBM
  passages.

### Changed

- Maven concept questions now rank the "Introduction to ..." guides first: 0.592 → 0.833
  MRR at recall 1.000, via title/heading anchors, gold headings aligned to the real page
  sections and `rrf-bm25-weights.maven: 1.5`. Docker uses the same weight (0.710 → 0.744).
- Gradle gold targets were curated from landing pages to the detail pages that actually
  answer the question; the remaining rank-2 cases are documented in `docs/SOURCES.md`.

### Fixed

- Spring Batch 6's resourceless default repository dropped every new ingest execution
  (ids restarted at 1, history, `kb_ingest_status` and stale-execution recovery were empty).
  An explicit JDBC `JobRepository` over the Derby/H2 DataSource restores persistence; the
  existing `BATCH_JOB_SEQ` incrementer names keep the old history usable.
- `status`/`kb_health` reported the opt-in scheduler's state as `last_ingest_status`;
  a completed `batch` or `kb_ingest` run still showed `NEVER_RUN` after a restart. The
  scheduler keys are now `scheduler_last_*`, and `last_ingest_*` comes from the latest
  Spring Batch execution (status, start/finish, source, exit description).
- The search page shows the retrieval duration instead of a timestamp.
- PostgreSQL retrieval: recall 0.737 → 1.000 and MRR 0.379 → 0.707 on the new gold set
  (same index, hybrid, top 10). The fixes are the canonical rules, skipping the IBM
  identifier MUST for PostgreSQL and an exact boost for five-character SQLSTATE codes;
  IBM, Spring and Docker rankings are unchanged.
- A finished ingest stops its elapsed clock instead of growing with every page view.

## [0.1.0] - 2026-12-05

First public release of `kb`, a local knowledge base with verifiable citations for LLM
clients.

- Ingestion via Spring Batch from Git, HTML/PDF directories, Confluence, IBM Docs, IBM PDF
  manuals and sitemaps, with SHA-256/ETag idempotency, deletion detection and an ingest
  digest.
- Derby as the default system of record (schema 8), optional H2, Apache Lucene as the
  derived index.
- Search modes `keyword`, `vector`, `hybrid` and `deep`, RRF fusion, heading rerank, MMR,
  product filters and a measured answerability gate.
- MCP server with `kb_search`, `kb_get_document`, `kb_list_documents`, `kb_list_sources`,
  `kb_stats`, `kb_health` and the guarded `kb_ingest`.
- Read-only web UI with dashboard, search, document reader, page-wise PDF viewer, source
  viewer with line numbers and an optional admin console.
- PDF layout extraction (two-column, tables, COBOL syntax blocks, vector diagrams) and
  pre-rendered chunk presentation.
- Docker image (non-root, `/data` volume, healthcheck) and Compose setup.
- Apache-2.0 license; IBM texts remain local and are not redistributed.
### Added

- Community and security files: `CONTRIBUTING.md`, `SECURITY.md`, `CODE_OF_CONDUCT.md`,
  issue forms, pull request template, `CODEOWNERS`, `.editorconfig`, `.gitattributes` and
  `.env.example`.
- CI guard rails: documentation anchor check, eval-fixture drift check, documented test
  count check, ShellCheck and Actionlint jobs, and an image build with a container smoke
  test.
- `Release` workflow for `v*` tags (Jar + SHA-256 + generated notes) and a nightly ONNX
  workflow with cached models.
- Dependabot for Maven, GitHub Actions and Docker, plus a dependency-review job on pull
  requests.
- PMD 7 as a `verify` gate with a curated ruleset (`config/pmd/ruleset.xml`), including
  priority-1/2 findings only, documented suppressions and a fast local command.
- `scripts/check-anchors.sh`, `scripts/check-eval-fixtures.sh`,
  `scripts/check-test-count.sh`, `scripts/download-test-models.sh`.

### Changed

- CI runs one `mvn -B -ntp verify` instead of `mvn test` plus a second packaging run, and
  uploads the tested Jar with a checksum.
- **Spring Boot 4.2, Spring Batch 6 and Jackson 3.** Batch types moved (job/step/listener
  packages, `infrastructure` for item and repeat support), `JobExecution` now requires a
  `JobInstance`, `JobParameters` exposes `getString(name, default)`, and Jackson runs on
  `tools.jackson` with builder-configured mappers. `spring.batch.jdbc.initialize-schema`
  is gone; the Batch schema is still created by `DatabaseBootstrap`.
- Admin login rotates the session id explicitly, because Spring Security 7 no longer does
  it for this chain.
- The MCP server info, eval reports and snapshots read the version from the build instead
  of a hard-coded string.
- `docs/DOCKER.md` describes the registry deployment as an optional extension instead of
  implying an existing push workflow.

### Fixed

- Stale `AGENTS.md#dokumentation` anchor in `PLAN.md` left over from the documentation
  translation.
- The read-only pages no longer echo internal exception text; search, statistics and job
  history show a stable hint and the details go to `KB_HOME/logs/kb.log`.
- The camelCase pattern used by the answerability gate uses possessive quantifiers, so a
  crafted query cannot make it backtrack (CodeQL `java/redos`).
