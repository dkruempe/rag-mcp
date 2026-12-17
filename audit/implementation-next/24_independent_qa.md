# 24 — Independent QA & evaluation audit

Read-only audit; only read-only checks (`check-holdout.sh`, `check-eval-fixtures.sh`,
`sha256sum`, YAML/JSON parsing) were run.

## QA-01 (P0) — Frozen holdout is not independent; it is a subset of development/tuning sets

`scripts/build-holdout.py:30,39-56` builds `questions-holdout.yaml` by sampling from
every `questions-*.yaml` (excluding only names containing `coverage`, `typo`,
`answerability`, `intent-negative`, `holdout`) without removing those questions from
development sets or excluding tune/dev files. Verified independently by the
Orchestrator:

- Holdout: 240 questions; **all 240 IDs exist in top-level development sets** (265
  overlapping entries across 20 files).
- 100% overlap for `clean-code`, `docker`, `gradle`, `home-assistant`, `junit`,
  `kubernetes`, `maven`, `postgresql`, `typescript` (15/15 each). Plus 40 from
  `questions-ibm.yaml`, 20 from `questions-de-freeform.yaml`, 12 from
  `questions-spring-batch.yaml`, 11 from `questions-unscoped.yaml`, 6 from
  `questions-ibm-chunking.yaml`, 4 from `questions-cross-product.yaml`, and table sets
  (`questions-ibm-table-retrieval-tune.yaml` 7, `questions-ibm-table-retrieval.yaml` 9,
  `headed` 9, `natural` 9, `fresh12` 3).
- Consequences: claims in `19_next_phase_assessment.md:22-23,39,108` and
  `docs/SEARCH.md:469-473` that the holdout "was not used for tuning" are not valid.
  The 0.850/0.694 result is an internal validation result, not an independent estimate.
- `HoldoutFreezeTest.java:41-61` checks size/ID uniqueness/product presence but never
  disjointness from dev sets. `scripts/check-holdout.sh:9-15` checks only the SHA.
- **Minimal fix/tests:** create genuinely separate holdout-only fixtures not present
  in any dev set (or remove selected holdout questions from dev sets where optimizer
  eligibility permits); add disjointness assertions in `HoldoutFreezeTest`, verify
  `build-holdout.py` regeneration; correct docs/prose. For reliability phase, do not
  silently tune on the existing holdout; disclose overlap and treat it as validation.

## QA-02 (P0) — R@1/R@5/MRR and scope-FP provenance not implemented/reproducible

- `RetrievalMetrics.java:14-29` implements only `recall(ranks)` and `mrr(ranks)`;
  `EvalRunner.java:572-575` serializes only configured top-k `recallAtK`/`mrrAtK`.
  `EvalReport.java:13-36,207-224` has no R@1/R@5 fields and no `effectiveProduct`/
  `scopeStrategy` in `QuestionResult`. Scope fields exist only in optional capture JSON.
- Scope FP has no computation/denominator rule; null-gold questions are undefined and
  silently exempted (`questions-unscoped` 17/20 scoped, gold null, reported 0/20).
- Baseline scope FP 1/33 for Spring Boot lacks phase-2 baseline capture; final holdout
  has 1 false scope (`de-free-properties` → postgresql, gold spring-boot) not reported
  in holdout result; all-questions denominator would be 1/240, gold-labelled 1/225.
- Phase-1 metrics in `12_metrics_comparison.md:37-38` and `14_final_assessment.md:113`
  (299/303, 143/162, 96.9% unchanged) contradict phase-2 `19` (298/303, 146 positives,
  135 answerable, TPR 92.5%).
- **Minimal fix/tests:** add `recallAt1`, `recallAt5`, per-question scope fields
  (`effectiveProduct`, `scopeStrategy`) to `EvalReport`/`QuestionResult`; add
  `RetrievalMetrics.recallAt(list,k)` unit tests; compute scope FP in Java with explicit
  semantics/denominator and null-gold handling; serialize numerator/denominator;
  reconcile docs 12/14/19 and `docs/SEARCH.md`.

## QA-03 (P1) — Corpus fingerprint split; `eval-gate.sh` does not compare content hash/config

- `EvalRunner.java:598-619` builds `EvalReport.CorpusFingerprint` from counts, index
  state, schema, models, build metadata — **not content SHA**. Content fingerprint
  (`chunks:documents:maxRev:sha256`) computed separately at `522-528` and published as
  unwrapped `corpus_fingerprint` (`EvalReport.java:97`). `scripts/eval-gate.sh:100-130`
  compares only `.corpus`.
- Gate validates only `evalFile`, `recallAtK`, `mrrAtK`; does not require matching
  `topK`, `mode`, `ignoreProduct`, `eval_file_sha256`, question count. Corpus identity
  includes build metadata (`appVersion`, `commit`, `indexUpdatedAt`, `indexGeneration`,
  `derbyRev`) inside `.corpus`, so code-only changes trigger drift while content hash
  changes are ignored. `eval-gate-selftest.sh:22-46` fixtures omit these fields.
- **Minimal fix/tests:** compute content fingerprint once at start, include in
  `CorpusFingerprint` (or compare `corpus_fingerprint` in gate); compare
  `eval_file_sha256`, `topK`, `mode`, `ignoreProduct`, counts; add selftest mismatch
  cases for SHA/top-k/mode/content drift; separate build metadata from corpus identity.

## QA-04 (P1) — Holdout/fixture guard gaps; `check-holdout.sh` not in CI

- `scripts/check-eval-fixtures.sh:27-44` uses `-maxdepth 1`, ignoring nested
  `eval/holdout/questions-holdout.yaml`; there is no `src/test/resources/eval/holdout`
  copy, contradicting AGENTS "everything exists twice". `EvalSetCoverageTest.java:144-160`
  lists only top-level YAML; `HoldoutFreezeTest` reads main resource directly.
- `.github/workflows/ci.yml:32-33,36` runs `check-eval-fixtures.sh` but not
  `scripts/check-holdout.sh`.
- `HoldoutFreezeTest` parses holdout with raw `YAMLMapper`, not `EvalSetLoader`; omits
  `hlasm` from required products; holdout has zero `hlasm` questions despite coverage set.
- **Minimal fix/tests:** recursive fixture parity or documented exception; parse holdout
  through `EvalSetLoader`; add `check-holdout.sh` to CI; assert product coverage or
  explicit exception.

## QA-05 (P1) — Provenance lacks run configuration/split/filter scope

- `EvalRunner.java:173-192` filters by product/question IDs/split, but `EvalReport.java:13-36`
  records only `evalFile`, `topK`, `mode`, `ignoreProduct`, totals — no split/seed,
  selected IDs/product filter, configured search/ranking flags, or pre-filter question
  count.
- **Minimal fix/tests:** record run-config fields or canonical config hash in
  `EvalReport`; compare in gate; test split reports carry split/seed metadata.

## QA-06 (P2) — Blank `must_contain_terms` can crash; null input handling

- `EvalQuestion.java:94` copies terms without non-blank validation;
  `HitMatcher.java:216-227` normalize can return null → `contains(null)` NPE;
  `EvalRunner.java:367-370` can pass null snippet. Validate blank terms, make
  `containsAllTerms` null-safe; add tests.

## QA-07 (P2) — Capture bypasses optimizer override; capture untested

- `EvalRunner.java:308-313` calls `productEvidence(question, null)` without
  `config.override()`; no eval tests cover capture fields. Pass override/recording flags
  or record request-derived evidence; add `EvalRunnerTest` assertions for capture keys,
  effective scope/strategy, override propagation.

## QA-08 (P2) — Phase-2 report consistency/provenance

- `19` holdout prior recorded 0.767/0.618 has no artifact; phase-1 final evidence report
  records 0.771/0.634. No phase-2 baseline holdout report artifact.
- `12`/`14` still carry stale phase-1 final metrics and answerability numbers.
- `docs/DEVELOPMENT.md:353-376` does not document separate content SHA contract.
- **Minimal fix:** annotate 12/14 as phase-1 historical; add phase-2 baseline holdout
  artifact or state not rerun; correct holdout prose.

## Test coverage gaps

No tests for holdout/dev disjointness/regeneration/schema loading; no R@1/R@5/scope-FP
tests; no gate tests for SHA/topK/mode/ignoreProduct/content fingerprint; no blank term/
null text tests; `EvalQuestionResolvabilityAuditTest` does not audit holdout, IBM,
unified questions or answer-review set; `EvalSetCoverageTest` ignores nested holdout.

## New independent eval cases feasibility

Feasible for large products (PostgreSQL ~9,886 chunks, Docker, Kubernetes, Maven,
Gradle, TypeScript, Home Assistant, IBM manuals); existing `*-coverage.yaml` show schema
and target-resolution conventions. Hard limits: `db2-zos` codes-only (1 doc),
Clean Code single PDF, `hlasm` zero holdout cases. Approach: dedicated holdout-only YAML
files with new IDs/targets not in dev sets; validate target uniqueness with
`EvalTargetResolver` on isolated copy; freeze SHA before tuning; exclude from admin
discovery/optimizer; add audit test; use ≥10–15 questions per product and report
uncertainty.
