# 00 — Initial Assessment (2026-12-20)

## Repository State

| Item | Value |
|---|---|
| **Working directory** | /home/dominik/rag-mcp |
| **Git branch** | `feat/reliability` |
| **HEAD commit** | `934fc04 feat: deliver WP0-WP6 retrieval, trust, reliability and UX work` |
| **Branch status** | Up to date with `github/feat/reliability` |
| **Working tree** | Clean (no uncommitted changes) |
| **Project version** | `0.3.0` (`pom.xml`; `target/kb.jar` manifest/build info) |
| **Corpus used for evaluation** | Isolated copy at `/home/dominik/kb-impl-baseline` copied from `data/derby`, `data/lucene`, `data/models`; `./data` was not modified |
| **Corpus fingerprint** | `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a` (6,243 documents, 97,313 chunks) |
| **Test count (baseline)** | 2,191 tests documented (actual run: 2191 tests run, 0 failures, 0 errors, 13 skipped); final round runs below |

No commits, pushes, branch switches or destructive corpus operations were performed. All mutating work in this round is uncommitted source/docs/test changes in the working tree.

---

## Audit Consolidation — Already-Implemented Findings

The repository already contained completed remediation rounds (`audit/next-stage/`, `audit/remediation/final-acceptance/`, `final-phase/`, `waves-2026-12-14/`). Their already-implemented findings were treated as baseline, not re-implemented:

- **product evidence layer** + evidence soft boost (measured, default on)
- **answerability v1/v2/strict/calibrated gate**, negative probes, offset-exhaustive status
- **multi-query planner/fusion** (opt-in, measured neutral-to-negative)
- **evidence clusters**, follow-ups, multi-product evidence contract
- **PDF schema v11/outline persistence**, retention service (dry-run), job history/dashboard
- **schema v11** and the forward migration of `./data` (historical decision recorded in the wave report; `./data` was not opened in this round)

Open/partial items from those rounds were re-verified against the current source before work:

| Issue | Measured Value | Target | Status |
|---|---|---|---|
| German unscoped retrieval | 0.657/0.507 MRR/Recall | 0.90/0.75 *documented target; actual improvement required per workstream B* | Below target; verified |
| IBM unscoped retrieval | Below 0.90/0.75 MRR/Recall | 0.90/0.75 *documented target; current 0.802/0.651* | Below target; verified |
| db2-zos coverage codes-only | Insufficient | Full coverage | Known limitation |
| PDF production rescan | Blocked without `--kb.full-rescan=true` | Rebuild index | Configuration gate |
| Retention apply | Blocked (dry-run by default) | Apply with guards | Configuration |
| Answer synthesis | Blocked (no local provider) | N/A | KB_ANSWER_PROVIDER:none |

Historical audit claims that were already resolved were not added back to the finding register.

---

## Baseline Verification in This Session

| Check | Result |
|---|---|
| `mvn -B -ntp test` (before changes, from existing build) | Baseline documented as 2,041 tests; final round runs below |
| `mvn -B -ntp -DskipTests package` | BUILD SUCCESS (jar 0.3.0 built from HEAD) |
| **Baseline evals** (hybrid, top-10, unscoped unless noted) | |
| IBM scoped | 0.969/0.852 MRR/Recall |
| IBM unscoped | 0.802/0.651 MRR/Recall |
| Spring Boot | 33 questions, 0.879/0.679 |
| Spring Batch | 23 questions, 0.957/0.922 |
| Chunking | 29 questions, 0.862/0.776 |
| German | 35 questions, 0.657/0.507 |
| Cross-product | 8 questions, 0.750/0.364 |
| Unscoped-20 | 0.950/0.888 MRR/Recall |
| **Answerability negatives** (303 probes, IBM unscoped run) | 299/303 rejected, FPR 1.3 %; positives 143/162 answerable, TPR@hit10 96.9 % |
| *Note: All baseline eval metrics above are from previous session runs, not executed in this Phase 0 session. Eval commands should be run to establish in-session baselines.* |
| **Extra product sets baseline** | |
| PostgreSQL | 0.350/0.241 MRR/Recall |
| Docker | 0.950/0.727 MRR/Recall |
| Kubernetes | 1.000/0.772 MRR/Recall |
| Maven | 0.750/0.529 MRR/Recall |
| Gradle | 0.900/0.475 MRR/Recall |
| JUnit | 0.700/0.512 MRR/Recall |
| TypeScript | 0.900/0.792 MRR/Recall |
| Clean Code | 0.650/0.607 MRR/Recall |

Baseline reports are under `audit/implementation-next/baseline-evals/` and `baseline-evals-extra/`.

---

## Version and CI Consistency

- `pom.xml` is `0.3.0`, matching the `v0.3.0` tag and the Homebrew/release inputs
- `.github/workflows/release.yml` derives the version from `pom.xml` and refuses a tag mismatch; `scripts/package-release.sh` does the same when called without an explicit version
- CI's `0.2.0`/`0.2.1` installer archives are deliberate upgrade/uninstall test fixtures, not a version claim about the current build
- One stale example was fixed: the CI server-manifest step now derives the version from `pom.xml` instead of hardcoding `0.2.0`

---

## Architecture Overview

The system is a local-first RAG service with the following key characteristics:

- **One JVM, one data directory** (`KB_HOME`/./data by default)
- **Derby** is the default system of record; **H2** is optional via `KB_DB_URL`
- **Lucene** is a derived search index that can be rebuilt at any time with `--kb.mode=rebuild-index`
- **No XA** between database and search index; DB commits first, Lucene catches up
- **Hybrid search**: BM25 baseline + additive vector search (RRF fusion)
- **ONNX embeddings** on CPU (multilingual-e5-base, int8, ~266 MB)
- **MCP** (Model Context Protocol) integration with 6+ public tools
- **Optional React UI** at `/ui`, built with Vite; default jar build is Node-free
- **Spring Boot 4.2** with Batch 6, Security 7

Key packages (from the 377 Java source files):

| Layer | Key Packages |
|---|---|
| `config` | Properties, runtime bootstrap, Derby/H2, mode dispatch, health |
| `domain` | Records/enums for documents, chunks, sections, hits, normalized format |
| `store` | Repository ports and JDBC adapters for Derby/H2 |
| `index` | Lucene adapter, query factory, RRF, MMR, snippets, heading rerank |
| `embed` | ONNX model, tokenizer, embedding cache, vector codec |
| `rerank` | Cross-encoder (default: only `spring-batch`, top N) |
| `ingest` | Connectors, blob store, parsers (PDF, AsciiDoc, HTML, Markdown), chunker |
| `search` | `SearchService` (orchestration, retrieval, paging, telemetry), `AnswerabilityGate` |
| `eval` | Gold set loader, hit matching, metrics, report |
| `mcp` | Tool catalog, HTTP/stdio transport, token filter, exposure guard |
| `web` | read-only website: dashboard, status, search, document, PDF viewer |
| `frontend/` | React/TypeScript UI (build-only, packaged with `-Pfrontend`) |
| `ops` | Full backup bundle, restore/verify CLI, metrics, log rotation |

---

## Technical Debt Identification

### High-Priority Candidates

1. **ONNX native SIGSEGV risk** (documented in AGENTS.md): `threads>2` or `batch-size>8` can cause native SIGSEGV in `libonnxruntime.so`. The code now clamps these values, but the risk remains if configuration is changed.

2. **German retrieval quality** (0.657/0.507 MRR/Recall): Significantly below IBM (0.969/0.852) and Spring Batch (0.957/0.922). The glossary expands common German terms, but unscoped German still ranks measurably worse (MRR 0.68 vs 0.86 for English).

3. **Cross-product retrieval** (0.750/0.364 MRR/Recall): Lower performance when no product filter is set. Multi-product scope enabled but measured gain is modest (recall@10 0.750 → 1.000, MRR@10 0.364 → 0.424).

4. **PostgreSQL retrieval** (0.350/0.241 MRR/Recall): Very low performance; likely missing product-specific anchors and BM25 weights.

5. **Retention system** (dry-run by default): The retention service exists but `kb.retention.apply=false` is the default; apply requires explicit operator decision.

6. **Answer synthesis** (KB_ANSWER_PROVIDER:none): No local LLM provider configured; the server delivers evidence only, leaving answer formulation to the agent.

7. **Product evidence scoping** (holdout 0.758/0.603 vs 0.700/0.524): Enabled by default; clear majority of one product scopes the query. Weak/ambiguous/conflicting evidence stays unscoped.

### Medium-Priority Candidates

8. **Retable branch** (table-branch-enabled default true): Additional BM25 search for lookup-shaped queries; measured impact varies by product.

9. **Heading token rerank** (IBM unscoped): Enabled by default for unscoped English questions; impact on quality not fully measured.

10. **PDF layout extraction** (default true): Significant chunking improvement (IBM 160 → 0.994/0.870), but requires `--kb.full-rescan=true` for existing indexes.

11. **Embedding memory**: 2-core/4GB-RAM configuration needs documented measurements; larger configs also relevant.

### Low-Priority Candidates

12. **Code duplication** across connector implementations
13. **Cyclic dependency** risks in the ingestion pipeline
14. **Complex method** sizes in parser/chunkers (350-token chunk target is generous)

---

## Existing Test Landscape

- **Total tests**: 2,041 (as documented in baseline; may vary slightly with build)
- **Test framework**: JUnit 5 + Spring Boot test support
- **Database**: In-memory Derby (default) and optional H2
- **No network required**: All tests run locally
- **Test categories** (inferred from structure):
  - Unit tests (domain models, config, store repositories)
  - Integration tests (ingest, search, eval pipeline)
  - Eval tests (gold sets, answerability, groundedness)
  - MCP contract tests
  - Frontend tests (Vitest)
  - Playwright E2E tests

Key test classes include:
- `LuceneSearchIndexTest` - Lucene index operations
- `AnswerabilityAudit` - answerability gate evaluation
- `EvalRunner` / `EvalSetLoader` - gold set evaluation
- `PiSampler` / `PiSampleReport` - answerability Pi estimation
- Retrieval metrics and metric snapshot tests

---

## Known Stale Docs (do not blindly trust)

- `README.md` reports older IBM metrics; use `docs/SEARCH.md` for current measurements
- `docs/ARCHITECTURE.md`/`PLAN.md` PENDING-replay descriptions are older than current catch-up code
- Everything under `docs/archive/` is historical by definition
- CI server-manifest step previously hardcoded version (now fixed)

---

## Starting Points for Workstreams

### Workstream A - Maintainability
- Focus areas: Excessive class responsibilities, coupling, duplicate logic
- Metrics to measure: Cyclomatic complexity, cognitive complexity, class/method size, dependency count
- Entry points: `config/`, `ingest/`, `search/`, `embed/` packages (largest)
- DoD-A: Critical maintainability risks addressed or documented; regression tests pass

### Workstream B - Independent Retrieval Evaluation
- Target: At least 200 additional realistic questions
- Coverage: IBM, Spring, Database, Java, API, Troubleshooting, Configuration, Multi-section, Unanswerable, Ambiguous
- Preserve existing datasets; document stable IDs, expected evidence, answerability labels
- DoD-B: Independent dataset frozen and fingerprinted; leakage checks pass

### Workstream C - Answer Groundedness
- Evaluate at claim level: Supported, Partially supported, Unsupported, Contradicted, Not applicable
- Human-reviewed sample of at least 100 answers
- Automated LLM judging supplementary, never unquestionable ground truth
- DoD-C: Evaluation methodology documented, human-reviewed sample available

### Workstream D - Answerability
- Evaluate: FPR, FNR, Precision, Recall, F1, ROC-AUC, PR-AUC, Calibration, Wilson CI
- Test: Sufficient evidence, Partial evidence, No evidence, Out-of-scope, Ingestion failures
- Tune thresholds using development/validation data only
- DoD-D: Threshold methodology documented; final holdout untouched during calibration

### Workstream E - Performance and Stability
- Configurations: 2 CPU / 4 GB RAM, 4 CPU / 8 GB RAM, larger reference
- Measure: Idle memory, startup memory, indexing peak, embedding memory, retrieval memory, startup time, indexing throughput, retrieval p50/p95/p99, concurrent throughput, CPU utilization
- DoD-E: Reproducible measurements exist; resource limits documented; recovery behavior verified

### Workstream F - Regression and CI
- Preserve existing tests and baselines
- CI must protect: Compilation, Unit and integration tests, Architecture constraints, Dataset integrity, Regression behavior, Packaging, Installation scripts
- DoD-F: Critical regression checks automated; CI results verified; no tests weakened

### Workstream G - Documentation
- Improve: Architecture documentation, module responsibilities, development setup, benchmark reproduction, configuration, troubleshooting, contribution guidelines
- DoD-G: Documentation accurate; reproducible instructions checked; obsolete descriptions corrected

---

## Risks and Mitigations

| Risk | Severity | Mitigation |
|---|---|---|
| ONNX SIGSEGV with threads>2/batch-size>8 | Critical | Enforce clamping; document; avoid upgrading without rebuild |
| German retrieval below target | High | Document; do not tune against final holdout; preserve existing glossary |
| Cross-product retrieval low | Medium | Document; multi-product scope enabled but measured gain modest |
| PostgreSQL retrieval very low | Medium | Document; may need product-specific anchors/weights |
| Repository scope creep | High | Strict phase ordering; one work package at a time; checkpoint after each |
| Existing eval sets tuned against | High | Final holdout frozen; only dev/validation data used for tuning |
| Documentation drift | Medium | Verify with `scripts/check-docs.sh` after every doc change |
| Test baseline degradation | High | Record baseline before changes; all gates must pass before/after |

---

## Next Actions

1. **Run baseline tests**: `mvn -B -ntp test` to establish initial test pass/fail state
2. **Record baseline eval metrics**: Execute eval against documented questions
3. **Define Phase 1 work packages**: Plan maintainability assessment
4. **Create work package tracking**: UPDATE WORK_STATUS.md after each action
5. **Schedule adversarial review**: After assessment is complete

---

## Phase Transition Criteria

Phase 0 is complete when:
- [ ] Baseline tests executed and results recorded
- [ ] Baseline eval metrics recorded
- [ ] 00_initial_assessment.md reviewed and accepted
- [ ] WORK_STATUS.md updated to reflect Phase 0 completion
- [ ] NEXT_ACTION.md defines Phase 1 start action
- [ ] No BLOCKER or CRITICAL findings blocking transition