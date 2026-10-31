# KB MCP audit — 2026-10-29

Two independent black-box evaluations of the `kb.intern` MCP produced 12 defect
claims. All were re-tested against source and the live instance. Six hold, four
are false, two are misdiagnosed. This document records the verified result, the
root causes and the invariants that should have caught them.

## Method

- Live MCP (`kb.intern`), 178 documents (176 ACTIVE, 2 DELETED), 35 371 chunks,
  `multilingual-e5-base`, Lucene generation 121.
- Each claim was reproduced or falsified, then traced to the code path.
- Claims that could not be reproduced are listed as rejected, not as "unclear".
- No claim in this document rests on a single call unless it is deterministic
  (verified by repetition).

## Environment facts (verified)

| Fact | Value | Note |
|---|---|---|
| Documents | 178 total, 176 ACTIVE, 2 DELETED | `stats.documents` counts DELETED |
| Chunks | 35 371 | Derby = Lucene |
| Distinct vectors | 35 326 | 45 chunks share identical text (content-hash dedup) |
| `embedding_coverage_ratio` | 1.0 | correct: `covered_chunks / chunks` |
| Embedding table key | `(chunk_hash, model)` | `schema.sql:78` |
| `platform_ambiguous` | fires only for `product=db2` alias | `KbToolCatalog.platformAmbiguous` |

## Verified defects

### D1 — `total_matches` is a function of `top_k` and `offset`

```
buffer pool          k=5 → 11   k=20 → 12
buffer pool + db2    k=5 → 15   k=20 → 16
the                  offset 0 → 37   offset 180 → 49 (0 hits, no error)
```

Root cause:

```java
retrievalSize = min(180, offset + topK);                       // SearchRequest
candidatePool = min(200, max(retrievalSize * 6, bm25TopK));    // LuceneSearchIndex
total = |cap-passing hits in candidatePool|
```

`next_offset` therefore cannot be trusted for deep paging.

The filter direction (11 → 15) is a separate, intended effect:
`max-chunks-per-doc-by-product` raises the per-document cap for db2 to 4.
It is undocumented at the API surface.

### D2 — `answerable` is not invariant under `top_k` or `mode`

```
mode     top_k   answerable   confidence
hybrid   1..10   true         1.000
vector   1       false        0.500
vector   3..10   true         0.700
```

Root cause: `SearchOutcome.Evidence` is built from the materialised window
(`min(totalMatches, retrievalSize)`), and `evidence(List)` joins every body it
receives. `Answerability` documents "first five hits" but receives `top_k`
bodies. The verdict is a property of the request, not of the query.

### D3 — Domain false positives on the answerability gate

```
prime number theorem   → answerable=true, conf 0.80, top hit COBOL 99
matrix rank            → answerable=true, conf 0.70, top hit COBOL 99
What is a normal distribution? → true (k≥3), academic statistics hit on Db2 tuning
```

`term_coverage_v1` is unweighted token presence over long passages, so frequent
tokens saturate the numerator and passage length saturates the denominator.
Confidence is anti-correlated with correctness for config-key lookups
(1 of 3 top-1 correct, mean confidence 0.8).

### D4 — `include_neighbors` mislabels chunks (default path)

`get_document(doc_id=108, chunk_id=441964)` (section 522, 2 chunks) with default
budget returns 14 chunks spanning lines 26 650–29 737, all reported under
section 522. Chunk 440 773 verifiably belongs to section 100.

Root cause: neighbours are selected by ordinal, alternating outward until the
budget is full (no ±N window), and `focusRead` wraps every selected chunk in
`new SectionDetail(focusSection, selected)`.

### D5 — Section read truncation is a dead end

`doc_id=108, section_ordinal=523, max_tokens=200` returns `truncated=true`,
`next_chunk_id=null`, `next_section_ordinal=null`.

### D6 — Two-column PDF extraction fails for Db2 z/OS messages

`113:L10926-L10938` interleaves both columns line-wise. Codes remain findable
(BM25 on identifiers), but the explanation text is unusable. Parser-side issue,
tracked separately from the API surface.

## Rejected findings

| Claim | Why it is wrong |
|---|---|
| `embedded_chunks` 35 326 < `chunks` 35 371 means 45 missing vectors | Content-hash dedup. `covered_chunks == chunks == 35 371`. Ratio 1.0 is correct. Third repetition of this misread. |
| `platform_ambiguous` is a dead field | False by construction without a product filter. With `product=db2` and mixed hits it returns `true` (verified). |
| `include_neighbors` returns non-adjacent, arbitrary chunks | Selection is ordinal-adjacent; the defects are the unbounded window and the section labelling. |
| e5 prefixes missing | `query-prefix: "query: "` and `passage-prefix: "passage: "` are defaults (`KbProperties:663/664`). |
| `vector_rank` is null in hybrid | All five hits carried `vector_rank`; `keyword_rank` is the field that is often null. |
| Lucene "cosine band" 0.9078–0.9221 is too flat | That is Lucene's `(1+cos)/2` map. Raw cosine is 0.8156–0.8442, the documented 0.82–0.86 band. |
| Character doubling in doc 110 | Not reproducible at the cited lines. |

## Invariants

These are the properties the API must satisfy; each becomes a test.

```
1  T(top_k) = T(offset) = const,                    T = total_matches
2  T(filter) <= T(no filter)
3  conf(q, k) non-decreasing in k
4  verdict(q, k) = verdict(q, k')  for all k, k'
5  neighbors(q) subset of {ordinal(focus) ± N}
6  sectionRead.truncated  =>  next_chunk_id != null
7  coverage = covered_chunks / chunks;  distinct_vectors reported separately
8  platform_ambiguous = true  iff  product is the db2 alias  and  hits span platforms
```

## Implementation

P0 (this change, no re-embed, no ranking change):

- fixed candidate pool and fixed vector K, independent of `offset`/`top_k` (D1);
- evidence built from the first five *reachable* chunks, independent of the
  request window (D2);
- neighbour window ±2 and per-chunk section labelling (D4);
- `next_chunk_id` on section truncation (D5);
- health/stats wording: `embedded_vectors` is distinct, `dedup_factor` exposed,
  `total_matches` documented as "reachable within a fixed candidate pool" (D1).

P1 (needs labels, not in this change): IDF-weighted coverage, length-matched
null model, logistic calibration, split-conformal threshold.

P2: Spring ingest completion (`application-properties.adoc`, how-to guides),
two-column re-parse for doc 113.

### Status after implementation

| Item | Where | Test |
|---|---|---|
| fixed candidate pool / vector K | `LuceneSearchIndex.candidatePool()` (60, independent of the request window), `vectorK()` (configured width) | `totalMatchesIsIndependentOfTopKAndOffset` |
| evidence window fixed at 5 | `LuceneSearchIndex.EVIDENCE_WINDOW` | `evidenceWindowIsIndependentOfTopK` |
| neighbour window ±2, own section | `DocumentService.focusRead` | `neighbourWindowIsBounded`, `neighboursKeepTheirOwnSection` |
| section truncation continuation | `DocumentService.sectionRead` | `sectionTruncationHasContinuation` |
| distinct-vector wording, `dedup_factor` | `KbToolCatalog`, `RuntimeStatusService` | `statsAggregates...`, `fewerVectorsThanChunksIsNotMissingCoverage` |
| contract wording for `total_matches`, neighbours | `kb_search` / `kb_get_document` descriptions | `KbToolCatalogContractTest` |

Full suite: 877 tests, 0 failures, 1 skipped (`PdfFooterAuditTest`, opt-in).

Ranking parity was verified, not assumed. The first implementation used a
200-document pool and dropped IBM hybrid recall from 0.988 to 0.975
(MRR 0.858 → 0.847) on `questions-ibm.yaml`. The pool is now fixed at 60
(the historical 6× window at `top_k=10`, independent of the request), which
restores 0.988 / 0.858 exactly at p95 88 ms.

```bash
# baseline worktree vs this change, same data
Eval (hybrid): 162 questions, Recall@10=0.988, MRR@10=0.858   # both
```

The running `serve` instance keeps the old behaviour until `target/kb.jar` is
rebuilt and the container restarted; the fixes are source-level only.

## Repro appendix

```bash
# D1
kb_search {query: "buffer pool", top_k: 5}                 # total 11
kb_search {query: "buffer pool", top_k: 20}                # total 12
kb_search {query: "the", top_k: 5, offset: 180}            # total 49, 0 hits

# D2
kb_search {query: "What is a normal distribution?", top_k: 1, mode: "vector"}
kb_search {query: "What is a normal distribution?", top_k: 5, mode: "vector"}

# D4
kb_get_document {doc_id: 108, chunk_id: 441964}            # 14 chunks, all "section 522"

# D5
kb_get_document {doc_id: 108, section_ordinal: 523, max_tokens: 200}
```

## P1 outcome — answerability calibration (2026-10-29, second pass)

The negative probe set now exists: `eval/answerability-negatives.yaml`
(60 off-corpus incl. 20 German, 40 near-miss; every probe verified against the
live index so that its `anchor_terms` do not occur in the top-5). The eval CLI
measures both error rates in one run:

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid \
  --kb.eval.negatives=src/main/resources/eval/answerability-negatives.yaml
```

Measured on the IBM set (162 gold questions) and the 100 probes:

| Gate | FPR (negatives) | TPR (gold, hit@10) |
|---|---|---|
| v1 `term_coverage_v1` (default) | **21.0 %** | **91.3 %** |
| v2 strict (IDF + identifier/phrase) | **8.0 %** | 75.0 % |
| v2 permissive (unknown tokens ignored) | 27.0 % | 90.6 % |

The pre-registered criterion was `FPR ≤ 5 % at TPR ≥ 90 %`. **No configuration
meets it**, so v2 stays behind `kb.search.answerability-v2=false`. The strict
variant buys 13 points of precision for 16 points of recall, which is the wrong
trade for an agent that must not discard real answers; the permissive variant is
barely better than v1.

Why the rule approach plateaus: the remaining false positives are lexical
look-alikes that no threshold separates — a camel-case property
(`spring.datasource.maximumPoolSize`) is one token away from the real key, and a
German off-corpus question ("Eigenwert") still matches one common word after
glossary expansion. Separating those needs a fitted model on features the rule
does not have (max cosine, rank agreement, per-product prior), not another
hand-set constant.

What ships from this pass: the 100-probe set, the loader, the audit metrics in
`--kb.mode=eval`, and the v2 gate as an opt-in precision mode. Calibration
itself remains open and is blocked on: (a) ~300 labelled negatives for a
fitted/isotonic model, (b) a cost ratio decision, (c) a holdout split.

## P1 calibration — fitted gate (2026-10-30, third pass)

The earlier pass stopped at hand-set rules. This pass fits the gate and keeps the
pre-registered bar unchanged: **FPR ≤ 5 % on negatives at TPR ≥ 90 % on the IBM
gold hit@10 subset**. The bar is not met; the numbers below are the honest
result.

### Labels

`eval/answerability-negatives.yaml` grew from 100 to 300 probes: 130 off-corpus
(90 English, 40 German) and 170 near-miss (invalid/absent identifiers across
Spring, Db2, CICS, COBOL and z/OS). Positives are the 160 IBM gold questions
whose expected passage reached the top 10; 2 of 162 gold questions miss, so they
are outside the answerability subset.

Every new probe was checked without consulting the gate: all `anchor_terms` must
be absent from the titles, heading paths, snippets and full chunk texts of the
top-5 hits. The opt-in check is
`AnswerabilityProbeVerificationTest` (`-Dkb.verify.probes=true`); it also keeps
the test-resource copy byte-identical to the main file. Nine candidate anchors
matched during verification and were replaced (not relabelled): two Spring
camel-case keys, two CICS phrases, two COBOL entries, two off-corpus terms, plus
one replacement that matched on the second pass. One pre-existing probe
(`off-en-13`) had the generic anchor `handler` tightened to `Ansible` because
the full-text check is stricter than the original snippet-only check. Final
state: **300/300 probes verified, 0 anchor matches, 9 new candidates rejected
during verification**.

### Features

Eight features, all from data the search already has (no second statistics path
and no extra retrieval call):

| Feature | Source |
|---|---|
| `idfCoverageTop1`, `idfCoverageTop5` | IDF-weighted query-token coverage of hit 1 and the five-hit evidence window; `SearchIndex.TermStats` |
| `rareTokenHit` | a query token with `df ≤ 1 %` of chunks occurs in the window |
| `maxCosine` | KNN branch score (Lucene's `(1+cos)/2`) carried on `SearchOutcome` |
| `kendallTau` | tau-b between `keyword_rank` and `vector_rank` over returned hits |
| `identifierPresent` | the named code/key/command occurs in hit 1 or the window |
| `german` | `ZeroHitDiagnosis.looksGerman` on the original question |
| `queryTokens` | content-token count |

German questions are expanded before retrieval, so their feature row is taken
from the same expanded English query the retriever used; the `german` flag keeps
the original phrasing. Choosing per-model would make training and serving score
different rows.

### Model and threshold

L2 logistic regression (`λ = 1`, standardised features, damped Newton/IRLS,
fixed fold seed 20261030, no random initialisation) plus Platt scaling fitted
on inner out-of-fold scores. Threshold is the analytic 10:1 cost optimum
`cFP/(cFP+cFN) = 0.9091`, computed once and reused in every fold. The shipped
coefficients live in `src/main/resources/eval/answerability-model.properties`
(rows: 460 = 160 positives + 300 negatives, 0 skipped).

### Paired audit (one run, same queries)

`--kb.eval.negatives` now evaluates v1, v2 and calibrated on every row and
writes `$KB_HOME/eval/answerability-audit.md`:

| Gate | TP | FP | FN | TN | FPR | TPR | Precision | Risk-coverage AUC |
|---|---|---|---|---|---|---|---|---|
| v1 `term_coverage_v1` (default) | 146 | 83 | 14 | 217 | **27.7 %** | **91.3 %** | 63.8 % | 0.3699 |
| v2 `term_coverage_v2` | 120 | 15 | 40 | 285 | **5.0 %** | 75.0 % | 88.9 % | 0.3283 |
| calibrated `logistic_platt` | 65 | 2 | 95 | 298 | **0.7 %** | 40.6 % | 97.0 % | 0.3173 |

### Five-fold CV (out-of-fold, fixed threshold)

| Gate | FPR mean ± sd | TPR mean ± sd | Risk-coverage AUC mean ± sd |
|---|---|---|---|
| v1 | 27.7 % ± 3.0 % | 91.3 % ± 6.0 % | 0.3727 ± 0.0194 |
| v2 | 5.0 % ± 2.6 % | 75.0 % ± 5.8 % | 0.3303 ± 0.0160 |
| calibrated | 0.7 % ± 0.9 % | 40.6 % ± 8.3 % | 0.3193 ± 0.0117 |

v1/v2 are fixed rules, so their spread is fold sampling noise. Calibrated fold
TPR ranges 28.1–50.0 % at the cost threshold. Brier (OOF) 0.0768, AUROC 0.9551,
risk-coverage AUC 0.3173. Reliability is good in the high bands (0.9–1.0: mean
predicted 0.956, observed 95.7 %) and pessimistic in the 0.3–0.5 bands.

**Best operating point with FPR ≤ 5 %:** threshold 0.6375, FPR 4.7 %,
TPR 80.0 %, precision 90.1 %. This is the threshold-free ceiling of the fitted
ranking on this data (selected on the same OOF rows, so optimistic). It is still
10 points short of the pre-registered 90 % TPR. **Acceptance: not met.**

### What ships and what stays open

- `kb.search.answerability-rule` (`v1` default, `v2`, `calibrated`;
  `KB_SEARCH_ANSWERABILITY_RULE`). The calibrated gate falls back to v1 when the
  model file or index statistics are missing. `kb_search` now reports the gate
  that actually answered in `answerability_method`.
- The **default stays v1**. The calibrated gate wins on precision (97 % vs
  64 %) and risk-coverage (0.317 vs 0.370), but at the 10:1 cost threshold it
  rejects 59 % of answerable questions; at 5 % FPR it still misses the 90 %
  TPR bar. For an agent that must not discard real answers, that trade is not
  justified. The user flips the rule after deciding the cost trade.
- Open: the remaining false positives are lexical near-misses where the
  identifier is absent but every surrounding token is present (`nm-sb-18`,
  `nm-cics-09..33`); separating those needs a product prior or a cross-encoder
  judgement, not another threshold. Split-conformal was not applied: the
  binding constraint is ranking quality (80 % TPR at 5 % FPR), not threshold
  uncertainty, so a conformal quantile would add a coverage guarantee without
  moving the operating point. More labels (Spring Batch gold questions, German
  near-misses) and cost-sensitive feature selection are the next lever.

## P1b — mixed gate (2026-10-31)

The strict v2 gate met the false-positive target but lost real questions: the
false negatives were almost entirely German and COBOL prose (`cics-de-*`,
`cobol-de-*`, `cobol-nat-*`), while the false positives were almost entirely
identifier-shaped (`nm-sb-*`, `nm-cics-*`). Tightening prose coverage therefore
paid in the wrong currency.

`term_coverage_mixed` applies v1 coverage to prose and v2's hard identifier and
phrase rules only to identifier-shaped questions. Paired run, 162 IBM gold
questions and 300 verified negatives:

| Gate | TP | FP | FN | TN | FPR | TPR | Precision |
|---|---|---|---|---|---|---|---|
| v1 | 146 | 83 | 14 | 217 | 27.7 % | 91.3 % | 63.8 % |
| **mixed** | **144** | **32** | **16** | **268** | **10.7 %** | **90.0 %** | **81.8 %** |
| v2 | 120 | 15 | 40 | 285 | 5.0 % | 75.0 % | 88.9 % |
| calibrated | 65 | 2 | 95 | 298 | 0.7 % | 40.6 % | 97.0 % |

Mixed removes 51 of v1's 83 false positives for 2 additional false negatives.
It dominates v1 for any cost ratio above ~0.2:1, so it is now the default
(`kb.search.answerability-rule=mixed`). v2 and calibrated stay selectable for
deployments that prefer precision over recall.

Not addressed: prose false positives remain (32), because unweighted coverage
cannot tell a plausible-sounding foreign question from a real one. That is the
labelled-traffic work in `docs/PLAN-ANSWERABILITY-2026-10-30.md`.

## P1c — live audit regression (2026-10-31)

An independent black-box audit of the deployed instance found `answerable=false`
on three questions whose top hit was correct. Both causes were real:

1. **SQL codes.** `IdentifierExtractor` returned the phrase `sqlcode -803` for a
   query, but the code catalog prints only `-803` in the table cell; the word
   SQLCODE lives in the chapter heading, which is not part of the chunk. The
   identifier was therefore "absent" although the code was in the passage.
2. **Uppercase runs.** The mixed gate required a contiguous phrase for any run
   of two or more uppercase words. `COBOL PERFORM VARYING UNTIL` and
   `JCL DD DISP` are product names plus keywords, not commands, so real
   questions were rejected.

Fix: query-side extraction always adds the bare code (`-803`), and an uppercase
run that contains a product name is exempt from the phrase requirement unless it
opens with a command verb (`EXEC`, `CEMT`, `CEDA`, `CEDC`). `EXEC CICS COMMIT`
still fails; `COBOL PERFORM VARYING UNTIL` passes.

Measured after the Spring ingest (162 gold + 300 probes):

| Gate | FPR | TPR |
|---|---|---|
| v1 | 29.3 % | 91.3 % |
| **mixed** | **15.3 %** | **91.3 %** |
| v2 | 7.0 % | 76.9 % |
| calibrated | 0.7 % | 34.4 % |

Two things changed the numbers versus the 2026-10-30 table: the corpus grew by
29 Spring documents (all gates accept more negatives), and the mixed rule was
relaxed for product-name runs. The probes were verified against the pre-ingest
corpus, so they need re-verification with `-Dkb.verify.probes=true` before the
next comparison.

Also: `kb_stats` reported `query_log_answerability_ratio` 0.0276, which the audit
read as "only 2.8 % of queries are answerable". It is the share of log rows that
carry a verdict at all (old rows are NULL). The explicit keys
`query_log_with_verdict` / `query_log_verdict_fill_rate` now come first; the old
names remain as deprecated aliases.
