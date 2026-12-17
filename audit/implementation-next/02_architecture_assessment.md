# 02 — Architecture assessment

## Verdict

**Sound and evolved in place.** The change set keeps the single-JVM, single-`KB_HOME`,
Derby + Lucene + optional ONNX design. No new service, database, model, frontend
framework or runtime dependency was added. Public read-only access, admin protection,
CSRF, MCP auth and the lock/backup model are untouched.

## Components touched

| Layer | Change | Assessment |
|---|---|---|
| Entity/domain | `SearchResult` gains additive `scopeStrategy`/`scopeReason` with compatibility constructors | Low risk; all existing constructors still compile; JSON additive |
| Query understanding | `QueryPlanner.Plan` gains platforms, versions, document types, `troubleshoot`, query-level `scope_strategy` | Deterministic, index-free; hints never filter retrieval; backward-compatible constructor kept |
| Product scope | `ProductScope` recognizes concrete Db2 platforms, masks compound phrases, adds the remaining indexed products, drops shared `SQLSTATE` as a Db2-only signal | Biggest behavioral surface; covered by 14 unit tests and measured product sets |
| Ranking | `LuceneSearchIndex.ensureMultiProductHead` promotes a missing named product to a fixed early slot (rank 3/4) inside the existing hybrid pipeline | In-process, O(candidates) only on multi-product queries; keeps MMR/doc cap; no extra embedding pass; top-1 preserved |
| Answerability | `AnswerabilityGate` reads reachable ranked head for product mismatch | Correctness fix; offset-independent verdict; no threshold change |
| MCP contract | scope fields, plan fields, partial multi-product status/text consistency, explicit-filter precedence, strict numeric validation, follow-up classification/priority, `kb_get_document` format + focused overview cap | Additive except honest status corrections; 6-tool surface unchanged; tools/list and brief search payload budgets still pass |
| Frontend | `mode=auto` default on web/legacy search, effective-scope and product/version display, back-to-search state, noValidate validation path | Small, token-preserving; TypeScript types aligned with API |
| Evidence layer | `EvidenceClusters` leaf-heading comparison, percentage claims, differing-peer conflict type | Opt-in clusters only; advisory conflict metadata; no truth decision |
| Evaluation/CI | no new dependencies; CI server-manifest version derived from `pom.xml` | Release workflow already matched `pom.xml`; installer fixture versions are test data |

## Rejected design

The first experiment ran **separate product-scoped retrieval passes in
`SearchService`** and fused them with `MultiQueryFusion` (3 retrieval passes for a
2-product query). On the cross-product set it did **not** improve recall (0.750 → 0.750)
and increased p95 from 439 ms to 1,284 ms, because the unscoped list's own RRF weight
filled the head ahead of product-scoped hits. It was removed and replaced with the
in-index head guarantee, which keeps a single retrieval pass and raised cross-product
recall to 1.000 at p95 ≈ 424 ms. This is recorded as an explicit negative result in
`04_retrieval_design.md` and `05_retrieval_results.md`.

## Remaining architectural debt

- `Answerability` (1,016 lines), `KbToolCatalog` (2,669 lines) and
  `LuceneSearchIndex` (1,850 lines) remain large; splitting them is a separate,
  high-churn refactor and was not done opportunistically.
- German retrieval, PostgreSQL product ranking and IBM unscoped section mapping need
  further measured experiments (see `13_remaining_work.md`).
- Evidence conflict precision is still unmeasured on a labelled set.
