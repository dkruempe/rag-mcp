# 10 — Operations and performance assessment

## Compatibility and operations

- Single-process/single-`KB_HOME` model unchanged. No new service, container, database
  or external dependency.
- No changes to lock handling, backup/restore, schema (still v11), retention, health
  endpoints, graceful shutdown, ONNX guardrails or MCP auth/exposure.
- No production backup/restore, retention apply, rescan or deploy was executed.
- CI/release version consistency checked:
  - `pom.xml` = `0.3.0`, release workflow derives it and refuses tag mismatches;
  - installer fixture `0.2.0`/`0.2.1` are test versions, not pom claims;
  - CI server-manifest example now derives version from `pom.xml`.

## Performance impact

- New multi-product head logic runs only for queries naming ≥2 products and only
  reorders existing in-memory candidates; no extra embedding or Lucene query.
- Eval p95 latency stayed in the same range (cross-product 439 → 424 ms; IBM unscoped
  158 → 153 ms; mixed 295 → 225 ms; German 187 → 200 ms; Spring Boot 127 → 194 ms;
  Spring Batch 213 → 189 ms; chunking 342 → 294 ms). Single-run p95 values include JVM
  start/cache effects and are comparative signals, not a benchmark.
- The rejected parallel product-scoped fusion was ~2.9× slower (cross-product p95
  1,284 ms) and was removed.
- Memory/RSS was not profiled in this session (FN-22); no heap or thread-pool changes
  were made, so no new leak path was introduced.

## Remaining operational blockers

- Production PDF full rescan: **blocked** by earlier Spring Boot recall regression and
  operator approval.
- Productive retention apply: **blocked** by explicit approval/backup procedure.
- Answer synthesis: **blocked** by missing local provider.
- `db2-zos` corpus expansion: product/licensing decision.
