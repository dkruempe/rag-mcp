# 06 — Evidence intelligence assessment

## Implemented and tested

| Item | Change | Tests |
|---|---|---|
| Offset-independent product mismatch | `AnswerabilityGate` reads reachable ranked head | `SearchServiceTest.productMismatchVerdictIsIndependentOfTheRequestedOffset`, `concreteDb2PlatformQuestionRejectsAForeignProductHit` |
| Multi-product completeness symmetry | `partial_evidence` whenever aggregate is incomplete but covered > 0; additive `sub_questions_complete` | `KbToolCatalogContractTest.primaryAnswerableButMissingSubQuestionIsReportedAsPartial` |
| Text/structured consistency | `content[]` says "Partial multi-product evidence", names missing products and includes per-product citations; never claims "No matches" while sub-questions have hits | same contract test + existing multi-product test |
| Explicit filter authority | no multi-product expansion when caller set `product` | `explicitProductFilterDisablesMultiProductExpansion` |
| Failed sub-search follow-up | failed sub-question gets retry-oriented action instead of "provide more context" | code path covered by contract fixture; remaining generic suggestions still bounded |
| Follow-up classification/priority | product mismatch/generic product hints are `set_product`; specific product value survives generic hint; high-value hints survive the 6-item cap | `FollowUpsTest` (+2 tests) |
| Evidence clusters | leaf-heading comparison across product prefixes; percentage claims extracted; conflict type uses differing peers only | `EvidenceClustersTest` (11 tests, +3) |
| Document evidence compactness | focused brief reads cap `section_overview` at 20; `format=structured|text|both` on `kb_get_document` | `KbToolCatalogContractTest` |

## Measured answerability (baseline and final)

| Metric | Baseline | Final |
|---|---:|---:|
| Negatives rejected | 299/303 (FPR 1.3 %) | 299/303 (FPR 1.3 %) |
| Positives answerable @hit10 | 143/162 (96.9 %) | 143/162 (96.9 %) |
| IBM scoped | 0.969 / 0.852 | 0.969 / 0.852 |

The gate thresholds were not weakened. The only verdict change is the intentional
offset-independence fix and the honest `partial_evidence` status.

## Not implemented / open

- Answerability still measures lexical/entity coverage rather than semantic evidence
  support (FN-07).
- Conflict precision and recall on a labelled conflict set are not measured; clusters are
  opt-in and advisory (`resolved=false`).
- Multi-product completeness is based on `answerable` per sub-question; a sub-question
  can be partial while the aggregate is classified covered — this is documented by the
  existing coverage model and not tightened without an independent annotation.
