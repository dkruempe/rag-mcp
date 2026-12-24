# 06 — Performance and Resource Profile

**Date:** 2026-12-24
**Workstream E (performance) status:** **PARTIAL — resource-bounded measurements executed; some required metrics not isolated**
**DoD-E performance:** partially met (see checklist)

---

## 1. Environment (measured)

| Item | Value |
|---|---|
| Host | Linux 6.12.116 x86_64, 4 vCPU, 31 GiB RAM, no swap (shared dev host) |
| Java | Java 21 (OpenJDK), `target/kb.jar` 0.3.0 |
| ONNX settings | `kb.embedding.threads=2`, `kb.embedding.batch-size=8` (safe clamps active) |
| Corpus | 6,243 docs / 97,313 chunks / 63,798 sections (content SHA `a20a203e…`) |
| Constrained runs | `taskset -c 0,1` (2 CPU) and user `systemd-run --scope -p MemoryMax=4G / 8G -p MemorySwapMax=0`; 4 CPU runs not pinned |
| CPU util measurement | `/usr/bin/time -v` percent of CPU over the whole process |

**Deviation:** the 2-CPU/4-GB and 4-CPU/8-GB cases are enforced via CPU affinity
and a user-scope memory cgroup on a shared host, not dedicated VMs/containers.
Measurements are single runs; no statistical repetition.

## 2. Concurrent retrieval capacity (built-in `--kb.mode=load-test`)

Workload: hybrid mode, top-K 8, snippet budget 300 (LoadTestRunner defaults),
**8 clients, 40 distinct queries** (40 different IBM-dev questions; one pass, no
warm repeats), cache pre-warm by 5 unrelated queries.

| Configuration | qps | p50 | p95 | p99 | errors | embedding share | peak RSS | CPU% | startup (to Started) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **2 CPU / 4 GB** | 12.54 | 592 ms | 893 ms | 977 ms | 0 | 39 % | 1.94 GiB (1,939,976 KB) | 134 % | 5.412 s |
| **4 CPU / 8 GB** | 19.48 | 360 ms | 564 ms | 607 ms | 0 | 36 % | 1.89 GiB (1,887,312 KB) | 196 % | 4.527 s |
| **4 CPU / 31 GB (host, no cgroup)** | 20.23 | 332 ms | 602 ms | 672 ms | 0 | 41 % | 2.15 GiB (2,154,416 KB) | 197 % | 4.655 s |

Reports: `audit/next-phase/evidence/load-test-2cpu-4g.md`,
`evidence/load-test-4cpu-8g.md`; host numbers recorded in the session log
(`/tmp/opencode/load-4cpu.log`; report overwritten by the later soak run).
Interpretation: on 2 CPUs the same workload loses ~38 % throughput and p95
grows ~58 %; 4 C/8 GB and 4 C/31 GB are within run-to-run noise. Embedding is
~36–41 % of summed call time, rest is Lucene + answerability.

## 3. Startup and memory observations

| Observation | Value | Method |
|---|---:|---|
| One-shot startup (load-test / eval modes, no serve embedding warmup) | 4.53–5.41 s | log `Started KbApplication in …` |
| Serve startup (includes ONNX model load) | **12.187 s** | `--server.port=18099` on `data/`, log line |
| Serve idle RSS 5 s after startup | **2,141,392 KB ≈ 2.04 GiB** (VmRSS=VmHWM, 40 threads) | `/proc/<pid>/status`; process then stopped with SIGTERM cleanly |
| One-shot `--kb.mode=status` peak RSS | 1,409,188 KB ≈ 1.34 GiB | `/usr/bin/time -v` |
| Load-test peak RSS | 1.89–2.15 GiB | `/usr/bin/time -v` |
| Isolated ingest peak RSS | 1.18 GiB | `/usr/bin/time -v` |

## 4. Isolated indexing throughput

Isolated `KB_HOME=/tmp/opencode/ingest-home` (fresh Derby/H2 schema + Lucene,
symlinked ONNX model), `DOC_DIR` source with 20 generated Markdown documents
(3 sections each, ~120 words/doc, 60 chunks), `--kb.mode=batch --kb.source=handbook`:

| Metric | Value |
|---|---:|
| Documents / chunks | 20 / 60 |
| Ingest job time | 13.417 s (first ingest includes ONNX model load) |
| Total process wall time | 19.98 s (includes 5.21 s startup) |
| Throughput | **1.49 docs/s, 4.47 chunks/s** |
| Peak RSS | 1.18 GiB |
| CPU | 185 % |

This is a small synthetic set (cold model load included), not a corpus-scale
indexing benchmark.

## 5. Requirement checklist (Workstream E)

| Requirement | Status |
|---|---|
| 2 CPU / 4 GB environment | Measured (cgroup + affinity; shared host, single run) |
| 4 CPU / 8 GB environment | Measured (cgroup; shared host, single run) |
| Larger reference environment | Host 4 CPU / 31 GB measured (only 4 vCPU available; larger CPU count not available) |
| Idle memory | Measured (serve RSS 2.04 GiB), single sample |
| Startup memory | Measured as one-shot/serve peak RSS above (not a separate breakdown) |
| Indexing peak memory | Measured on synthetic 20-doc ingest (1.18 GiB); not on full corpus rebuild |
| Embedding memory | **NOT ISOLATED** (included in RSS only) |
| Retrieval memory | RSS during load test reported; no heap/native split |
| Startup time | Measured (4.5–5.4 s one-shot; 12.2 s serve) |
| Indexing throughput | Measured on 20-doc synthetic source (1.49 docs/s / 4.47 chunks/s) |
| Retrieval p50/p95/p99 | Measured (tables above) |
| Concurrent throughput | Measured at 8 clients (12.5–20.2 qps cold-ish; 4 clients cache-warm in `07`) |
| CPU utilization | Measured via `/usr/bin/time -v` |
| Soak / stability | See `07_soak_and_recovery_tests.md` — short soak only, 24 h not run |

**Honest status:** measurements exist for the main resource dimensions, but
not on dedicated machines, not with heap/native memory breakdown, not at full
corpus indexing scale, and with a single run per configuration. DoD-E
performance is **partially met**; stability is covered separately in `07`.
