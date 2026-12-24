# 01 — Maintainability Assessment

**Status:** ASSESSMENT COMPLETE; REFACTORING INCREMENT 1 DONE (see `02_refactoring_results.md`)
**Original date:** 2026-12-20
**Verified and corrected:** 2026-12-24 against the actual working tree, `mvn -B -ntp test`, and `target/pmd.xml` (PMD 7.17.0)

> **Correction notice (2026-12-24).** An earlier version of this file contained
> unverified and incorrect measurements. Corrected items:
> - Package file counts were top-level-only for `ingest` (reported 11 files / 550
>   lines; actual whole package is 81 files / 17,663 lines) and off by a few files
>   for `config`/`search`/`embed`. All counts below are whole-package counts.
> - "PMD … all priority 3" was wrong: there are 2,466 priority 3 and 41
>   priority 4 violations (still 0 priority 1–2).
> - "Cognitive complexity: 11 violations" was wrong: PMD reports **177**
>   `CognitiveComplexity` violations; the worst is `ProductEvidence.analyze` at 73.
> - `ProductEvidence.java` is 403 lines (not 434).
> - The "test count" table contained `varies` placeholders and the baseline was
>   stated as 2,191 after the suite had grown; current measured total is 2,202
>   (2,191 before the characterization tests added on 2026-12-24).
> - Section 5 complexity values marked "estimated" were not measured. The
>   measured PMD values are now in section 5.

---

## Assessment Overview

Measures maintainability risks in the RAG-MCP codebase: package/file size, large
files, coupling, PMD findings, and test/characterization readiness. Basis:

- Working tree at `feat/reliability` (HEAD `934fc04` + uncommitted changes)
- `mvn -B -ntp test` → **2,202 tests, 0 failures, 0 errors, 13 skipped** (2026-12-24)
- `mvn -B -ntp pmd:check` → **2,505 warnings, 0 priority 1–2** (after increment 1;
  2,507 before)
- 377 main Java source files, 250 test Java files

---

## 1. Package Size Analysis (whole packages, subpackages included)

| Package | Files | Lines | Avg lines/file |
|---|---:|---:|---:|
| `ingest` (incl. connector/parse/chunk/diagram/batch/preflight/present) | 81 | 17,663 | 218.1 |
| `search` | 31 | 9,322 | 300.7 |
| `config` | 26 | 7,089 | 272.7 |
| `embed` | 4 | 946 | 236.5 |

Top-level-only counts (`ls pkg/*.java`) are 26/12/31/4; they misrepresent
`ingest`, which is split across subpackages.

---

## 2. Large File Analysis (>300 lines, verified with `wc -l`)

| File | Lines | Package | Risk |
|---|---:|---|---|
| `config/KbProperties.java` | 3,135 | config | Very high — ~190 configuration properties |
| `search/SearchService.java` | 1,108 | search | High — orchestration, retrieval, paging, telemetry |
| `search/Answerability.java` | 1,060 | search | High — answerability scorers |
| `search/DocumentService.java` | 851 | search | High — document/citation resolution |
| `config/KbRuntime.java` | 467 | config | Medium — runtime state, embedding cache |
| `embed/EmbeddingService.java` | 467 | embed | Medium — ONNX model management/caching |
| `search/ProductEvidence.java` | 403 | search | Medium — product scoping, evidence analysis |
| `search/AnswerabilityGate.java` | 428 (374 before refactor) | search | Medium — rule selection + overrides |
| `ingest/SourceConfig.java` | 173 | ingest | Low — configuration record |
| `config/RankingProfilePayload.java` | 147 | config | Low — data carrier |

Potential refactoring targets (unchanged priority):
1. `SearchService.execute` — cognitive complexity **27** (PMD measured).
2. `ProductEvidence.analyze` — cognitive complexity **73** (PMD measured, worst in repo).
3. `AnswerabilityGate.evaluatePage` — cognitive complexity **49** before
   increment 1, refactored on 2026-12-24 (see `02_refactoring_results.md`).
4. `KbProperties` — 3,135-line configuration class (no refactor yet).

---

## 3. Coupling and Dependencies

### High-coupling classes (imports across packages; qualitative)

| Class | Coupling risk | Notes |
|---|---|---|
| `SearchService.java` | Very high | config, domain, index, embed, rerank, store, ops |
| `Answerability.java` | High | config, domain, eval, search |
| `KbProperties.java` | High | Spring Boot config binding; nested product map |
| `EmbeddingService.java` | Medium | onnxruntime, config, embed |
| `DocumentService.java` | Medium | domain, store, web |

### Package direction (verified by import inspection)

- `search → config, embed, rerank, store` (rerank opt-in, default `spring-batch` only)
- `embed → config`
- `config → domain`
- `ingest → store`
- No cyclic imports found in earlier inspection (qualitative; no ArchUnit test
  was run). If this becomes a gate requirement, add an architecture test.

---

## 4. Code Duplication (qualitative — not measured with CPD)

Suspect patterns (not verified counts):

1. Connector fetch/hash logic across `ingest/connector` classes.
2. PDF boilerplate filtering between `PdfLayoutExtractor` and `PdfDocumentParser`.
3. Chunk-kind checks scattered across classes (`ChunkKind` enum).
4. Embedding cache key/dedup logic in `EmbeddingService`/`SearchService`.

PMD duplicate-literal rules (`AvoidDuplicateLiterals`: 218 violations) indicate
repeated string literals, not necessarily copy-paste logic. No PMD-CPD run was
performed; do not cite a block count.

---

## 5. Complexity — measured PMD findings (PMD 7.17.0)

**Repo total:** 2,507 violations before increment 1 (2,466 priority 3, 41
priority 4, **0 priority 1–2**); 2,505 after increment 1.

Top rules:

| Rule | Count (before) |
|---|---:|
| `ConsecutiveLiteralAppends` | 465 |
| `CyclomaticComplexity` | 376 |
| `UseConcurrentHashMap` | 230 |
| `AvoidDuplicateLiterals` | 218 |
| `AvoidLiteralsInIfCondition` | 188 |
| `CognitiveComplexity` | 177 |
| `AvoidFieldNameMatchingMethodName` | 104 |
| `NPathComplexity` | 89 |
| `AvoidSynchronizedAtMethodLevel` | 83 |
| `AppendCharacterWithChar` | 74 |
| `NullAssignment` | 72 |
| `DoNotUseThreads` | 58 |

Highest cognitive-complexity methods (PMD violations, threshold 15):
`ProductEvidence.analyze` 73, `RankingOptimizer.screenDeltas` 50,
`AnswerabilityGate.evaluatePage` 49 (before increment 1), `SearchService.execute`
27, `AdminSourcePageRenderer.form` 23, `AnswerVerifier.verify` 24,
`AdminRankingService.view` 21, `AdminSourcePageRenderer.list` 19,
`KbApplication.main` 18.

Violations per key class (before → after increment 1 where applicable):
`SearchService` 26, `Answerability` 16, `DocumentService` 13, `ProductEvidence`
11, `EmbeddingService` 19, `KbProperties` 1, `AnswerabilityGate` 6 → 4.

---

## 6. Tests and Characterization Baseline

| Metric | Value (2026-12-24) |
|---|---|
| Surefire tests | 2,202 run, 0 failures, 0 errors, 13 skipped |
| Test source files | 250 |
| In-line with README/AGENTS | yes (`scripts/check-test-count.sh` OK) |
| Characterization tests added 2026-12-24 | `AnswerabilityGateCharacterizationTest.java` (11 tests) |

Existing tests relevant to refactoring targets:
- `AnswerabilityGateTest` (10 tests) and new `AnswerabilityGateCharacterizationTest` (11).
- `SearchServiceTest` (80 tests), `ProductEvidenceTest` (12), `KbPropertiesTest` (8),
  `LuceneSearchIndexTest` (50), etc.

---

## 7. Risk Assessment (corrected)

| Risk | Severity | Mitigation |
|---|---|---|
| `SearchService.execute` (cognitive 27) extraction | High | Add characterization tests first; full suite after each change |
| `ProductEvidence.analyze` (cognitive 73) extraction | High | Same; behavior locked by existing + new tests |
| `KbProperties` (3,135 lines) splitting | Medium | Backwards-compatible property names; config binding tests |
| `EmbeddingService` ONNX clamping changes | Critical | Keep `threads ≤ 2`, `batch-size ≤ 8`; do not relax |
| ONNX native SIGSEGV during killed jobs | High | Never kill JVM during inference; rebuild-index + doctor after a crash |
| Retrieval quality regression | Medium | Re-run eval sets after behavior-affecting changes; eval gate |
| PMD priority 1–2 regressions | — | Currently 0; `mvn verify` fails on priority 1–2 |

---

## 8. DoD-A Status

| Criterion | Status |
|---|---|
| Critical maintainability risks identified/documented | DONE (this file) |
| Characterization tests added before refactoring | DONE for `AnswerabilityGate` (11 tests) |
| At least one refactoring increment with before/after metrics | DONE — `02_refactoring_results.md` |
| All regression tests pass after change | DONE — 2,202 tests, 0 failures |
| PMD gate passes (no priority 1–2) | DONE — 0 priority 1–2 (2,505 total, p3/p4) |
| Adversarial review of the change | DONE as self-review (no independent reviewer agent available; documented in 02) |
| Broader refactoring (SearchService, ProductEvidence, KbProperties) | DEFERRED — not started; tracked in `OPEN_ISSUES.md` and `NEXT_ACTION.md` |

---

## 9. Recommendations (prioritized)

1. `SearchService.execute` (27) and `ProductEvidence.analyze` (73): add
   characterization tests first, then extract helpers like increment 1.
2. `KbProperties`: split into sub-configuration classes while preserving all
   existing property keys and defaults.
3. Reduce PMD `AvoidLiteralsInIfCondition` / `CollapsibleIfStatements` in
   `AnswerabilityGate.selectDecision`/`applyOverrides` (priority 3, incremental).
4. Add an architecture test for package direction if coupling must be guarded.
5. Measure duplication with PMD-CPD before claiming duplication numbers.
