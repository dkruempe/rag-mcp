---
status: active
updated: 2026-12-01
supersedes: []
---

# Latency measurement

## MCP-Attribution 2026-11-08

Local `serve` on port 18080, `KB_SEARCH_RESULT_CACHE_SIZE=0`, 20 warmup +
200 measured `tools/call kb_search` on a reused MCP session,
200 different queries, hybrid/top 8. Raw data:
`data/eval/mcp-latency.csv` (not in the repo).

| Stage | p50 | p95 | n |
|---|---:|---:|---:|
| MCP `tools/call` (client wall, TTFB) | 43,5 ms | 67,1 ms | 200 |
| MCP search tool (server ring) | 42 ms | 84 ms | 317 |
| POST `/mcp` (server ring) | 44 ms | 89 ms | 325 |
| Search core (`kb_stats`) | 44 ms | 101 ms | 20 000 (recency window) |
| Embedding stage | 23 ms | 37 ms | – |
| Lucene/fusion stage | 17 ms | 42 ms | – |
| Answerability stage | 2 ms | 4 ms | – |
| Provenance/stats refresh | 0 ms | 0 ms | 317 |

The client value 678–1097 ms from the external MCP client is therefore **not** the
search-core time. The expensive status tools are now cached: `kb_stats`
59 ms on the first and 8–9 ms on subsequent hits, `kb_health` 5–7 ms
(previously 1 576–1 785 ms). On a warm local session the complete
tool round trip is at p95 67 ms. The rest is client/session setup, tool discovery,
network/transport, client parsing or agent time. `kb_stats` now reports these
stages separately; `latency_p50_ms` alone is not an end-to-end figure.

Before schema v8 and the lightweight provenance path, every `kb_search` and
`kb_get_document` called `StatsService.stats()` with a 20 000-row `query_log` scan.
This work reduced `stats_refresh` to 0 ms in the ring; the
search-core quality stayed unchanged.

## Current state 2026-10-28

Hybrid, top 10, same index copy, interleaved A/B against `cdf5bc2` (before the MMR/heading/
thread/query-cache optimisation). 3 runs IBM/chunking, 2 runs Spring/Spring Batch,
4-core host. Values are medians.

| Corpus | p50 before | p50 after | p95 before | p95 after | Recall/MRR |
|---|---|---|---|---|---|
| IBM 160 | 67 ms | **54 ms** | 149 ms | **77 ms** | 0,988/0,871 |
| Chunking 29 | 131 ms | **81 ms** | 201 ms | **118 ms** | 1,000/0,909 |
| Spring 30 | 103 ms | **60 ms** | 164 ms | **79 ms** | 1,000/0,897 |
| Spring Batch 22 | 92 ms | **62 ms** | 148 ms | **95 ms** | 1,000/0,854 |

No rank/metric difference in the four eval sets; the quality change comes
exclusively from `heading-vector-boost=14` (IBM MRR 0,863 → 0,871).
Changes: MMR with incremental similarity, heading query context + stem LRU,
ONNX threads 4 → 2 and a 256-entry query-vector LRU. Details in
[SEARCH.md](SEARCH.md#evaluation).

## Latency measurement 2026-10-26

**Goal:** comparable warm runs under low host load, separated into
IBM 160, chunking 29 and Spring 30. No code or index change between the
runs.

## Method

- Jar: `target/kb.jar` (commit base after the group fixes)
- Mode: `hybrid`, top 10
- Five runs per corpus, sequential
- Each run loads the embedding model and runs the eval warmup; the warmup
  is not included in the latencies
- Evaluation: p50/p95 per run and pooled over all individual questions of the five
  runs
- Host load: approx. **0,77** at the start, **2,19** at the end (load average)

```bash
for i in 1 2 3 4 5; do
  KB_HOME=./data java -jar target/kb.jar \
    --spring.config.additional-location=file:examples/ibm-manuals.yml \
    --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
    --kb.eval.mode=hybrid --kb.eval.top-k=10 \
    --kb.eval.output-dir=data/eval/latency-2026-10-26/ibm-run$i
  # likewise for chunking and spring
done
```

Raw reports: `data/eval/latency-2026-10-26/`.

## Results

| Corpus | p50 per run | median p50 | p95 per run | median p95 | pooled p50 | pooled p95 |
|---|---|---|---|---|---|---|
| IBM 160 | 66, 63, 65, 64, 65 ms | **65 ms** | 139, 150, 154, 139, 145 ms | **145 ms** | **65 ms** | **143 ms** |
| Chunking 29 | 124, 132, 131, 118, 136 ms | **131 ms** | 203, 192, 169, 199, 175 ms | **192 ms** | **126 ms** | **191 ms** |
| Spring 30 | 109, 107, 97, 97, 92 ms | **97 ms** | 146, 165, 141, 123, 176 ms | **146 ms** | **99 ms** | **151 ms** |

Maximum values of the pooled individual questions: IBM 205 ms, chunking 219 ms,
Spring 177 ms.

## Assessment

- **IBM 160:** under the 150 ms target, stable.
- **Spring 30:** median p95 146 ms; pooled p95 151 ms. Borderline, but within
  the range of load variation.
- **Chunking 29:** p95 191 ms, median p95 192 ms. The **150 ms target is
  reproducibly exceeded**. The spread between the runs is visible as well at
  169–203 ms.

No blanket optimisation without profiling. Next sensible steps would be
a separate measurement of the BM25, vector and rerank shares as well as checking
whether individual chunking questions with long table/code chunks drive the p95.
