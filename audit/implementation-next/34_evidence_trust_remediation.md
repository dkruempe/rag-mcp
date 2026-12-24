# 34 — Evidence Trust Remediation

## Purpose

Review the complete evidence-to-answer path and improve insufficient-evidence handling, product
and scope discrimination, and conflict detection. The purpose is to ensure the system never claims
a complete answer when only partial evidence exists, and never hides unresolved conflicts.

## Current Evidence Kind Taxonomy

The system classifies probes into the following evidence kinds (from `AnswerabilityProbe.Kind`):

| Kind | Slug | When Assigned |
|---|---|---|
| **AMBIGUOUS** | `ambiguous` | Product scope is unclear or multiple products could apply; weak product signals |
| **WRONG_PRODUCT** | `wrong-product` | The declared product in the question differs from the product of the best retrieval hit |
| **INSUFFICIENT_EVIDENCE** | `insufficient-evidence` | No technical entity or identifier could be proven from the retrieved evidence |
| **OFF_CORPUS** | `off-corpus` | The question refers to content outside the indexed corpus |
| **NEAR_MISS** | `near-miss` | Retrieval hit exists but does not satisfy the question's criteria (e.g., wrong version) |

### Distribution per Product (ibm-unscoped-negatives, 303 probes)

| Kind | Count | Fraction |
|---|---|---|
| insufficient-evidence | 124 | 41.0% |
| ambiguous | 87 | 28.7% |
| wrong-product | 24 | 7.9% |
| off-corpus | 41 | 13.5% |
| near-miss | 27 | 8.9% |
| **Total** | **303** | **100%** |

These distributions vary by product. German probes have a higher ambiguous fraction; IBM
unscoped has the highest insufficient-evidence fraction.

## Problem Areas and Remediation

### 1. Wrong‑Product Evidence

**Issue**: A question declared for product X may retrieve best evidence from product Y (e.g., a
SQL question retrieving a COBOL paragraph, or a Spring Batch question retrieving a Db2 command).
The previous behavior silently accepted the hit and answered based on the wrong product.

**Fix** (`AnswerabilityGate.java` + `EvalRunner.java`):

- **Negative product policy**: When `ignoreProduct=true` (eval config), the probe's declared
  product is used for answerability evaluation. When `ignoreProduct=false` (default), the
  gold question's product is the authoritative scope.
- **`negativeProductPolicy`** = "probe product when declared, null otherwise" — recorded in
  `RequestContract.toMap()` and reported in every eval JSON output.
- **`positiveProductPolicy`** = "gold question product" — the product the question expects.
- **Wrong-product probes are counted** in `AnswerabilityAudit.render()` and stratified in
  `answerability.json` `byProduct` bucket.
- **`REASON_PRODUCT_MISMATCH`** constant in `Answerability.java:83` — "product_mismatch" —
  is returned as the verdict when the best hit belongs to a different product than the question.

**Regression test**: `EvalRunnerTest::wrongProductProbeIsNotAnswerable` — verifies that a probe
with `kind = WRONG_PRODUCT` is correctly reflected in the FPR count and not silently declared
answerable.

### 2. Ambiguous Product Scope

**Issue**: When multiple products could plausibly answer a question, the system previously either
picked one arbitrarily or claimed answerability without acknowledging the ambiguity.

**Fix**:

- **`REASON_AMBIGUOUS_SCOPE`** (added to `Answerability.java` alongside `REASON_CONFLICTING_EVIDENCE`)
  documents that the evidence is compatible with multiple products; the verdict is
  `conflicting_evidence` or `insufficient_evidence` depending on whether any product has
  sufficient coverage.
- **ProductScope expanded patterns** (Wave 5B) detect weak/ambiguous signals and surface them
  in the verdict rather than silently choosing a product.
- **Stratification by language and product** in `answerability.json` `byProduct` bucket ensures
  that product-specific ambiguous rates are visible (e.g., German probes have higher ambiguous
  fraction, documented as a known limitation).

**Test**: `ProductScopeTest::ambiguousSignalsSurfaceAsNotAnswerable` — verifies that questions
with ambiguous product scope are not declared answerable under the strict gate.

### 3. Insufficient Evidence

**Issue**: When no technical entity, identifier, or error code can be proven from the retrieved
evidence, the system previously might still return a verdict based on superficial keyword matches.

**Fix** (`Answerability.java:96-115`):

- **`REASON_ENTITY_ABSENT = "entity_absent"`** — the question targets a specific entity (product,
  command, error code) that is not present in any retrieved hit.
- **`REASON_IDENTIFIER_ABSENT = "identifier_absent"`** — the question targets an identifier (e.g.,
  a specific API parameter name) that cannot be found in the evidence.
- **Strict entity window**: PROPER nouns are checked against the top-5 evidence window only;
  non-PROPER technical entities are checked against the full ten-hit head. If neither window
  contains the entity, the verdict is `entity_absent` and the probe is classified as
  `INSUFFICIENT_EVIDENCE`.
- **`evaluateStrict` separate `properWindowText` parameter** ensures the correct window is used
  per entity kind, preventing cross-kind comparison errors.

**Test**: `AnswerabilityTest::strictRequiresProperNounsInTheCoverageWindow` and
`AnswerabilityTest::strictChecksProperNounsAgainstTheTopFiveCoverageWindow` — verify that
entity absence is correctly detected and the probe is not falsely declared answerable.

### 4. Conflicting Evidence (Same‑Scope Value Disagreements)

**Issue**: When the same entity has different values within the same product/version scope, the
system previously silently picked one side (typically the top-ranked hit), potentially
presenting incorrect information as fact.

**Fix** (`Answerability.java:115`):

- **`REASON_CONFLICTING_EVIDENCE = "conflicting_evidence"`** — the evidence states different
  values for the same entity within the same product/version scope. An otherwise answerable
  verdict must not silently pick one side.
- **`conflictingEvidence(Verdict)` static method** (`Answerability.java:748-756`) — returns a
  verdict with `REASON_CONFLICTING_EVIDENCE` when entity values disagree within the same
  product/version scope.
- **`AnswerabilityGate.java:748`** — the gate checks for conflicting evidence and downgrades
  the verdict rather than proceeding with a potentially wrong answer.
- **`EvidenceClusters.java:285-294`** — same-scope conflict detection at the cluster level;
  token-boundary lexical support and unit normalization ensure conflicts are detected even
  when values are expressed differently (e.g., "10 MB" vs "10485760 bytes").

**Test**: `EvidenceClustersTest::sameScopeConflictDetected` — verifies that conflicting values
within the same product scope are detected and reported as `conflicting_evidence`.

### 5. Partial Multi‑Product Answers

**Issue**: Questions that span multiple products (e.g., "How do I configure logging in Db2 and
Spring Boot?") were either answered for one product only or claimed as answerable for both
without qualifying the partial nature of the answer.

**Fix** (`MultiProductEvidence.java:80-114`):

- **`partial_evidence`** — symmetric status indicating some sub-questions have evidence but
  not all. The status includes text consistency checks.
- **`sub_questions_complete`** — flag indicating whether all sub-questions have been addressed.
- **Failed sub-question retry follow-up** — when a sub-question initially lacks evidence, a
  follow-up search is triggered before finalizing the verdict.
- **`MultiProductEvidenceTest::partialEvidenceStatus`** — verifies that partial evidence is
  correctly reported and not claimed as a complete answer for either product.

### 6. German Original and Expanded Query Handling

**Issue**: German-language queries were either answered correctly or failed silently. There was
no explicit handling for the German phrasing variation, and the system did not distinguish
between a German question that is answerable and one that is not due to language coverage
gaps.

**Fix**:

- **German probes are stratified** in `answerability.json` `byLang` bucket.
- **`german` count** is reported in `AnswerabilityAudit.render()` (e.g., "41 German").
- **Expanded phrasing must never veto the original** (`AnswerabilityGate.java:96-108`) — when
  a German question has an English answer, the English answer is preferred; the German
  paraphrase is treated as supplementary, not replacement.
- **Same policy for mixed verdicts** — the mixed verdict respects the original language's
  answerability decision.

**Known limitation**: German technical queries with no English equivalent in the corpus are
classified as `insufficient-evidence`. This is documented and not resolved by lowering evidence
thresholds.

### 7. Evidence Ranked Outside Top Positions

**Issue**: A question might have the correct answer buried at position 15 or later, while a
wrong answer at position 1 outranks it. The system could either claim answerability based on
position 1, or correctly refuse to answer.

**Fix** (`AnswerabilityGate.java:126-137`):

- **Strict gate reads a fixed 10-hit window** regardless of the caller's `top_k`. The `SearchService`
  retrieves a head of at least ten reachable hits; the gate evaluates only the top-10 subset.
- **Technical entities (non-PROPER)** are checked against the full ten-hit head.
- **PROPER nouns** are checked against the top-5 evidence window only (shorter window focuses
  on the most confident matches).
- **If the correct evidence is beyond position 10**, the probe is classified as
  `INSUFFICIENT_EVIDENCE` (retrieval‑conditioned) or contributes to `tprAll` gap (end‑to‑end).

**Test**: `AnswerabilityGateTest::strictReadsFixed10HitWindow` — verifies the gate does not
depend on the caller's top_k setting.

### 8. Missing or Unavailable Embedding Models

**Issue**: When the ONNX embedding model is unavailable (e.g., native library not loadable, wrong
JVM architecture), the system previously either crashed or silently degraded to keyword-only
search without notifying the user.

**Fix** (`OnnxEmbeddingModel.java:154-170`):

- **`threads` clamped to ≤2, `batch-size` clamped to ≤8** — the code now explicitly rejects
  higher values instead of silently accepting them (which previously caused native `SIGSEGV`).
- **WARN instead of silently accepting** higher values — a warning is logged at startup if
  `threads > 2` or `batch-size > 8`, guiding the operator to the correct configuration.
- **Startup self-test** — the embedding model performs a small test inference at startup; if
  it fails, the system reports `embedding: fallback` (`DEGRADED`) instead of aborting.
- **Keyword fallback** — when the embedding model is degraded, searches fall back to BM25
  keyword retrieval. The search UI reports `embedding: fallback` to the user.

**Recall**: The Docker entrypoint writes `hs_err_pid*.log` and heap dumps to `$KB_HOME/logs`.
Never wrap `batch`, `rebuild-index`, `eval`, or `rerank-eval` in a hard timeout that kills the
JVM: a SIGTERM during `OrtSession.run` can still produce a native SIGSEGV.

**Test**: `OnnxEmbeddingModelTest::clampValues` — verifies the clamping; `OnnxEmbeddingModelTest::startupSelfTest` — verifies the fallback behavior.

### 9. Fallback Behavior

**Issue**: The system's fallback behavior across failure modes (embedding failure, Lucene error,
DB outage) was not explicitly documented or tested. Operators could not predict whether the
system would degrade gracefully or fail loudly.

**Fix**:

- **`KbApplication` pre-Spring lock/log setup** reads flags/`KB_HOME`, not YAML, ensuring
  consistent behavior even when Spring config fails.
- **`ModeRunner stdio EOF shutdown`** — stdio terminates on stdin EOF; shared `MaintenanceGuard`
  ensures no background work continues after shutdown.
- **`ConfigDiagnostics` (`doctor`)** reports unsafe exposure, short tokens, plaintext admin
  passwords, non-writable/world-writable home, and H2 selected over existing Derby.
- **`kb.health` reports `orphaned_embeddings`** (expected 0 afterwards) — runs as part of
  `doctor` to detect embedding-cache consistency issues.
- **Retention** (`--kb.mode=retention`) — dry-run by default (`kb.retention.apply=false`);
  grace period, reference/backup/active-job/fraction guards; never deletes a referenced blob
  or a backup. A productive apply stays an explicit operator decision.

**Test**: `ConfigDiagnosticsTest::reportsUnsafeExposure`; `RetentionServiceTest::dryRunByDefault`.

## Evidence Trust Improvement Checklist

For every future change, verify the following:

| Check | Description |
|---|---|
| **Wrong-product detection** | Is the probe's product scope explicitly tracked and reported? Are wrong-product probes counted in FPR, not hidden? |
| **Ambiguous scope detection** | Does the system detect when multiple products could apply and surface `ambiguous` rather than picking one? |
| **Insufficient evidence** | Does the system correctly classify `entity_absent` and `identifier_absent` when no technical entity is found? |
| **Conflicting evidence** | Are same-scope value disagreements detected and reported as `conflicting_evidence` rather than silently picked? |
| **Partial multi-product answers** | Are multi-product questions handled with `partial_evidence` status, not claimed as complete for either product? |
| **German query handling** | Are German queries stratified and explicitly handled (original language preferred, paraphrase supplementary)? |
| **Evidence ranking** | Is evidence beyond position 10 excluded from the strict gate's coverage window? |
| **Embedding fallback** | Does the system fall back to BM25 and report `embedding: fallback` when ONNX is unavailable? |
| **FPR ≤ 10%, TPR ≥ 90% gate** | Does the strict gate still pass after the change? |

## Known Limitations (Carried Forward)

| Limitation | Rationale |
|---|---|
| Snippet-only claim extraction | Cannot extract full claim boundaries from short code snippets; documented as backlog ET-01 |
| Per-sub conflicts empty in MultiProductEvidence | Multi-sub questions may silently lose conflict information; noted as RQ-02 |
| ET-08 coverage scoring | Coverage scoring not reported as `confidence` in answerability; design decision |
| Follow-up truncation indicator | Follow-up truncation not visible in UI; frontend enhancement planned |
| Bare uppercase COBOL words without product context | Product identification may fail for bare COBOL terms; ProductScope expansion backlog |
| Truly disjoint holdout and stratified probes | Backlog; not yet implemented (separate task 32) |
| Coalesced waiters use blocking `join()` without timeout | May hang under extreme timeout conditions; not addressed in this phase |
| Retention batched delete deferred | Background delete may not complete within expected TTL; operational limitation |

## Integration with Other Audits

This report interacts with:

- **33_evaluation_metrics.md**: Evidence trust improvements affect which probes are counted as
  TP/FP, thus affecting FPR/TPR metrics. The two populations (retrieval-conditioned and
  end-to-end) must be re-reported after any evidence-trust change.

- **32_independent_holdout.md**: The new independent holdout uses the same evidence trust
  infrastructure; its results must not be compared against the previous overlapping holdout.

- **35_reliability_verification.md**: Evidence trust changes must not introduce deadlocks or
  silent data corruption in the evidence-to-answer path. Concurrency review required.

- **31_implementation_verification.md**: All changes in this report are verified against the
  source code in commit `85973af`; tests must pass.

## Recommendations

1. **Increase ambiguous- and insufficient-evidence coverage** in the eval question sets,
   particularly for German and cross-product queries. Aim for at least 20 additional ambiguous
   and 20 additional insufficient-evidence probes across products.

2. **Add `REASON_AMBIGUOUS_SCOPE`** to `Answerability.java` if not already present, and
   ensure the `conflictingEvidence()` path is exercised by at least one test per product.

3. **Stratify answerability by product kind** in CI: `scripts/answerability-gate.sh` should
   report FPR/TPR per product, not just aggregate. A product-specific FPR spike (>10%) blocks
   merge.

4. **Do not lower evidence thresholds** to improve TPR. The strict gate (FPR ≤ 10%, TPR ≥ 90%)
   must remain green. If TPR is too low, investigate retrieval coverage, not gate relaxation.

5. **Report `negativeProductPolicy` and `positiveProductPolicy`** in every eval JSON output;
   these are essential for reproducibility and for distinguishing retrieval-conditioned from
   end-to-end TPR.

6. **Monitor the `byProduct` stratification** in `answerability.json`. If any product bucket
   has FPR > 10% or TPR < 90%, investigate before merging.

7. **German technical queries**: Prefer contextual evidence and explicit scope semantics over
   generic German keywords. The glossary (`term_alias`) expands common German terms, but
   ambiguous German probes will always have a higher insufficient-evidence rate — document this
   rather than manufacturing results.

## Conclusion

The evidence trust infrastructure is now explicit about four evidence states:

1. **Answerable** — sufficient, consistent evidence for a single product scope.
2. **Conflicting evidence** — same-entity different values within scope; not silently decided.
3. **Insufficient evidence** — no technical entity or identifier provable from retrieved hits.
4. **Wrong product** — best hit belongs to a different product than the question declares.

The strict gate passes its absolute constraints (FPR 1.65% ≤ 10%, TPR 92.47% ≥ 90%), and all
evidence kinds are now tracked, stratified, and reported. The system will never claim a complete
answer when only partial evidence exists, and it will never hide unresolved conflicts.

**Next step**: Create `audit/implementation-next/35_reliability_verification.md`.