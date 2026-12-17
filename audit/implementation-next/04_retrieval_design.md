# 04 — Retrieval design

## Deterministic query representation

`QueryPlanner.Plan` now carries:

- `language` — shared German heuristic (`ZeroHitDiagnosis.looksGerman`) plus the
  planner's German markers;
- `products` — exact product names from `ProductScope` (no corpus guessing);
- `platforms` — `z/os`, `luw`, `kubernetes`, `docker`, `linux`, `windows`;
- `versions` — dotted versions and `<product> <version>` forms (for example `Db2 12`);
- `documentTypes` — `error_codes`, `reference`, `manual`, `tutorial`, `api_reference`,
  `release_notes`, `configuration`;
- `intents` — `identifier`, `howto`, `compare`, `config`, `definition`, `troubleshoot`,
  `table_lookup`, `lookup`;
- `entities`, `subQuestions`, `ambiguities`, `comparison`;
- query-level `scopeStrategy` — `named_product`, `multi_product`,
  `unscoped_ambiguous`, `evidence_driven`.

These are transparency and routing hints, never hidden filters. Only an explicit
`product`/`version`/`lang`/`license_tag` filter or the deterministic auto-scope decision
restricts retrieval.

## Product scope

`ProductScope` now:

1. recognizes compound phrases `Db2 [version] [for|on] z/OS` and `Db2 [version]
   [for] LUW/Linux, UNIX and Windows` as the concrete platform product (`db2-zos` /
   `db2-luw`) and masks those spans before the generic `db2`/`zos` patterns run;
2. removes the generic `db2` alias when a concrete platform was already named (for
   example `SQLCODE -803 in Db2 12 for z/OS` is one product, not two);
3. drops shared `SQLSTATE` from the Db2-only pattern so PostgreSQL/standard SQL error
   questions do not silently auto-scope to Db2;
4. adds PostgreSQL, Docker, Kubernetes, Maven, Gradle, JUnit, TypeScript and Clean Code
   signals, also exposed in `SearchFilterOptions` / MCP known products;
5. treats Testcontainers as a Spring Boot corpus signal so
   `... Testcontainers ... JUnit extension` becomes a multi-product question rather than
   silently scoping to the JUnit manual.

`SearchService.resolveScope` records why a scope was applied:

| Strategy | Meaning | Reason example |
|---|---|---|
| `explicit` | caller set `product` | `explicit_product` |
| `named_product` | one product named in the query | `single_product_named` |
| `evidence_product` | ProductEvidence `CLEAR` | `product_evidence_clear_margin` |
| `multi_scope` | several products named, head coverage active | `multiple_products_named` |
| `unscoped` | no product or ambiguous/no evidence | `product_evidence_ambiguous_products` |
| `fallback_unscoped` | auto-scoped guess returned zero hits | `auto_scoped_no_hits_fallback` |

## Multi-product head coverage

Strategy evaluated (A/B/C/D):

- **A (baseline):** unscoped retrieval only. Cross-product 0.750 recall / 0.364 MRR.
- **B (rejected):** SearchService runs a scoped retrieval per named product and fuses
  with `MultiQueryFusion` (weights 1.0 original + 0.8 per product). Measured 0.750
  recall / 0.437 MRR, p95 1,284 ms — no recall gain and ~2.9× latency. Root cause: the
  unscoped list's ten hits each contribute 1/(60+r), larger than a product-scoped top
  hit at 0.8/61. Removed.
- **C (adopted):** inside `LuceneSearchIndex`, after MMR selection, for each named
  product absent from the requested window, promote its best-scoring candidate (that
  respects the per-document cap) to fixed slot rank 3/4, preserving the original rank-1
  hit and the rest of the order. Paging is stable because the slot is fixed, not
  window-relative. No extra embedding or retrieval pass.
- **D (not adopted):** product evidence candidate list for implicit multi-product
  queries. No calibrated margin; would add latency to ambiguous single-product queries.

Config: `kb.search.multi-product-scope-enabled` (default **true**),
`kb.search.multi-product-scope-weight` reserved for the rejected fusion path
(0.8). `KB_SEARCH_MULTI_PRODUCT_SCOPE_ENABLED=false` restores the old order.

## Answerability and evidence design

- Product mismatch reads `input.ranked().get(0)` — the reachable head — not the page
  slice; verdicts are offset-independent.
- Evidence clusters compare leaf heading segments so `Db2 LUW > Limits` and
  `Db2 z/OS > Limits` are comparable, extract percentage claims (fixed regex), and
  classify conflicts from the peers that actually state a different value.
- Multi-product completeness is now symmetric: any incomplete aggregate with at least
  one covered product becomes `partial_evidence`, with `sub_questions_complete` and
  `missing_sub_questions`; MCP text output is rendered from the effective answerable
  state and includes per-product evidence citations.

## Costs

The in-index head guarantee adds a scan over existing reranked candidates only for
multi-product queries; no additional Lucene/embedding call. Cross-product p95 moved
439 → 424 ms in the eval (noise range). Default single-product queries execute the same
code path as before (guard returns immediately when ≤1 product is named).
