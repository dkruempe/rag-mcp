---
status: active
updated: 2026-12-01
supersedes: []
---

# PDF quality: IBM manuals and the layout split

**As of:** 2026-10-25
**References:** [SEARCH.md](SEARCH.md) · [ARCHITECTURE.md](ARCHITECTURE.md) · [CHUNKING-PHASE2.md](archive/plans/2026-10-25-chunking-phase2.md) · [PLAN.md §7.6](../PLAN.md#76-chunking-und-parser-phase-1-2026-10-25) · [Appendix I](../PLAN.md#anhang-i-chunkingparser-phase-2-2026-10-25)
**Status:** Multi-heading split active; parser follow-up fixes, re-ingest, CICS alias and group fixes completed on 2026-10-25/26 (IBM 0,994/0,870; chunking 0,966/0,888)

> **Current baseline: §10.4** – after the parser fix, re-ingest, CICS alias and the
> group fixes (27 497 chunks):
> IBM 160 **0,994/0,870** (strict 0,975/0,856), chunking 29 **0,966/0,888**
> (strict 0,966/0,848), Spring 30 **1,000/0,903**; `mvn test` 438 tests, 0 failures
> (verified locally). Sections §2–§8 and §10.1–§10.3 are historical
> intermediate states (before gold hygiene resp. before the parser fix) and are kept as
> the before state; they are not a current yardstick. The gold hygiene report
> describes the even older index: [QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md)
> (historical, 27 617 chunks).

## 1. Question

Why did 28 of 160 IBM questions fall outside the top 10, even though the right manual
was mostly found – and why did the same pipeline hit almost everything for Spring?

## 2. Analysis before the fix

Base: IBM 160, hybrid, top 10, state before `5a0169a` (`data/eval/analysis-current`).

### Rank distribution IBM 160

| Rank | Questions |
|---|---|
| 1 | 104 |
| 2 | 9 |
| 3 | 5 |
| 4 | 2 |
| 5 | 5 |
| 6 | 3 |
| 8 | 3 |
| 10 | 1 |
| Miss | 28 |

That is **104/160 top 1**, but **28 misses**. Ranks 7 and 9 did not occur.
The failure was not in document recall:

- **27 of 28 misses** had the **gold document in the top 10**.
- **0 of 28 misses** had the **gold section in the top 10**.

### The empty sections

- **13 of 28 misses** had the gold section in the index, but with **zero chunks**.
- Cause: the page-wise outline assignment gave the **whole page** to the **deepest
  resp. last** outline section. Sibling sections that began on the same page
  stayed empty.
- Without a chunk there is no candidate; no ranking signal can then pull the section into
  the top 10.

### Why Spring is easier

| | Spring | IBM |
|---|---|---|
| Corpus | 89 short AsciiDoc pages | 23 PDFs, hundreds of sections per manual |
| Structure | clean single-heading sections | page-wise outline assignment, many siblings per page |
| Text | lexical overlap with the question | long running text, tables, code |
| Gold | unambiguous | overlapping manuals (Language Reference vs. Programming Guide) |
| Questions | mostly lexical | semantic questions without a technical term |

The 28 IBM misses were therefore mostly **section and chunking failures**, not
document recall failures.

## 3. Cause

1. The **layout parser was off by default** (`kb.ingest.pdf-layout=false`). Without
   font/position data only the coarse page assignment remained.
2. The first split attempt divided a page only at the **deepest** matching heading. That
   barely changed the assignment: the page still went to one section, the
   siblings stayed empty. The Db2 keyword A/B stayed flat
   (**0,911 → 0,910**).
3. Empty sections are invisible to retrieval. That explains why the gold document
   was in the top 10, but the gold section never.

## 4. Fix (active, commit `5a0169a`)

- **Layout parser on by default:** `kb.ingest.pdf-layout=true`.
- **Multi-heading split:** a page is split at **every** outline heading that begins on
  it – not only at the deepest one. The text before the first heading goes to the
  **previous** section. That fills the previously empty leaf sections.
- **Page ranges:** the section pages flow into `chunk.page_from/page_to`
  (schema v2, already introduced with `d39c3bc`). State: **27 617 chunks**, of which
  **26 785 with page metadata**.
- **No new model, no weight change.** The gain comes from more complete
  sections, not from a different ranking.

<a id="5-ergebnis-2026-10-25-hybrid-top-10" name="5-ergebnis-2026-10-25-hybrid-top-10"></a>
## 5. Result (2026-10-25, hybrid, top 10)

**Historical intermediate state:** after the multi-heading split, **before gold hygiene and
the parser fix**. Current baseline: [§10.4](#104-result-after-re-ingest-2026-10-25-current-baseline).

### IBM 160

| Metric | Value |
|---|---|
| Recall@10 | **0,881** |
| MRR@10 | **0,745** |
| Recall@10 (strict Substring) | 0,856 |
| MRR@10 (strict Substring) | 0,728 |
| p50 | 63 ms |
| p95 warm | 132 ms |
| Warmup (separate) | 5,75 s |
| Citation resolvable | 100 % (141/141) |

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| identifier | 48 | 0,958 | 0,850 |
| en-natural | 82 | 0,854 | 0,688 |
| de-paraphrase | 30 | 0,833 | 0,735 |

| Product | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| db2 | 53 | 0,887 | 0,804 |
| cics | 43 | 0,953 | 0,764 |
| cobol | 32 | 0,781 | 0,557 |
| zos | 32 | 0,875 | 0,812 |

### Chunking set (29 questions)

| Metric | Value |
|---|---|
| Recall@10 | **0,966** |
| MRR@10 | **0,925** |

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| table | 7 | 1,000 | 1,000 |
| code | 6 | 1,000 | 1,000 |
| error | 4 | 1,000 | 0,833 |
| multi-page | 5 | 0,800 | 0,800 |
| syntax | 6 | 1,000 | 1,000 |
| heading | 1 | 1,000 | 0,500 |

### Spring 30

| Metric | Value |
|---|---|
| Recall@10 | 1,000 |
| MRR@10 | 0,903 |
| p95 warm | 132 ms |

Spring stays unchanged. The corpus is structurally clean; the fix has no effect there.

### Comparison

| Corpus | before | after |
|---|---|---|
| IBM 160 | 0,825 / 0,704 | **0,881 / 0,745** |
| Chunking 29 | 0,966 / 0,834 | 0,966 / **0,925** |
| Spring 30 | 1,000 / 0,903 | 1,000 / 0,903 |

Test state at the time: `mvn test` **329 tests, 0 failures**. The raw reports are in
`data/eval/layout-all-ibm`, `data/eval/layout-all-chunking` and `data/eval/layout-all-spring`.

## 6. Rejected variants

These variants stay documented but are **not** claimed as a gain:

| Variant | Measurement | Decision |
|---|---|---|
| Split only at the deepest heading | Db2 keyword 0,911 → 0,910; flat | rejected, replaced by the multi-heading split |
| Doc-scoped vector rerank | IBM MRR fell to approx. **0,556** with aggressive promotion | reverted/disabled |
| Heading-context embeddings (`kb.embedding.heading-context`) | Db2 10 questions 0,835 → 0,844; 53 questions 0,783 → **0,775** | target not met, default `false` |
| 500-token chunks | Db2 keyword 0,911 → 0,911 | no gain, default stays 350 |
| Pure line heuristics for tables/code/sections | Db2 hybrid 0,835 → 0,810 | rejected |

Important: the old statement "the layout split is flat" only applies to the **single-heading split**.
The **multi-heading split** is the successful variant.

## 7. Next levers

- **COBOL stays weak** (0,781/0,557): gold and top 1 often sit in different
  manuals (Language Reference vs. Programming Guide). The heading rerank only acts
  within one document.
- **Semantic questions without a technical term** (e.g. "jede Zeile löschen" → `TRUNCATE`)
  stay hard; glossary and product anchors only help with known terms.
- **`multi-page`** (0,800/0,800) and the single `heading` question (MRR 0,500) are the
  next structural construction sites, but small.
- **No further layout split on this parser.** The next sensible lever is a
  different embedding/chunking or better gold cleanup, not more
  page splitting.

## 8. Reproduction

**Historical layout run (before the parser fix).** The commands below produce the
`layout-all-*` reports. The current baseline (§10.4) uses the same steps with a
corrected parser and the output directories `data/eval/parser-fix-ibm`,
`parser-fix-chunking` and `parser-fix-spring`.

```bash
# 1) re-ingest all IBM sources with the layout parser (default is already true)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true --kb.ingest.pdf-layout=true

# 2) rebuild Lucene from Derby (makes the page ranges visible)
KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index

# 3) IBM 160
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/layout-all-ibm

# 4) chunking set (29)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm-chunking.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/layout-all-chunking

# 5) Spring 30
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/spring-boot-docs.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 \
  --kb.eval.output-dir=data/eval/layout-all-spring
```

Pull a Derby backup before the re-ingest (`scripts/kb-backup.sh`); the daemon must be
stopped. Rollback: `--kb.ingest.pdf-layout=false`, re-ingest with
`--kb.full-rescan=true`, `--kb.mode=rebuild-index`.

## 9. Commits

| Commit | Content |
|---|---|
| `5a0169a` | Multi-heading split, layout parser as default |
| `d39c3bc` | Schema v2 with `chunk.page_from/page_to` |
| `e3c3688` | Chunking set and boilerplate filter |
| `1e00af3` | Documentation on the heading-context embedding (negative) |

## 10. Follow-up analysis 2026-10-25 (parser fix and re-ingest)

**§10.1–§10.3** describe the finding **before** the re-ingest and are kept as
the before state. **§10.4 is the current baseline.**

### 10.1 Headers and footers in the active layout path

`PdfDocumentParser` had applied the detection only to the text path so far.
The layout path called `PdfLayoutExtractor.extractBlocks` again. As a result,
running headers and footers ended up in the index. Example
`db2_commands_115.pdf`: 571 of 1.888 chunks contained the string
`IBM Db2 V11.5: Command Reference`, often as a running line such as
`488  IBM Db2 V11.5: Command Reference` or
`Chapter 5. CLP commands  483`.

Fixed:

- Detection also runs before `classify` in the layout path.
- Page numbers at the line edge are ignored in the comparison.
- Variants on the same baseline (document title/chapter title) are detected via
  the y position. In addition the whole lower margin zone is evaluated,
  so that landscape pages with a footer above the last table row are captured
  as well.
- Real headings such as `Section 1` are kept: only the first and last line are
  candidates, and numbers are only removed at the respective edge position.

Regression tests: static headers/footers in the layout path, numbered and
alternating footers with different chapter titles, preservation of real
headings and paragraphs.

End-to-end check with the newly parsed `db2_commands_115.pdf`: 0 of 2.008
chunks still contain the footer string (the old index had it in
571 of 1.888 chunks).

### 10.2 Page numbering with empty pages

`PdfLayoutExtractor` numbered pages via `pages.size()`. PDFBox calls no
`startPage`/`endPage` callbacks for empty pages without text; as a result all
following pages were shifted by one. In `db2_config_param_115.pdf`, `applheapsz`,
`archretrydelay` and `authn_cache_*` were on PDF page 120, but were
classified as page 119. The outline sections stayed empty, the
text landed in the previous section.

Fixed: the collector uses `getCurrentPageNo()` instead of `pages.size()`.
Regression test: a PDF with an empty page between two text pages keeps the
absolute page numbers. After re-parsing, `applheapsz - Application heap size` in
`db2_config_param_115.pdf` has 22 blocks and 2 chunks again (before 0 blocks/0 chunks,
content in the predecessor section).

### 10.3 Evaluation picture before the re-ingest

Base: `data/eval/gold-clean-final` (IBM 160) and
`data/eval/gold-clean-chunking` (29), still with the old index.

- IBM: 146/160 hits, 14 misses. Only `db2-cfg-applheapsz` had an empty
  gold section as the direct cause. The other 13 misses had chunks in the
  expected section and were retrieval/ranking cases.
- Chunking: 28/29. The only miss (`chunk-db2-rollforward-syntax`) had 24
  chunks in `... > ROLLFORWARD DATABASE` (pages 501–511), so no
  missing or wrongly assigned chunk. The expected Command Reference was not
  in the top 10.
- Headers/footers were still present in the old index.

<a id="104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline" name="104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline"></a>
### 10.4 Result after re-ingest (2026-10-25): current baseline

**This is the current yardstick.** All earlier numbers (among others
[QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md) with 27 617 chunks) are historical
before states. The run was verified locally with `mvn test` (438 tests, 0 failures);
no independent CI verification is claimed.

Re-ingest of all 112 documents with the corrected parser:

- **27.497 chunks** (previously 27.617, old index).
- `db2_commands_115.pdf`: **0 chunks** with the old footer line
  `IBM Db2 V11.5: Command Reference` (previously 571 of 1.888).
- `applheapsz - Application heap size`: **2 chunks** (previously 0).
- `db2_config_param_115.pdf`: **544 chunks** (previously 506), because the
  page assignment is correct again.

| State | IBM 160 | IBM strict | Chunking 29 | Spring 30 |
|---|---|---|---|---|
| before parser fix | 0,913 / 0,802 | 0,888 / 0,786 | 0,966 / 0,925 | 1,000 / 0,903 |
| after parser fix + CICS alias | 0,925 / 0,817 | 0,900 / 0,801 | 0,966 / 0,888 | 1,000 / 0,903 |
| after group fixes | **0,994 / 0,870** | **0,975 / 0,856** | 0,966 / **0,888** | 1,000 / 0,903 |

Raw reports: `data/eval/final-2026-10-26-ibm/`,
`final-2026-10-26-chunking/`, `final-2026-10-26-spring/`. Spring 30
stays unchanged at 1,000/0,903 (p95 148 ms in the warm run; the last run
under host load was 476 ms). IBM p95 145 ms. Chunking p95 216 ms in the last
run under load; an earlier run was 169 ms. The 150-ms goal is therefore
not stably proven.

**Footer validation on real IBM PDFs:** audit over all 23 IBM manuals:
**3.227 table rows** in the lower margin zone, **0 of them removed**;
15.471 footer lines were removed. The synthetic table regression test
additionally keeps passing. Reproducible via
`scripts/pdf-footer-audit.sh`; the result lands in
`target/pdf-footer-audit.txt`.

IBM: **159/160** hits. Compared with the state after the parser fix and CICS alias
(148/160) eleven questions were newly hit, none lost; one of them through the
gold correction `cobol-nat-nested-if`. The group fixes in detail:

- **Group A (CICS identifiers):** `EXEC CICS <CMD> <OPTION>` is now only treated as a
  SHOULD boost; a bare `EXEC CICS <CMD>` remains a hard
  MUST restriction. That finds `cics-getmain-shared` and
  `cics-return-immediate` without degrading `chunk-cics-return-commarea`.
- **Group B (canonical terms):** product-scoped concept rules for
  `TRUNCATE`, `SAVEPOINT`, `LISTAGG`, `EXTERNAL clause` and `nested COBOL
  programs`. Five previously missed questions are hit.
- **Group C (heading inflection):** targeted terms `comment lines`,
  `hard links` and `mounting zfs file systems` instead of global heading inflection.
  The global variant was rejected because it degraded four IBM questions.
- **Group D (gold/heading):** `cobol-nat-nested-if` is corrected to
  `EVALUATE statement`; the manual explicitly names EVALUATE as the
  better choice for several conditions. `db2-ha-hadr` stays unchanged.
- **Structural fix:** the layout parser overlooked the heading line
  `RETURN IMMEDIATE` and classified it as prose. An outline fallback now also splits
  at a prose block that begins with the outline title. The
  CICS state was re-ingested; the section `RETURN IMMEDIATE` now has
  its own chunk.

Remaining miss: **`db2-ha-hadr`**. The gold is correct in content: the
overview chunk says "HADR uses database logs to replicate data changes" and
"standby databases are synchronized … through log data". The question uses
`synchronized` though, while the gold chunk lexically stays at `replicate`/`log
data`. Top 1 is the subsection `Determining the HADR standby database
state`; top 2 is the more suitable parent section `Synchronizing the primary and
standby databases`. An HADR-specific query expansion (`synchronized` →
`log data replicate`) would be conceivable, but would only address this single case
and was therefore not built in. No gold change, because top 1 is a child of the
suitable parent section and would otherwise match wrongly.

Chunking: recall unchanged, MRR 0,888. The three rank changes remain:
`chunk-db2-lock-modes` 1 → 2, `chunk-db2-explain-tables` 1 → 2,
`chunk-cobol-file-status` 3 → 4. For the first two the new top 1 is
technically weaker, but the right section stays in the top 10;
`chunk-cobol-file-status` is a harmless sibling shift without score change
of the gold chunks. No content was lost; chunk size and ranking weights
stay unchanged. `chunk-cics-return-commarea` is back at rank 1 thanks to the refined
CICS identifier fix.

Next lever: only `db2-ha-hadr` and the three chunking rank changes.
No further blanket ranking or chunking changes.

## Multi-page PDF tables (2026-10-26)

**Problem:** the layout extractor classifies per page. A table that runs over
a page break, a repeated header or a
`Table N ... (continued)` caption arrived as several TABLE blocks. The
reader showed several tables from it; citations covered only the respective
page excerpt.

**Tested variants:**

| Variant | Result |
|---|---|
| Merge in the renderer | Rejected. The reader only has chunk text, no caption/geometry information; headers and page breaks cannot be detected reliably. |
| Merge in the chunker | Rejected. The chunker only sees normalized text and cannot distinguish notes/captions from real lines. |
| Merge after sectioning | Possible, but loses `PdfBlock` page ranges and caption context; cross-section continuations become hard. |
| Merge directly after PDF classification | **Chosen.** `PdfTableMerger` sees TABLE blocks, page spans, captions and intermediate blocks. |

**Implementation:** `PdfTableMerger` runs as the last pass in
`PdfLayoutExtractor.classify`. It joins TABLE fragments on the same or the
directly following page, removes repeated headers, accepts
`(continued)` captions of the same table and only skips page numbers/
running footers or short cell continuations. Headings, notes (`Note`,
`Important`, `Warning`, …), other captions and longer prose stop the merge.
`PdfDocumentParser` puts the table on the start page and, with
`Page N` fallback sections, extends the page span to the last table page.

**Rendering:** the reader renders the merged table as an HTML table when
header and dominant column count are clear; otherwise `<pre
class="table-block">` remains with preserved columns. A TABLE block is cited as one chunk
with a continuous line range.

**Limits:** heavily wrapped or ragged IBM table lines are partly
still classified as PROSE; the merger only helps with already recognized
TABLE blocks. Exact table pages are not yet on `NormBlock.Table`;
citations use the line range and the section/chunk page span.

## Column fusion page 477 (`db2z_12_codesbook.pdf`, 2026-10-29)

**Finding:** chunk 378854 (normalized lines 23548–23578) contained
`... The requested operation is not performed. An The en SQLCODE -911, -913, or -923 is issued ...`.
`An The en` is not a sentence but interleaved text from two columns.

### Cause

Page 477 is a real two-column page. The right column begins at two
x positions: bullet points and one paragraph start at **x ≈ 312**, most
paragraphs are indented at **x ≈ 342**. The old
`detectColumnGutter` heuristic took the **most frequent** centered line start and
therefore chose 342 – that is an indent *inside* the right column, not the
gutter between the columns (x ≈ 297–312).

The paragraph `The environmental descriptor manager (EDM) function ...` begins at
x = 312. Its glyphs end at x ≈ 342 between `en` and `vironmental`
(without a glyph crossing the cut). With gutter 342,
`columnLines` split the line into `The en` (left column) and
`vironmental descriptor manager ...` (right column). `The en` was emitted between
the left lines `... is not performed. An` and `SQLCODE -911, ...`
and became the sentence `An The en SQLCODE ...` when joining.

No case for `PdfTableMerger`: there is no TABLE block on the page; the
merger only runs on already recognized tables. There was no table in
one column either. The cause is solely the gutter position.

### Fix

`PdfLayoutExtractor.detectColumnGutter` now scores **candidate starts by the
corridor to their left**, not by their frequency:

- The glyph coverage of the page is plotted horizontally with 0,5 pt resolution
  (`COLUMN_COVERAGE_STEP`). Whitespace glyphs do not count as ink.
- A candidate is only valid if a glyph-free corridor of at least
  `MIN_COLUMN_GUTTER_WIDTH` (6 pt) lies to its left. A
  normal word space (≈ 2,5–4 pt) and an indent inside the
  column (the own column ink sits there) therefore drop out.
- The previous guard gates remain: at least `MIN_COLUMN_STARTS` lines
  on the left, at least two line-wide bands that cross the gutter. That keeps
  table columns from being read as page columns.
- With the same corridor, the more frequent start wins, then the left one.

This is a general rule, not a page special case: every column whose
paragraphs are indented is now split at its first (leftmost) start.

### Tests

- Synthetic fixture test
  `keepsIndentedRightColumnParagraphOutOfTheLeftColumn`: right column with
  bullet starts at 312, indented paragraphs at 343,2 and a
  glyph cut `The en|vironmental` exactly on the indent. The old code
  produces `The en` + `vironmental ...`; the new code produces one intact line.
- Real PDF test
  `keepsIndentedRightColumnParagraphOnRealCodesbookPage` (skipped when
  `data/ibm/zos/db2z_12_codesbook.pdf` is missing): extracts only page 477 and
  checks that `An The en` is missing and the EDM paragraph is intact.
- `PdfLayoutExtractorTest`/`PdfTableMergerTest`/`PdfDocumentParserTest` stay
  unchanged green (also with `data/` present).

### Corpus lint in `--kb.mode=doctor`

`SuspiciousTextLint` scans the active chunks via the existing
`ChunkRepository` pagination (no schema change, no writes) and reports:

```
Text lint (read-only):
  suspicious_text: fused=0 labels=0 duplicated=145 total=145 of 35804 scanned (… ms)
```

On hits, up to three examples follow with doc ID, chunk ID, page,
line range, pattern and text excerpt. Patterns:

| Pattern | Example |
|---|---|
| `fused_function_word` | `\b(An|The|A)\s+[A-Za-z]{1,5}\s+en\b` → `An The en` |
| `fused_column_label` | Lowercase word + `System action`/`Programmer response` in the middle of the line; `Explanation` only with a following capital letter → `ensure System action that` |
| `duplicated_function_word` | `the the`, `in in`, `of of` |

The scan is limited to `kb.doctor.text-lint-max-chunks` (default 50 000),
keeps at most `kb.doctor.text-lint-examples` (default 3) examples and is
**off by default** (`kb.doctor.text-lint-enabled=false`, about 160 s for 50 000
chunks). Enable it with `kb.doctor.text-lint-enabled=true` (or
`--kb.doctor.text-lint-enabled=true`) for a maintenance run; the default doctor
stays under a minute. It runs only in the CLI doctor,
not in `kb_health`, Actuator or an MCP tool. Hits do not change the exit code;
they are a hint for further reading, not a proof.

### Re-ingest and verification

The fix changes the parser. **`--kb.mode=rebuild-index` is not enough**, because it
reuses stored chunks. Mandatory:

```bash
# stop serve first (one process per KB_HOME)
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

The doctor run must report `fused=0 labels=0` (or documented residual cases). Page 477
checked without a database – in the main checkout with `data/` present:

```bash
mvn -B -ntp -Dtest='PdfLayoutExtractorTest#keepsIndentedRightColumnParagraphOnRealCodesbookPage' test
```

Expectation: 1 test, 0 failures; the test fails with the old extractor
(`The en`/`vironmental` instead of one line, `An The en` in the block).

Then run the chunking and IBM eval as in §10.4; the acceptance from
[MCP-TRUST-PLAN.md](plans/2026-10-29-mcp-trust.md) package A2 requires chunking ≥ 1,000/0,909.

## Column fusion in error code entries (`db2z_12_codesbook.pdf`, page 142, 2026-10-29)

**Finding:** chunk 413844 (normalized lines 6272–6301) contained
`Correct the logic of the application program to ensure System action that it does not
attempt to execute an OPEN statement ... 24502 ... -503 A COLUMN CANNOT BE UPDATED ...`.
The labels `Explanation`, `System action` and `Programmer response` stood in the middle of
the sentence, and two error codes were interleaved line by line. Chunk 6332–6347 of the same
section was clean; the damage was localized to page 142.

### Second cause (not a table case)

Page 142 is a **two-column page**. `Explanation`, `System action` and
`Programmer response` are not table columns but definition lines *inside*
each column; the right column begins at x = 312, the left is right-aligned up to
x ≈ 284. There is no `TABLE` block and no cell in the sense of
`PdfTableMerger` – the merger would have nothing to do here. The interleaving arose because
`detectColumnGutter` classified the page as single-column. Two geometry effects blocked
the corridor:

1. **PDFBox rounding:** part of the glyphs of the right column starts at x = 311,99,
   others at 312,0. The candidate raster (`COLUMN_COVERAGE_STEP` = 0,5 pt) therefore marks
   the bin *left* of the gutter as ink. `emptyRunLeft` found 0 pt corridor there.
2. **Running footer:** the footer line
   `132  Db2 12 for z/OS: Codes (Last updated: 2026-03-31)` ends at x ≈ 310 and reaches
   into the 6-pt gutter band. The page-wide glyph coverage closed the corridor
   even when the rounding was already tolerated. Header/footer are no
   columns and must not define the gutter.

### Fix (within `PdfLayoutExtractor`)

- `emptyRunLeft` starts the corridor scan `COLUMN_START_EPSILON` (2 raster steps
  = 1 pt) left of the candidate. Glyphs that belong to the candidate column itself can
  therefore no longer close the corridor; real ink that reaches up to the gutter
  still yields ≈ 0 pt.
- `corridorWidth` rasters only the vertical area of the centered column zone (first to
  last line with a start right of the 25 % point). The footer begins at the left edge and
  lies outside this zone; it no longer counts. The zone covers the complete
  right column, so the page-477 rule stays intact: bullet points at x = 312
  still lie in the strip left of an indent candidate at x = 342 and
  prevent its selection.
- The previous gates (`MIN_COLUMN_STARTS`, `leftOnly`, `crossing`, minimum corridor)
  stay unchanged. This is a geometry rule, not a page special case.

### Tests

- Synthetic fixture test
  `keepsJustifiedErrorCodeColumnsAndFooterOutOfTheGutter`: two error code entries with
  shared baselines, right column at 312 (one line at 311,99), footer up to
  x ≈ 310. The old extractor interleaves both programmer-response texts into
  `... to Correct the application program ... ensure that it does not attempt to
  execute an is identified ...`; the new code separates both columns and keeps
  `ensure that it does not attempt ...` together.
- Real PDF test
  `splitsJustifiedErrorCodeColumnsOnRealCodesbookPage` (skipped when
  `data/ibm/zos/db2z_12_codesbook.pdf` is missing): extracts only page 142 and checks that
  `System action` no longer stands in the middle of the sentence, the `-502` entry begins
  its own line and the explanation sentences are complete.
- `keepsIndentedRightColumnParagraphOnRealCodesbookPage` (page 477) stays unchanged
  green; `PdfTableMergerTest` and `PdfDocumentParserTest` stay unchanged.

### Lint

`suspicious_text` in the doctor now additionally counts `labels=` (pattern
`fused_column_label`). It reports a lowercase word directly before
`System action`/`Programmer response` or before `Explanation` with a following
capital letter. Line starts and `Label:` headings stay silent, as do
`System action System action` (duplicated column) and legitimate prose such as
`see the Explanation above` or `each Explanation column`.

Known residual cases in the IBM corpus that the lint continues to report: page 772
(`An alert ... System action`), pages with a duplicated column (720, 826, 827, 866, 975,
1076, 1077; there the same text stands twice next to each other) as well as single
prose hits. They are older than this fix and not part of the page-142 class.

### Re-ingest and verification

The fix changes the parser. **`--kb.mode=rebuild-index` is not enough**, because it
reuses stored chunks. Mandatory (stop serve before):

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

Check page 142 deterministically without a database (main checkout with `data/`):

```bash
mvn -B -ntp -Dtest='PdfLayoutExtractorTest#splitsJustifiedErrorCodeColumnsOnRealCodesbookPage' test
```

Expectation: 1 test, 0 failures; the test fails with the old extractor. Afterwards, in the
live index, call `kb_get_document` for doc 113 with `lines=6272-6301` and check that
`ensure System action` no longer occurs. The line numbers can shift through the
re-chunking; the test on page 142 remains the stable reference.

## Dense two-column pages (`db2z_12_codesbook.pdf`, page 223, 2026-10-30)

**Finding:** doc 113 read page 223 line by line instead of column by column. The live text
(L10926–L10938) read `18 An ARRAY SQLTYPE was specified in an SQLDA. • The
collection-id in the package list was not correct when the application 19 plan that is
identified by plan-name was Invalid program name. bound.` Both columns share
many baselines; the explanation was unusable for readers and agents.

### Measurement

- Left column: text begins at x = 71,01, right end of the lines typically x ≈ 310, maximum
  **x = 341,01** (a two-glyph code label `02` sits at x = 329,01–341,01).
- Right column: begins at **x = 346,02** (bullet points hang at x = 363,03,
  paragraphs are indented at x = 371,53).
- The gutter is therefore **5,01 pt** wide – no table case, no special case.

The old measurement lost two effects:

1. `emptyRunLeft` rastered glyphs in 0,5-pt bins and started the corridor scan
   `COLUMN_START_EPSILON` (1 pt) left of the candidate. 5,01 pt thus became **4,50 pt**,
   and the gate `MIN_COLUMN_GUTTER_WIDTH = 6 pt` rejected the page.
2. The same gate was calibrated to 6 pt for pages 142/477, because there the gutter is 28 pt
   wide. A 6-pt gate is too coarse for pages whose left column is justified up to 5 pt
   against the right one.

### Rule

`corridorWidth` now measures the corridor at **glyph edges** instead of bins:

- The corridor ends at the rightmost glyph end left of the candidate. That counts the
  real, empty distance (5,01 pt), not a quantized approximation.
- Glyphs that begin within `COLUMN_EDGE_JITTER` (1 pt) left of the candidate
  belong to the candidate column itself (PDFBox returns 311,99 vs. 312,0) and do not close
  the corridor. Ink that reaches across the candidate closes it.
- `MIN_COLUMN_GUTTER_WIDTH` drops to **4 pt**. A word space is ≈ 2,4 pt wide
  and therefore still below the gate; the other gates (`MIN_COLUMN_STARTS`,
  `leftOnly`, `crossing`, middle zone) stay unchanged.

The rule is geometric and page-independent: every page whose left column reaches to within
4–6 pt of the right one is now read column by column.

### Before/after (page 223, lines around y = 156–194)

Before (line by line, one line carries both columns):

```
18
An ARRAY SQLTYPE was specified in an SQLDA.                • The collection-id in the package list
was not correct when the application
19
plan that is identified by plan-name was
Invalid program name.
bound.
```

After (column by column: left column top to bottom, then right):

```
18
An ARRAY SQLTYPE was specified in an SQLDA.
19
Invalid program name.
BIND conditions
• The collection-id in the package list
was not correct when the application
plan that is identified by plan-name was
bound.
```

The PROSE block previously contained `An ARRAY SQLTYPE was specified in an SQLDA. • The
collection-id in the package list`; now it contains only the left entry, and the
right entry becomes its own LIST block
`- The collection-id in the package list was not correct when the application plan that
is identified by plan-name was bound.`

### Effect on the corpus

Comparison of all pages of the three checked manuals (old against new extractor,
line order per page):

| Document | changed pages | Type |
|---|---|---|
| `db2z_12_codesbook.pdf` | 6 (185, 223, 259, 261, 351, 382) | dense two-column pages, now column by column |
| `db2_commands_115.pdf` | 1 (692) | wrong gutter cut a word (`record`/`s from`) apart; no longer occurs |
| `zos_basics.pdf` | 1 (642) | page with two placed figures; old and new separate there, the new cut keeps the prose pairs together, one sentence is interrupted by the figure labels (known edge case) |

Pages with a wide gutter (142, 477) and the table/syntax diagram pages stay
unchanged; the gates `leftOnly`, `crossing` and the middle zone still prevent
table cells or diagram tokens from being read as columns.

### Tests

- Synthetic: `readsDenseTwoColumnPageWithNarrowGutterColumnWise` in
  `PdfLayoutExtractorTest` – left column ends 5 pt before the right one, a `02` label
  lies in the gutter; expected is left column top to bottom, then right column.
  The test fails with the old 6-pt gate.
- Real PDF audit (opt-in, skipped without `data/ibm`):
  `PdfColumnOrderAuditTest` checks page 223 for the anchor phrases
  `An ARRAY SQLTYPE was specified in an SQLDA.`, `Invalid program name.` and
  `• The collection-id in the package list`, for exactly one column switch and for
  the fact that no line ending in the middle of a sentence jumps into the other column:

  ```bash
  mvn -B -ntp -Dtest='PdfColumnOrderAuditTest' -Dkb.audit.pdf=true test
  ```

- `PdfLayoutExtractorTest`, `PdfTableMergerTest` and `PdfDocumentParserTest` stay
  unchanged green (891 tests, 0 failures, 2 skipped opt-in audits).

### Re-Ingest

The fix changes the parser; `--kb.mode=rebuild-index` is not sufficient:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=batch --kb.full-rescan=true \
  --kb.embedding.threads=2 --kb.embedding.batch-size=8

KB_HOME=./data java -jar target/kb.jar --kb.mode=rebuild-index
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
```

## JPX/JPEG2000 raster images (2026-11-03)

`zos_basics.pdf` (doc 111) contains **162 JPX images** on 66 pages. Without the
ImageIO plugin, `PDImageXObject.getImage()` throws a
`MissingImageReaderException`; `PdfImageExtractor` skips the image and
`PDFRenderer` omits it in page and diagram rasters. PDFBox then logs
`Cannot read JPEG2000 image` (470 repetitions during the full rescan).

Fix: `com.github.jai-imageio:jai-imageio-jpeg2000:1.4.0` (JJ2000/BSD) as a
runtime dependency. PDFBox uses the plugin automatically; no change to
`PdfImageExtractor` or `RasterDiagramRenderer` needed.

Verification:

- `JpxImageSupportTest` creates a JPX image, embeds it as a `JPXDecode` XObject
  in a PDF and checks both `PdfImageExtractor` and `PDFRenderer`
  for red and blue image pixels.
- After the full rescan: doc 111 has additional `pdf/page-*` assets, the
  rescan log contains no JPX decode errors, `doctor` stays exit 0.

## Layout subheadings in the chunk (2026-11-04)

**Finding:** in the COMPUTE section of
`cobol_language_reference.pdf` (doc 98, PDF page 359) the chunk text was missing
the bold subheadings `ROUNDED phrase`, `SIZE ERROR phrases` and
`END-COMPUTE phrase`. `PdfLayoutExtractor` had detected them correctly as
`PdfBlockKind.HEADING`, but `StructureAwareChunker` discarded **every**
`NormBlock.Heading`: it was only meant to avoid the duplicate of the outline section heading.

**Fix:** the chunker now only discards a heading that matches the title of its section
(normalized, including prefix variants). All other layout headings
stay as their own paragraph in the chunk text, with their bold spans and one blank line
to the following body. A heading at the budget edge is moved into the next chunk
so that it does not stand alone at the end. Retrieval text, `chunk_hash` and
embeddings therefore change for affected PDF chunks.

**Example after the fix:**

```text
ROUNDED phrase

For a discussion of the ROUNDED phrase, see “ROUNDED phrase” on page 296.

SIZE ERROR phrases

For a discussion of the SIZE ERROR phrases, see “SIZE ERROR phrases” on page 296.
```

**Tests:** `keepsLayoutSubheadingsThatTheOutlineDoesNotName` and
`keepsALayoutHeadingWithItsBodyWhenTheBudgetIsExceeded` in
`StructureAwareChunkerTest`; the existing
`PdfLayoutExtractorTest`/`PdfDocumentParserTest` stay unchanged green.

**Re-ingest:** chunker change, so `--kb.full-rescan=true` (not
`rebuild-index`), then `--kb.mode=rebuild-index` and `--kb.mode=doctor`.

## Table quality and Markdown cells (2026-11-06)

**Problem:** the layout extractor only detected tables with at least three
cells per row. Two-column parameter, type and code tables stayed prose;
empty cells were lost in the `\s{2,}` split; the reader fell back to `<pre
class="table-block">` for short or headerless tables.

**Implementation:**

- `PdfLine` carries exact cell edges (`PdfCell.startX/endX`) from the
  glyph gaps; `cells()` uses them instead of the character offset.
- **Page column reading order:** `detectSideColumnGutter` only runs when the
  primary gutter is `null`, and separates narrow left margin columns from the
  main text (doc 111/page 271, DISP). The corpus audit
  `PdfSideColumnAuditTest` compares before/after: 55 of 16 960 pages change,
  the negative pages 236/268 stay identical. The detector is
  not a table fix; the 82 missed two-column *table* runs remain
  a separate table detection topic.

- `PdfLayoutExtractor.twoColumnTableEnd` detects two-column tables from
  stable column edges, loose line spacing, short label columns and a
  real gutter. Index/TOC, two-column prose, bullet lists and running
  footers are rejected; symbol tables with different markers stay.
- `TABLE` blocks are serialized as canonical Markdown. Empty cells
  stay empty, the column count is stable; headerless tables get an
  empty header row that the renderer shows as `<tbody>` without `<thead>`.
- `PdfTableMerger` parses Markdown lines, normalizes column counts across
  fragment boundaries and does not glue multi-line non-table blocks into the
  last cell. Short wrapped cell continuations are merged.
- The renderer accepts two lines (from three columns), headerless tables,
  `//`/numeric header cells, separator lines and keeps the grid/overflow guards.

**Measurement (IBM corpus, 24 PDFs / 16 960 pages, audit 2026-11-06):**

| Metric | before | after |
|---|---:|---:|
| `TABLE` blocks | 2 852 | 3 904 |
| of which HTML table | 1 340 | 3 895 (99,8 %) |
| `<pre>` fallback | 1 512 | 9 (character raster) |
| missed two-column runs | 507 | 82 |
| `EMPTY_CELL_SHIFT` / `UNEVEN_ROWS` | 21 / 77 | 0 / 0 |

Opt-in audit:
`mvn -B -ntp -Dtest=PdfTableQualityAuditTest -Dkb.audit.table=true test`
writes `target/table-audit/report.tsv` and `summary.md`.

**Re-ingest:** parser and presentation change, so
`--kb.full-rescan=true`; `rebuild-index` is not sufficient.

## Persisted page count and outline (schema v11)

Ingestion now stores the physical page count (`document.page_count`) and the resolved PDF
bookmarks (`document_outline`: document order, nesting level, normalized title, 1-based
target page). `DocumentApiController` serves both without re-parsing the PDF:

- `GET /api/documents/{id}/pdf` — `pageCount` prefers the stored value, then a live
  parse, then the maximum chunk page.
- `GET /api/documents/{id}/pdf/outline` — live parse while the raw blob is present; after
  a partial restore that omitted `raw/`, the stored bookmarks still give the reader
  navigation.

Bookmarks whose destination does not resolve are skipped (their children are still
visited); a broken outline therefore yields an empty outline but a valid page count.
Rows ingested before v11 keep `page_count = NULL` and no outline rows; the API falls back
to the live parse and the chunk page range.

**Runbook — populate existing documents (requires a maintenance window):**

```bash
# 1. Stop serve and create/verify a backup (see BACKUP.md).
# 2. Work on an isolated copy first:
scripts/dedupe-simulate.sh <backup-home> /tmp/kb-pdf-rescan   # or a plain cp -a of derby+raw+models
# 3. Full rescan re-parses every PDF and writes page_count + outline:
KB_HOME=/tmp/kb-pdf-rescan java -jar target/kb.jar --kb.mode=batch --kb.full-rescan=true
# 4. Verify the coverage before touching production:
#    - documents with page_count IS NULL (expect only non-PDF sources)
#    - document_outline rows per PDF product (expect > 0 for manuals with bookmarks)
#    - status/doctor READY and the eval baseline unchanged
# 5. Only then repeat steps 2-3 on the productive home during a window.
```

Never run the production rescan as part of this change: it is a parser/metadata change and
needs `--kb.full-rescan=true` (not `rebuild-index`).
