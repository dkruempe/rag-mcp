# 09 — Data quality and ingestion assessment

## This round

- **No corpus mutation:** `./data` was not opened, migrated, rescanned or cleaned. All
  evaluation ran against `/home/dominik/kb-impl-baseline` (copied `derby`, `lucene`,
  `models`). No ingestion, full rescan, duplicate deletion or retention apply was run.
- **Product vocabulary consistency:** the filter dropdown, MCP known-product list and
  `ProductScope` now know all indexed products (including PostgreSQL, Docker,
  Kubernetes, Maven, Gradle, JUnit, TypeScript, Clean Code). This fixes the prior
  "valid product reported as unknown_product" inconsistency without touching data.
- **Existing quality state (from prior audits, not re-measured destructively):**
  6,243 documents / 97,313 chunks indexed, fingerprint unchanged; 0 failed documents
  and READY status according to the last recorded audit; historic duplicate/title groups
  and parser artifacts remain (documented in `audit/remediation/`). PDF metadata
  rescan remains blocked for approval/regression reasons.
- **Data-quality bugs fixed in code:** compound Db2 platform recognition avoids wrong
  product metadata interpretation; shared `SQLSTATE` no longer misclassifies a query as
  Db2; evidence-cluster percentage/leaf-heading extraction improves analysis of existing
  chunk snippets without re-ingestion.

## Status

| Area | Status | Evidence / note |
|---|---|---|
| Corpus integrity in this round | **PASS** | `./data` untouched; isolated home copy |
| Product metadata recognition | **Implemented + tested** | 14 `ProductScopeTest` tests; 8 product eval sets |
| Ingestion pipeline / PDF rescan | **Blocked by approval** | no mutating run; prior regression remains |
| Duplicate report | **Not rerun** | historical report stands |
| Source health / empty sources | **Not rerun** | historical audit findings not changed |
| Per-source quality report | **Partially available** | `doctor`/existing reports; no new corpus scan |

## Recommendation

Before any production rescan, repeat the isolated-copy procedure from
`audit/remediation/waves-2026-12-14` and verify the Spring Boot regression cause, then
run the read-only duplicate/quality checks against the copy. Do not treat this round's
product-scope improvements as ingestion quality evidence.
