---
status: active
updated: 2026-12-13
supersedes: []
---

# Sources and connectors

**See also:** [Documentation hub](README.md) · [USAGE.md](USAGE.md) · [PLAN.md §6.3](../PLAN.md#63-quellen-connectoren)

## Overview

| Source | `kind` | Access | Change detection | License/use case |
|---|---|---|---|---|
| Git repository | `GIT_REPO` | JGit clone over HTTPS | commit + content hash | public repos, e.g. Spring docs (Apache-2.0) |
| HTML directory | `HTML_DIR` | local file system | content hash | internal manuals, IBM offline export |
| PDF directory | `PDF_DIR` | local file system | content hash | IBM PDFs, internal manuals |
| Confluence | `CONFLUENCE` | REST v1 | CQL/conditional GET + ID sweep | internal spaces, PAT/basic |
| IBM Docs | `IBM_DOCS` | sitemap + HTML | `lastmod`/HTTP validators | public IBM docs, respect bot rules |
| Public web docs | `PUBLIC_WEB` | sitemap + HTML/PDF | `lastmod`/HTTP validators | public doc sites, respect bot/license rules |
| Site without sitemap | `SITE_CRAWL` | same-origin link crawl | URL set + content hash | small documentation sites, respect robots.txt |

Sources are registered under `kb.sources[]`. **`name` is globally unique** and the key for
`--kb.source`, admin jobs, MCP (`kb_list_sources`, `kb_stats`) and eval; the storage
identity stays `(kind, name)`. Derby is the runtime source of truth; YAML is
bootstrap only. Runtime changes to an existing source are **not** overwritten on the next
start.

- A YAML entry whose `name` already exists with a **different** `kind` is skipped with a
  WARN ("cannot be registered as … skipping application.yml entry"). The existing row stays
  unchanged.
- The admin UI rejects any name that is already taken when **creating** a source,
  regardless of the `kind`; `kind` and `name` of an existing source are immutable.
- Legacy data with a duplicate name makes `findByName` fail with "Source name '…' is not
  unique (ids …)". Cleanup:
  [OPERATIONS.md § Cleaning up a duplicate source name](OPERATIONS.md#cleaning-up-a-duplicate-source-name).

## Crawling sitemap-less sites (`SITE_CRAWL`)

Some documentation sites have no sitemap. `SITE_CRAWL` starts at `baseUri`, follows
same-origin links up to `maxDepth` (default 3) and stops at `maxPages` (default 500);
`includeGlobs`/`excludeGlobs` filter the path, and `robots.txt` `Disallow` rules for
`User-agent: *` are honoured.

```yaml
- kind: SITE_CRAWL
  name: junit
  baseUri: https://docs.junit.org/6.1.3/overview.html
  licenseTag: EPL-2.0
  configJson: >-
    {"product":"junit","version":"6.1.3","lang":"en",
     "requestDelayMs":150,"maxDepth":2,"maxPages":200,
     "includeGlobs":["6.1.3/**"],
     "excludeGlobs":["6.1.3/_exports/**","6.1.3/api/**"]}
```

Discovery fetches every page once to read its links; the ingest step fetches them again.
Keep the scope small and the delay polite. Link resolution deliberately ignores
`<base href>` (single-page exports point it at the site root, which would derail the crawl),
and cross-origin redirects are refused like for `PUBLIC_WEB`.

## Recommended developer documentation

Selection criteria: the license allows local use, an existing parser handles the format, and
the corpus stays small enough for CPU embeddings on a laptop. The measured values are
hybrid, top 10, product filter. The IBM and Spring Boot reference rows are the long-standing
sets measured on the 2026-12-05 index (6,026 documents, ~98k chunks); the per-product rows
were re-measured on 2026-12-13 after the eval-set extension on the current index (97,313
chunks / 6,243 documents, corpus fingerprint
`97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`).
Do not compare values across those two corpora.

| Source | License | Ingest via | Scope | Recall@10 / MRR@10 |
|---|---|---|---|---|
| Docker docs | Apache-2.0 | `PUBLIC_WEB` + sitemap | `engine/**`, `compose/**`, `build/**`; 303 pages / 4,086 chunks | **1.000 / 0.942** |
| Spring Boot reference | Apache-2.0 | `GIT_REPO` (Antora) | 33 questions | 0.970 / 0.843 |
| Spring Batch reference | Apache-2.0 | `GIT_REPO` (Antora) | 23 questions | **1.000 / 0.965** |
| IBM manuals | IBM_COPYRIGHT | `PDF_DIR` | 162 questions | 0.969 / 0.852 |
| PostgreSQL manual | PostgreSQL License | `PUBLIC_WEB` + sitemap | `docs/current/**`; 1,155 pages / 9,886 chunks | **1.000 / 0.850** |
| Home Assistant | CC-BY-NC-SA-4.0 | `GIT_REPO` | full site, ~3,600 pages; 20 questions across docs, integrations, actions, triggers and dashboards | **1.000 / 0.744** |
| TypeScript handbook | CC-BY-4.0 | `GIT_REPO` | handbook-v2, get-started, reference; 37 pages / 564 chunks | **1.000 / 0.883** |
| JUnit guide | EPL-2.0 | `SITE_CRAWL` | docs.junit.org 6.1.3, 65 pages | **1.000 / 0.950** |
| Maven docs | Apache-2.0 | `SITE_CRAWL` | guides + root pages, 126 pages | **1.000 / 0.800** |
| Kubernetes concepts | CC-BY-4.0 | `PUBLIC_WEB` + sitemap | `docs/concepts/**`, 189 pages | **1.000 / 0.817** |
| Gradle user guide | Apache-2.0 | `PUBLIC_WEB` + sitemap | `current/userguide/**`, 339 pages | **1.000 / 0.738** |
| Clean Code (book) | copyrighted, local copy | `PDF_DIR` | `documents/clean-code.pdf`, 782 chunks; not in the repository | **1.000 / 0.850** |

Examples: [`examples/docker-docs.yml`](../examples/docker-docs.yml),
[`examples/postgresql.yml`](../examples/postgresql.yml),
[`examples/kubernetes.yml`](../examples/kubernetes.yml),
[`examples/gradle.yml`](../examples/gradle.yml); gold sets:
`questions-docker.yaml`, `questions-postgresql.yaml`, `questions-kubernetes.yaml`,
`questions-gradle.yaml`.

The twelve `questions-*-coverage.yaml` sets (`clean-code`, `db2-zos`, `docker`, `gradle`,
`hlasm`, `home-assistant`, `junit`, `kubernetes`, `maven`, `postgresql`, `spring-batch`,
`typescript`) are **coverage-only, not re-measured**: 20 questions each (10 tune / 10
validate) to make every product optimizer-eligible. They do not replace the measured
benchmark sets above and do not change any published recall/MRR value.

On 2026-12-13 the canonical per-product sets were extended to 10 tune / 10 validate by
appending 52 curated questions (`clean-code` 6, `docker` 3, `gradle` 7, `home-assistant`
6, `junit` 8, `kubernetes` 7, `maven` 8, `postgresql` 1, `spring-batch` 1, `typescript`
5). Every new question was validated against the live corpus (top-10 hybrid hit in the
declared section, declared terms present, exactly one active target document), and the
per-product rows in the table above were re-measured afterwards. The IBM and Spring Boot
rows were not part of the extension and keep their 2026-12-05 values.

### What the first measurement showed

- **Extraction is not the main problem.** The PostgreSQL `EXPLAIN` page arrives complete
  (12 chunks, "execution plan" present) and the error-code appendix contains `23505`.
- **Reference pages lose against tutorial prose.** "How do I see the execution plan?" used
  to rank *How Parallel Query Works* above the `EXPLAIN` command page, because the question
  never names the command. Product-scoped canonical rules in `QueryExpander` map "execution
  plan" → `EXPLAIN`, "running queries" → `pg_stat_activity`, "back up a database" →
  `pg_dump`, "tune autovacuum" → `autovacuum_vacuum_threshold`, and similar phrases.
- **The IBM identifier rule hid the SQLSTATE catalog.** `SQLSTATE 23505` was extracted as an
  exact identifier and required as a `MUST`; the catalog table cannot carry that posting, so
  only prose pages matched. PostgreSQL queries now skip that rule, and a five-character code
  (`23505`, `40P01`) gets an exact body boost — the catalog is found.
- **A blanket title/heading boost is not the answer.** Raising `title-boost` to 8 and
  `heading-boost` to 6 *lowered* PostgreSQL from 0.842/0.599 to 0.789/0.553; the reference
  page would need the query term, not a stronger title weight.
- **Gold targets matter.** The MVCC question pointed at the chapter landing page while the
  answer is on 13.1 Introduction; correcting the target removed a false miss.
- **Result:** PostgreSQL **0.737/0.379 → 1.000/0.868** (recall/MRR); the same-index
  reference sets stay at IBM 0.969/0.852 and Spring Boot 0.970/0.843. The last PostgreSQL
  gains came from page anchors: the error-code appendix ("error codes"), the `EXPLAIN`
  command page, `pg_total_relation_size` for relation sizes, and a German
  "Ausführungsplan" rule that appends `EXPLAIN`.
- **Sitemap-less sites work with the crawler.** JUnit reaches **1.000 / 0.778** on 65 pages.
  Maven reached **1.000 / 0.833** after three levers: product-scoped title/heading anchors
  for the "Introduction to ..." guides ("Installation" is the real `install.html` title,
  not "Installing Apache Maven"), gold headings aligned with the real page sections, and
  `rrf-bm25-weights.maven: 1.5` (BM25 0.750 → 0.833; 2.0 was worse at 0.819).
- **Docker's overview pages lose to their child pages.** "Network drivers" lost to
  "Overlay network driver", "Volumes" to "Docker volume plugins", "Select a storage driver"
  to the Windows driver, "How Compose works" to the Model Runner how-to. Title anchors for
  the overview pages took Docker from 0.744 to **1.000 / 1.000**. One guard keeps the
  volume anchor from stealing the bind-mount question, which also mentions a volume.
- **JUnit has two pages named "Conditional Test Execution"** (the user guide and the
  extension model). The OS question now anchors the user-guide section
  "Operating System and Architecture Conditions"; assertions, lifecycle, tagging and
  extension interception get title anchors, and `rrf-bm25-weights.junit: 3.0` keeps the
  BM25 rank-1 chapter ahead of a vector-favoured section page: **0.778 → 1.000**.
- **TypeScript's migration gold heading was stale.** The page is "TypeScript for JavaScript
  Programmers", not "JS Programmers"; with that fix and an `enums` title anchor TypeScript
  reaches **1.000 / 0.956** (the enums question still ranks 3).
- **Gradle's guide pages are landing pages plus detail pages.** Four gold questions
  pointed at a landing page (or a 240-character "Untitled" stub); the actual answer sits on
  `writing_tasks_intermediate`, `declaring_dependencies`, `multi_project_builds_intermediate`
  or `plugins_intermediate`. After curating the targets and adding title anchors for the
  detail pages, Gradle reaches **1.000 / 0.817**. The lifecycle and dependency questions
  stay at rank 2 (the user manual cover page and "Declaring Dependencies" win) — small,
  documented residue.
- **Kubernetes concepts work out of the box.** `docs/concepts/**` is 189 pages;
  **1.000 / 0.846**. The definition question needed one anchor: the glossary filter reduces
  "Was ist ein Pod in Kubernetes?" to "Pod Kubernetes?", which no English question-word
  anchor matches, so the rule also recognises that short content-only form. The English
  "What is a Pod?" variant still ranks 6th: the AND query requires the literal "what" in a
  chunk, which the overview page carries in its heading but not in every body chunk.
- **TypeScript is healthy:** 0.933 recall / 0.791 MRR on 15 questions. The only miss is the
  sibling page "TypeScript for the New Programmer" for the migration question — gold
  curation, not extraction.
- **Home Assistant was a query-shape problem, not a corpus problem.** The 14-question set
  covers `_docs`, `_integrations`, `_actions`, `_triggers`, `_dashboards`,
  `_building_blocks` and `_faq`; parsed chunks are clean. First run: **0.571 / 0.393**.
  Three levers took it to **1.000 / 0.821**:
  - the product now uses the **OR** BM25 operator (like IBM): questions like "How do I get
    started with automations in Home Assistant?" contain first-person function words that
    make an AND query match almost nothing, so only the vector branch carried the result;
  - **title and section anchors** name the canonical page (`mqtt`, `hue`, `Turn on light`,
    `Entities card`, `Choose`, `Energy cards`, `State changed`, `Understanding automations`)
    and the section that answers the question (`Options in YAML`, `Setting up a broker`,
    `Targets of the trigger`, `Options for entities`, `states are always strings`,
    `YAML example`);
  - `rrf-bm25-weights.home-assistant: 10.0` and `max-chunks-per-doc-by-product.home-assistant: 6`.
    The multilingual embedding adds noise on these short keyword-dense pages; MRR went
    0.393 → 0.714 (weight 5) → 0.821 (weight 10), recall 1.000 throughout.
- **A core-docs path boost was measured and rejected.** Boosting `source/_docs` chunks for
  `product=home-assistant` left recall at 0.571 and *lowered* MRR (0.393 → 0.296): the wrong
  *core* page still wins. The lever was the BM25 operator plus page/section anchors, not a
  path weight.
- **Clean Code is a single book, not a site.** One PDF document with 782 chunks and a
  deep outline (chapters and sub-sections). The default two-chunks-per-document cap could
  therefore never surface more than two sections; the `clean-code` profile uses the OR
  operator, `max-chunks-per-doc: 12` and `rrf-bm25-weight: 2.0`, which takes it to
  **1.000 / 0.833**. The PDF stays under `documents/` and is not versioned; the source is
  registered with `licenseTag: COPYRIGHTED`.
- **One gold heading was stale.** "What does a choose building block example look like?"
  pointed at a heading "Examples" that the page does not have; the example block is under
  "YAML example". After the fix the question ranks 2.
- **One huge table chunk is still weak for bare lookups.** The error-code appendix is a
  single ~9.8k-character chunk; a bare `23505` search puts it 4th. Table-aware chunking is
  the next extraction improvement.
- **Multi-page topics need curated gold.** "Install Docker Engine" also matches the Rocky
  Linux page, and "How does MVCC work?" matches the chapter introduction rather than the
  chapter page; the strict single-target match scores those as misses although the answer is
  right. The Spring/IBM sets were curated for this — the new sets need the same pass.
- **Adding corpora perturbs the old ones slightly.** On the larger index IBM moved
  0.981 → 0.975 and Spring MRR 0.859 → 0.843. Per-product filters keep most of the quality;
  watch the release gate when adding large sources.

### Candidates and their blockers

| Source | Status | Blocker |
|---|---|---|
| JUnit 5 user guide | not ingested | no sitemap; the guide is paginated HTML — needs a small crawler |
| Maven site | not ingested | no sitemap; site sources are APT, not Markdown |
| Kubernetes docs | ingested (`examples/kubernetes.yml`) | concepts-only scope; `tasks/**` and `tutorials/**` are the next scope |
| Gradle docs | ingested (`examples/gradle.yml`) | landing/detail pages need curated gold; see above |
| TypeScript handbook | ingested (`examples/typescript-handbook.yml`) | frontier noise was not an issue; gold headings needed a pass |
| MDN | out of scope for a laptop | very large, CC-BY-SA; filter one area if needed |
| "Clean Code" (book) | ingested from a locally supplied copy | copyrighted; the PDF stays in `documents/` (not versioned), marked `COPYRIGHTED`, and must not be redistributed |
| PMD rule docs | not a corpus | generated documentation, not a usable Markdown source |

### Next steps, by expected impact

1. **Table-aware chunking** so individual codes and parameter rows are retrievable
   (the remaining bare-lookup gap; needs a full rescan and re-measurement).
2. **Title/heading boosts per product** — measured as harmful when applied blanket, so only
   as a targeted, product-scoped experiment.
3. **Curate the new gold sets** (accept the install hub *and* the distro pages, chapter vs.
   intro) before drawing conclusions from small deltas.
4. **A small crawler** for sitemap-less sites (JUnit, Maven).

## Shared fields

```yaml
kb:
  sources:
    - kind: PDF_DIR
      name: ibm-db2
      baseUri: $KB_HOME/ibm/db2
      licenseTag: IBM_COPYRIGHT
      enabled: true
      configJson: >-
        {"product":"db2-luw","version":"11.5","lang":"en","recursive":true}
```

| Field | Required | Meaning |
|---|---|---|
| `kind` | yes | `GIT_REPO`, `HTML_DIR`, `PDF_DIR`, `CONFLUENCE`, `IBM_DOCS`, `PUBLIC_WEB` |
| `name` | yes | globally unique, e.g. `ibm-db2`; key for `--kb.source`, admin jobs, MCP and eval |
| `baseUri` | yes | directory, repo URL or Confluence base |
| `licenseTag` | yes | `APACHE2`, `IBM_COPYRIGHT`, `COMPANY_INTERNAL`, … |
| `enabled` | no | default `true`; disabled sources are not ingested |
| `configJson` | no | source-specific options (product, language, auth reference) |

`configJson` holds **no secrets**. Tokens come from the environment or system properties.

### Displaying `baseUri`

`baseUri` may carry user info, tokens in the query or a fragment (for example in git
remotes). Public views therefore show only scheme, host, port and path:

- The dashboard (public) and the MCP tools `kb_list_sources`/`kb_stats` render `base_uri`
  through `UrlRedaction.safe` — **without** user info, query and fragment.
- The admin UI shows and stores the full value; the edit form must not write it back
  redacted.

## Git-Repository

```yaml
- kind: GIT_REPO
  name: spring-boot-docs
  baseUri: https://github.com/spring-projects/spring-boot
  licenseTag: APACHE2
  configJson: >-
    {"ref":"main","subdir":"documentation/spring-boot-docs/src/docs/antora",
     "includeGlob":"*.adoc","product":"spring-boot","lang":"en"}
```

| Field | Default | Meaning |
|---|---|---|
| `ref` | `main` | branch or tag |
| `subdir` | `""` | subdirectory inside the repo |
| `includeGlob` | `*` | single glob (fallback while `includeGlobs` is empty) |
| `excludeGlob` | `""` | single exclusion (fallback) |
| `includeGlobs` | `[]` | JSON array of several include globs; wins over `includeGlob` |
| `excludeGlobs` | `[]` | JSON array of several exclude globs; wins over `excludeGlob` |
| `shallow` | `true` | shallow clone/fetch |
| `update` | `true` | `false` = use the existing checkout offline |

The checkout lives under `data/repos/<kind>-<name>`. With `update=true` new commits are
picked up; files deleted in the repo are detected as `DELETED`. Skipped by default:
`partials`, `examples`, `attachments`, `assets`, `.git`, `node_modules`, `build`, `target`.

**Glob semantics (git):** a glob containing `/` matches the checkout-relative path
**including** `subdir`; a glob without `/` matches only the file name. `*` therefore means
"every file", nested ones included. `includeGlobs`/`excludeGlobs` are JSON arrays; the
singular fields stay backward compatible and apply only while the list is empty.
`excludeGlobs` shrinks the **index**, not the checkout.

**Markdown:** the parser reads YAML front matter; `title` is added as an H1 when the body
contains no H1. Liquid/Jekyll tags are preprocessed: callouts, `details` and
`configuration` become Markdown or a fenced `yaml` block, `include` and unknown tags are
removed. **Changes to the Markdown parser change chunk text and hashes:** existing Markdown
sources then need `--kb.full-rescan=true`; `rebuild-index` does not re-parse.

**Includes:** `AsciiDocParser` resolves local includes for directory and git sources:
relative and repo-relative paths plus Antora `partial$`/`example$`/`page$` IDs,
including component-qualified targets such as `reference:partial$dockerfile`. Remote
includes and attribute-based targets stay unresolved, and include attributes
(`tags=`, `lines=`) are ignored — the whole file is included. Resolution is bounded by
depth (8) and size (8 MB) and never leaves the source root. **Changes to include
handling change chunk text and hashes:** existing AsciiDoc sources then need
`--kb.full-rescan=true`; `rebuild-index` does not re-parse.

## Pinning versions

Branch refs such as `main` or `6.0.x` move with every upstream commit. An ingest at a
different point in time therefore yields different texts even though `version` in
`configJson` does not change — the corpus drifts silently. Release tags are immutable and
make the corpus reproducible.

Example (Spring, verified tags in `examples/`):

| Source | `ref` | `version` |
|---|---|---|
| `spring-boot-docs` | `v4.0.9` | `4.0` |
| `spring-batch-docs` | `v6.0.6` | `6.0` |

`ref` may be a branch **or** a tag. The connector clones shallow directly onto the tag
(lightweight and annotated tags) and updates existing checkouts via fetch/reset; a moved
tag is overwritten in the process. `subdir`, `includeGlob(s)` and `excludeGlob(s)` stay
unchanged.

### New source / fresh installation

Set `ref` and `version` in the YAML (template: `examples/spring-boot-docs.yml`) and start
the source as usual. `SourceRegistrar` creates the row because it does not exist yet:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.full-rescan=true
```

`init` only creates the home layout and the config template, no source rows.

### Switching an existing source

`kb.sources[]` is **bootstrap-only**: if `(kind, name)` already exists in Derby, YAML
changes to that source are ignored (log: "keeping the Derby row as authoritative").
Two ways:

1. **Admin UI** (recommended): `KB_ADMIN_ENABLED=true`, edit the source, change
   `ref`/`version` in the `configJson`. `kind` and `name` are immutable.
2. **New source name** (e.g. `spring-boot-docs-409`) if the history should stay separate;
   then disable the old source or set its documents to `DELETED`.

Then re-ingest. A parser/chunker change is not required, but the full rescan bypasses the
SHA-256 skip and writes the changed `version` into the documents:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.source=spring-boot-docs --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8
```

The lock applies per `KB_HOME`: stop `serve` first.

### `spring-boot-docs`: `main` → `v4.0.9`

`examples/spring-boot-docs.yml` already pins `spring-boot-docs` to `v4.0.9`; the existing
Derby row may still carry `"ref":"main"` if the source was created before the pin.
`spring-boot-howto`, by contrast, already reads `v4.0.9`, so the same page title comes from
two states (see [Duplicates](#duplicates)).

1. Stop `serve` (lock per `KB_HOME`).
2. Open the admin UI with `KB_ADMIN_ENABLED=true`, edit the source `spring-boot-docs` and
   replace `"ref":"main"` with `"ref":"v4.0.9"` in the `configJson`. `kind` and `name` are
   immutable.
3. Re-ingest only this source completely:

   ```bash
   KB_HOME=./data java -jar target/kb.jar \
     --kb.mode=batch --kb.source=spring-boot-docs --kb.full-rescan=true \
     --kb.embedding.threads=2 --kb.embedding.batch-size=8
   ```

4. Verify: `kb_list_sources` shows `["4.0"]` for both `spring-boot-docs` and
   `spring-boot-howto`; then run the duplicate report.

Changing `examples/spring-boot-docs.yml` alone has **no** effect: `kb.sources[]` is
bootstrap-only, and for an existing `(kind, name)` row Derby stays authoritative
(log: "keeping the Derby row as authoritative"). The YAML applies only to new installations
and new source names.

### Verifying

- `kb_list_sources` shows `versions` per source, e.g. `["4.0"]`, sorted. Mixed lists such as
  `["11.5","12"]` are a drift hint. `kb_stats` carries the same field.
- `--kb.mode=doctor` checks Derby/Lucene consistency (exit 0 = READY, 1 = DEGRADED,
  2 = DOWN).
- `--kb.mode=preview --kb.source=<name> --kb.limit=2` shows the first chunks of the pinned
  state without writing.

### Missing IBM manuals (operator input required)

The PDFs are not part of the repo and are not fetched from here. For a complete IBM corpus
the following are missing according to the corpus comparison:

- [ ] z/OS JCL Reference
- [ ] CICS Messages & Codes
- [ ] DB2 Utilities
- [ ] COBOL Language Reference (v6.4)

Obtain them through the licensed IBM access, store them under `data/ibm/<product>/`, and
register them as `PDF_DIR` with `licenseTag: IBM_COPYRIGHT`; do not redistribute.

## Duplicates

Reference and how-to pages often carry the same title, for example "AOT Cache" from
`reference/pages/packaging/aot-cache.adoc` and `how-to/pages/aot-cache.adoc`. The report is
read-only:

```bash
# stop serve first: the lock applies per KB_HOME
KB_HOME=./data java -jar target/kb.jar --kb.mode=duplicate-report
```

It groups ACTIVE documents by normalised title (`LOWER(TRIM(title))`), lists ID, title,
source, version, URI, chunk count and the hash of the first chunk per duplicate, and writes
`${kb.home}/eval/duplicate-report.md`. Stdout carries the totals (groups, documents,
identical and differing pairs). The mode deletes and changes nothing.

Rule after the review:

- **Identical content hash** (same first chunk): cross-source dedup. Keep the
  version-pinned document (`v4.0.9`), remove the `main` copy.
- **Differing content hash**: check both texts, then keep the version-pinned document and
  remove the `main` copy after review.

"Remove" means `status=DISABLED` (chunks stay) or `DELETED`, followed by
`--kb.mode=rebuild-index`. The report is the evidence: remove nothing without a report.

## HTML and PDF directories

```yaml
- kind: PDF_DIR
  name: interne-pdfs
  baseUri: $KB_HOME/handbuecher/pdf
  licenseTag: COMPANY_INTERNAL
  configJson: '{"product":"internal","version":"2026","lang":"de","recursive":true}'
```

- `recursive` reads subdirectories.
- `includeGlobs`/`excludeGlobs` (JSON arrays) filter several patterns; only the **file name**
  is matched. The singular fields `includeGlob`/`excludeGlob` remain as fallback.
- PDF: PDFBox 3, `setSortByPosition(true)`; outline/bookmarks become the heading path,
  otherwise `Page N`. Scans with < 100 non-whitespace characters per page are skipped
  without OCR.
- HTML: jsoup with selector `article`, `main`, `[role=main]`; boilerplate is removed.
- Optional: a sidecar `<file>.meta.json` overrides `product`, `version`, `lang`; `title`
  serves as fallback when PDF metadata or the HTML heading yield no title.
- `licenseTag` is read but not yet applied to every candidate.

### Mixed folders: `DOC_DIR`

A folder does not have to be all-PDF or all-HTML. `DOC_DIR` walks the directory and
ingests every file whose type has a parser; the MIME type is derived from the extension:

```yaml
- kind: DOC_DIR
  name: handbook
  baseUri: $KB_HOME/handbook
  licenseTag: COMPANY_INTERNAL
  configJson: '{"product":"internal","version":"2026","lang":"en","recursive":true}'
```

Out of the box that is PDF, HTML and Markdown/AsciiDoc (`.md`, `.markdown`, `.adoc`,
`.asciidoc`, `.ad`). Other files are skipped. `recursive`, `includeGlobs`/`excludeGlobs`
and the sidecar metadata work exactly as for the other directory kinds.

IBM PDFs can be fetched with `scripts/download-ibm-manuals.sh all` (or `db2`, `cobol`,
`cics`, `zos`) into `data/ibm/<product>/` and registered as `PDF_DIR`.
For the Docker document folder:

```bash
KB_HOME=./documents scripts/download-ibm-manuals.sh all
```

The `zos` set now also contains **Db2 12 for z/OS Codes** (SQLCODE catalogue with
`-904`, `-911`, `-913`, …). A sidecar
`db2z_12_codesbook.pdf.meta.json` tags it as `product=db2-zos`, `version=12`; the title
stays "Db2 12 for z/OS Codes". The nine Db2 V11.5 manuals under `data/ibm/db2/` carry
`product=db2-luw`, `version=11.5` in their `*.pdf.meta.json`. The platform split thus lives
in the sidecars; `product=db2` remains valid only as a search alias for both platforms
(see [SEARCH.md](SEARCH.md#filters)).

**Docker:** mount the host folder read-only and use the **container path** as `baseUri`:

```yaml
volumes:
  - ./documents:/documents:ro
```

```yaml
- kind: PDF_DIR
  name: ibm-db2
  baseUri: /documents/ibm/db2
  licenseTag: IBM_COPYRIGHT
  configJson: '{"product":"db2-luw","version":"11.5","lang":"en","recursive":true}'
```

Template: [`examples/ibm-manuals-docker.yml`](../examples/ibm-manuals-docker.yml).
The host path `./documents/ibm/db2` appears in the container as
`/documents/ibm/db2`; `/documents/ibm/db2` on the host would be wrong.

## Confluence Data Center, Server and Cloud

```yaml
# Data Center / Server with a personal access token
- kind: CONFLUENCE
  name: eng-handbuch
  baseUri: https://confluence.example.com/confluence
  licenseTag: COMPANY_INTERNAL
  configJson: >-
    {"spaceKey":"ENG","product":"internal","version":"2026","lang":"de",
     "auth":"bearer","tokenEnv":"CONFLUENCE_TOKEN","incremental":true}

# Confluence Cloud: basic auth with account email + API token
- kind: CONFLUENCE
  name: cloud-space
  baseUri: https://example.atlassian.net/wiki
  licenseTag: COMPANY_INTERNAL
  configJson: >-
    {"spaceKey":"DOCS","product":"cloud","lang":"en",
     "auth":"basic","username":"ops@example.com",
     "tokenEnv":"CONFLUENCE_TOKEN","incremental":true}
```

| Field | Default | Meaning |
|---|---|---|
| `spaceKey` | – | space key (required) |
| `auth` | `bearer` | `bearer` (PAT, Data Center/Server), `basic` (Cloud: email + API token), `none` (anonymous) |
| `username` | – | only with `basic`; otherwise `CONFLUENCE_USER` |
| `tokenEnv` | `CONFLUENCE_TOKEN` | env variable/system property holding the token |
| `incremental` | `true` | CQL `lastmodified` instead of a full scan |
| `cql` | – | additional filter, appended with `AND (...)` |
| `pageSize` | `100` | API page size, clamped to 1–100 (Confluence Cloud caps the limit at 100) |
| `userAgent` | `kb-ingest/1.0 (local knowledge base; contact: ops@example.org)` | `User-Agent` for all requests |

Behaviour:

- **Incremental:** CQL with `lastmodified >= …` and one day of overlap; the content hash
  decides whether a document is really re-indexed.
- **Deletions:** every run also performs a light ID sweep; missing IDs become `DELETED`.
  The sweep is complete-or-fail: if pagination exceeds the safety bound, discovery aborts
  instead of reporting a truncated ID set that would delete live documents.
- **Pagination:** follows `_links.next` when the instance returns a cursor (Cloud), and
  falls back to `start`/`limit` offsets on Server/Data Center. Cursor links are
  same-origin-checked, loops are detected, and at most 10 000 pages are read.
- **Full scan:** `incremental:false` or the first run (empty `last_sync_at`).
- **Auth:** tokens only from env/system property, never in Derby or logs. A 401/403 error
  names the configured auth mode and suggests `auth:basic` with account email + API token
  for Cloud.
- **Retry:** 429/5xx with `Retry-After`/backoff, at most three attempts.
- **Format:** code macros → `<pre>`, info/panel/expand macros → prose, page links → text;
  unknown macros (`jira`, `widget`, `include`, user mentions, …) are dropped without
  failing the page.
- **Not supported:** attachments, comments and inline comments. They are neither fetched
  nor indexed; add the files as a `DOC_DIR`/`PDF_DIR` source or export them separately.
- **HTTP limits:** redirects are resolved manually and followed **same-origin** only
  (at most five hops). `http`↔`https` counts as cross-origin and is rejected, with a hint
  to set `baseUri` to the HTTPS URL. Response bodies are capped at 64 MiB,
  `Retry-After` is capped at 10 s (at least 100 ms), and every request carries the
  configured `User-Agent`.
- **No secrets in messages:** skip reasons and exceptions contain only the redacted
  URL (without user info, query string and fragment) and never the response body.

Public test instance: Apache-CWiki, space `HTTPD` (~206 pages), example
`examples/confluence-public.yml`, `auth: none`. No crawl; the connector reads through the
API, throttled by the batch commit interval.

## IBM Docs and IBM PDFs

**Recommended: PDFs.** Download public IBM PDFs and register them as `PDF_DIR`.
Stable, offline, no bot throttling.

```bash
scripts/download-ibm-manuals.sh all
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch
```

### PDF sets and hash pinning

`scripts/download-ibm-manuals.sh <set>` downloads into `$KB_HOME/ibm/<set>/` and accepts
`all|hlasm|db2|cobol|cics|zos`. For HLASM and the MVS assembler services:

| Set | Source | `product`/`version` | Documents |
|---|---|---|---|
| `hlasm` | `ibm-hlasm` | `hlasm`/`1.6` | HLASM Language Reference (SC26-4940), Programmer's Guide (SC26-4941), General Information (GC26-4943), Toolkit Feature User's Guide (GC26-8710) |
| `zos` | `ibm-zos` | `zos`/`3.1` | additional MVS Assembler Services Guide (SA23-1368, z/OS 3.2) |

- The HLASM PDFs carry sidecars with `product: hlasm`, `version: 1.6`. The volume
  `ieaa600_v3r2.pdf` stays in the source `ibm-zos`; its sidecar
  `ieaa600_v3r2.pdf.meta.json` sets `{"product":"zos","version":"3.2"}` and thereby
  overrides the source's version. Searching for the assembler services volume therefore
  runs with `product: zos` plus a title/version check, not with `product: hlasm`.
- IBM publishes no checksums for these PDFs. `scripts/ibm-pdf-sha256.txt` therefore pins
  every managed file (TOFU: title and page count checked after the first download, then the
  SHA-256 recorded and checked in). The script also verifies **existing files** against the
  pin and aborts on a mismatch; a file without a pin is reported as `unpinned` and must be
  added after review.
- Page counts of the HLASM volumes: Language Reference 426, Programmer's Guide 630,
  General Information 104, Toolkit Feature User's Guide 364; MVS Assembler Services
  Guide 542. Title and page count are verified with PDFBox during the download.

**Alternative: IBM Docs sitemap.**

```yaml
- kind: IBM_DOCS
  name: ibm-db2
  baseUri: https://www.ibm.com/docs/en/db2/11.5.x
  licenseTag: IBM_COPYRIGHT
  configJson: >-
    {"sitemap":"https://www.ibm.com/docs/en/SSEPGG_11.5.0/0/sitemap.xml",
     "product":"db2-luw","version":"11.5","lang":"en",
     "maxPages":0,"requestDelayMs":1000,"incremental":true,
     "userAgent":"kb-ingest/1.0 (local knowledge base; contact: ops@example.org)"}
```

- IBM blocks bots (403). Do not evade; `contact:` in the user agent is mandatory.
- `maxPages` limits only the fetch, not the ID sweep.
- Without `configJson.sitemap` a sitemap is derived from a matching `baseUri` and logged.
- The IBM Documentation offline/EULA import and the Redbooks import are not automated; an
  extracted `HTML_DIR` works.
- **Globs:** `includeGlob`/`includeGlobs` and `excludeGlob(s)` now also apply to
  `IBM_DOCS` URL paths (previously ignored); the path is matched **without** a leading `/`,
  for example `docs/en/db2/11.5.x`. An existing IBM entry with a path glob can therefore
  narrow the selection. Entries dropped only because of origin/scheme/host stay in
  `allExternalIds` and are **not** deleted during the ID sweep.

Licence: IBM texts are copyrighted (`IBM_COPYRIGHT`), internal only, no redistribution,
takedown via `status=DELETED` + reindex.

## Public web documentation (`PUBLIC_WEB`)

Sitemap-based HTML/PDF documentation without a git repository. `configJson.sitemap` is
**mandatory**; a sitemap index or a urlset is accepted, at most two levels deep.

```yaml
- kind: PUBLIC_WEB
  name: public-docs
  baseUri: https://docs.example.com
  licenseTag: COMPANY_INTERNAL
  configJson: >-
    {"sitemap":"https://docs.example.com/sitemap.xml",
     "product":"public-docs","version":"current","lang":"en",
     "includeGlobs":["docs/**","guides/**"],"excludeGlobs":["docs/archive/**"],
     "requestDelayMs":1000,
     "userAgent":"kb-ingest/1.0 (contact: docs-ops@example.com)"}
```

| Field | Default | Meaning |
|---|---|---|
| `sitemap` | – | sitemap URL(s), required |
| `includeGlobs`/`excludeGlobs` | `[]` | glob lists against the URL path |
| `incremental` | `true` | uses `lastmod` from the sitemap (from the second run on) |
| `maxPages` | `0` | limits only the fetch, not the ID sweep |
| `requestDelayMs` | `1000` | pause between requests |
| `userAgent` | `kb-ingest/1.0 (local knowledge base; contact: ops@example.org)` | must name a contact |
| `mainSelector` | `main, article, [role=main], body` | HTML extraction |
| `product`/`version`/`lang` | – | document metadata |

- **Glob semantics:** the URL path is matched **without** a leading `/` and without a
  trailing `/`; `integrations/**` thus matches `integrations/mqtt/`. A glob without `/`
  matches the last path segment. Query strings are ignored for the glob comparison.
- **Directory URLs:** a glob ending in `/**` also matches its own directory: `docs/**`
  matches the path `docs` (that is `.../docs/`). There is **no** synthetic `<path>/index`
  variant. A bare `index` stays segment-bound and matches no directory URL. `docs/**` thus
  covers `.../docs/` and `.../docs/mqtt/`.
- **MIME:** `.pdf` → PDF, `.html`/`.htm`/no extension (including URLs ending in `/`) → HTML;
  other extensions are skipped so that JSON/XML never reaches the HTML parser.
- **Deletions:** the globs filter candidates **and** `allExternalIds`. If the selection is
  narrowed later, previously ingested URLs fall out of the ID set and become `DELETED` on
  the next run with an ID sweep (complete or partial).
- **Fetch security limits:** only URLs on the origin of the configured sitemap or `baseUri`
  are loaded; scheme, host (case-insensitive, independent of `www.`) and the effective port
  are normalised before the comparison. Cross-origin `<loc>` entries are skipped with a
  WARN, but their external ID stays in the deletion set so that an already ingested
  document is preserved. A cross-origin child sitemap is likewise skipped with a WARN but
  is an **incomplete walk**: the result is partial without an ID sweep, because a sitemap
  that was never read could contain vanished pages. Redirects are resolved manually and
  followed **same-origin** only (at most five hops), a cross-origin target aborts the
  request. Schemes other than `http`/`https` are rejected; literal
  private/loopback/link-local/site-local, multicast and IPv6 unique local hosts are refused
  unless the operator configured exactly that origin (local mirrors, tests).
- **Aborted sitemap walks:** more than 100 sitemaps, more than two levels or a discarded
  cross-origin child sitemap abort the walk with a WARN. The result is a **partial**
  discovery without an ID sweep, so nothing is deleted; this applies to `PUBLIC_WEB` and
  `IBM_DOCS`.
- **Response sizes:** the body is limited while reading — 16 MiB per sitemap, 64 MiB per
  document; exceeding it aborts with `ConnectorException` instead of buffering the whole
  body. `Retry-After` from 429/5xx is capped at 10 s.
- **Empty selection:** if the sitemap yields not a single ingestible URL after
  `includeGlobs`/`excludeGlobs`, the run fails with `ConnectorException`. An empty
  ID set never reaches the ID sweep, so no mass deletion happens.
- Respect bot rules and the licence: do not set `requestDelayMs` to 0, name a real contact
  in the `userAgent` and set `licenseTag` to match the site.
- Template: [`examples/public-web.yml`](../examples/public-web.yml). It carries
  `licenseTag: UNKNOWN` only as a **placeholder**; replace it with the site's actual
  licence before ingesting real content.

## Home Assistant

`home-assistant/home-assistant.io` is available as a Markdown source. The branch `current`
has no release tags; `version: current` documents the deliberate drift.

```yaml
- kind: GIT_REPO
  name: home-assistant-docs
  baseUri: https://github.com/home-assistant/home-assistant.io.git
  licenseTag: CC-BY-NC-SA-4.0
  configJson: >-
    {"ref":"current","subdir":"source","product":"home-assistant","version":"current",
     "lang":"en","shallow":true,
     "includeGlobs":["source/*.markdown","source/**/*.markdown","source/*.md","source/**/*.md"],
     "excludeGlobs":["source/_posts/**","source/changelogs/**","source/_includes/**",
     "source/_data/**","source/_layouts/**","source/_templates/**",
     "source/_integrations/_integration_docs_template.markdown"]}
```

```bash
# stop serve first: the lock applies per KB_HOME
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/home-assistant-docs.yml \
  --kb.mode=batch --kb.source=home-assistant-docs --kb.full-rescan=true
```

- **Licence:** CC BY-NC-SA 4.0 (attribution, non-commercial). Keep attribution and the
  licence notice; operate the source non-commercially only.
- **Size:** flat checkout ~620 MB, of which ~482 MB is `source/images`. `excludeGlobs`
  shrinks the index, **not** the checkout: JGit 7.8 has no sparse checkout.
- **Include limit:** Jekyll `{% include %}` fragments are removed. Setup steps that exist
  only in `source/_includes/…` can be missing from the indexed text.
- **Parser changes need a full rescan:** CRLF front matter, list continuations and inline
  tags (`{% … %}`) change chunk text and hashes; existing Markdown sources then need
  `--kb.full-rescan=true`. `rebuild-index` does not re-parse.
- **Query path:** the product filter `home-assistant`, the label "Home Assistant" and
  auto-scope are available. Unlike the other non-IBM products, HA uses the OR BM25 operator
  and product-scoped title/section anchors; `rrf-bm25-weights.home-assistant` is 10.0 and
  the per-document cap is 6. See the measurement section above.
- Template: [`examples/home-assistant-docs.yml`](../examples/home-assistant-docs.yml).

## Adding a document type

The built-in extension table lives in `ingest/DocumentTypes` (extension → MIME).
**Text formats need no code:** add `kb.ingest.document-types` with the extensions and a
built-in parser (`plain-text`, `markdown`, `html`, `asciidoc`, `pdf`). The
`DocumentTypeRegistry` merges those entries and the directory/Git connectors read it.

A new binary format is still two code steps:

1. add the extension to `DocumentTypes.MIME_BY_EXTENSION` (or configure its MIME);
2. add a `DocumentParser` bean whose `supports(mime, uri)` matches it.

`ParserRegistry` collects every parser bean automatically, and the directory and Git
sources read the shared registry — no connector change is needed.

Search tuning for such a type is **configuration**, not code: give the source a `product`
and add a `kb.products.<product>` profile (anchors, canonical rules, operator, fusion
weight, chunk cap). See [USAGE.md](USAGE.md#eigene-produkte-tunen-kbproducts). A parser for a
binary format is still a Java bean; plain text, Markdown, HTML, AsciiDoc and PDF already
work.

```java
@Component
public class EpubParser implements DocumentParser {

    @Override
    public boolean supports(String mime, String uri) {
        return "application/epub+zip".equals(mime)
                || (uri != null && uri.toLowerCase().endsWith(".epub"));
    }

    @Override
    public NormDoc parse(RawDocument raw, IngestCandidate candidate, SourceConfig config) {
        // headings, paragraphs, tables and code blocks into NormDoc
    }
}
```

A small fixture test plus `--kb.mode=preflight --kb.source=<name>` is the whole
verification. Parser changes require `--kb.full-rescan=true` on existing homes.

## Adding a connector

A connector answers "which documents exist and where do the bytes come from":

1. add the value to `domain/SourceKind`;
2. implement `SourceConnector` (`kind()`, `discover()`, `fetch()`) and register it as a
   `@Component`; `ConnectorRegistry` finds it;
3. choose complete or partial discovery (`Discovery.complete`/`Discovery.partial`) so
   deletions are handled correctly.

The long version, including `SourceConfig`, validators and preflight:
[DEVELOPMENT.md](DEVELOPMENT.md#connecting-a-new-source).

## Change detection and idempotency

Order: `ETag` → `Last-Modified` → `content_hash`.

- IBM Docs, public web documentation and Confluence send `If-None-Match`/`If-Modified-Since`;
  HTTP 304 ⇒ no parsing, the document stays `ACTIVE`.
- File and git sources compare the SHA-256 of the content.
- Unchanged ⇒ no `rev` bump, no re-indexing.
- Changed ⇒ sections/chunks are replaced in one transaction.
- Gone ⇒ `DELETED`, removal from Derby and Lucene.
- Confluence does not use `version.number` yet; deletions come through the ID sweep.

## Testing before writing

```bash
# discovery, fetch, parse, chunk – no DB/blob/Lucene write access
java -jar target/kb.jar --kb.mode=preflight --kb.source=<name> --kb.limit=5

# additionally heading, line range and text start of the first chunks
java -jar target/kb.jar --kb.mode=preview --kb.source=<name> --kb.limit=2 --kb.preview-chunks=3
```

An unknown source → exit 2 with a clear message. Individual parse/fetch errors stay in the
report and do not abort the remaining documents.

## Failure modes

| Symptom | Cause / fix |
|---|---|
| `403` from IBM | user agent without `contact:` or bot protection; use the PDF route. |
| `0 candidates` | check `baseUri`/glob/`recursive`; `preflight` shows the discovery. |
| Confluence `401/403` | check `auth`, `tokenEnv`, `username`; token only as env. |
| PDF without text | scan without OCR; it is skipped. |
| Many DELETED | check `includeGlob(s)`/`subdir`/`ref`; the ID sweep lost candidates. |
| Ingest too slow | use `preflight`/`preview` for testing; check `max-parallel-fetches`, commit interval. |

## Spring Boot: "Common Application Properties" appendix and how-to guides

Both document classes were missing from the Spring Boot corpus even though
`spring-boot-docs` was active. Two separate causes:

1. **Discovery only reached the reference module.** `subdir` pointed at
   `.../antora/modules/reference/pages`; the how-to guides live in
   `.../modules/how-to/pages` and the appendix in `.../modules/appendix/pages`. Both
   trees were never traversed.
2. **The appendix is only an include host in the repo.**
   `application-properties/index.adoc` consists of
   `include::partial$configuration-properties/<area>.adoc[]`; the Spring Boot build
   generates these partials from the configuration metadata
   (`antoraContributions` in `documentation/spring-boot-docs/build.gradle`, target
   `modules/appendix/partials/configuration-properties`). They are not checked in, so
   even the include resolver finds nothing; the appendix source is ingested as the
   generated HTML appendix instead (`spring-boot-appendix`).

### Git source: reference + how-to

`examples/spring-boot-docs.yml` sets the root to `modules/` and selects both
`pages` trees. Java globs do not match `**/` against an empty directory; the pattern
therefore ends in `**` instead of `**/*.adoc` (with `**/*.adoc` the pages directly under
`pages/`, for example `how-to/pages/index.adoc`, were missing):

```yaml
subdir: documentation/spring-boot-docs/src/docs/antora/modules
includeGlob: "**/{reference,how-to}/pages/**"
```

`partials/`, `examples/` and `assets/` stay out via the standard skip list of
`GitRepositoryConnector`; the include host `appendix/pages/application-properties` is not
covered by the glob either and comes in through the HTML source (below).

The how-to pages run through the same parser as the reference. Their guide name is part of
the document title (`= Properties and Configuration`), so the heading path reads e.g.
`Properties and Configuration > Externalize the Configuration of SpringApplication`.

### Appendix: published HTML page as `HTML_DIR`

```bash
# docs.spring.io serves one page per minor line (4.0, not 4.0.9)
scripts/fetch-spring-boot-appendix.sh 4.0
# -> data/spring-boot-appendix/application-properties.html (+ .meta.json)
```

The source is defined in `examples/spring-boot-docs.yml`:

```yaml
- kind: HTML_DIR
  name: spring-boot-appendix
  baseUri: ./data/spring-boot-appendix      # = target of the fetch script
  licenseTag: APACHE2
  configJson: '{"includeGlob":"*.html","product":"spring-boot","version":"4.0","lang":"en","recursive":false}'
```

The sidecar `application-properties.html.meta.json` pins title, product, version and
language. **Limit:** the doc page is bound to the minor line (`/spring-boot/4.0/`),
while the git source stands on `v4.0.9`. The appendix therefore follows the current
4.0.x state and can differ from the tag; the script prints the SHA-256 sum. After a
version change in `examples/spring-boot-docs.yml`, repeat the fetch.

### Chunking rule for the appendix

The appendix is **one** table with hundreds of rows per area (Data, Server, Web, …); the
chunker treats tables atomically. `PropertyTableSplitter` only applies to tables whose
first column is named `Name` and whose cells look like property keys in at least 80 % of
cases (`^[a-z][a-z0-9-]*(\.[a-z0-9*-]+)+$`) — IBM tables (e.g. SQLCODE catalogues) remain a
single block.

- **Family** = first two key segments: `spring.datasource.url` and
  `spring.datasource.hikari.*` belong to `spring.datasource`; `server.servlet.*` is its
  own family.
- **Row = smallest unit.** Key, description and default stay together even when a single
  row exceeds the budget.
- **Group boundary = family boundary.** Every group repeats the header and separator row,
  so it is a complete Markdown table with column names. A family that does not fit the
  budget on its own is split evenly at row boundaries.
- **Small families share a group** with the neighbouring family as long as the budget
  allows; this avoids fragment chunks. The heading path stays
  `Common Application Properties > Server Properties`.

Measurement on the 4.0 page (1939 property rows — 1933 single keys plus 6 summary rows for
pool properties such as `spring.datasource.hikari.*` —, 140 families, 19 areas,
`chunk-tokens=350`): 212 chunks — 211 table chunks + 1 intro. Tokens: min 26, median 280,
p90 334, max 674. 162 chunks lie between 200 and 350 tokens, 45 below (small families or
area ends), 4 above (single rows with a very long description, deliberately indivisible).
190 of the 211 table chunks contain exactly one family.

### Runbook (new ingest)

Stop `serve` first: the lock applies per `KB_HOME`.

```bash
# 0. fetch the appendix (idempotent, overwrites the file)
scripts/fetch-spring-boot-appendix.sh 4.0

# 1. re-ingest reference + how-to
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.source=spring-boot-docs --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

# 2. ingest the appendix for the first time/updated
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=batch --kb.source=spring-boot-appendix --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

# 3. verify
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

Important:

- **Existing source:** `kb.sources[]` is bootstrap-only. For an existing
  `spring-boot-docs` the start ignores the YAML change to `subdir`/`includeGlob`
  ("keeping the Derby row as authoritative"). Before the run, update `configJson` in the
  admin UI (kind/name immutable) or create a new source (`spring-boot-docs-409`) and
  disable the old one. `spring-boot-appendix` is new and is registered from the YAML.
- **Parser/chunker changes need `--kb.full-rescan=true`.** `rebuild-index` uses stored
  chunks and does not re-chunk; the full rescan only bypasses the SHA-256 skip.
- Without a prior fetch, discovery of `spring-boot-appendix` fails with
  "Source directory does not exist"; the git source is not affected.
- `--kb.mode=preview --kb.source=spring-boot-appendix --kb.limit=2 --kb.preview-chunks=3`
  shows heading path and chunk sizes without writing.
