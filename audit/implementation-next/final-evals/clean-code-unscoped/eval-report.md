# KB retrieval evaluation

- Generated: 2026-12-16T19:05:09.145889955Z
- Eval set: `/home/dominik/rag-mcp/src/main/resources/eval/questions-clean-code.yaml`
- Top-K: 10
- Mode: hybrid
- Product filter: ignored (product=null, MCP default path)
- Questions: 20 (valid 20, invalid 0)
- Corpus: 6243 documents, 97313 chunks, 63798 sections
- Index: generation 549, watermark 24178, indexed chunks 97313, updated 2026-12-14T21:32:27.108091315Z
- Schema: v11, app 0.3.0, commit aea408e
- Models: embedding multilingual-e5-base, rerank mmarco-mMiniLMv2-L12-H384-v1 (spring-batch)

## Summary

| Metric | Value |
|---|---|
| Recall@10 | 0.650 |
| MRR@10 | 0.607 |
| Recall@10 (strict substring) | 0.650 |
| MRR@10 (strict substring) | 0.607 |
| p50 latency | 92 ms |
| p95 latency | 134 ms |
| warmup (excluded) | 5792 ms |
| Citation resolvable | 100.0% (13/13) |
| Expected terms found | 69.2% (9/13) |

## By category

| Category | Questions | Recall@10 | MRR@10 |
|---|---|---|---|
| en-natural | 20 | 0.650 | 0.607 |

## Per question

| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |
|---|---|---|---|---|---|---|---|
| 1 | cc-intention-revealing-names | en-natural | 1 | clean-code.pdf | clean-code | 56 ms | How should I name a variable so the name reveals its intent? |
| 2 | cc-functions-small | en-natural | 1 | clean-code.pdf | clean-code | 154 ms | How small should functions be? |
| 3 | cc-one-thing | en-natural | miss | clean-code.pdf | clean-code | 95 ms | What does it mean that a function should do one thing? |
| 4 | cc-side-effects | en-natural | 7 | clean-code.pdf | PostgreSQL: Documentation: 19: 33.4. Server-Side Functions | 111 ms | Why are side effects in a function dangerous? |
| 5 | cc-comments-bad-code | en-natural | 1 | clean-code.pdf | clean-code | 88 ms | Do comments make bad code acceptable? |
| 6 | cc-exceptions-not-return-codes | en-natural | miss | clean-code.pdf | Db2 12 for z/OS: Codes (Last updated: 2026-03-31) | 127 ms | How should errors be handled instead of returning error codes? |
| 7 | cc-dont-return-null | en-natural | miss | clean-code.pdf | clean-code | 72 ms | Why should a method not return null? |
| 8 | cc-boundaries-third-party | en-natural | miss | clean-code.pdf | clean-code | 115 ms | How should third-party code be handled at a boundary? |
| 9 | cc-three-laws-tdd | en-natural | 1 | clean-code.pdf | clean-code | 92 ms | What are the three laws of test-driven development? |
| 10 | cc-first | en-natural | 1 | clean-code.pdf | clean-code | 107 ms | What does the F.I.R.S.T. acronym require from unit tests? |
| 11 | cc-classes-srp | en-natural | miss | clean-code.pdf | clean-code | 125 ms | When should a class be split because it has too many responsibilities? |
| 12 | cc-dependency-injection | en-natural | 1 | clean-code.pdf | clean-code | 96 ms | How does dependency injection separate construction from use? |
| 13 | cc-concurrency-defense | en-natural | 1 | clean-code.pdf | clean-code | 71 ms | Which principles make concurrent code safer? |
| 14 | cc-smells | en-natural | 1 | clean-code.pdf | clean-code | 92 ms | What are code smells and which heuristics does the catalogue list? |
| 15 | cc-avoid-disinformation | en-natural | 1 | clean-code.pdf | clean-code | 79 ms | Why does a name that carries disinformation hurt readability? |
| 16 | cc-meaningful-distinctions | en-natural | miss | clean-code.pdf | Display Names | 134 ms | How do I keep names that mean different things distinguishable? |
| 17 | cc-function-arguments | en-natural | 1 | clean-code.pdf | clean-code | 67 ms | How many arguments should a function have? |
| 18 | cc-law-of-demeter | en-natural | 1 | clean-code.pdf | clean-code | 88 ms | What does the Law of Demeter say about a method talking to objects? |
| 19 | cc-unchecked-exceptions | en-natural | 1 | clean-code.pdf | clean-code | 83 ms | Why should I use unchecked exceptions instead of checked ones? |
| 20 | cc-one-assert-3 | en-natural | miss | clean-code.pdf | Assertions | 88 ms | How many assertions should a single unit test contain? |
