# 02 — Refactoring Results

**Date:** 2026-12-24
**Work package:** P1-R1 — Characterize and decompose `AnswerabilityGate.evaluatePage`
**Status:** TESTED + REVIEWED (self-review only; see Review section)
**DoD-A:** Partially satisfied for this increment; broader Workstream A items remain DEFERRED

---

## 1. Scope

Before refactoring, `AnswerabilityGate.evaluatePage(Input, String)` handled the
full multi-variant decision in one method. PMD 7.17 measured:

| PMD finding on `evaluatePage` (before) | Value |
|---|---:|
| NCSS line count | 76 |
| Cognitive complexity | 49 (threshold 15) |
| Cyclomatic complexity | 35 |
| NPath complexity | 8,225,280 (threshold 200) |

The refactor extracts cohesive private helpers and private records from
`evaluatePage` without changing behavior. No other production class was touched.

## 2. Changed files

| File | Change |
|---|---|
| `src/test/java/.../search/AnswerabilityGateCharacterizationTest.java` | **Added** — 11 characterization tests written and passing *before* the refactor |
| `src/main/java/.../search/AnswerabilityGate.java` | **Refactored** — `evaluatePage` split into helpers + private records |
| `README.md`, `AGENTS.md` | Test count updated 2191 → 2202 (required by `scripts/check-test-count.sh`) |

Not changed: retrieval, ranking, answerability scoring (`Answerability.java`),
configuration defaults, API signatures, database/Lucene code.

## 3. Structural change

`AnswerabilityGate.evaluatePage` went from 159 physical lines (one method) to
~38 lines of orchestration. New private methods/records (same class):

- `evaluateV1(Input, String, String, double)` → `V1Verdicts(original, expanded, preferred)`
- `evaluateMixed(Input, String, String, double, V1Verdicts)` → `MixedVerdicts(preferred, expanded)`
- `evaluateStrict(String, Input, String, String, MixedVerdicts, TermStats)` → `Verdict` or `null`
- `evaluateRanked(Input, String, String, double, V1Verdicts, TermStats)` → `RankedVerdicts(v2, features)`
- `selectDecision(rule, v1, v2, mixed, strict, features)` → `RuleDecision(verdict, method, calibratedProbability, calibrationDegraded)`
- `applyOverrides(Input, Verdict)` → `Verdict`

Behavior-preservation notes checked during self-review:
- `calibrated` falls back to v1, sets `calibrationDegraded=true`, logs the same
  warning and keeps method `v1` (verified by a new characterization test).
- `strict` is computed when `rule == strict` **or** `explain == true`, using the
  already-preferred `mixed` verdict (verified by a new test).
- Expanded-query (German) handling checks `effectiveQuery != query`, and strict/v2
  expanded checks use `expanded != null`.
- Product-mismatch skips `offset_exhausted` and `too_generic`; outcome status
  mapping unchanged.
- Record field order matches the canonical `Result` constructor.

## 4. Before/after metrics (PMD 7.17.0, measured via `mvn -B -ntp pmd:check`)

| Metric | Before | After | Delta |
|---|---:|---:|---:|
| `evaluatePage` NCSS | 76 (violation) | below threshold (no finding) | removed |
| `evaluatePage` cognitive complexity | 49 | no finding | −(removed) |
| `evaluatePage` cyclomatic complexity | 35 | no finding | removed |
| `evaluatePage` NPath complexity | 8,225,280 | no finding | removed |
| `AnswerabilityGate` PMD findings | 6 | 4 | −2 |
| Repo total PMD findings | 2,507 | 2,505 | −2 |
| Repo PMD priority 1–2 | 0 | 0 | 0 |
| `AnswerabilityGate` physical lines | 374 | 428 | +54 (helpers + docs) |
| Surefire tests | 2,191 | 2,202 | +11 (new characterization test class) |
| Failures / errors / skipped | 0 / 0 / 13 | 0 / 0 / 13 | unchanged |

Remaining `AnswerabilityGate` PMD findings (all priority 3):
`selectDecision` cognitive complexity 15 (at threshold), cyclomatic 12,
`AvoidLiteralsInIfCondition` ("calibrated"), and `CollapsibleIfStatements` in
`applyOverrides`. These are recorded as residuals, not regressions.

## 5. Verification evidence (executed 2026-12-24)

| Command | Result |
|---|---|
| `mvn -B -ntp -Dtest=AnswerabilityGateTest,AnswerabilityGateCharacterizationTest test` | 21 tests, 0 failures, BUILD SUCCESS |
| `mvn -B -ntp test` | **2,202 tests, 0 failures, 0 errors, 13 skipped, BUILD SUCCESS** |
| `mvn -B -ntp pmd:check` | 2,505 warnings, 0 priority 1–2, BUILD SUCCESS |
| `mvn -B -ntp -DskipTests package` | BUILD SUCCESS, `target/kb.jar` built |
| `scripts/check-test-count.sh` | test count OK (2202; README + AGENTS agree) |
| `scripts/check-docs.sh` | docs check OK (416 markdown files) |
| Holdout eval after refactor (`questions-holdout-new.yaml`, hybrid, top-10) | 160 q: Recall@10 0.875, MRR@10 0.7646 — same as the frozen WP0 measurement (0.875 / 0.765) |

## 6. Review

**Limitation:** no separate reviewer agent was available in this session. A
dedicated adversarial self-review pass was performed and is recorded here; this
is not claimed to be an independent review (per master prompt section 5.2).

Self-review findings:
- **LOW** — `evaluatePage` line count increased at class level; acceptable for
  cohesion/local reasoning.
- **LOW** — `selectDecision` still has a priority-3 cognitive complexity of 15
  (threshold is 15). Deferred as next incremental cleanup.
- **INFORMATIONAL** — `CollapsibleIfStatements` in `applyOverrides` was carried
  over from the original `evaluatePage`; behavior intentionally unchanged.
- No BLOCKER / CRITICAL / HIGH findings found.

## 7. Remaining Workstream A items (DEFERRED)

- `SearchService.execute` (cognitive complexity 27) — not started.
- `ProductEvidence.analyze` (cognitive complexity 73) — not started.
- `KbProperties` (3,135 lines) — not started.
- Broader dedup / architecture guardrails — not started.
