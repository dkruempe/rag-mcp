# 13 — Remaining work

## Open retrieval/product gaps

1. **IBM unscoped target 0.90/0.75 is still not reached** (0.802/0.647 after this
   round; scoped 0.969/0.852 unchanged). Remaining errors from prior analysis are
   product/version ambiguity, section mapping, product-neutral questions and corpus
   gaps. A further default change must be measured on dev sets and not tuned on the
   frozen holdout.
2. **German unscoped retrieval** is unchanged (0.657/0.507). Next experiment:
   product-agnostic glossary expansion before `ProductEvidence`, then a unified
   language detector shared by planner/expansion/answerability. Do not lower the
   answerability threshold without negative-probe evidence.
3. **PostgreSQL set** remains 0.350/0.241 (top hit is often the right PostgreSQL
   manual but the wrong section). Investigate section-target/ranking or product evidence
   for generic database vocabulary; keep a guard against IBM regression.
4. **`db2-zos` corpus is codes-only**; generic Db2 platform questions need corpus
   enrichment (licensing/product decision).
5. **Evidence conflict precision/recall** has tests for leaf headings, value peers and
   percentages, but no labelled-set measurement. Keep `clusters` opt-in until measured.
6. **Answerability term coverage vs support** (FN-07): semantic/support metric and
   independent second annotation are still open.
7. **German language detector unification** in `QueryExpander.filterFunctionWords`
   (FN-24) is a small follow-up.

## MCP / UX follow-ups

- Strict parsing for remaining MCP tools (`booleanArg`, list/ingest/eval numeric args).
- Token-distribution benchmark across representative OpenCode/DeepSeek prompts; current
  guarantee is the JSON/character budget tests.
- Real screen-reader pass and full 375 px/axe run on loaded search results.
- Paging consistency near the offset-180/200-match cap; invalid URL canonicalization;
  document-list filter warnings.

## Blocked operations (not code-only)

- Production PDF full rescan (approval + regression investigation; use isolated copy).
- Productive retention apply (explicit approval, fresh verified backup, stopped serve).
- Answer synthesis `kb_answer` (local provider + 50-answer review gate).
- `db2-zos` corpus expansion.

## Recommended next phase

1. **Quality pass on retrieval:** German evidence expansion, PostgreSQL section
   mapping, IBM product-neutral questions — one experiment per hypothesis with
   dev-set + frozen holdout confirmation.
2. **Trust pass:** labelled evidence-conflict set + support metric; independently
   annotated answerability sample.
3. **Operations pass:** approved PDF rescan drill on an isolated home and a memory/soak
   measurement.
