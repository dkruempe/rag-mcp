# 07 — Soak and Recovery Tests

**Date:** 2026-12-24
**Workstream E (stability) status:** **PARTIAL**
**DoD-E stability:** partially met — containment/recovery scenarios executed in
isolated homes, but **no 24-hour soak** and several fault scenarios remain NOT TESTED/BLOCKED.

---

## 1. Soak test

### What was run: short cache-warm soak (2026-12-24)

```bash
taskset -c 0-3 systemd-run --user --scope -p MemoryMax=8G -p MemorySwapMax=0 \
  /usr/bin/time -v java -jar target/kb.jar --kb.mode=load-test \
  --kb.load.clients=4 --kb.load.queries=1500 --kb.load.mode=hybrid \
  --kb.load.query-file=/tmp/opencode/load-queries.txt
```

| Metric | Value |
|---|---:|
| Clients / searches | 4 / 1,500 (0 errors) |
| Distinct queries | 40 (repeats served by query/result cache after warm-up) |
| Wall time (measured) | 6.167 s (19.56 s incl. startup/warmup) |
| Throughput | 243.22 qps |
| Latency p50 / p95 / p99 | 9 ms / 23 ms / 254 ms |
| Peak RSS | 1.91 GiB (1,912,516 KB) |
| CPU | 235 % |

Report: `audit/next-phase/evidence/soak-short-load-test.md`.

**What this does and does not show:** it confirms a brief repeated-query run
with 4 concurrent clients completes with 0 errors, bounded memory and stable
result-cache behaviour. Because only 40 distinct queries are cycled, most
calls are cache hits — it is **not** a cold mixed-workload soak and it is
**not** the required 24-hour test.

### 24-hour soak: **BLOCKED / NOT RUN**

Not run in this session (session duration). Remaining action: run the same
command against a representative mixed query set for 24 h on the target
environments, record RSS/latency drift and error logs. **Not claimed.**

---

## 2. Recovery and fault scenarios

| Scenario | Status | Evidence |
|---|---|---|
| Missing/corrupted derived Lucene index | **TESTED PASS** | Isolated home `/tmp/opencode/ingest-home`: `mv lucene lucene.broken`; `--kb.mode=rebuild-index` exit 0 rebuilt 60 chunks in ~0.4 s; `--kb.mode=doctor` exit 0 `Status: READY`, indexed 60 / covered 60, 20 docs |
| Invalid document during batch ingest | **TESTED PASS (contained)** | Added garbage `broken.pdf` to isolated handbook: batch completed exit 0 with digest `candidates=21 … failed=1 skipped=1 active=20 failed_docs=1`; log warned parse error; `--kb.mode=doctor` exit 1 `Status: DEGRADED` with `1 failed documents / 1 skipped items` and next step `retry-failed` |
| Retry after skipped/failed ingest | **TESTED via automated test** | `IngestFailureIntegrationTest.skippedDocumentBecomesFailedAndCanBeRetried` (1 test) passes |
| Lucene catch-up after empty/getting-out-of-sync index | **TESTED via automated tests** | `IndexMaintenanceServiceTest` 3 tests pass (empty Lucene catch-up rebuild, disabled/deleted removal, orphan pruning) |
| Database unreachable / Lucene unreachable health reporting | **TESTED via automated tests** | `KbHealthIndicatorTest` 7 tests pass (includes `reportsDownWhenDerbyIsUnreachable`, `reportsDownWhenLuceneIsUnreachable`, degraded states) |
| Embedding initialization failure | **TESTED via automated tests** | `EmbeddingServiceTest` 12 tests pass (model unavailable pass-through, failed self-test disables vectors and falls back to keyword); `OnnxGuardrailsTest` 6 pass (thread/batch clamping) |
| Process termination — graceful | **TESTED** | `serve` on `data/` (port 18099) stopped with `SIGTERM`: exited cleanly, Hikari pool shut down; see §3 of `06_performance_and_resource_profile.md` |
| Process termination — hard kill (SIGKILL) during/after serving | **BLOCKED / NOT TESTED** | Deliberately not executed during ONNX inference (documented native SIGSEGV risk in `AGENTS.md`); lock release covered by `KbInstanceLockTest` (3 tests pass); full crash-recovery drill remains open |
| Concurrent KbInstanceLock contention | **TESTED via automated tests** | `KbInstanceLockTest` 3 tests pass (second lock fails clearly, independent homes, lock released on close) |
| Database process failure (crash/restart) | **NOT TESTED** (health reporting tested only) | Needs an isolated DB failure drill |
| Disk full | **NOT TESTED** | Needs a quota/loopback filesystem drill; not attempted |
| Incomplete source synchronization (partial discovery/fetch) | **NOT TESTED** | Needs a connector fault-injection drill or targeted test review |

Targeted command executed (2026-12-24):

```bash
mvn -B -ntp -Dtest=IngestFailureIntegrationTest,IndexMaintenanceServiceTest,KbInstanceLockTest,KbHealthIndicatorTest,BackupServiceTest,EmbeddingServiceTest,OnnxGuardrailsTest test
→ Tests run: 35, Failures: 0, Errors: 0, Skipped: 0
```

Isolated-home artifacts are under `/tmp/opencode/ingest-home` (temp; logs in
`/tmp/opencode/recovery-rebuild.log`, `recovery-doctor.log`, `invalid-doc.log`,
`invalid-doctor.log`). No production `./data` corpus was damaged or modified by
these drills.

---

## 3. DoD-E stability checklist

| Criterion | Status |
|---|---|
| 24-hour soak executed | **NO — BLOCKED** (short ~20 s cache-warm soak only) |
| Recovery from interrupted indexing | Partial: derived-index rebuild + interrupted/failed item retry covered by tests; hard-kill-mid-inference **not tested** (safety constraint) |
| Recovery from database failures | Partial: health-state tests cover unreachable DB; crash/restart drill not done |
| Invalid documents | **TESTED** (contained + DEGRADED status with retry guidance) |
| Embedding initialization failures | **TESTED** (automated fallback tests) |
| Disk full | **NOT TESTED** |
| Process termination | Graceful SIGTERM tested; SIGKILL blocked/not tested |
| Incomplete source synchronization | **NOT TESTED** |
