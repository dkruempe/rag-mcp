# Concurrent search load test

- Generated: 2026-12-24T09:54:11.364399996Z
- Clients: 4
- Searches: 1500 (1500 measured, 0 errors)
- Distinct queries: 40
- Mode: hybrid
- Product filter: none
- Query source: `/tmp/opencode/load-queries.txt`
- Warmup (excluded): 5 queries, 7166 ms
- Wall time: 6167 ms
- Throughput: 243.22 qps

## Latency

| Metric | Total | Query embedding | Rest (index + gates) |
|---|---|---|---|
| p50 | 9 ms | 1 ms | 8 ms |
| p95 | 23 ms | 6 ms | 22 ms |
| p99 | 254 ms | — | — |
| max | 355 ms | — | — |

Embedding share of summed call time: 21.74 %

## Interpretation

- Dominant stage: **index + gates (Lucene, answerability)**.
- `distinct queries` vs `searches`: repeated questions are served from the 256-entry query-vector cache and the result cache, so the embedding share shrinks with repetition. Use a query file with at least as many distinct questions as searches to measure cold inference.
- For vector/hybrid/deep per call the query vector is requested first so the embedding share is measurable; `SearchService` then reuses the cached vector. Keyword never embeds; auto skips pre-embedding because it may resolve to keyword. With `kb.search.query-cache-size=0` the ONNX work would run twice per call in the pre-embedded modes.
- Load-test calls use `recordQuery=false` and `recordMetrics=false`: they do not write `query_log` rows or live metrics.
- Measurement only: no defaults, thread counts or cache sizes were changed.
