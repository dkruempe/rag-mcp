---
status: active
updated: 2026-12-20
supersedes: []
---

# Search and evaluation

**Reference:** [Documentation hub](README.md) · [PLAN.md §7](../PLAN.md#7-suche-und-index) · [ARCHITECTURE.md](ARCHITECTURE.md) · [CHUNKING-PHASE2.md](archive/plans/2026-10-25-chunking-phase2.md) · [PDF-QUALITY.md](PDF-QUALITY.md)

## Search modes

| Mode | Behaviour | When |
|---|---|---|
| `keyword` | BM25 with identifier boost, no vectors | no model; exact identifiers; debugging |
| `hybrid` | BM25 + body KNN, RRF, heading rerank, MMR | default for `kb_search` and the UI |
| `vector` | cosine KNN only | semantic questions, model available |
| `deep` | `hybrid` + passage-rerank cascade (cross-encoder) | opt-in for hard questions; +~0,35 s p95 |

Without a query vector (model missing/disabled), `hybrid` and `vector` visibly fall back to
`keyword`. `structuredContent.mode` and the UI show the mode that was actually used. `deep`
is a purely client-side opt-in: it resolves to `hybrid` and runs independently of
`kb.search.passage-rerank.enabled`, product scope and trigger. If the rerank model is
missing or the cascade fails, it stays at `hybrid`; the response then shows
`requested_mode=deep`, `mode=hybrid`, `passage_reranked=false`. After a successful rerank
`score_kind` is `passage_rerank` (sigmoid 0–1), otherwise the scale of the resolved mode.
`score_raw`/`score_boost` are omitted for `passage_rerank`.

## Query pipeline

```
Query
  ├─ Normalize (NFKC, strip, ≤ 512 characters)
  ├─ Detect identifiers (SQLCODE, SQLSTATE, EXEC CICS, DFH*, CODE-803 patterns)
  ├─ Escape user text for Lucene (AND/OR/NOT, parentheses, quotes, wildcards)
  ├─ Expand glossary (German → English, term_alias)
  ├─ Remove stop words (DE+EN; identifiers, quotes and Lucene syntax stay)
  ├─ BM25: title, heading_path, body, body_stemmed + identifier/phrase/product anchors
  ├─ Body KNN: multilingual-e5-base, top 50
  ├─ RRF: score = Σ w_i / (60 + rank_i)
  ├─ Heading token rerank (IBM, query/heading overlap)
  ├─ Heading vector rerank (IBM, normalised per document)
  ├─ MMR (hybrid; λ = 0,9) + doc cap
  └─ Snippet + citation
```

### BM25

- Fields and defaults: `title^3.0`, `heading_path^2.0`, `body^1.0`, `body_stemmed^1.5`.
- IBM products (`db2-luw`, `db2-zos`, `db2` as an alias for both, `cics`, `cobol`, `zos`)
  use OR plus technical phrase boosts; Spring/others use AND.
- Identifiers are recognised as exact terms and used as MUST; with 0 BM25 hits there is a
  one-off retry without identifiers.
- Bare SQL codes (`-917`) are recognised as well: catalogue lines
  (`-917 BIND PACKAGE FAILED …`) produce `sqlcode -917`/`sqlcode 917` on the index side,
  and on the query side a standalone code counts too. If the highlighter does not show the
  code, the snippet extractor centres the window on the catalogue line. After changes to
  the identifier fields, `--kb.mode=rebuild-index` is enough (no re-parse/re-chunking).
- Product anchors (pure query boosts):
  - COBOL statement names → `<verb> statement` heading + `title:"language reference"`.
  - Db2 SQL statements → SQL Reference; Db2 CLP commands → Command Reference.
  - z/OS facility terms → matching heading phrases.
  - CICS commands (`RETURN`, `LINK`, `XCTL`, …) → heading/body.
  - Db2 `SQLCODE`/`SQLSTATE` without a concrete code → SQL Reference; concrete codes
    (`SQLCODE -803`, `SQLSTATE 42703`) → title anchor on the code catalogue
    "Db2 12 for z/OS: Codes". The anchor runs for both Db2 platforms; for
    `product=db2-luw` the product clause filters the z/OS codes book out beforehand.

### Vectors

- Model: `multilingual-e5-base`, 768 dim, int8 ONNX, ~266 MB.
- Query prefix `query: `, passages `passage: `; vectors mean-pooled and L2-normalised.
- Cache in Derby, key `(chunk_hash, model)`. Heading vectors: `model` with suffix
  `#heading`.
- **Scores:** Lucene reports COSINE as `(1 + cos) / 2`; a value of 0,92 is therefore
  cos ≈ 0,84. `kb_search` reports `score_kind` (`bm25`, `rrf`, `lucene_cosine`) and, for
  vector hits, additionally `similarity = 2·score − 1`. The cosine bands of the
  corpus are 0,82–0,86, an absolute threshold is not possible on that basis.
- **Unfiltered KNN:** Without a product filter, long generic PDF chunks dominate the
  neighbourhood (mean-pooled, close to the corpus centroid). The vector branch is damped
  to `w=0.4` there; `mode=vector` remains a diagnostic tool, not a default.
- Without a model, `keyword` stays the stable baseline.

### Fusion and reranking

- **RRF:** `score = Σ w_i / (60 + rank_i)`. Product-bound `w_bm25=1.0` applies
  (IBM and `spring-batch` 5.0), unfiltered `w_bm25=3.0` and `w_vector=0.4`. The reason: a
  hit in both lists collects two terms and would otherwise beat every pure
  BM25 hit; the lexically best chunk would vanish behind vector noise. On a
  tie the BM25 order stays ahead of the vector order; chunk IDs are not a
  relevance signal.
- **Lexical anchor:** The BM25 top-1 chunk is exempt from the doc cap, but only
  when the request is **unfiltered** and the vector branch does **not** confirm it. Exactly
  this case (BM25-only, absent from both lists) used to be displaced by the cap. One anchor
  per document pushed chunking recall from 1,000 to 0,966 and was therefore
  discarded.
- **Heading token rerank:** `score *= 1 + |Query ∩ Heading| / |Query|`, IBM-only,
  English-stemmed, identifier queries unchanged.
- **Heading vector rerank:** cosine query ↔ stored heading vector, **per document**
  min-max normalised, `score *= 1 + 14.0 · norm`, IBM-only. The vector is stored as a binary
  `StoredField` in Lucene so that every candidate is scored exactly. The boost is a pure
  scalar (no extra I/O); `KB_SEARCH_HEADING_VECTOR_BOOST` overrides it.
- **Score transparency:** Every hit carries `score_raw` (fusion value **before** the
  heading reranks) and `score_boost` (`score / score_raw`, `1.0` without boost). The
  heading vector boost is a pure multiplier (×1…15), which is why IBM hits
  with a heading match typically reach 1–2 while unboosted Spring hits stay at ~0.03. Both
  values are RRF; compare `score_raw` **within one query**, not `score` across
  products. `keyword`/`vector` set `score_raw = score` and `score_boost = 1.0`.
- **Mixed queries:** Both IBM heading signals only run when `product` itself is an
  IBM product. Without a product filter, e.g. `Spring Batch` would push a z/OS batch chapter
  against Spring pages that never receive the boost.
- **Structural pages:** `navigation-penalty` (default 0,5) halves Antora index pages
  (`.../index.adoc`, `.../index.html`); `appendix-penalty` (0,5) damps the generated
  app properties appendix. Both only take effect in hybrid and only on those URIs. Measured:
  Spring MRR 0,795 → 0,835; IBM, Spring Batch and chunking unchanged. `0` disables
  the respective penalty.
- **Vector degeneration:** Chunks with fewer than two letters (`©`, `5.6`, date lines)
  stay findable via BM25 but receive no body/heading vector. Their mini-embedding
  is otherwise similar to almost every query and displaces the correct BM25 hit via RRF.
- **MMR:** `λ=0.9`, relevance from the fusion score, similarity as Jaccard of the body
  tokens, doc cap 2 (4 per IBM product). `λ=1.0` disables diversity. The selection runs
  up to `MAX_RESULTS` (200) so that `total_matches` is window-independent; snippets are only
  generated for the requested window.
- **Hit counts:** `total_matches` counts the hits **reachable** after the doc cap
  (window-independent), `candidate_matches` the raw hits before the cap. Only then does
  `offset + returned < total_matches` reliably mean "there is another page".
- **Origin per hit:** `keyword_rank` and `vector_rank` (1-based, `null` if the hit is
  missing in that branch) make the RRF order traceable.
- **Score scale:** `score_kind` says what `score` means. `rrf` is a fusion value,
  not a similarity measure: a branch at rank *r* contributes `w/(60+r)`, i.e. ~0.016 at
  rank 1 and ~0.014 at rank 10 (product-bound, `w=1.0`); with both branches and
  higher weights, typical values are **0.02–0.1**. An RRF score of 0.03 is
  therefore normal and not a quality defect. BM25, RRF and cosine values are
  not comparable with each other.
- **Lexical guard:** `kb.search.min-lexical-overlap` (default 0 = off) removes
  **vector-only** candidates in hybrid whose body contains fewer than N query content tokens.
  BM25 hits always stay. On all eval sets (232 questions) `1` is rank-neutral, but
  a purely semantic question can have zero lexical overlap with all passages — the
  vector branch would then be empty and hybrid would fall back to keyword. The guard
  stays opt-in for that reason; the origin of every hit is shown by `keyword_rank`/`vector_rank`
  instead.

### Hit provenance

Every hit describes itself; the fields live in the Lucene index and in the MCP hit:

| Field | Meaning |
|---|---|
| `chunk_kind` | `prose`, `code`, `table` or `list` (from `chunk.kind`). |
| `section_ordinal` | 0-based ordinal of the section; `null` if the chunk belongs to no section. Two hits with the same `doc_id` and the same `section_ordinal` are siblings of one section (e.g. catalogue line + prose explanation), not duplicates. |
| `snippets_are_excerpts` | Root field `true`: `snippet` is an excerpt of the chunk body, never the full text. |
| `index_generation`, `indexed_at` | `lucene_gen`/`updated_at` from `kb_stats`; they make stale chunk IDs visible. Informational only, not a substitute for `kb_health`. `lucene_gen` is a maintenance counter, not a corpus fingerprint. |
| `build_sha`, `build_dirty`, `build_time`, `build_branch` | Build origin from `git.properties`/worktree marker (overridable via `KB_BUILD_*`); in the `kb_search` root, in `kb_get_document`, and in `kb_health`/`kb_stats`. The public actuator exposes only the health status by default. |
| `corpus_fingerprint` | `chunk_count:document_count:max_document_rev:` plus SHA-256 over sorted `document.id:content_hash`; in `kb_stats`, `kb_health` and `doctor`. Changes only when document/chunk content changes, not when `lucene_gen` changes. |

`chunk_kind` and `section_ordinal` are written at indexing time: `IndexedChunk`
carries both, `section_ordinal` comes from `section.ordinal` (join in
`JdbcChunkRepository`, **no** schema change). An index without these fields returns
`null`; `--kb.mode=rebuild-index` is enough to backfill them (no re-parse). Parser,
chunker or page changes still require `--kb.full-rescan=true`.

### Citations

Every hit contains:

```json
{
  "doc_id": 108,
  "heading_path": "IBM Db2 V11.5: SQL Reference > Chapter 1. SQL > Statements > LOCK TABLE",
  "lines": {"start": 3583, "end": 3583},
  "pages": {"from": 1764, "to": 1764},
  "citation": "[108:L3583-L3583]"
}
```

`kb_get_document` resolves the line range and accepts `chunk_id` (the `id` field
of a hit) or `lines` (`L3583-L3583`) for it; the chunk is found even when it
sits behind the default token budget. A line range is **best effort**: if it does
not match a chunk exactly, the service resolves it by largest overlap and marks
the result with `line_range_alignment: "overlap"`, `unaligned_range: true`,
`resolved_citation` and `line_range_warning`. For stable citations across re-ingests,
`chunk_id` is the exact path; `lines` can point at a different
chunk after a re-ingest. `kb_get_document` additionally returns
`doc_rev`, `content_hash`, `chunk_hash`, `index_generation` and `indexed_at`. Without a
budget cut-off it returns the
**complete chunk text** and is therefore the basis for judgements about parser quality,
duplicates and chunk content; the `snippet` from `kb_search` is too short for that. The answer
reports `truncated` and `next_section_ordinal` so that a partial document does not count as
full text.
For a focused read (`chunk_id`/`lines`), neighbouring chunks of the document are
included by default (`include_neighbors` default `true`; `include_neighbors=false`
returns the bare chunk). The focus chunk always comes, neighbours only as long as the
token budget lasts; instead of `next_section_ordinal` the answer then returns `next_chunk_id`;
`kb_get_document(chunk_id=<next_chunk_id>)` continues exactly at the cut-off point. A
`section_ordinal` read is unchanged: there `include_neighbors` defaults to `false`,
because the section already provides the context. A `section_ordinal` outside
`0..total_sections-1` is a structured `unknown_section` error with a valid
range; sections without chunks are
marked with `empty: true` and skipped when reading without an ordinal. The UI uses
`/document/108?chunk=<chunkId>&lines=L3583-L3583#chunk-<chunkId>` for exact hits and
highlights the cited chunk. `?lines=Lx-Ly` stays compatible as a fallback. For PDFs,
`/document/{docId}/pdf/view?page=N` opens the original page with all graphics and vectors
in the page-wise viewer; the complete PDF stays reachable under `/document/{docId}/pdf`.
`pages` in the search hit is the physical PDF page.

## Answerability

`kb_search` returns `answerable`, `confidence`, `answerability_reason` and the
stable `answerability_status` (`answerable`, `no_match`, `insufficient_evidence`,
`query_too_generic`, `offset_exhausted`, `conflicting_evidence`; multi-product MCP
responses additionally use `partial_evidence`). Reasons additionally include
`identifier_absent`, `entity_absent`, `product_mismatch`, `low_coverage`,
`multi_product_partial` and `multi_product_insufficient`. `no_match` is reserved for a
genuinely empty result set; when passages were retrieved but share too little of the
question's vocabulary the reason stays `low_coverage` and the status is
`insufficient_evidence`, so status and reason never contradict each other.

`conflicting_evidence` downgrades an otherwise answerable verdict when two passages state
different values for the same entity within the same product/version scope. Conflicts
across products or versions remain legitimate context differences and do not downgrade
the verdict. A multi-product question is split into per-product sub-questions; if at
least one product has answerable evidence but not all do, the MCP aggregate reports
`partial_evidence` with `answerable=false`, `primary_answerable=false`,
`sub_questions_with_hits` and `missing_sub_questions` — partial evidence is never a
complete answer.

The verdict is a property of the **query plus the reachable evidence head**, independent
of `top_k` and `offset`: retrieval always keeps a fixed head of at least the first ten
reachable hits with full bodies for the gate. Coverage uses the first five reachable
hits; strict entity checks use the full bodies of those five plus the snippets of the
ten-hit head; the product-mismatch override reads the product-bearing hits in the
five-hit window of the reachable ranked head, not the requested page. Only a page that is
empty solely because of `offset` returns `answerable=false`, `confidence=0` and the
message "Offset is past the last hit; start at offset 0 or lower the offset." —
not the filter advice. The signal deliberately uses
no scores (BM25, RRF and cosine are not comparable) but the coverage of the
query content tokens in the full text of the first five reachable hits (not in the
display snippet):

```
coverage_v1 = 0.6 · coverage(Top-1) + 0.4 · coverage(Top-5)
answerable  = identifier_anchored || coverage_v1 >= 0.55
```

`confidence` is the reported evidence value (`evidence_confidence` is the same value) —
the scalar the decision was actually compared against. Its basis is reported in
`confidence_basis`: `term_coverage_v1` for the unweighted v1/mixed/strict scalar,
`identifier_anchor` when an exact identifier anchor decided the verdict, and
`calibrated_probability` under the calibrated rule. The scalar is never swapped for an
IDF view in the reported field; `coverage_v1` is always returned in addition, and
IDF-weighted feature values stay diagnostics for v2/calibrated. The `answerable` decision
still depends only on the active gate — an `answerable=true` with low `confidence` is
therefore allowed and not an error. If the calibrated rule has no usable model the
response carries `answerability_calibration_degraded: true` and falls back to v1
(documented fallback, not a silent alternative).

Technical capitalisation: For `cobol`, `cics`, `jcl` and `db2`/`db2-luw`/`db2-zos`
an upper-case query token such as `WHEN`, which is otherwise a stop word or not a
content token, counts as a technical token — but only when the evidence contains it
**case-sensitively** (code, syntax diagram). Prose `when` and queries without a
product scope do not trigger the exception; the global stop word list stays
unchanged.

An exact identifier in the top hit (`SQLCODE -803`, `DFHAC2206`, `EXEC CICS LINK`)
overrides the coverage; code catalogues that only print `-803` count as
anchors as well. With `answerable=false` the MCP text starts with a warning sentence and names
correction suggestions. Off-corpus questions (Kubernetes, Kafka, React, …) are therefore marked
as not answerable, although BM25 still returns hits.

The coverage is computed from **title, heading path and full chunk text**, not from
the display snippet: `max_snippet_tokens` does not change the verdict (40 and 300 tokens
yield the same value).
German questions have their own threshold (0,40 instead of 0,55), because the evidence
is English and word coverage is therefore systematically lower; the off-domain probes
stay below the threshold regardless.

### How a German question is detected

`ZeroHitDiagnosis.looksGerman` decides whether the German threshold (0,40) applies, whether
`SearchService` additionally scores the expanded form and whether the function word filter
runs. A query counts as German when **one** of the three markers matches:

- **Function word** (whole word): `der`, `die`, `das`, `und`, `oder`, `mit`, `für`,
  `ich`, `wie`, `was`, `warum`, `zwischen`, `einen`, `eine`, `einer`, `nicht`, `wird`,
  `sind`.
- **German letter** anywhere in the query: `ä`, `ö`, `ü`, `ß`
  (case-insensitive, so `Ä`, `Ö`, `Ü`, `ẞ` too).
- **Unambiguous German technical noun** as a whole word: `datenbank`, `sperre`, `sperren`,
  `tabelle`, `speicher`, `zeitüberschreitung`, `verriegelung`, `fehler`, `spalte`,
  `zeile`, `datensatz`, `berechtigung`, `konfiguration`, `verarbeitung`,
  `protokollierung`, `wiederaufnahme`, `neustart`.

The noun list is deliberately small and contains no double meanings: `index`, `host`,
`job` or `batch` are English too and would wrongly mark English questions as German. A
noun-only question such as `Datenbank Sperre Zeitüberschreitung` has no
function word; without the noun list it would stay English, 0,55 instead of 0,40 would apply and the
correct Db2 hit would be `answerable=false`. `database lock timeout` stays English.

The function word filter therefore runs for noun-only German questions as well, but has
nothing to remove there; identifiers (`SQLCODE -911`, `server.port`) and quoted phrases
stay unchanged.

Measured effect (20 mixed questions, top 5): **10/10** English and **5/5** German
off-domain probes `answerable=false` (highest confidence 0,36 and 0,34). In-domain
**filtered 18/20** (English 15/15, German 3/5), unfiltered 16/20. The two remaining
German questions fail on word pairs the glossary does not translate
(`übergebe … Daten`, `Platzhalter`); the hit stays visible, the text warns and names
the English technical term plus a product filter.

### What `confidence` is not

`confidence` is **evidence coverage** of the query content tokens in `title + heading_path +
body`, not a probability of correctness or relevance. The basis is reported as
`confidence_basis` in the structured result: `term_coverage_v1` for the unweighted scalar
(`coverage_v1`), `identifier_anchor` when an exact identifier decided the verdict, and
`calibrated_probability` under the calibrated rule. Concretely:

- A high value only means that the question words occur in the hit — not that the
  passage answers the question. A wrong top-1 can reach 0,7–0,88.
- Low values for correct German hits are expected: the corpus is
  English and coverage drops systematically.
- Values are **not comparable across queries** and not between modes.
- `confidence` is no substitute for a full-text look: parser quality and duplicates are
  judged only by `kb_get_document`, not by the score.

## Table retrieval: structural table branch

Tables are found through a dedicated BM25 branch, not through a
score multiplier. The branch only runs for lookup-shaped queries
(`What is …?`, `Which …?`, `Where is …?`) with a lookup word, an
identifier or a cell-shaped token, and only when the table branch
returns a hit with sufficient coverage. For these queries the
heading vector rerank of the whole query is disabled, because it describes the section, not
the table row; the best table branch hit is
cap-exempt. All other queries stay byte-identical.

Metrics (table-bound, not `DocTerm@10`):

- `TableSectionTerm@k`: gold document + gold heading (including numeric
  child sections) + `chunk_kind=table` + term.
- `TableSection@k`: as above without the term.
- `TableDocTerm@k`: gold document + `chunk_kind=table` + term.
- `TableSectionTermStrict@k`: pure heading substring, diagnosis only.
- `table_target_total`: questions with at least one gold table chunk;
  `table_target_anchors` are content-stable (`external_id`,
  `heading_contains`, `must_contain_terms`).

Configuration (defaults):

```text
KB_SEARCH_TABLE_BRANCH_ENABLED=true
KB_SEARCH_TABLE_BRANCH_TOP_K=10
KB_SEARCH_TABLE_BRANCH_WEIGHT=-1        # -1 = product BM25 weight, 0 = off
KB_SEARCH_TABLE_BRANCH_WEIGHT_UNSCOPED=1.0
KB_SEARCH_TABLE_INTENT_MAX_DOC_FREQ_RATIO=0.002
```

`table-boost` stays available as a legacy multiplier, opt-in (`0.0`). A set
`KB_SEARCH_TABLE_BOOST>0` disables the structural branch at startup
(`TableBranchConfigGuard`), so the two signals do not stack.

Measurement on the 38 095-chunk corpus (`38095:207:10339:d6e7…`), `table-boost=0`:

| Set | TableSectionTerm@10 without branch | with branch |
|---|---:|---:|
| blind 36 | 9/36 | **34/36** |
| natural 36 | 13/36 | **30/36** |
| fresh12 | 11/12 | **12/12** |
| tune 24 | – | 23/24 |
| holdout 12 | – | 11/12 |
| headed 36 | – | 35/36 |

Regressions: IBM `0.981/0.855`, chunking `1.000/0.898`, Spring
`1.000/0.866`, Spring Batch `1.000/0.964`; answerability strict TPR 91,7 %,
FPR 1,0 %. Unscoped natural reaches 29/36 with weight 1,0.

`kb_search` hits carry `table_rank` only when the table branch found the chunk;
otherwise the key is missing entirely. `candidate_matches` is the union including the
table branch in table mode.

## Table boost (legacy, opt-in)

`kb.search.table-boost` (default `0.0`) multiplies the
`chunk_kind=table` signal by `1 + boost` after fusion. The gates
`table-boost-products`/`table-boost-query-terms` stay available for rollbacks.
The previously recommended `8.0` values are **outdated**; the
`DocTerm@10` numbers 18/36 → 31/36 are not table-bound and are no
longer reported as a table metric.

The final answerability measurement on the same corpus: 11/12 paraphrases
answerable (TPR 91,7 %), FPR 1,0 % on 300 probes. `boot2` and `cobol2` are
fixed; `cobol1` remains open as a genuine lexical paraphrase. `confidence` stays the
v1/mixed/strict scalar (`confidence_basis=term_coverage_v1` or `identifier_anchor`),
`coverage_v1` remains available separately.

## Filters

### Deterministic query plan

`QueryPlanner` returns a rule-based representation without an LLM: language (shared
German heuristic), products, Db2 platform, platforms (`z/os`, `luw`, `kubernetes`,
`docker`, `linux`, `windows`), versions, document-type hints (`reference`, `manual`,
`error_codes`, `tutorial`, `api_reference`, `release_notes`, `configuration`), intents
(`identifier`, `howto`, `compare`, `config`, `definition`, `troubleshoot`, `table_lookup`,
`lookup`), entities, sub-questions, ambiguities, comparison flag and query-level
`scope_strategy`. Hints never restrict retrieval; only an explicit request filter or the
automatic scope decision does. The web UI defaults to `mode=auto` and shows the effective
scope and resolved mode in the answerability and query-transparency panels.

`kb_search` and the UI support:

- `product`: `db2-luw`, `db2-zos`, `db2` (alias for both), `cics`, `cobol`, `zos`,
  `spring-boot`, `spring-batch`, `home-assistant`, `internal`, …
- `lang`: `en`, `de`
- `license_tag`: e.g. `APACHE2`, `IBM_COPYRIGHT`, `COMPANY_INTERNAL`
- `top_k`: 1–20 (MCP default 8)
- `mode`: `auto` (MCP default: `keyword` for identifier queries, otherwise `hybrid`),
  `hybrid`, `keyword`, `vector`, `deep`
- `max_snippet_tokens`: 40–1000 (default 300)

**Db2 for z/OS coverage is codes-only.** The `db2-zos` product contains exactly one
document, the *Db2 12 for z/OS: Codes* manual. Administration, SQL reference,
performance, security and installation guides for Db2 for z/OS are **not** in this
corpus. The filter label says `Db2 for z/OS (codes only)`, and `kb_search` adds
`coverage.scope=codes_only` to a response whose effective product is `db2-zos`.
A z/OS question outside the error-code catalogue is not answerable from this product;
use `product=db2-luw` for LUW documentation and `product=zos` for z/OS system
programming. Adding more Db2 for z/OS manuals is a source/licensing decision.

**Db2 platform alias.** `db2-luw` (Db2 V11.5 LUW) and `db2-zos` (Db2 12 for z/OS)
are separate products; an exact filter returns only the respective platform.
`product=db2` stays valid as a compatibility alias and filters on
`product in (db2-luw, db2-zos)`. If a page filtered this way returns hits from **both**
platforms, `kb_search` sets `platform_ambiguous=true` and suggests
`product=db2-luw` or `product=db2-zos`. Glossary aliases and canonical rules stored
with `product='db2'` apply to both platforms.

The web UI offers `product`, `lang` and `license_tag` as dropdowns. The values come
from the `ACTIVE` documents (`SELECT DISTINCT`), extended by known products
(`db2-luw`, `db2-zos`, `cics`, `cobol`, `zos`, `spring-boot`, `spring-batch`,
`home-assistant`, `internal`)
and languages (`en`, `de`), so that the filters are complete even with patchy metadata.
`db2` deliberately does not appear in the dropdown; it is only an alias.
The snapshot is cached for 60 seconds; a DB error falls back to the defaults.

With a known product, always set `product`: it activates the product-specific weights,
anchors and the doc cap.

**Auto-scope (default on).** With an empty `product`, the search path sets the product
that the question names unambiguously (Db2 and its concrete `db2-luw` / `db2-zos`
platform spellings, CICS, COBOL, HLASM, z/OS, Spring Boot, Spring Batch, Home Assistant,
PostgreSQL, Docker, Kubernetes, Maven, Gradle, JUnit, TypeScript, Clean Code), before the
glossary expansion. Product signals include technical vocabulary (e.g. uppercase COBOL
statements such as INSPECT/EVALUATE, Db2 LBAC/PL/SQL/RESTORE DATABASE/access plan, z/OS
VTOC/LPA/load library/object deck/binder/coupling facility/data spaces/DD statement,
PostgreSQL autovacuum/MVCC/execution plan). Shared vocabulary such as `SQLSTATE` is not
treated as an unambiguous Db2 signal; a concrete Db2 platform phrase such as
`Db2 12 for z/OS` maps to that one platform instead of adding `zos` as a second product.
If the question names several products, the filter stays empty and each named product is
guaranteed an early head slot through `kb.search.multi-product-scope-enabled` (default
on: a missing product is promoted to rank 3/4 without disturbing the original rank-1
hit). If the question names no product, the deterministic `ProductEvidence` layer may
still scope a clear corpus-statistics majority; its evidence tokens include the
product-agnostic glossary expansion, including product-scoped alias translations used as
evidence hints only (never as filters). A German query is additionally matched with a
symmetric light stemmer and compound splitting against the existing glossary entries
(no new synonyms). Nothing guesses when evidence is weak or ambiguous.
`KB_SEARCH_AUTO_SCOPE=false` restores the old unfiltered behaviour; `query_log.product`
shows the effective product, and the search result/MCP response carry
`scope_strategy`/`scope_reason` next to `effective_product`.

**Unscoped retrieval (2026-12-16 phase 2).** For a question that names no product:
`kb.search.unscoped-canonical-rules-enabled` (default on) appends matching canonical
query terms (product-scoped rules such as `EXPLAIN`, `VACUUM`, `pg_dump`, `truncate
table`, `savepoint`, `listagg`, `nested cobol programs`) without adding a product filter.
`kb.search.unscoped-heading-token-rerank-enabled` and
`kb.search.postgres-heading-token-rerank-enabled` (default on) apply heading-token
overlap reranking to IBM and PostgreSQL candidates in unscoped English questions; scoped
IBM queries keep their existing heading token/vector rerank. German unscoped questions
are excluded from the new unscoped heading rerank because their partial expansion makes
heading overlap noisy. Measured on the 240-question internal validation subset (overlapping
development IDs; not an independent holdout) and development sets:
PostgreSQL 20 R@10/MRR 0.350/0.241 -> 0.900/0.604; German 35 0.657/0.507 ->
0.800/0.576; IBM unscoped 162 0.802/0.647 -> 0.901/0.783; IBM scoped 162 0.969/0.852 ->
0.981/0.863; validation subset 240 0.767/0.618 (prior recorded) -> 0.850/0.694; Spring Boot,
Spring Batch, chunking, mixed and cross-product did not regress. The opt-in
`kb.search.cics-identifier-heading-rerank-enabled` is off by default because it improved
IBM CICS ranks but demoted two valid chunking results; `kb.search.evidence-product-diversity-enabled`
is also off (marginal recall gain with small MRR regressions on other sets).

**Auto-correct (opt-in).** With `kb.search.auto-correct=true`, the search path checks before
the search whether a content token is missing from the index vocabulary (title, heading or
body). If one is missing and the query contains no technical identifier, exactly one
unambiguous correction is attempted and the search is repeated once. The corrected query
appears in `expanded_query`. The default is `false`. The correction is adopted only if
every correction term appears in the top-1 of the corrected run (title, heading or
snippet), is missing from the top-1 of the original run and the number of reachable hits
does not drop. Otherwise the original stays: query, ranking and `expanded_query` do not
change.

## MCP contract

- **Query echo:** `query` and `expanded_query` are normalised to 512 characters;
  `query_truncated=true` indicates that the input was longer. The raw input is not
  mirrored back.
- **`expand`** (default `true`): disables the glossary expansion per call without
  restarting the server.
- **Errors** come structured as `{code, message}` instead of raw text:
  `invalid_query` (Lucene parse error), `invalid_argument`, `unknown_section`,
  `unknown_document`, `unknown_chunk`, `lines_out_of_range`, `ambiguous_selector`.
- **Unknown product:** `zero_hit_reason=unknown_product` plus a list of the known
  products; a typo no longer leads silently to zero hits.
- **Unknown version:** `zero_hit_reason=unknown_version` plus the versions that are
  actually indexed for the requested product (`db2` includes both platforms),
  e.g. `Version "9.9" is not indexed for db2; available versions: 11.5, 12. Try without
  version.` A valid version filter keeps `filter_mismatch`. The search is never silently
  repeated without a version.
- **Mode:** `mode=auto` (MCP default) resolves to `keyword` when
  `IdentifierExtractor.extractQuery(query)` finds an identifier, otherwise to `hybrid`.
  `mode=deep` always resolves to `hybrid` and enables the passage-rerank cascade for
  this one request. `requested_mode` echoes the requested mode (`auto`, `deep`),
  `mode` shows the resolved mode; `passage_reranked` says whether the cascade actually
  reordered the candidates.
- **Language filter:** `lang` filters the **document** language. Only `en` is
  indexed; any other value returns a structured `unsupported_language` error with
  `details.supported: ["en"]` instead of an empty page or a localized schema failure.
- **Self-description:** Every hit carries `chunk_kind` and `section_ordinal`; at
  root level there are `snippets_are_excerpts: true`, `answerability_method` and
  `index_generation`/`indexed_at` (from `kb_stats`). `snippet` is always an excerpt,
  never the chunk: parser, duplicate and content judgements only after `kb_get_document`.
- **Score:** `score` is only comparable within the same `score_kind`. RRF values
  are by construction at ~0.02–0.1 (`1/(60+rank)`), BM25 and cosine values on
  other scales; see "Fusion and reranking". In addition, every hit reports `score_raw`
  (4 decimal places, fusion value before the product-specific heading boost) and
  `score_boost` (2 decimal places, `score / score_raw`). For
  `score_kind=passage_rerank` the `score_raw`/`score_boost` are omitted: `score` is then the
  cross-encoder sigmoid, not a fusion value. The root `score_note` points this out. Example
  from a measurement: `deadlock…` (db2) 1.832 and `actuator…`
  (spring-boot) 0.033 are the same RRF scale — the first value is boosted
  (`score_boost` > 1), the second is not (`score_boost` = 1.0).
  Compare `score_raw` within one query, then, not `score` across products.
- **Health:** `embedded_vectors` (distinct cache rows), `covered_chunks`,
  `embedding_coverage_ratio`. `embedded_chunks`/`embedded_coverage` remain as
  deprecated aliases. READY is only reported when `covered_chunks == chunks`; orphans are
  informational.

## Glossary expansion

German questions about English manuals are expanded with English technical terms before
BM25 **and** embedding. The source is `term_alias`; the seed file
`src/main/resources/db/seed-term-alias.sql` is applied idempotently on every start
(currently around 170 terms). Add your own synonyms as extra rows, do not delete seed rows —
they are added again on the next start.

```sql
-- product is optional; NULL = all products
INSERT INTO term_alias (term_de, term_en, product)
VALUES ('sperre', 'lock', 'db2');
```

Rules: whole-word matching (no hit in `Tabellenspalte` for `tabelle`),
case-insensitive, at most `kb.search.glossary-max-terms` additions, no duplicates.
The expansion only affects the search path; `query_log` stores the original question
(`query_text`) and the expanded form (`expanded_query`), the MCP response shows the
original question. The seed is applied idempotently at startup; direct changes to
`term_alias` take effect after the next cache reload (see below).

`QueryExpander` keeps the patterns in a cache and reloads it after
`kb.search.glossary-refresh-seconds` (default `300`) under a lock; direct changes to
`term_alias` therefore take effect without a restart. With `0` the cache stays for the lifetime
of the process (old behaviour: change only after a restart). Changes to
`seed-term-alias.sql` still need a restart, because the seed is only applied at startup.
Product-bound aliases only apply when `product` is set; they are ignored
for other products. An alias stored with `product='db2'` applies to
`db2`, `db2-luw` and `db2-zos`; platform-specific aliases stay limited to their platform
(a `db2` request covers both).

| Field | Default | Meaning |
|---|---|---|
| `kb.search.glossary-enabled` | `true` | expansion **and** function word filter on/off |
| `kb.search.glossary-max-terms` | `12` | upper bound of the additions |
| `kb.search.glossary-refresh-seconds` | `300` | cache TTL in seconds; `0` = never reload |

### Function words (query filter)

After the expansion, `QueryExpander` removes German and English function words from
the query. BM25 and embedding see the same filtered form; `query_log` stores the
original question and the filtered form (`expanded_query`), the MCP response still shows
the original question, only `expandedQuery` is filtered.

Rules (deliberately conservative so that the filter destroys nothing):

- Tokens with a digit (`SQLCODE -803`, `DFHAC2206`, `v12`), tokens with
  an internal identifier separator (`server.port`, `LOGIN#1`, `exactly-once`) and tokens
  with Lucene syntax (`(`, `)`, `*`, `:`, `+`, `[1 TO 5]`, `AND`/`OR`/`NOT`) are never removed.
  Lower-case
  `and`/`or` are normal words and are filtered, upper case is syntax.
- Text in double quotes (phrases) stays unchanged, including the
  spaces inside the phrase.
- If the query consists only of function words, it stays unchanged; an
  empty query never results.
- The word list lives once in `Answerability` (`isStopword`) and is shared by the coverage
  gate and the filter, so that retrieval and answerability do not drift apart.

Example: `Tabelle ist gesperrt, was tun?` becomes
`Tabelle gesperrt, locked table` after expansion and filtering; `ist`, `was` and `tun` no
longer produce BM25 hits or highlight spans.

New alias rows (2026-10-29, global apart from the existing ones): `speicher`→`memory`,
`bufferpool`→`buffer pool`, `verriegelung`→`lock`, `zeitüberschreitung`→`timeout`,
`berechtigung`→`authorization`, `zeile`→`row`, `datensatz`→`record`. `tabelle`, `spalte`,
`sperre`/`sperren`, `gesperrt` and `fehler` already existed; `index` is deliberately not
added, because the word is identical in both languages. `speicher` additionally has the
z/OS alias `storage`; with `product=zos` both apply, which is uncritical because of OR BM25.

The alias cache is reloaded after `kb.search.glossary-refresh-seconds` (default
`300`); `0` loads it only once and requires a **restart** of `serve` for changes.

## Evaluation

The gold set lives in
[`src/test/resources/eval/questions.yaml`](../src/test/resources/eval/questions.yaml)
(30 Spring questions),
[`questions-ibm.yaml`](../src/test/resources/eval/questions-ibm.yaml) (160 IBM questions) and
[`questions-ibm-chunking.yaml`](../src/test/resources/eval/questions-ibm-chunking.yaml)
(29 structure questions for tables, code, errors, multi-page sections, syntax and headings)
as well as
[`questions-spring-batch.yaml`](../src/test/resources/eval/questions-spring-batch.yaml)
(23 questions about the Spring Batch 6.0 reference; one validate question was added on
2026-12-13 to reach the optimizer's 10/10 split).

Spring Batch 6.0, hybrid, top 10: recall **1,000**, MRR **0,854**, p95 **152 ms**.
These values were measured on the 22-question set; the 23-question set was re-measured on
2026-12-13 (recall 1.000, MRR 0.965, see `docs/SOURCES.md`).
With cross-encoder rerank (`kb.rerank.enabled=true`, top 10): MRR **0,938**, p95 **778 ms**.
The default uses the reranker only for `spring-batch` and only on the top N
(`top-n=5`, p95 284 ms); the top-10 measurement is the full-rerank comparison.

In addition there is the set
[`questions-home-assistant.yaml`](../src/test/resources/eval/questions-home-assistant.yaml)
(20 questions about integrations, docs, dashboards, templates, automations and the Tile
card). The gold paths are
confirmed: all 14 original `external_id`s were checked on 2026-11-09 against
`git ls-tree -r --name-only HEAD -- source` of the real
`home-assistant/home-assistant.io` checkout (branch `current`), 14/14 are
present; the six paths added on 2026-12-13 were checked against the live corpus (top-10
hit and exactly one active target document). The admin whitelist (`AdminEvalService`) lists
`questions-home-assistant.yaml` as a bundled eval set.

The twelve `questions-*-coverage.yaml` sets (`clean-code`, `db2-zos`, `docker`, `gradle`,
`hlasm`, `home-assistant`, `junit`, `kubernetes`, `maven`, `postgresql`, `spring-batch`,
`typescript`) are **coverage-only, not re-measured**: 20 questions each, exactly 10 tune /
10 validate, so every product (including the `db2` alias) is optimizer-eligible. They do
not replace the benchmark sets above and do not change any recall/MRR value in this
document.

On 2026-12-13 the canonical per-product sets were also extended to a 10/10 split by
appending 52 curated questions (clean-code 6, docker 3, gradle 7, home-assistant 6,
junit 8, kubernetes 7, maven 8, postgresql 1, spring-batch 1, typescript 5). Every new
question was checked against the live corpus: its target document is a top-10 hybrid hit
under the section heading, contains the declared terms, and resolves to exactly one active
document (`EvalQuestionResolvabilityAuditTest`). The per-product rows in the
`docs/SOURCES.md` table were re-measured afterwards; the dated Spring Batch and
home-assistant baselines in this document keep their earlier measurements.

**First HA baseline** (2026-11-10, hybrid, top 10, branch `current`, commit
`f7e0841f1ce2c7139a29abc4bf681d5a9bddd04e`, corpus 25 462 chunks / 3 608 documents):
recall@10 **0,571**, strict recall@10 **0,571**, MRR@10 **0,403**, strict MRR@10
**0,403**, p50 **70 ms**, p95 **132 ms**; `section_rate` 0,571, `doc_term_rate` 0,357,
`termMatched` 3/3, `citationResolvable` 8, 14/14 questions resolved validly. The
cross-encoder is **not** active for `home-assistant` (`kb.rerank.products` lists only
`spring-batch`); the values are measured without rerank. Because of their own
`corpus_fingerprint` (`25462:3608:7216:8333d284edb82d74c8b96412c11c2dc044c3d6a7467f5f9f36208470f958186a`)
they are **not** comparable with the IBM/Spring corpora:

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/home-assistant-docs.yml \
  --kb.mode=eval \
  --kb.eval.file=src/test/resources/eval/questions-home-assistant.yaml \
  --kb.eval.mode=hybrid
```

After a change to the Markdown parser, run `--kb.full-rescan=true` first
([SOURCES.md](SOURCES.md#home-assistant)); `rebuild-index` does not re-parse.

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid
```

The run measures against the **live index**. Missing documents become `invalid` (exit 2), not
silently counted as zero. The warmup is reported separately and does not count into p50/p95.
`--kb.eval.diagnostics=true` writes `eval-diagnostics.md` with the top-k hits per question.
`eval-report.json` now also contains explicit `recallAt1`/`recallAt5` (and strict variants),
per-question `effectiveProduct`/`scopeStrategy`/`scopeReason`, a `scope` summary with
`labelledQuestions`/`falsePositives`/`falsePositiveRateDenominator` plus separate
`goldNullQuestions`, and a `runConfig` block (split/seed/filter/question counts/config hash).
`corpus.contentSha`/`corpus_content_sha256` is the content-only corpus identity; build metadata
stays in `corpus` for provenance.

`kb.eval.split` splits the loaded question set deterministically into `tune` and `validate`;
`off` (default) keeps all questions. The assignment per `id` is
`SHA-256(kb.eval.split-seed + ":" + id)`, first byte even → `tune`, odd →
`validate`; the same seed and the same ID always land in the same half. Both halves
are disjoint and together cover the complete set. An unknown value aborts with
an error message. Example:
`--kb.eval.split=tune --kb.eval.split-seed=42`.

`pi-sample` writes an empty `supported` column; a human enters `1/0/true/false/yes/no`.
`--kb.mode=pi-report` reads this CSV (columns by header, quotes/commas/CRLF allowed),
ignores empty labels and writes `$KB_HOME/eval/pi-support.md` plus `.json` with
`supported_rate` overall, per `top_product`, per `answerable_mixed` and the confusion matrix
`answerable_mixed × supported`. Unknown label values abort with the row ID instead of silently
counting as 0. The mode runs before Spring, without a database and without a search run; it takes
no instance lock and therefore also works while `serve` is running.

With `--kb.eval.pi-queries=<csv>`, `pi-sample` searches a fixed
query list again against the current index instead of the log sample. The CSV is read by header
(UTF-8 BOM, CRLF, quotes and commas in fields are allowed) and needs at least `id,query`; an
optional `mode` column overrides `kb.eval.mode`. The output has the same columns as
the sample, including an empty `supported` column, and is therefore directly suitable for
`pi-report`. If the `query` column is missing, the run aborts with an error message. This way the
support rate can be re-annotated on the same IDs after an index or chunking rebuild.

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=pi-sample \
  --kb.eval.pi-queries=data/eval/pi-label-sheet.csv \
  --kb.eval.pi-out=data/eval/pi-sample-post.csv
```

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=pi-report \
  --kb.eval.pi-labels=data/eval/pi-sample.csv
```

### Question schema

```yaml
- id: config-import                 # optional, otherwise q-01 …
  question: "How do I load an extra configuration file with spring.config.import?"
  category: identifier              # identifier | en-natural | de-paraphrase |
                                    # table | code | error | multi-page | syntax | heading
  source: spring-boot-docs          # kb.sources[].name
  external_id: features/external-config.adoc   # OR title_regex
  heading_contains: "Importing Additional Data"
  must_contain_terms: ["spring.config.import"]
```

- `external_id` is resolved exactly; if the ID is missing, the runner accepts an unambiguous
  path suffix. Ambiguous suffixes are `invalid`, not guessed.
- `heading_contains` checks the stored heading path. Right page, wrong
  section does **not** count.
- `must_contain_terms` is checked against the complete chunk text (not only the
  snippet) and is a precision diagnostic value, not part of recall/MRR.
- Unknown YAML fields are an error so that typos do not silently weaken the set.

### Current state 2026-11-01 (important)

> The dev index now holds **205 documents / 35 837 chunks**: 118
> `spring-boot` (89 reference, 28 how-to on `main`, 1 app properties appendix),
> 63 `spring-batch`, 24 IBM. The tables in this section come from round 4
> (2026-10-29, 178 documents / 35 371 chunks) and are **historical**.
>
> Measured today: IBM 162 **0,981/0,865**, Spring 33 **1,000/0,856**,
> Spring Batch 22 **1,000/0,964**, chunking 29 **1,000/0,899**, German 35
> **0,971/0,710**. The pure review code was identical on all five sets; the
> Spring improvement comes from the navigation/appendix penalty and the
> gold hygiene (`profile-specific-files`), not from ranking weights. The
> difference to the tables below is corpus growth, not a ranking regression.

### Refactor verification 2026-12-06 (current local corpus)

The `SearchService`/`LuceneSearchIndex`/`StructureAwareChunker` split was measured on the
local development corpus, **not** on the 2026-11-01 or round-4 corpus:

| Condition | Value |
|---|---|
| Active corpus (2026-12-13) | 6 243 documents, 97 313 chunks, 63 798 sections |
| Active fingerprint | `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a` |
| Active index | generation 548, 97 313 indexed chunks, schema 10 at measurement time (now 12) |
| Measurement snapshot below | 6 243 documents, 97 307 chunks, 63 798 sections |
| Snapshot fingerprint | `97307:6243:23752:14b535329df821e9ad90efa83163965555220a146a48ab0d921e5100e63043a8` |
| Snapshot index | generation 459, 97 307 indexed chunks, schema 8 |
| Code | working tree on commit `a12095a` |
| Models | `multilingual-e5-base` + `mmarco-mMiniLMv2-L12-H384-v1` (spring-batch rerank) |
| Command | `--kb.mode=eval --kb.eval.mode=hybrid --kb.eval.top-k=10` (warmup excluded) |

> **Not comparable:** the metric rows in this snapshot were measured on the older
> 97 307-chunk corpus. The active corpus has a different fingerprint; re-measure
> before comparing numbers across the two.

| Set | Questions | Recall@10 | MRR@10 | p95 |
|---|---|---|---|---|
| IBM 162 (split) | 162 | 0.969 | 0.852 | 195 ms |
| Chunking | 29 | 0.966 | 0.847 | 280 ms |
| Spring 33 | 33 | 0.970 | 0.843 | 140 ms |
| Spring Batch 22 | 22 | **1.000** | 0.964 | 269 ms |
| Mixed 20 (unscoped) | 20 | 0.850 | 0.788 | 342 ms |

**Regression check.** The same IBM set was run with the unmodified `HEAD` jar
(`a12095a`) against the same index: **0.969 / 0.852** — identical to the refactored
working tree. The other sets were not re-run on the old code; the ranking code paths are
covered by `SearchServiceTest`, `LuceneSearchIndexTest`, `AnswerabilityGate` tests and the
structure tests.

The numbers are lower than the 2026-11-01 snapshot because that snapshot measured
35 837 chunks; this corpus is 2.7× larger. Do not compare the two. `scripts/eval-gate.sh`
refuses a comparison across different corpus fingerprints (exit 2) unless
`--allow-corpus-drift` is passed.

### Round 4 measurements (2026-10-29, historical)

Hybrid, top 10, after `--kb.mode=batch --kb.full-rescan=true` (gutter and
error code table fix, Db2 split) and `--kb.mode=rebuild-index`
(1 segment, **35 371 chunks**, coverage 100 %, orphans 0):

| Corpus | Questions | Recall@10 | MRR@10 | p95 warm |
|---|---|---|---|---|
| IBM 162 (split) | 162 | **0,988** | **0,858** | 86 ms |
| IBM 162, strict substring | 162 | 0,969 | 0,845 | 86 ms |
| Chunking set | 29 | **1,000** | 0,899 | 121 ms |
| Spring 33 | 33 | **1,000** | **0,902** | 123 ms |
| Spring Batch 22 | 22 | **1,000** | **0,941** | 284 ms (rerank) |
| Mixed 20 (unfiltered) | 20 | 0,850 | 0,662 | 102 ms |

**What round 4 changed:**
- **Parser:** second root cause fixed — justified two-column error code pages
  (Explanation / System action / Programmer response) were read as one column.
  Lint now `fused=0 labels=1 duplicated=73` (previously 145 duplicated). The corpus
  shrinks to 35 371 chunks as a result; page 6272 is fusion-free.
- **German:** German stop words are only removed for German questions now
  (English questions keep them, because with AND they act as a precision clamp — otherwise
  Spring Batch fell from 1,000 to 0,864). Seven new glossary nouns. The gate also scores
  German questions on the expanded English form and keeps the better-supported
  verdict; "Tabelle ist gesperrt" and "Bufferpool" are now `answerable=true`,
  German and English off-domain questions stay `false`.
- **UX:** `mode=auto` (identifier → keyword, otherwise hybrid), `unknown_version` with a list
  of valid versions, new `kb_list_documents` (6 read-only tools).
- **Known shift:** `cobol-de-redefines` drops from rank 1 to >10 through the filter/corpus change
  (IBM recall 0,994 → 0,988); `chunk-db2-lock-modes` stays at 5.
- **Rerank:** The cross-encoder is now on by default **only for `spring-batch`**
  (`kb.rerank.products`). Measured: Spring Batch 0,854 → **0,941** at p95 284 ms;
  IBM 0,858 → 0,843 at p95 370 ms — therefore IBM stays out.
- **Score transparency:** Every hit returns `score_raw` (RRF before boost) and
  `score_boost`; for IBM the heading boost can raise the value by a factor of ~15–25.
  Within one query `score_raw` is the comparable number.
- **Unfiltered:** Spring 0,967/0,662 (previously 0,651), Spring Batch 0,909/0,675,
  mixed 0,850/0,662. Unfiltered vector stays limited by the corpus size
  (Spring 0,500/0,383).

#### Filtered vs. unfiltered (MCP default)

The MCP default calls `kb_search` **without** `product`. This matrix separates both paths
(`--kb.eval.ignore-product=true` measures the same question catalogue without a product filter):

| Corpus | Mode | filtered | unfiltered |
|---|---|---|---|
| IBM 162 | hybrid | 0,994/0,867 | 0,994/0,865 (160) |
| IBM chunking 29 | hybrid | 1,000/0,899 | 1,000/0,899 |
| Spring 33 | hybrid | 1,000/0,902 | 0,967/0,651 (30) |
| Spring Batch 22 | hybrid | 1,000/0,854 | 0,909/0,675 |
| Mixed 20 (`questions-unscoped`) | hybrid | – | 0,850/0,650 |
| Mixed 20 | keyword | – | 0,750/0,571 |

Before the rebuild, unfiltered hybrid was at 0,767/0,630 for Spring and at 0,864/0,617 for
Spring Batch; unfiltered `vector` at 0,300/0,222 for Spring (after the full rescan
0,733/0,603). Keyword remains the most precise single query for
identifiers (IBM 0,906/0,751, Spring 0,967/0,814 filtered), but
hybrid is now the better default choice, unfiltered as well.

The p50/p95 values are medians from 3 runs (IBM/chunking) or 2 runs
(Spring/Spring Batch) on the same host and the same index copy, interleaved against the
previous state `cdf5bc2`. Before: IBM 67/149 ms, chunking 131/201 ms, Spring 103/164 ms,
Spring Batch 92/148 ms. The quality metrics are unchanged against `14,0`; the
performance work is rank-neutral (0 diffs in all four eval sets).

**Performance changes (model-free):**
- **MMR:** incremental `bestSimilarity` update instead of a full rescan;
  bodies are tokenised once. Exactly the same selection (property test), ~12,5 → ~5 ms.
- **Heading rerank:** query stems once per search, heading stems in the 4096-entry LRU;
  same formula, ~3,1 → ~0,2–1 ms.
- **ONNX:** `kb.embedding.threads` default 4 → 2 (`KB_EMBEDDING_THREADS` overrides);
  on the 4-core host the embedding p95 drops from ~138 to ~83 ms, ranking unchanged.
  The current default is `0` (AUTO, `min(2, max(1, CPUs/2))`): 4 cores → 2, ≤3 cores → 1,
  because 2 threads on 1 core are ~2x slower; explicit `1`/`2` remain authoritative.
- **Query vector cache:** LRU, default 256 entries (`KB_SEARCH_QUERY_CACHE_SIZE`, 0 = off,
  ~0,8 MB); repeated questions save ~32 ms, unique eval queries are unchanged.

**`heading-vector-boost` 3,0 → 14,0 (rank fix).** After the rescan,
`cics-abend-handling` ("How does CICS handle abends in an application program?") had slipped
from rank 1 to rank 2: the gold chunk (`Handling abends and program level abend
exits`, doc 90) sat far back in the BM25 candidate field (rank 50, previous top-1:
rank 13), and the candidates were almost level after fusion. The analysis showed
no logic error — fresh rebuilds with the old and the new version yield identical
ranks; what changed were the BM25 statistics of the corpus. The heading vector rerank
separates the two chunks: gold has cosine 0,8693 (doc-normalised 1,0), the new top-1
0,8518 (0,751). At `boost=3` the wrong chunk wins (0,5129 against 0,4849 for gold),
from `boost=14` the gold chunk. The flip point lies **between 13 and 14**; the margin
is thin at about 0,2 % (1,818 vs. 1,815). That is a tuning point, not a structural solution.

Measured sweep (IBM 160, hybrid, top 10, same data):

| `heading-vector-boost` | Recall@10 | MRR@10 | strict MRR@10 | `cics-abend-handling` |
|---|---|---|---|---|
| 3,0 (old) | 0,9875 | 0,86335 | 0,84876 | rank 2 |
| 12,0 | 0,9875 | 0,86793 | 0,85418 | rank 2 |
| 13,0 | 0,9875 | 0,86793 | 0,85418 | rank 2 |
| **14,0 (new)** | **0,9875** | **0,87106** | **0,85731** | **rank 1** |
| 16,0 | 0,9875 | 0,87106 | 0,85731 | rank 1 |

14 and 16 are identical per question; 14 is the smallest tested value that turns the
question and stays the default. The other sets are rank-equal at 3 vs. 14 (chunking,
Spring and Spring Batch MRR unchanged). On the IBM set, nine questions change:
`cics-abend-handling`, `cics-de-racf` and `db2-cmd-runstats` each 2 → 1, three more
hits stay at the same rank with a more precise heading in the same document. Three
COBOL questions slide within the top 5: `cobol-nat-elementary-moves` 3 → 4,
`cobol-nat-picture-editing` 3 → 5, `cobol-nat-declaratives` 4 → 5 (stays a HIT).

The dev index state of this section (2026-10-28) was **178 documents / 34.791
active chunks**, including **Db2 12 for z/OS Codes** (sidecar: `product=db2-zos`,
`version=12`) and the **Spring Batch 6.0 reference** (63 documents / 439 chunks).
Current state: see [Current state 2026-11-01](#current-state-2026-11-01-important)
(205 documents / 35 837 chunks). Two IBM misses remain:
`cics-define-file` and `db2-ha-hadr` (heading/rank problem, no corpus loss).
Eval reports: `data/eval/summary-2026-10-27/{ibm-fixed,spring,spring-batch,chunking}`
(local, `data/` is gitignored); the 2026-10-28 run with 3,0 is under
`data/eval/eval-report.md`.

The earlier 2026-10-25 baseline (IBM **0,994/0,870**, strict 0,975/0,856,
chunking 0,966/0,888, Spring 1,000/0,903, p95 145/216/148 ms) remains documented as the
previous state.

IBM categories (recall/MRR): identifier 1,000/0,921, en-natural 0,976/0,827,
de-paraphrase 1,000/0,912. The gold hygiene corrected **19 labels**, removed
**no** question, changed no question text, no weights, no index and no
chunk size. The parser fix removed running headers/footers and corrected the
page numbering; the re-ingest ran with `--kb.full-rescan=true` (27.497 chunks).
The group fixes cover option-qualified CICS identifiers (SHOULD instead of
MUST), canonical terms (TRUNCATE/SAVEPOINT/LISTAGG/EXTERNAL/nested),
targeted heading terms (comment lines/hard links/mounting zFS) and an
outline prose fallback for the overlooked `RETURN IMMEDIATE` heading line.
Citations are still resolved via `doc_id` and line range.

**Previous states reported separately:**

| State | Corpus | Recall@10 | MRR@10 |
|---|---|---|---|
| Layout/multi-heading (before gold) | IBM 160 | 0,881 | 0,745 |
| Layout/multi-heading, strict | IBM 160 | 0,856 | 0,728 |
| gold-cleaned | IBM 160 | 0,913 | 0,802 |
| gold-cleaned, strict | IBM 160 | 0,888 | 0,786 |
| gold + parser fix + CICS alias | IBM 160 | 0,925 | 0,817 |
| gold + parser fix + CICS alias, strict | IBM 160 | 0,900 | 0,801 |
| gold + parser fix + group fixes | IBM 160 | **0,994** | **0,870** |
| gold + parser fix + group fixes, strict | IBM 160 | 0,975 | 0,856 |

The earlier phase 1 baseline (IBM 0,825/0,704, chunking 0,966/0,834) remains documented as the
previous state; the layout gain came from the multi-heading split
([PDF-QUALITY.md](PDF-QUALITY.md)), the rest of the jump from the gold hygiene
([QUALITY-REPORT.md](archive/reports/2026-10-25-quality-report.md)).

**Corpus duplicates:** 0 documents with an identical `content_hash`, 0
cross-document `chunk_hash` groups. Three intra-document pairs sit in document
101 (`SNAPDB`) and are repeated table rows, not corpus duplicates.
Near-duplicates across manuals are legitimate and are kept.

**Spring tradeoff:** With e5-small the Spring MRR was 0,933. The drop to 0,903 is
a deliberate tradeoff of the e5-base upgrade; recall stays 1,000. Rollback: see
[PLAN.md appendix F](../PLAN.md).

### Chunking and parser (phase 1/2)

The 160 set measures mostly section hits. For chunker and parser changes there is
therefore a separate **regression set**:
[`questions-ibm-chunking.yaml`](../src/test/resources/eval/questions-ibm-chunking.yaml)
with **29 questions** — `table` 7, `code` 6, `error` 4, `multi-page` 5, `syntax` 6,
`heading` 1. The eval category enum knows these six values.

**Phase 1 baseline (historical)** on the default index (350-token chunks,
boilerplate filter, e5-base, hybrid):

| Corpus | Questions | Recall@10 | MRR@10 | p95 warm |
|---|---|---|---|---|
| IBM chunking | 29 | **0,966** | **0,834** | 169 ms |

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| `table` | 7 | 1,000 | 0,893 |
| `code` | 6 | 1,000 | 0,917 |
| `error` | 4 | 0,750 | 0,625 |
| `multi-page` | 5 | 1,000 | 0,720 |
| `syntax` | 6 | 1,000 | 1,000 |
| `heading` | 1 | 1,000 | 0,333 |

The weakest spots were `error` (recall), multi-page sections (MRR) and the
single `heading` question. The current values after the multi-heading split are below.

**IBM boilerplate filter.** For IBM products (`db2-luw`,
`db2-zos`, `db2` as an alias, `cics`, `cobol`, `zos`) the chunker discards the sections
Contents, Notices, Trademarks, Index, Preface, About this book, Bibliography and TOC-like
sections. These chapters contain many search terms but
no answers.

- Chunks **30 382 → 28 613** in phase 1 (index about 6 % smaller); after the complete
  layout re-ingest (state before the parser fix) **27 617**, of which **26 785 with page metadata**.
  The current parser-fix re-ingest has **27 497 chunks** (current baseline:
  [PDF-QUALITY.md §10.4](PDF-QUALITY.md#104-result-after-re-ingest-2026-10-25-current-baseline)).
- IBM 160 stayed at **0,825/0,704** in phase 1 — neutral, no regression.
- `kb.ingest.drop-boilerplate` (default `true`) is product-scoped; other sources stay
  unchanged. The filter does not change the text of the remaining chunks, so the
  embedding cache stays valid.

**Tables.** AsciiDoc tables with one cell per row (`| Tag`, `| Description`) are
assembled into real Markdown rows; the column count comes from `[cols=...]` or from
the first table row. For IBM products the chunker keeps `TABLE` blocks as separate
chunks; for non-IBM documents (Spring/HTML) a short prose introduction stays with the
table in the same `PROSE` chunk, so that the AND context for BM25 is preserved. The
document reader also recognises Markdown tables in `PROSE` chunks and renders them as tables.
PDF tables are detected heuristically from the
column-wise spaces and are output as an HTML table when a
clear header row and a dominant column count are present; otherwise the preformatted
block with preserved columns stays.

**Multi-page PDF tables:** `PdfTableMerger` runs before chunk formation and merges
TABLE fragments that were separated by a page break, a repeated header row or a
`(continued)` caption. Repeated header rows are removed; notes,
headings and longer prose stop the merge. The result is one logical TABLE chunk
with a continuous line range and page range. With an uncertain column structure the
`<pre>` fallback stays. After parser/chunker changes, a re-ingest of the affected
source is required; `rebuild-index` alone does not change the text.

**Small prose chunks and empty sections (2026-10-29).** `StructureAwareChunker` merges
a prose chunk below `MIN_CHUNK_TOKENS` (80) into the neighbouring prose chunk **of the same
section**, as long as the merged chunk does not exceed `kb.ingest.chunk-tokens` (default
350). `CODE`, `TABLE` and `LIST` stay atomic, and a merge across
a section boundary does not happen. Isolated identifier lines from code/table
catalogues (`42703`, `10708 XMLMODIFY scalar function`) are thereby preserved as exact hits.

Sections without a chunk are no longer written to the `section` table; this fixes
empty entries such as "Page 1" (document 113) with 0 chunks. The stored `ordinal` stays
the original index from `NormDoc.sections()`, so that citations and `section_ordinal` links
stay stable; children of a skipped section hang on the next persisted
ancestor. Already ingested documents keep the old rows until they are rewritten.

Both changes take effect **only after a re-ingest**:
`--kb.mode=batch --kb.full-rescan=true`. `rebuild-index` uses the stored chunks
and applies neither parser nor chunker changes.

**Discarded: pure line heuristics.** Table, code, list and section splits
based only on text lines were measured and reverted: on the Db2 subset the
hybrid MRR fell from **0,835 to 0,810**. Without font and X position data, tables and
running text cannot be separated reliably.

**Layout extractor (active).** `PdfLayoutExtractor` reconstructs blocks of type `HEADING`,
`PROSE`, `CODE`, `TABLE`, `LIST` and `CAPTION` from font size, bold face and X/Y position
using PDFBox. It is wired via `kb.ingest.pdf-layout` and since `5a0169a` defaults to
**`true`**. The first section split divided a page only at the deepest heading; it stayed
flat in the Db2 keyword A/B (**0,911 → 0,910**). The **multi-heading split** divides a page
at every outline heading that starts on it; text before it stays with the previous section.
It is active and the successful variant. Details:
[CHUNKING-PHASE2.md](archive/plans/2026-10-25-chunking-phase2.md#8-ergebnis-2026-10-25),
[PDF-QUALITY.md](PDF-QUALITY.md).

#### Phase 2 (2026-10-25)

**WP1 active.** Schema v2 adds `chunk.page_from`/`page_to` (nullable INT). The migration
is idempotent and backfills the values from `section.page_from/page_to`; `schema_version`
is at 2. Chunk hash and embeddings do not change, but the Lucene index must be rebuilt.
`kb_search` returns `pages: {"from": N, "to": M}` (or `null`), the UI
shows `S. 1764-1764`; the LOCK TABLE hit in document 108 is the example.

**WP2 active.** The multi-heading split fills the previously empty leaf sections. Analysis before
the fix: 27 of 28 IBM misses had the gold document in the top 10, but 0 had the
gold section; 13 of the 28 had the gold section without chunks, because the page was assigned
entirely to the deepest outline section. Result of the layout round: IBM 160
**0,825/0,704 → 0,881/0,745**, chunking set MRR **0,834 → 0,925**, Spring unchanged
1,000/0,903. After the gold hygiene, IBM stands at **0,913/0,802** (strict 0,888/0,786).
The parser follow-up fix (headers/footers in the layout path, absolute page numbers for empty
pages) and the re-ingest raised IBM to **0,925/0,817** (strict 0,900/0,801); chunking
stayed at 0,966 recall, MRR 0,888. The group fixes (CICS identifiers, canonical
terms, targeted heading terms, gold label `cobol-nat-nested-if` and an
outline prose fallback for `RETURN IMMEDIATE`) raised IBM to **0,994/0,870**
(strict 0,975/0,856); chunking stayed unchanged. The flag defaults to `true`; the
old single-heading split remains documented as discarded.

**WP3 without gain.** Budget 500 against 350: **0,911 → 0,911** (Db2, keyword). No gain,
the default stays **350**. The final corpus values are in the current measurements above.

| Chunking category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| `table` | 7 | 1,000 | 0,857 |
| `code` | 6 | 1,000 | 1,000 |
| `error` | 4 | 1,000 | 0,812 |
| `multi-page` | 5 | 0,800 | 0,800 |
| `syntax` | 6 | 1,000 | 1,000 |
| `heading` | 1 | 1,000 | 0,500 |

IBM categories after gold hygiene, parser fix, CICS alias and group fixes
(recall/MRR, phase 2 state, before the boost fix): identifier 1,000/0,910,
en-natural 0,988/0,829, de-paraphrase 1,000/0,917. `mvn test`: **438 tests, 0 failures**. The next lever is only
`db2-ha-hadr`; the single-heading split is not pursued again. bge-m3 stays
deferred (2,5–4× slower, p95 risk > 150 ms).

## Tuning

| Goal | Lever | Effect / risk |
|---|---|---|
| More recall | `kb.search.mmr-lambda` ↑ (0,9 → 1,0), doc cap ↑, more candidates | less diversity, more near-duplicates |
| More section precision (IBM) | `heading-vector-boost` ↑ (default 14,0) | overfitting risk, thin margins (see rank fix above); COBOL document errors remain |
| exact identifiers | `identifier-boost=true`, set a product filter | – |
| German questions | maintain `term_alias`, `glossary-max-terms` ↑ | no model change needed |
| different embedding | e5-small (384) / e5-base (768) / bge-m3 (1024) | new index + re-embedding on a dimension change |
| Reranking | `kb.rerank.*` (cross-encoder) | measured negative for IBM; default only `spring-batch` |

Measure every change against the gold set, not by feel. For tuning/validation split 80/80
(`--kb.eval.split=tune|validate --kb.eval.split-seed=42`); do not use the 160 set
for tuning and validation at the same time.

## Cross-encoder (option B)

The infrastructure is in place (`kb.rerank.*`, `scripts/download-reranker.sh`). For IBM
it is **disabled** (measured negative); for `spring-batch` it is on by default on
the top N. Measured IBM variants:

| Model | MRR@10 | p95 warm |
|---|---|---|
| mMARCO MiniLM L12 (snippet+heading) | 0,646 | 294–565 ms |
| mMARCO MiniLM L12 (heading only) | 0,664 | 294–565 ms |
| BGE-reranker-base int8 | 0,664 | 1180 ms |
| jina-reranker-v1-tiny-en | 0,664 | 294 ms |

All stayed below 0,705 and/or above the p95 budget of 150 ms. Not pursued again
as long as no model holds the budget.

## Passage-Rerank (opt-in)

The passage cascade is production-ready but **off by default**:
`kb.search.passage-rerank.enabled=false` (`KB_SEARCH_PASSAGE_RERANK_ENABLED`). Only in
`hybrid` mode and only for the configured products (`products`, empty = all) are
the top `candidates` (default 5) chunks cut into passages, pre-selected lexically by
`max-passages-per-chunk` (default 2) and scored with the cross-encoder.
The best passage score (sigmoid) orders the candidates; `snippet` is the best
passage. If the model is missing or the scoring fails, the retrieval order stays
unchanged.

Measured with jina-reranker-v1-tiny-en (top 5 chunks × 2 passages): **Support@1 0,505**
at **279 ms p50 / 365 ms p95**. Because of this latency and the not yet default-ready
Support@1, the path stays opt-in; MCP schema and default ranking are unchanged.

### Triggers for uncertain queries (2026-11-02)

`kb.search.passage-rerank.trigger-margin` (`KB_SEARCH_PASSAGE_RERANK_TRIGGER_MARGIN`,
default `1.0`) limits the cascade to queries with a small fusion margin:
`<= 0` always reranks, `> 0` only when `(top1 - top2) / top1 <= trigger-margin`.
`kb.search.passage-rerank.min-hits` (default 2) forces the rerank with fewer
hits, because the margin is then not computable. The default 1.0 keeps the
old always-rerank behaviour, because a relative margin with non-negative scores
does not exceed 1. The harness writes `triggered`, `margin`,
`baseline_top1_score` and `baseline_top2_score` per query and skips split/score for
non-triggered queries.

Sweep on the same 99 queries (jina-tiny, `threads=3`, `max-length=192`); the support
estimate takes the cascade label per query when triggered, otherwise the
baseline label from the existing blind A/B annotation:

| trigger-margin | Trigger | p50 / p95 | Support@1 |
|---:|---:|---:|---:|
| 0 (always) | 99/99 | 241 / 370 ms | 0,505 |
| 0,02 | 51/99 | 146 / 373 ms | 0,343 |
| 0,05 | 74/99 | 214 / 392 ms | 0,444 |
| 0,10 | 89/99 | 245 / 371 ms | 0,475 |
| 0,20 | 94/99 | 232 / 337 ms | 0,485 |

The margin is a poor quality trigger: at 0,02, 48 queries are
skipped, of which only 9 are supported by the baseline (rerank: 25). It
mainly lowers p50; p95 stays at ~370 ms, because more than 5 % of the
queries still hit the cascade. `0,05` is the best compromise for
latency-sensitive callers (−11 % p50, −6,1 pp support), but misses the
support target of 0,50. The default therefore stays `enabled=false` and
`trigger-margin=1.0`.

### Retrieval branch disagreement (2026-11-02, W22)

`kb.search.passage-rerank.trigger-mode`
(`KB_SEARCH_PASSAGE_RERANK_TRIGGER_MODE`, default `margin`) selects the trigger:
`margin` is the W21 behaviour, `always` always reranks, `disagreement` reranks
when the BM25 and vector branches disagree. `disagreement` triggers when the
top-1 is missing in one branch (`keyword_rank`/`vector_rank` null), when
`|keyword_rank - vector_rank| >= disagreement-rank-gap` (default 5) or when
fewer than `disagreement-min-overlap` (default 3) of the top 5 carry both ranks.
Unknown values fall back to `margin`; `min-hits` applies in all
modes. The harness additionally writes `top1_keyword_rank`, `top1_vector_rank`
and `rank_overlap` per query into CSV and MD.

Sweep on the same 99 queries (jina-tiny, `threads=3`, `max-length=192`,
top 5 × 2); support estimate as above (triggered → cascade label, otherwise
baseline label):

| trigger-mode | gap / overlap | Trigger | p50 / p95 | Top-1 changed | Support@1 |
|---|---|---:|---:|---:|---:|
| always | – | 99/99 | 249 / 371 ms | 53/99 | 0,505 |
| margin 0,05 | – | 74/99 | 233 / 356 ms | 41/99 | 0,444 |
| disagreement | 3 / 2 | 72/99 | 216 / 342 ms | 43/99 | 0,404 |
| disagreement | 3 / 3 | 80/99 | 225 / 386 ms | 47/99 | 0,424 |
| disagreement | 3 / 4 | 89/99 | 242 / 356 ms | 47/99 | 0,485 |
| disagreement | 5 / 2 | 60/99 | 196 / 355 ms | 37/99 | 0,354 |
| disagreement | 5 / 3 | 68/99 | 196 / 340 ms | 41/99 | 0,374 |
| disagreement | 5 / 4 | 81/99 | 218 / 365 ms | 45/99 | 0,434 |
| disagreement | 10 / 2 | 48/99 | 90 / 379 ms | 29/99 | 0,323 |
| disagreement | 10 / 3 | 58/99 | 167 / 372 ms | 34/99 | 0,354 |
| disagreement | 10 / 4 | 76/99 | 219 / 374 ms | 41/99 | 0,404 |

The disagreement points in the wrong direction. At `5 / 3` (68/99 triggered,
support 0,374) the 31 skipped queries where both branches find the
same top-1 have 22/31 support with the cascade against 9/31 without; the 32
rank gap triggers move from 5/32 to 17/32. The cascade therefore helps precisely when
the fusion agrees; every saving costs support. Across all 99 queries
there are only 2 rerank losses against 32 gains. `3 / 4` still holds 0,485 with 89/99
but saves only 10 queries and brings no p50 gain (242 ms).
`10 / 2` saves 51 queries but falls to 0,323. No point reaches 0,50;
against `margin 0,05`, `disagreement` is worse at a similar trigger rate
(0,404 vs. 0,444 at 76 and 74 queries).

Recommendation: do not use `disagreement` as a gate. The default stays
`trigger-mode=margin`, `trigger-margin=1.0` and `enabled=false`; for
latency-sensitive callers `margin 0,05` remains the best, simpler
compromise.

## Limits

- No AppCDS. Query vectors sit in a small LRU (default 256, only `queryVector`,
  no passage vectors); the chunk embedding cache stays Derby-based.
- `kb_search` pages with `offset`/`next_offset`, but the window is bounded: `offset` is
  capped at `MAX_OFFSET` (180), `top_k` at `MAX_TOP_K` (20), so at most the `MAX_RESULTS`
  window of 200 hits described above is addressable. Past that, refine the query (product,
  version, exact identifier) instead of asking for a deeper page.
- The heading vector rescue only works within one document; COBOL errors between
  language reference and programming guide remain. `heading-vector-boost=14`
  fixes `cics-abend-handling` only through a thin score margin (flip between
  13 and 14); any corpus/tokenisation change can tip the question again.
- Semantic questions without a technical term ("delete every row" → `TRUNCATE`) remain hard.
- `de-paraphrase` is at 0,867/0,795 clearly better than before the gold hygiene
  (0,833/0,735), but not at the level of `identifier`.
- COBOL stays weak because gold and top-1 often sit in different manuals
  (language reference vs. programming guide); the gold hygiene accepts both
  authoritative places.
- A model change to 1024 dim requires a new Lucene index and re-embedding.

## Next levers

1. **G** chunking/parser — phase 1 implemented: 29-question regression set, IBM boilerplate filter,
   layout extractor. Phase 2: chunk page ranges active (schema v2), **multi-heading split
   active** (layout 0,881/0,745, after gold 0,913/0,802, after parser fix 0,925/0,817,
   after group fixes 0,994/0,870; chunking MRR 0,888); single-heading split and
   budget 500 without gain. The next lever is only `db2-ha-hadr`, not another
   layout split on this parser.
2. **F** clean up gold ambiguities — **implemented** (19 labels, 0,881/0,745 →
   0,913/0,802, no question removed). Further gold work only with evidenced ambiguity.
3. Address **COBOL document errors** (language reference vs. programming guide), e.g.
   via a cross-document signal; the heading rerank only works within one
   document.
4. Stronger embedding (bge-m3) — optional, deferred (2,5–4× slower,
   p95 risk > 150 ms).
5. Spring MRR back to 0,933: own embedding or dual-vector index; deliberately
   open for now.

## Measurement invariants (2026-10-29)

Audit and reproductions: `docs/archive/reports/2026-10-29-mcp-audit.md`. These properties
are now anchored in tests and must not be weakened again:

1. `total_matches` is independent of `top_k` and `offset`: fixed BM25 candidate pool
   (60 = historical 6× window at `top_k=10`, raisable only via `bm25-top-k`) and
   fixed KNN width (`vector-top-k`). Ranking parity: IBM hybrid 0,988/0,858.
2. A product filter can increase `total_matches`, because the per-document cap is
   product-dependent (`max-chunks-per-doc-by-product`) — documented, not a bug.
3. The answerability window is fixed to the first five *reachable* chunks;
   `confidence` and `answerable` must not flip with `top_k`, `offset` or `mode`.
4. `include_neighbors` returns at most two chunks before and two after the focus and
   labels every neighbour with its own section.
5. A truncated section read sets `next_chunk_id`.
6. `embedding_coverage_ratio = covered_chunks / chunks`; `embedded_vectors` are
   distinct vectors (content hash dedup), `dedup_factor = covered/vectors ≥ 1`.

<a id="answerability-messung" name="answerability-messung"></a>
### Answerability measurement

Negative probes: `src/main/resources/eval/answerability-negatives.yaml` (300:
130 off-corpus including 40 German, 170 near-miss; every probe checked against the
live index without the gate, `-Dkb.verify.probes=true`). Measurement of all
gates in one run:

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid \
  --kb.eval.negatives=src/main/resources/eval/answerability-negatives.yaml
```

Gate selection: `kb.search.answerability-rule` = `v1`, `v2`, `mixed`, `strict`
(default) or `calibrated` (`KB_SEARCH_ANSWERABILITY_RULE`); `calibrated`
uses `src/main/resources/eval/answerability-model.properties` and falls back to v1
without model or index statistic. `kb_search` reports the answering
gate in `answerability_method`.

Measured (IBM 162, hit@10 subset 160): v1 FPR 27,7 % / TPR 91,3 %;
v2 FPR 5,0 % / TPR 75,0 %; calibrated (10:1 cost threshold 0,9091)
FPR 0,7 % / TPR 40,6 %, Brier 0,0768, AUROC 0,9551. Best point at FPR ≤ 5 %:
TPR 80,0 % (threshold 0,6375). Details and CV table in
`docs/archive/reports/2026-10-29-mcp-audit.md`.

### Online metrics

`kb_stats` aggregates `query_log` globally and per product (NULL as `unscoped`).
`zero_hit_rate = zero_hit / queries`, `answerable_rate = answerable / rows_with_verdict`;
old rows without a verdict therefore do not count into the answerability denominator. `latency_p50_ms`
and `latency_p95_ms` are computed in Java as nearest-rank percentiles from the non-NULL
`latency_ms`, not in SQL. If a denominator is empty, `kb_stats` returns `null`
instead of a silent 0; the structured fields are called `zero_hit_rate`, `answerable_rate`,
`latency_p50_ms`, `latency_p95_ms`, `search_p50_ms`, `search_p95_ms` and
`query_metrics_by_product`.

`latency_p50_ms` remains the **search core** (query expansion, cache, embedding,
Lucene/fusion, rerank, answerability) and is a mixed population of modes and
cache states over the last 20 000 rows. `search_p50_ms` is the same value
under an explicit name. In addition, `kb_stats` returns:

- `resolve_p50/p95_ms`, `embedding_p50/p95_ms`, `lucene_p50/p95_ms`,
  `passage_rerank_p50/p95_ms`, `cross_encoder_p50/p95_ms`,
  `answerability_p50/p95_ms` from the stage columns (schema v8; old rows `NULL`),
- `mcp_search_tool_p50/p95_ms`, `mcp_http_post_p50/p95_ms`,
  `stats_refresh_p50/p95_ms` and the respective `*_sample_count` from the
  in-memory ring.

Stage percentiles are **not additive**; every stage has its own population
(only rows in which the stage ran). `mcp_http_post` covers all POST `/mcp`
(initialize, tools/list, tools/call, 401), not GET SSE streams. After a restart
the ring values are gone; the stage columns in `query_log` remain.

`query_log` can be pruned explicitly with `--kb.mode=retention` (dry-run by default,
`kb.retention.query-log-days`, `grace-days`, `max-delete-fraction` and backup/active-job
guards; see [OPERATIONS.md](OPERATIONS.md#retention-and-garbage-collection)). The 20 000
rows used for metrics remain a recency window, not a random sample.

## Cross-encoder IBM: input format experiment (2026-10-30)

Question from `docs/plans/2026-10-30-answerability.md` (phase 4): does the existing
cross-encoder become usable for IBM when it sees a compact
query/passage pair instead of the long chunk? Measured with `--kb.mode=rerank-eval`
(`RerankFormatEvaluator`), model `mmarco-mMiniLMv2-L12-H384-v1` (present under
`$KB_HOME/models`).

**Method.** 162 IBM gold questions, hybrid top 20 before the rerank, passages scored with the
expanded query (as in production). Formats:

| Format | Passage |
|---|---|
| A | first 200 body words |
| B | heading path + first 200 body words |
| C | best 200-word window in the chunk (query coverage) |
| D | no rerank (baseline) |
| E | reference: current production input (title + heading path) |

"Token" = whitespace-separated words; the model truncates at `max-length=256`.
Metrics @10, paired bootstrap over questions (10 000 resamples, seed 42,
95 % percentile interval). nDCG@10 equals MRR@10 here, because every question has exactly
one binary gold section (IDCG = 1). Rerank once over the top 20 and once only
over the top 5 (production `top-n`).

**Overall, rerank top 5 (production setting):**

| Format | Recall@10 | MRR@10 | nDCG@10 | ΔnDCG@10 vs. D [95 % CI] | p95 score@5 |
|---|---|---|---|---|---|
| D | 0,988 | 0,858 | 0,890 | +0,000 | – |
| A | 0,988 | 0,793 | 0,841 | −0,049 [−0,080, −0,018] | 644 ms |
| B | 0,988 | 0,855 | 0,887 | −0,003 [−0,027, +0,023] | 717 ms |
| C | 0,988 | 0,802 | 0,848 | −0,042 [−0,073, −0,010] | 667 ms |
| E | 0,988 | 0,843 | 0,878 | −0,012 [−0,041, +0,018] | 208 ms |

**Overall, rerank top 20:**

| Format | Recall@10 | MRR@10 | nDCG@10 | ΔnDCG@10 vs. D [95 % CI] | p95 score@20 |
|---|---|---|---|---|---|
| D | 0,988 | 0,858 | 0,890 | +0,000 | – |
| A | 0,963 | 0,707 | 0,770 | −0,120 [−0,161, −0,078] | 2049 ms |
| B | 0,975 | 0,823 | 0,861 | −0,029 [−0,064, +0,006] | 2155 ms |
| C | 0,969 | 0,720 | 0,781 | −0,109 [−0,150, −0,067] | 2324 ms |
| E | 0,969 | 0,808 | 0,846 | −0,044 [−0,083, −0,006] | 548 ms |

**B vs. D per product stratum, rerank top 5:**

| Stratum | n | D nDCG@10 | B nDCG@10 | ΔB vs. D [95 % CI] | B p95 score@5 |
|---|---|---|---|---|---|
| db2-luw | 53 | 0,902 | 0,910 | +0,008 [−0,041, +0,059] | 409 ms |
| db2-zos | 2 | 1,000 | 1,000 | +0,000 | 275 ms |
| cics | 43 | 0,878 | 0,865 | −0,013 [−0,059, +0,030] | 808 ms |
| cobol | 32 | 0,803 | 0,805 | +0,002 [−0,065, +0,069] | 539 ms |
| zos | 32 | 0,965 | 0,955 | −0,010 [−0,057, +0,028] | 789 ms |

**Decision: negative.** No format reaches nDCG@10 +3 pp with an
interval without 0. B is the best candidate format, but sits at −0,3 pp
(top 5) and −2,9 pp (top 20) below the baseline; both intervals contain 0.
Latency is additionally outside the budget: 717 ms p95 for the top 5 against
208 ms for today's short input (and the documented production value of
284 ms). The harness reproduces the known production measurement via format E
(0,843), which validates the measurement chain. `kb.rerank.products` stays unchanged
(`spring-batch`); IBM stays out. No new model, no new flag.

Reproduction:

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=rerank-eval \
  --kb.eval.file=src/main/resources/eval/questions-ibm.yaml
```

The full report lands under `$KB_HOME/eval/rerank-formats.md` (not in the repo).
Limits: p95 is the pure scoring stage without retrieval; top-20 rerank is not a
production setting and only serves the question whether a better input format improves the
candidate list as a whole.

### Mixed gate (default 2026-10-31 to 2026-11-05)

`kb.search.answerability-rule=mixed`: v1 coverage for prose, v2 identifier and
phrase rules only for identifier-shaped questions. Paired measurement (162 IBM + 300
probes): v1 27,7 %/91,3 %, **mixed 10,7 %/90,0 %**, v2 5,0 %/75,0 %,
calibrated 0,7 %/40,6 % (FPR/TPR). Mixed removes 51 of the 83 v1 false positives
for 2 additional false negatives and is therefore the default.

### Mixed gate, state 2026-10-31 (after Spring ingest)

v1 29,3 %/91,3 %, **mixed 15,3 %/91,3 %**, v2 7,0 %/76,9 %, calibrated
0,7 %/34,4 % (FPR/TPR, 300 probes + 162 gold). The probes were verified before the ingest
and must be re-checked with `-Dkb.verify.probes=true`.

### Strict gate (default since 2026-11-05)

`kb.search.answerability-rule=strict` builds on `mixed` and additionally checks
the **technical entity** that the question names against the evidence. That is the
answer to the actual near-miss: for `spring.jpa.ddl-auto`, a passage about
`spring.jpa.hibernate.ddl-auto` matches almost every word; it is not the prose that is
missing, but the named key.

Detected are dotted keys/paths (`spring.config.import`, `logging.group` also
as a prefix of `logging.group.web`), underscore identifiers
(`DB2_PARALLEL_SCAN_LEVEL`), assignments (`DISP=HOLD`), command phrases
(`EXEC CICS DELETE FILE`, `TSO RECOVER DATASET`), lowerCamelCase
(`passwordEncoder`), product/proper names (`Helidon`, not for German
questions), codes (`COMP-7`) and qualified numbers (`SMF record type 512`).
A technically shaped query token that does not occur in the whole corpus is
also a hard negative; pure prose words are exempt, because the
body term statistics do not split hyphens. Commands may also be evidenced via the
option without the `EXEC CICS` prefix (heading `RETURN IMMEDIATE`,
prose "the immediate option on the RETURN command"), otherwise a real
CICS answer would be lost. Proper nouns (for example `Bazel` or `Helidon`) must occur
in the top-5 coverage window; exact technical identifiers may additionally be evidenced
by the wider ten-hit answerability head.

Paired measurement (300 probes + 159 IBM gold with a top-10 hit, hybrid; corpus
35 835 chunks, 207 documents, `derbyRev` 9436, index generation 180,
2026-11-05T21:07:06Z):

| Gate | TP | FP | FN | TN | FPR | TPR |
|---|---:|---:|---:|---:|---:|---:|
| v1 | 144 | 89 | 15 | 211 | 29,7 % | 90,6 % |
| mixed | 144 | 47 | 15 | 253 | 15,7 % | 90,6 % |
| **strict** | **144** | **3** | **15** | **297** | **1,0 %** | **90,6 %** |
| v2 | 120 | 22 | 39 | 278 | 7,3 % | 75,5 % |
| calibrated | 60 | 1 | 99 | 299 | 0,3 % | 37,7 % |

Calibrated model (out-of-fold): Brier 0,0762, AUROC 0,9565, PR-AUC 0,9245,
risk-coverage AUC 0,3167; best point at FPR ≤ 5 % is threshold 0,6439 with
TPR 81,1 %, the 10:1 cost target stays at 37,7 %. `strict` keeps the TPR of
`mixed` on IBM (144/159), Spring Boot (26/33) and Spring Batch (20/22) and
lowers the FPR from 15,7 % to 1,0 %. It needs no
additional retrieval call, no model and no cross-encoder; the
term statistics are already computed for `v2`/`calibrated`. The remaining
false positives are gate errors (a plausible top passage that does not
answer the question), not in-corpus mislabels; the anchor verification
(`-Dkb.verify.probes=true`) reports **303/303** probes with zero anchor matches.
The set has 303 probes (130 off-corpus, 170 near-miss, 3 wrong-product; 40
German). Per-kind, per-language and per-product FPR with Wilson 95 % intervals
are in `answerability.json` (`byKind`, `byLang`, `byProduct`,
`falsePositiveRateCI`). Measured 2026-12-17 on the active corpus (hybrid, top-10,
snippet budget 1000, 162 IBM positives): FPR **1.65 %** (CI 0.71–3.80 %), TPR@hit10
**92.47 %** (CI 87.01–95.74 %), answerable over all valid positives
(`tprAll`/`answerableAll`) 0.889 (144/162), TPR@hit10 (`tprGivenHit10`) 0.925
(135/146); `scripts/answerability-gate.sh` passes. The old
`supportAt1`/`supportAt5` JSON keys remain deprecated aliases for those two definitions;
the audit reports both denominators explicitly plus the request contract (shared mode,
topK and snippet budget; gold question product for positives, declared probe product for
negatives) and the shipped-model versus out-of-fold-refit `modelNote`.

Two frozen holdout files live under `src/main/resources/eval/holdout/`, both
covered by `holdout.sha256`, `HoldoutFreezeTest` and the byte-identical
`src/test/resources/eval/holdout/` mirror:

- **`questions-holdout-new.yaml` — frozen independent holdout (WP0, 2026-12-18):**
  160 questions, SHA-256 `292701a76b4a3da4d2c9f509ec1447441f9b5f276303f835d6fb3878a6033203`,
  quotas across 17 products, 110 `identifier`, 40 `en-natural`, 10 `de-paraphrase`.
  It has zero ID/text overlap with 846 development IDs (78 mirrored files, 1,942
  entries) and the historical 240-question holdout, and all targets are
  section/heading-disjoint from development anchors; document-level disjointness
  holds where the product has document-free documents (`clean-code`, `db2-luw`,
  `zos`, `db2-zos`, `cics`, `cobol`, `hlasm` are section/heading-disjoint only).
  Measured on the frozen corpus (2026-12-18, isolated home, hybrid, top-10,
  explicit gold product, e5-base + Spring Batch rerank): **Recall@10 0.875,
  MRR@10 0.765**; strict answerability gate **FPR 1.65 % (5/303), TPR@hit10 90.0 %
  (126/140), GRÜN**. Artifacts and the one-page
  [WP0 metric sheet](../audit/implementation-next/wp0-metric-sheet.md) record the
  full breakdown.
- **`questions-holdout.yaml` — historical 240-question validation subset:**
  SHA-256 `a7b26905ee359854ef7ecdfebf35de5ed1ba542587814415f9868ca57827e57a`;
  generated by `scripts/build-holdout.py` (seed `20261214`). **Not independent**:
  all 240 IDs also occur in top-level development sets (265 overlapping entries
  across 20 files), and it has zero `hlasm` questions. `scripts/check-eval-overlap.sh`
  reports that overlap non-blocking; do not cite its results as an independent
  holdout estimate.

`scripts/check-holdout.sh` verifies both SHA-256 entries,
`python3 scripts/holdout-independence-check.py` validates schema/quotas/uniqueness
and zero ID/text overlap in CI, `HoldoutFreezeTest` enforces the same contract in
every Maven build (including zero text overlap, no corpus needed), and
`scripts/check-eval-fixtures.sh` checks both mirrored YAMLs and the manifest.

**WP1 retrieval-quality pass (2026-12-18, rejected):** four heading-token-rerank
variants were measured on development sets; the allowlisted product-scoped
tie-breaker (coefficient 0.10) had no development regression and improved the
single independent-holdout retrieval measurement (Recall@1 0.700 -> 0.744,
MRR@10 0.765 -> 0.794, strict Recall@10 unchanged 0.881), but its strict
answerability gate dropped from GRÜN to ROT (TPR@hit10 125/140 = 89.3 %,
FPR unchanged 1.65 % = 5/303) because a product-name proper-entity check fell
out of the top-5 window for one Home Assistant question. Under the
pre-registered gate the variant was rejected, all code/config changes were
reverted, and the official independent-holdout estimate remains the WP0
baseline above. See
[`audit/implementation-next/39_wp1_retrieval_quality.md`](../audit/implementation-next/39_wp1_retrieval_quality.md)
for all tables and the open follow-up.

### Unscoped product prior and heading rerank

The unscoped path was measured with two candidate levers (2026-12-14, IBM 162
and the mixed 20-question set, same fingerprint):

| Variant | IBM 162 unscoped | Mixed 20 unscoped |
|---|---|---|
| Baseline | 0.747 / 0.565 | 0.900 / 0.800 |
| Candidate-head product prior (1.15) | 0.735 / 0.545 | not run |
| Candidate-head prior, strict (1.10/8/3.0) | 0.741 / 0.555 | not run |
| IBM heading rerank, all unscoped | **0.858 / 0.713** | 0.900 / 0.729 |
| IBM heading rerank, IBM-signal gate | 0.747 / 0.569 | 0.900 / 0.800 |

The candidate-head prior is not a reliable product signal and is disabled
(`weight=0`). The broad heading rerank lifts IBM but costs mixed MRR; the safe
gate leaves IBM effectively unchanged. Both levers therefore default to off.

### Product evidence from term document frequency (2026-12-14)

`ProductEvidence` replaces the candidate head with corpus statistics. For every
query content term it compares the within-product rate with the corpus-wide rate
(a smoothed likelihood ratio) and weights that lift by the term's global IDF, so
`SQLCODE` decides the product while `table` contributes almost nothing. Scores
are normalized; the largest corpus has no structural advantage. Only a
`CLEAR` majority (raw score ≥ 0.20, coverage ≥ 0.45, margin ≥ 1.6 over the
runner-up) scopes the search. Weak, ambiguous and conflicting evidence stays unscoped; an
explicit product is never overridden, a disagreement is reported as a conflict.
The two Db2 platforms merge into the `db2` alias when their combined evidence is
strongest. Statistics are one posting-list intersection per term/product, cached
per Lucene generation, so ingest and `rebuild-index` invalidate them
automatically.

Measured on the overlapping 240-question validation subset (`ignore-product=true`,
hybrid, top-10) before the default was changed; the gate was "recall and MRR both ≥
baseline and no product segment regresses":

| Set | Recall@10 | MRR@10 |
|---|---:|---:|
| Validation subset, off | 0.700 | 0.524 |
| Validation subset, on | **0.758** | **0.603** |
| IBM 162 unscoped | 0.747 → **0.784** | 0.565 → **0.626** |
| Mixed 20 unscoped | 0.900 → **0.950** | 0.800 → **0.850** |
| Spring Boot 33 unscoped | 0.818 → **0.879** | 0.656 → **0.712** |
| Spring Batch 23 unscoped | 0.826 → **0.957** | 0.743 → **0.922** |
| IBM chunking 29 unscoped | 0.862 → 0.862 | 0.759 → **0.776** |
| German 35 unscoped | 0.657 → 0.657 | 0.493 → 0.493 |
| Cross-product 8 unscoped | 0.750 → 0.750 | 0.363 → 0.363 |

No product segment in the validation subset lost recall or MRR; nine improved. The
scoped IBM path stays at 0.969/0.852 because an explicit product skips the
evidence layer.

A later correctness fix in the same round analyzes identifier tokens with the
body analyzer before the per-product count (`-803`, `spring.config.import`,
umlauts/ß). It leaves the validation subset unchanged at **0.758/0.603**, raises IBM
unscoped to **0.790/0.632**, and costs one Spring Boot rank position
(`0.879/0.697`); Mixed, Spring Batch, IBM chunking, German, Cross-product and
scoped IBM are unchanged. The detailed trade-off and decision matrix are in
`audit/remediation/final-acceptance/03_optimization_results.md`. `kb.search.product-evidence-enabled` defaults to `true`; the
`diagnostics=true` response exposes the decision and the top five product
scores.

Since 2026-12-14 the unscoped WEAK/AMBIGUOUS path applies a soft evidence boost
(`kb.search.evidence-soft-boost-weight=0.50`, `evidence-soft-boost-top-n=2`):
candidates of the top-N evidence products are multiplied by
`1 + weight * normalizedScore`, without filtering. Measured on the same
fingerprint: IBM 162 unscoped 0.790/0.632 → **0.802/0.651**, Mixed MRR
0.850 → 0.888, German MRR 0.493 → 0.507; the overlapping validation subset 0.758/0.603 →
**0.767/0.618**. Spring Boot keeps recall 0.879 and loses 0.018 MRR (two rank
swaps). Setting the weight to 0 disables the boost. Experimental switches for
heading/title evidence and leaf-only heading rerank default off (not adopted).

### Multi-query retrieval (opt-in, off)

`kb.search.multi-query-enabled` runs targeted variants — an identifier-only
keyword list and one scoped list per named product — and fuses them with RRF.
Every hit carries `matched_variant`, `matched_variants`, `variant_ranks` and
`multi_variant`; the original top hit is anchored in the fused head. It is
**off by default** because the measurement on the dev sets was neutral to
negative:

| Set (unscoped hybrid) | Single query | Multi-query |
|---|---|---|
| IBM 162 | 0.747 / 0.565 | 0.735 / 0.550 |
| Spring Boot 33 | 0.818 / 0.656 | 0.818 / 0.624 |
| Spring Batch 23 | 0.826 / 0.743 | 0.826 / 0.743 |
| IBM chunking 29 | 0.862 / 0.759 | 0.862 / 0.759 |
| German 35 | 0.657 / 0.493 | 0.657 / 0.474 |

The cause is structural: the variants duplicate the same candidate set, and any
additional RRF contribution can outrank the original's rank-1 chunk. The
implementation stays available (`max-variants`, provenance) for a future variant
that changes the candidate set rather than its order; it is not a default.

`scripts/answerability-gate.sh <run-dir> [baseline-dir]` checks FPR ≤ 10 % and
TPR ≥ 90 % on the `answerability.json` of an eval run (exit 2 on violation,
missing artefact or corpus drift; `--allow-corpus-drift` forces the
comparison). `--rule=<name>` selects the gate row (default `strict`). It also
stratifies FPR by `byProduct` and `byLang`: buckets with at least
`KB_ANSWERABILITY_MIN_BUCKET_PROBES` probes (default 20) must stay within the
absolute FPR threshold, smaller buckets are reported as `INFO`. See
[`audit/implementation-next/43_wp4_evidence_trust.md`](../audit/implementation-next/43_wp4_evidence_trust.md).

### WP1 German unscoped retrieval (2026-12-19)

Added missing glossary aliases for free-form German questions (`Port` → `server.port`,
`Konfigurationswerte` → `externalized configuration`, `Integrationstest` → `@SpringBootTest`,
`flatfile` → `FlatFile`, `kopierte datenstruktur` → `COPY`, `sortierbereich` → `sort heap`),
and extended `ProductScope` with German imperative verbs (`starte`, `beende`, `konfiguriere`, …).
Measured on `questions-de-freeform.yaml` (35 questions, hybrid, top-10, `ignoreProduct=true`):

| Metric | Baseline | WP1 | Delta |
|---|---:|---:|---:|
| Recall@1 | 0.486 | **0.571** | +0.085 |
| Recall@5 | 0.771 | **0.857** | +0.086 |
| Recall@10 | 0.800 | **0.914** | +0.114 |
| MRR@10 | 0.576 | **0.667** | +0.091 |
| Scope FP | 2/35 (5.7 %) | **1/35 (2.9 %)** | −1 FP |
| p95 latency | 196 ms | 185 ms | no regression |

All protected baselines (IBM, Spring, PostgreSQL, Chunking, Cross-product, Mixed) unchanged or improved. Answerability gate stays GRÜN on the larger runs. See
[`audit/implementation-next/40_wp1_german_retrieval.md`](../audit/implementation-next/40_wp1_german_retrieval.md).

### WP2 PostgreSQL section mapping (2026-12-19)

Added the strong PostgreSQL signal `exclusive mode` and weak signals (`log_statement`,
`set session`, `create database`) to `ProductScope`. Added the unscoped PostgreSQL anchor
in `LuceneQueryFactory`: when a query names no product, carries a PostgreSQL-only signal
(`pg_*`, `log_statement`, `autovacuum*`, `mvcc`, `deadlock_detected`,
`sqlstate <code>`, `EXPLAIN`) and matches no other detected product, the PostgreSQL
code boosts are applied without scoping the request. Existing PostgreSQL canonical rules
and unscoped heading-token rerank stay unchanged; `kb.search.postgres-heading-token-boost`
defaults to **1.0** (1.5 and 2.0 experiments were rejected and reset), and the scoped
PostgreSQL heading rerank is opt-in (`false`). Measured on `questions-postgresql.yaml`
(20 questions, hybrid, top-10, `ignoreProduct=true`):

| Metric | Baseline | WP2 | Delta |
|---|---:|---:|---:|
| Recall@1 | 0.450 | **0.650** | +0.200 |
| Recall@5 | 0.800 | **0.850** | +0.050 |
| Recall@10 | 0.900 | **0.900** | 0.000 |
| MRR@10 | 0.604 | **0.747** | +0.143 |
| Scope FP | 0/20 | **0/20** | 0 |

Key fixes: `pg-lock-exclusive` 5→1, `pg-explain-plan-de` 2→1,
`pg-sqlstate-40p01` 3→1, `pg-relation-size` 2→1, `pg-create-database-4` 9→2.
Remaining gaps: `pg-set-session` rank 9, `pg-log-statement` miss, `pg-pg-dump` rank 3.
All 16 protected baselines unchanged or improved. The strict answerability gate on the
20-question PostgreSQL run alone reports TPR 83.3 % (15/18 positives with hit; FPR
2.0 %) because the sample is too small for a standalone TPR verdict; the larger IBM
and holdout runs stay GRÜN (IBM 91.3 % TPR, holdout 90.0 % TPR, both FPR 2.0 %). See
[`audit/implementation-next/41_wp2_postgresql_retrieval.md`](../audit/implementation-next/41_wp2_postgresql_retrieval.md).

### WP3 IBM unscoped residual gaps (2026-12-19)

Extended `ProductScope` with IBM-specific weak signals: Db2/z/OS and Db2/LUW (`dbrm`, `rebind`, `package cache`, `runstats`, `reorg`, `load utility`), CICS (`commarea`, `channel`, `link`, `xctl`, `return`, `getmain`, `free_main`, `dp`, `function shipping`, `transaction routing`, `ceda`, `ceci`, `dfhcsdup`, `mxt`, `akpfreq`, `sos`, `dsa`, `eib`, `dfh`, `resource definition`, `program control table`), z/OS (`ksds`, `esds`, `rrds`, `idcams`, `catalog`, `dataset naming`, `qualifier`, `generation data group`, `program object`, `link pack`, `binder`, `linkage editor`, `pdse`, `pds`, `sms`, `storage management subsystem`), COBOL (extended uppercase keywords: `REDEFINES`, `BINARY`, `SEARCH`, `SET`, `ADD`, `SUBTRACT`, `MULTIPLY`, `DIVIDE`, `IF`, `ELSE`, `END-IF`, `END-PERFORM`, `END-EVALUATE`). Weak signals now yield to all strong signals (explicit names + product patterns); multiple weak signals still accumulate among themselves.

Added canonical rules for IBM unscoped queries: Db2 (`MERGE`, `LOCK TABLE`, `SAVEPOINT`, `CREATE INDEX`, `TRUNCATE TABLE`), COBOL (`SEARCH ALL`, `DECLARATIVES`, `PERFORM`, `WRITE`, `REDEFINES`, `UPPER-CASE/LOWER-CASE`). `WRITE` requires write/add/insert/append intent; `RENAME TABLE` and `LINKAGE SECTION` are not part of the rule set.

Added missing German glossar aliases for CICS, COBOL, Db2, z/OS free-form questions; the redundant CICS aliases `sichere`→`secure` and `ressourcen`→`resources` are removed (global `ressourcen`→`resource` remains).

Measured on `questions-ibm.yaml` (162 questions, hybrid, top-10, `ignoreProduct=true`):

| Metric | Baseline | WP3 | Delta |
|---|---:|---:|---:|
| Recall@1 | 0.735 | **0.753** | +0.019 |
| Recall@5 | 0.858 | **0.877** | +0.019 |
| Recall@10 | 0.901 | **0.926** | +0.025 |
| MRR@10 | 0.783 | **0.802** | +0.019 |
| Scope FP | 0/162 | **0/162** | 0 |

Targets: R@10 ≥ 0.90 **met**, MRR ≥ 0.80 **met** (0.802). IBM scoped improves from
0.863 to 0.869 MRR at unchanged Recall@10 0.982. All 16 protected baselines unchanged
or improved. Internal 240-question unscoped validation subset MRR 0.695 → 0.719.
Frozen independent holdout unchanged at MRR 0.765 / Recall@10 0.875; strict gate
GRÜN (FPR 2.0 % (6/303), TPR 90.0 % (126/140)). See
[`audit/implementation-next/42_wp3_ibm_unscoped.md`](../audit/implementation-next/42_wp3_ibm_unscoped.md).
