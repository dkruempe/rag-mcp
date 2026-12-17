# 22 — Answerability & evidence trust audit

Read-only audit of the current tree and phase-2 answerability artifacts
(`audit/implementation-next/phase2/final-extra/ibm-unscoped-negatives`).

## Current phase-2 snapshot

- 303 probes: 130 off-corpus, 170 near-miss, 3 wrong-product, **0 ambiguous, 0
  insufficient-evidence**, 40 German.
- Gold 162 questions; 146 have expected passage in top 10.
- Strict (default): TN=298/303 (**FPR 1.7%**, CI 0.7–3.8%), TP=135/146
  (**TPR@hit10 92.5%**), FN=11; precision 96.4%.
- All 162 positives: 144 answerable (88.9% end-to-end), but paired audit table reports
  only 135/146 because 16 retrieval misses are excluded.
- Calibrated OOF: FPR 0%, TPR 40.4%; shipped classpath model is older (2026-10-30, 460
  rows) than the audit run (449 paired rows).

## P0 findings

### ET-01 — Answerability decisions depend on caller `top_k`; harness uses mismatched contract

- Locations: `AnswerabilityGate.java:114-139,219-232`,
  `AnswerabilityFeatures.java:116-132,152-194`, `SearchService.java:306-331`,
  `LuceneSearchIndex.java:730-750`.
- Gate reads `featureWindow(ranked)` (up to 10 hits) and `entityWindow` (ranks 6–10
  snippets for strict), but retrieval returns only `retrievalSize() = offset + top_k`.
  With `top_k=5`, calibrated features truncate to 5 hits and strict cannot see an entity
  in ranks 6–10, contradicting the documented invariant that verdicts must not flip
  with `top_k`/offset/mode.
- Evaluation mismatch: `EvalRunner.java:719-721,762-765` evaluates negative probes with
  `mode="auto"`, `top_k=5`, while positive samples use configured `hybrid`, `top_k=10`.
  Multi-product sub-searches also use `min(5, request.topK())`.
- **Fix:** decouple gate head from requested page (retrieve fixed head ≥10 or restrict
  strict entity check to fixed evidence), use same request contract for gold positives
  and negatives; tests for strict/calibrated verdicts at top_k=5 vs 10, offset 0 vs >0,
  entity only at rank 7.

### ET-02 — Partial multi-product evidence can report `answerable=true`; `covered` counts hits

- Locations: `MultiProductEvidence.java:80-83,92-114`, `KbToolCatalog.java:461-488,1711-1730`.
- `SubEvidence.coverage=0.5` whenever any hit exists even if unanswerable; `covered`
  increments on `hasEvidence()` (hits), so text claims "products covered" when none are
  answerable. When primary is unanswerable but all sub-questions answerable,
  `status=partial_evidence` and `missing_sub_questions=[]` hides the primary failure.
- `KbToolCatalog.java:477-488` overwrites top-level `answerable` to
  `result.answerable() || any sub answerable`, so a comparison with one supported and
  one missing product returns `answerable=true` with `partial_evidence`.
- Sub-question searches reuse original query instead of planner sub-questions;
  `SubEvidence.conflicts` always empty.
- **Fix:** make status and boolean consistent (`primary_answerable`, count answerable
  covered vs with-hits; `answerable=false` for partial or explicit complete flag);
  use planner sub-questions and populate per-sub conflicts; update contract tests.

### ET-03 — Evidence conflicts are advisory, opt-in, never affect answerability

- Locations: `EvidenceClusters.java:120-160,285-294,380-395`, `KbToolCatalog.java:355,
  427-428,1634-1678,1751-1759,1829-1839`.
- Gate has no conflict input; answerable=true can be returned while clusters report
  conflicting values. Clusters requested only with `clusters=true`; text output never
  renders clusters/conflicts. Claim extraction reads only `hit.snippet`, not chunk body;
  `lexicalSupport` uses substring matching (`port` matches `support`).
- **Fix:** expose compact conflict summary always, use full evidence text and
  token-boundary support, define trust rule (unresolved same-entity value conflict must
  not silently remain answerable); add tests.

### ET-04 — Pairing/denominator issues in answerability audit

- Locations: `EvalRunner.java:719-721,762-796,816-855`, `AnswerabilityAudit.java:131-137`,
  `answerability-model.properties`.
- Negatives use `auto`/top-5; positives use gold mode/top-10; positives with retrieval
  miss omitted from paired TPR/FN; `AnswerabilityAudit` hardcodes 300-entry set;
  `supportAt5` actually means TPR@hit10 and `supportAt1` is all-positive answerable
  rate; calibrated metric is refit OOF not shipped model.
- **Fix:** one request contract, derive counts from probes, report both end-to-end TPR
  (all valid positives) and retrieval-conditioned TPR@10 with explicit denominators,
  rename or compute real rank support, report shipped-model metrics separately and tie
  model metadata to corpus fingerprint.

### ET-05 — Probe coverage and label verification too weak

- Zero `ambiguous`/`insufficient-evidence`, only 3 wrong-product probes; no partial/
  conflict/version probes; verification test opt-in (`-Dkb.verify.probes=true`) not in
  CI, uses `auto`/top-5.
- **Fix:** stratified probes for every kind (English + German), run anchor verification
  in CI/nightly, store label provenance/date/fingerprint, add answer-bearing positive
  set, test loader/verification.

## P1 findings

- **ET-06** German double-check prefers higher confidence over answerable-first for
  v1/mixed/v2 (`AnswerabilityGate.java:88-106,118-137,247-259`). Use answerable-first
  for all variants; test German identifier original-answerable vs expanded-unanswerable.
- **ET-07** Product-mismatch override checks only top-1 (`AnswerabilityGate.java:186-198`);
  ranks 2–5 can be foreign and null top product disables mismatch. Evaluate coverage/
  entity window and require consistent support.
- **ET-08** Coverage double-counts compound identifiers (`server.port` = 3 requirements);
  coverage is union across five hits, not coherent passage; strict returns mixed/v1
  confidence while docs claim IDF-weighted and `CONFIDENCE_BASIS_IDF` never emitted
  (`Answerability.java:279-303,781-801,887-900`, `AnswerabilityGate.java`,
  `docs/SEARCH.md:236-243`). Align docs/implementation or dedupe requirement units.
- **ET-09** Strict entity check uses wider basis (top-5 bodies + top-10 snippets) than
  coverage; expose evidence basis in metadata or restrict to fixed window.
- **ET-10** Calibrated model fallback silent; metadata lacks corpus fingerprint/hash
  (`AnswerabilityModel.java:24-25,121-143`, `AnswerabilityGate.java:155-168`). Add
  degraded indicator, ConfigDiagnostics/health warning, test fallback.

## P2 findings

- **ET-11** Follow-up dedup key checked before action-aware merge; version/platform
  classification precedes verify; cap silently drops hints (`FollowUps.java:45-64,73-127,171-179`).
- **ET-12** Evidence-cluster conflict precision thin: leaf-heading-only grouping, generic
  headings, snippet-only claims, limited unit normalization (`EvidenceClusters.java`).

## Independent answerability evaluation methodology (recommended)

1. **Two-population evaluation:** retrieval-conditioned gate (positives with answer
   passage in fixed head; TPR@hit10/FPR) and end-to-end (all valid positives, including
   retrieval misses; report separately with explicit denominators).
2. **Paired request contract:** same mode (`hybrid`), top_k≥10 or gate-fixed head,
   offset 0, snippet budget, expansion and product policy for all rows; record request.
   Run shipped model and rules in same pass; record corpus fingerprint, index
   generation, git SHA, model hash/training metadata, probe-set hash.
3. **Independent stratified labels:** ~30–50 per rare stratum (off-corpus, near-miss,
   ambiguous, wrong-product, insufficient-evidence, conflicting-value/version/product,
   partial multi-product, German/English); Wilson/Clopper-Pearson intervals; freeze
   set, verify anchors on every corpus/model change, fail CI on drift.
4. **Trust invariants/adversarial tests:** verdict/status/confidence/conflict cannot
   flip with top_k/offset/snippet budget; partial never full-answer boolean; unresolved
   conflicts visible; German original/expanded never veto incorrectly; product mismatch
   whole window; fallback explicit; fixtures for opposing values rank 2, entity rank 6,
   conflicting versions/products, foreign top-2..5, partial multi-product, follow-up
   contradictions, missing model, anchor drift.
5. **Calibration protocol:** split by frozen query groups/duplicates; evaluate OOF and
   final test; Brier/ECE/reliability by stratum; pre-register thresholds; report drift.
6. **Harness:** shared request builder, schema above, anchor validation, shipped vs OOF
   metrics, CI/nightly wiring, request-parity and denominator tests.
