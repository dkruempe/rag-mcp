# Concurrent search load test

- Generated: 2026-12-24T09:51:08.060378174Z
- Clients: 8
- Searches: 40 (40 measured, 0 errors)
- Distinct queries: 40
- Mode: hybrid
- Product filter: none
- Query source: `/tmp/opencode/load-queries.txt`
- Warmup (excluded): 5 queries, 7481 ms
- Wall time: 3190 ms
- Throughput: 12.54 qps

## Latency

| Metric | Total | Query embedding | Rest (index + gates) |
|---|---|---|---|
| p50 | 592 ms | 221 ms | 345 ms |
| p95 | 893 ms | 304 ms | 563 ms |
| p99 | 977 ms | — | — |
| max | 977 ms | — | — |

Embedding share of summed call time: 39.20 %

## Interpretation

- Dominant stage: **index + gates (Lucene, answerability)**.
- `distinct queries` vs `searches`: repeated questions are served from the 256-entry query-vector cache and the result cache, so the embedding share shrinks with repetition. Use a query file with at least as many distinct questions as searches to measure cold inference.
- For vector/hybrid/deep per call the query vector is requested first so the embedding share is measurable; `SearchService` then reuses the cached vector. Keyword never embeds; auto skips pre-embedding because it may resolve to keyword. With `kb.search.query-cache-size=0` the ONNX work would run twice per call in the pre-embedded modes.
- Load-test calls use `recordQuery=false` and `recordMetrics=false`: they do not write `query_log` rows or live metrics.
- Measurement only: no defaults, thread counts or cache sizes were changed.
