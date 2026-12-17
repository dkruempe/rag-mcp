# 14 — Final assessment

> **Phase-1 historical assessment.** The phase-1 results in this file are superseded by
> phase 2: see [`19_next_phase_assessment.md`](19_next_phase_assessment.md),
> [`15_retrieval_failure_analysis.md`](15_retrieval_failure_analysis.md) and
> [`18_ibm_unscoped.md`](18_ibm_unscoped.md), plus the reports under
> `audit/implementation-next/phase2/` and `final-evals/`. Phase-2 final: IBM unscoped
> 0.901/0.783, answerability 298/303 rejected (FPR 1.7 %), 144/162 all-positive
> answerable, 135/146 answerable with hit@10 (TPR@hit10 92.5 %), and the 240-question
> validation subset 0.850/0.694 (overlapping internal validation subset, not independent).

## 1. Executive summary

The primary product objective — searching technical documentation without selecting a
product or document type — is now implemented and measured across the indexed product
families. Automatic product recognition covers all bundled products and concrete Db2
platforms; multi-product questions keep every named product in the reachable head;
the effective scope and reason are visible in the API, MCP and web UI; and explicit
filters remain authoritative. Cross-product recall@10 rose from **0.750 to 1.000**
(MRR 0.364 → 0.426), Docker/Maven/Gradle improved, the phase-1 holdout run improved
(**0.771/0.634** vs prior 0.767/0.618; overlapping validation subset, not independent),
and scoped IBM/Spring/Spring Batch/chunking stayed unchanged.

Trust and agent contract defects were also fixed: offset-independent answerability
product mismatch, honest `partial_evidence` status and text consistency for multi-product
partial results, strict malformed-argument errors, follow-up classification/priority,
leaf-heading/percentage evidence clusters, compact structured document reads, and default
`auto` mode in the UI with scope visibility. All 2,189 Java tests, PMD gate, frontend
checks and Playwright E2E tests pass.

Remaining limitations are explicit: IBM unscoped (0.802/0.637) is still below the
0.90/0.75 stretch target, German (0.637/0.507) and PostgreSQL (0.350/0.241) did not
improve, PDF production rescan/retention apply/answer synthesis remain blocked by
approval or missing provider, and RSS/token-distribution profiling is incomplete.
Answerability strict gate: FPR **1.65 %** (5/303 probes), TPR@hit10 **92.47 %**
(135/146), TPR all **88.9 %** (144/162 valid positives); `scripts/answerability-gate.sh`
passes (FPR ≤ 10 %, TPR ≥ 90 %).

## 2. Final architecture assessment

**Verdict: sound, local-first, evolved in place.** No new runtime service or dependency.
The change is layered:

- deterministic query plan and product scope metadata (`QueryPlanner`, `ProductScope`,
  `SearchService`, `SearchResult`);
- one in-index product-head guarantee in the existing Lucene hybrid pipeline;
- answerability/evidence correctness fixes with compatibility constructors;
- additive MCP contract fields + honest partial status/text;
- React/legacy search default `auto` and scope/provenance display.

The rejected parallel product-scoped fusion design is documented as a negative result.

## 3. Implemented changes

1. **Query understanding:** plan now exposes products/platforms/versions/document
   types/intents (`troubleshoot`)/entities/sub-questions/ambiguities and query-level
   `scope_strategy`. Shared German detection in the planner.
2. **Automatic scope:** concrete Db2 `db2-luw`/`db2-zos` phrase detection with masking,
   shared `SQLSTATE` no longer forces Db2, Testcontainers as Spring Boot signal, and
   detection for PostgreSQL, Docker, Kubernetes, Maven, Gradle, JUnit, TypeScript,
   Clean Code; filter dropdown/MCP known products updated.
3. **Multi-product head coverage:** `LuceneSearchIndex.ensureMultiProductHead`
   (`kb.search.multi-product-scope-enabled`, default true) promotes each named product
   missing from the requested window to fixed rank 3/4, top-1 preserved, per-document cap
   respected. Parallel per-product retrieval experiment was rejected (no recall gain,
   p95 1,284 ms).
4. **Scope transparency:** `SearchResult.scopeStrategy/scopeReason`, MCP root fields,
   web default `mode=auto`, legacy renderer `auto`, UI effective scope note/panel and
   per-hit/group product/version, back-to-search state.
5. **Answerability/evidence:** offset-independent product mismatch; multi-product
   partial status symmetric + text consistency + `sub_questions_complete`; failed
   sub-question retry follow-up; follow-up `set_product` classification/dedupe/priority;
   evidence cluster leaf-heading key, percentage regex, differing-peer type.
6. **MCP/document quality:** strict malformed numeric argument errors for
   `kb_search`/`kb_get_document`, `kb_get_document profile/format` validation,
   `format=structured|text|both` (default both), focused brief overview cap 20, sub-question
   references returned up to 3, duplicate platform warning removed, explicit product
   filter disables multi-product expansion.
7. **CI/docs:** CI server-manifest version derives from `pom.xml`; README/AGENTS test
   count 2,061; `docs/SEARCH.md`, `docs/MCP-TOOLS.md`, `docs/CONFIGURATION.md`,
   `CHANGELOG.md` updated.

## 4. Files changed (source/docs/tests)

- Java main: `domain/SearchResult.java`, `search/QueryPlanner.java`,
  `search/ProductScope.java`, `search/SearchService.java`,
  `search/AnswerabilityGate.java`, `search/FollowUps.java`,
  `search/EvidenceClusters.java`, `search/SearchFilterOptions.java`,
  `index/LuceneSearchIndex.java`, `mcp/KbToolCatalog.java`,
  `config/KbProperties.java`, `web/SearchPageController.java`,
  `web/SearchPageRenderer.java`, `src/main/resources/application.yml`.
- Frontend: `frontend/src/types/api.ts`,
  `frontend/src/features/search/SearchPage.tsx`,
  `frontend/src/features/document-viewer/DocumentPage.tsx`,
  `frontend/tests/e2e/search.spec.ts`.
- Tests: `ProductScopeTest`, `QueryPlannerTest`, `SearchServiceTest`,
  `SearchFilterServiceTest`, `KbToolCatalogContractTest`, `FollowUpsTest`,
  `EvidenceClustersTest`, `SearchPageControllerTest`.
- CI/docs: `.github/workflows/ci.yml`, `README.md`, `AGENTS.md`,
  `docs/SEARCH.md`, `docs/MCP-TOOLS.md`, `docs/CONFIGURATION.md`,
  `CHANGELOG.md`.
- Audit journal: `audit/implementation-next/*` (15 files) and evaluation reports under
  `baseline-evals/`, `baseline-evals-extra/`, `exp-multiproduct/`, `exp-index-mp/`,
  `final-evals/`.

## 5. Findings resolved / open

Resolved with tests/measurements: FN-01, FN-02, FN-03, FN-04, FN-05, FN-06, FN-08,
FN-09, FN-10, FN-11, FN-12 (tests; precision open), FN-13, FN-17, FN-23.
Partial/open: FN-07 answerability semantic support; FN-14 German; FN-15 PostgreSQL;
FN-16 IBM target; FN-18 PDF rescan (blocked); FN-19 retention apply (blocked);
FN-20 answer synthesis (blocked); FN-21 db2-zos corpus (product/licensing);
FN-22 memory/token profiling; FN-24 language detector unification.

## 6. Retrieval metrics before and after

> Phase-1 historical table. Phase-2 current numbers are in
> [`19_next_phase_assessment.md`](19_next_phase_assessment.md).

See `12_metrics_comparison.md` for the full table. Highlights:

- Cross-product 8: **0.750/0.364 → 1.000/0.426** (+0.250 recall, +0.062 MRR).
- Holdout 240 (phase-1; overlapping validation subset): prior 0.767/0.618 → **0.771/0.634**.
- Docker MRR +0.062; Maven +0.050/+0.146; Gradle +0.050/+0.100.
- IBM scoped unchanged 0.969/0.852; Spring Boot restored 0.879/0.679 after
  Testcontainers fix; Spring Batch/chunking/unscoped-20 unchanged.
- IBM unscoped 0.802/0.647: −0.004 MRR trade-off from two rank changes.
- Answerability FPR 1.3 %, TPR@hit10 96.9 % (phase-1 baseline; phase-2 final is
  298/303 rejected, 144/162 answerable all, 135/146 answerable with hit@10).

## 7. Performance comparison

- In-index head coverage adds no retrieval/embedding pass; cross-product p95 moved
  439 → 424 ms. Rejected parallel fusion was 1,284 ms p95.
- Single-run p95 comparisons are directional; no memory/RSS measurement (FN-22).
- No new runtime dependency; default single-product queries take the same path.

## 8. MCP token comparison

- Tool surface stays 6; `tools/list` and brief 8-hit payload budgets pass. A duplicate
  `chunk_id` alias was rejected to preserve the 6,500-char brief budget; `id` remains the
  chunk id and docs say so. `kb_get_document` now offers `format=structured` to avoid
  double text transmission.

## 9. UX improvements

- Automatic mode is the default with resolved-mode label and effective scope visible.
- Product/version provenance on results; back-to-search returns to the previous query.
- Full Playwright suite 45/45, axe checks on 6 routes, responsive checks unchanged.

## 10. Test results

`mvn -B -ntp verify` → BUILD SUCCESS (2,061 tests, 0 failures/errors, 13 skipped, PMD
pass). Docs/anchors/eval-fixtures/holdout/test-count/MCP-contract gates OK. Frontend
typecheck/lint/Vitest(10)/build OK; Playwright E2E 45/45.

## 11. Regressions and trade-offs

- IBM unscoped MRR −0.004 (two explained rank changes; recall/scoped unchanged).
- Spring Boot Testcontainers regression was introduced by JUnit detection and fixed
  before final runs (re-verified 0.879/0.679).
- `SQLSTATE` no longer auto-scopes Db2; correct for PostgreSQL, slight IBM rank change.
- German and PostgreSQL sets unchanged; they remain the next measured improvement
  targets.

## 12. Remaining blockers

Production PDF full rescan (approval + regression investigation), productive retention
apply (approval/backup), `kb_answer` (no local provider + 50-answer gate), `db2-zos`
corpus expansion (licensing), and full memory/soak/token profiling.
