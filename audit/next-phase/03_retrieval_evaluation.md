# 03 — Retrieval Evaluation

**Date:** 2026-12-24
**Workstream B status:** **DONE** — second independent holdout created, frozen, guarded and evaluated
**DoD-B:** MET (with documented limitations: template-generated questions; heuristic failure classifier)

---

## 1. Second independent holdout (new in this phase)

This closes the gap recorded in the 2026-12-24 correction pass (previously only
the pre-existing 160-question WP0 holdout existed).

### Frozen dataset contract

| Item | Value |
|---|---|
| Questions file | `src/main/resources/eval/holdout/questions-holdout-second.yaml` (mirror under `src/test/resources/eval/holdout/`) |
| Companion negatives | `src/main/resources/eval/holdout/answerability-negatives-second.yaml` (mirror) |
| Manifest | `src/main/resources/eval/holdout/holdout-second.sha256` (mirror) |
| SHA-256 questions | `717c32f73daf72a08d562a51787c62a9e961ef62290a8db4d13ccde83973ba6c` |
| SHA-256 negatives | `66b57ce5ee92265edfd8495fc2a42a864582949c1807e9f7526677618905e910` |
| Version | 1 (schema identical to `questions-holdout-new.yaml`) |
| Questions | **228** positive questions + **30** companion negative probes |
| Seed | `second-holdout-2026-12-24` (deterministic selection ordering) |
| Corpus snapshot | content SHA `a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`; 6,243 docs / 97,313 chunks / 63,798 sections; index commit `a11422b` |
| Guard | `scripts/holdout-second-check.py` + CI step `Check second independent holdout` in `.github/workflows/ci.yml` |

### Construction and provenance

1. Enumerated all 62,528 active sections/documents from the live Derby index
   (export via JDBC; seeds script `/tmp/opencode/QueryDerby.java`, selected at
   session time). The deterministic selection and question-generation scripts
   are archived under `audit/next-phase/holdout-second-build/` for audit.
2. Excluded headings already targeted by **any** existing eval set (development
   sets + the 160-question holdout + historical 240-question holdout) by
   normalized heading equality/containment per document, plus global exact
   heading equality. Prefer sections in documents unused by existing sets.
3. Applied fixed per-product quotas and fixed category counts (below),
   deduplicated sections per product and capped repeats per document (max 4 for
   multi-document products; quota-derived cap for single-document products).
4. Generated questions from the section heading with deterministic templates
   (e.g. verb headings → "How do I … in {product}?"; noun headings → "What
   should I know about … in {product}?"; German templates; table/code/error/
   heading/multi-page framings). Two validation refinements were done **before
   freezing**: German slots restricted to noun-like headings (avoiding embedded
   question-form headings), and "Package …" javadoc headings excluded.
5. Selected two `must_contain_terms` per question from the target section's
   chunk text (terms verified to occur in the section).
6. Froze the files, wrote the SHA-256 manifest, mirrored to test resources, and
   added the corpus-free guard (manifest, schema, unique ids/texts, 0 overlap
   against 80 other eval files / 1,006 ids, probe format).

**Answerability labels:** all 228 positives are positive-retrieval questions
with a single gold section. The 30 companion probes cover unanswerable and
ambiguous behaviour: 10 `off-corpus` (subject outside corpus; anchor terms
verified absent), 10 `near-miss` (vocabulary present, specific entity absent;
anchor terms verified absent), 10 `ambiguous` (multiple products plausible).

### Coverage vs. requested topics

| Requested coverage | Evidence in dataset |
|---|---|
| IBM documentation | 59 questions: cics 11, cobol 9, db2-luw 15, db2-zos 8, zos 11, hlasm 5 |
| Spring documentation | 50 questions: Spring Boot 30, Spring Batch 20 |
| Database documentation | 48 questions: PostgreSQL 25, Db2 LUW 15, Db2 z/OS 8 |
| Java | 84 questions in Java ecosystem products: JUnit 10, Maven 12, Gradle 12, Spring Boot/Batch 50 |
| API documentation | 14 headings about APIs/commands/methods/endpoints/EXEC CICS; plus TypeScript handbook 10 and Spring REST/WebTestClient sections |
| Troubleshooting / error | `error` category 12 + 14 headings with error/failure/troubleshoot/debug keywords |
| Configuration | 17 headings about config/properties/settings/options/environment/parameters |
| Multi-section | `multi-page` category 12 (sections with ≥2 subsections) |
| Unanswerable | 10 off-corpus + 10 near-miss companion probes (anchors verified absent) |
| Ambiguous | 10 ambiguous companion probes |

| Category | Count |
|---|---:|
| en-natural | 81 |
| identifier | 73 |
| de-paraphrase | 20 |
| error | 12 |
| multi-page | 12 |
| table | 10 |
| code | 10 |
| heading | 10 |
| **Total** | **228** |

Products: spring-boot 30, postgresql 25, spring-batch 20, docker 15,
kubernetes 15, home-assistant 15, db2-luw 15, maven 12, gradle 12, zos 11,
cics 11, junit 10, typescript 10, cobol 9, db2-zos 8, clean-code 5, hlasm 5.

### Independence / leakage evidence (executed 2026-12-24)

- `python3 scripts/holdout-second-check.py` → **holdout second OK**: 228 unique
  questions; unique normalized texts; 0 id/text overlap against 1,006 ids in 80
  other eval files (including both frozen existing holdouts); 30 companion
  probes with 0 overlap against positives/existing probes.
- Live-index target validation: all 228 targets resolve uniquely
  (source + external_id + heading containment), **0** heading collisions with
  existing question targets (same-document containment or global equality).
- Existing frozen holdouts untouched: `scripts/check-holdout.sh` and
  `scripts/holdout-independence-check.py` still OK (hashes unchanged).
- `scripts/check-eval-fixtures.sh` OK with 43 mirrored YAML sets (was 41).
- Split discipline: this is a final holdout; development/validation remain the
  pre-existing dev sets/coverage sets. **No tuning was done against this set.**

---

## 2. Overall metrics (second holdout, hybrid top-10, 2026-12-24)

Command:

```bash
KB_HOME=data java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/holdout/questions-holdout-second.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 --kb.eval.diagnostics=true \
  --kb.eval.negatives=src/main/resources/eval/holdout/answerability-negatives-second.yaml \
  --kb.eval.output-dir=data/eval/second-holdout
```

Result: 228 questions, 228 valid, 0 invalid. Embedding/clamp settings were the
default safe values (`threads ≤ 2`, `batch-size ≤ 8`). Reports written to
`data/eval/second-holdout/` (`eval-report.json`, `eval-report.md`,
`eval-diagnostics.md`, `answerability.json`, `answerability-audit.md`).

| Metric | Value |
|---|---:|
| Recall@1 | 0.6140 |
| Recall@3 | 0.7588 |
| Recall@5 | 0.7982 |
| Recall@10 | **0.8509** |
| MRR@10 | **0.6923** |
| nDCG@10 | **0.7305** |
| Precision@5 (mean, binary single gold) | 0.1596 |
| Precision@10 (mean, binary single gold) | 0.0851 |
| Strict-substring Recall@10 | 0.8509 |
| Strict-substring MRR@10 | 0.6875 |
| p50 latency | 89 ms |
| p95 latency | 222 ms (computed p99 282 ms, max 1,214 ms) |
| Expected terms found in matched chunk | 119/194 (61.3 % of matched hits; 52.2 % of all 228) |
| Citation resolvable for matched hits | 194/194 (100 %) |
| Questions with a resolved top-10 hit | 194/228 (85.1 %) |

Metric definitions: Recall@K = fraction of questions whose first matching hit
is at rank 1..K; MRR@10 = mean 1/rank; nDCG@10 = binary single-gold
`1/log2(rank+1)`; Precision@K = (# hits within top K) / (N·K) for a single gold
target per question (equivalently Recall@K / K); evidence coverage = expected
`must_contain_terms` present in the matched chunk; citation resolvable =
matched document can be loaded. Strict-substring equals loose here because the
generated targets are heading paths whose leaf is a literal substring.

### Per category

| Category | n | R@1 | R@3 | R@5 | R@10 | MRR@10 | nDCG@10 |
|---|---:|---:|---:|---:|---:|---:|---:|
| error | 12 | 0.833 | 0.917 | 1.000 | 1.000 | 0.882 | 0.911 |
| identifier | 73 | 0.685 | 0.795 | 0.822 | 0.877 | 0.745 | 0.776 |
| multi-page | 12 | 0.667 | 0.833 | 0.833 | 0.833 | 0.736 | 0.761 |
| en-natural | 81 | 0.543 | 0.716 | 0.765 | 0.852 | 0.643 | 0.693 |
| de-paraphrase | 20 | 0.550 | 0.800 | 0.800 | 0.800 | 0.642 | 0.682 |
| code | 10 | 0.700 | 0.700 | 0.700 | 0.700 | 0.700 | 0.700 |
| heading | 10 | 0.400 | 0.700 | 0.800 | 0.900 | 0.589 | 0.666 |
| table | 10 | 0.600 | 0.600 | 0.700 | 0.700 | 0.625 | 0.643 |

### Per product (MRR@10 / R@10)

`cics` 1.000/1.000 (n=11), `hlasm` 1.000/1.000 (n=5), `zos` 0.919/1.000 (n=11),
`db2-luw` 0.900/1.000 (n=15), `cobol` 0.889/1.000 (n=9), `db2-zos` 0.875/0.875
(n=8), `docker` 0.772/0.933 (n=15), `junit` 0.750/0.800 (n=10), `clean-code`
0.700/0.800 (n=5), `postgresql` 0.677/0.800 (n=25), `spring-boot` 0.672/0.867
(n=30), `typescript` 0.648/0.900 (n=10), `kubernetes` 0.552/0.800 (n=15),
`maven` 0.542/0.583 (n=12), `spring-batch` 0.493/0.800 (n=20),
`home-assistant` 0.466/0.733 (n=15), `gradle` 0.456/0.750 (n=12).

---

## 3. Failure analysis (34 misses, 14.9 %)

Classified from `eval-diagnostics.md` (top-10 hit lists) with a deterministic
heuristic comparing the expected document title and heading:

| Class | Count | Share of misses |
|---|---:|---:|
| Target document absent from top-10 | 21 | 61.8 % |
| Target document retrieved, wrong section | 13 | 38.2 % |

Misses by category: en-natural 12, identifier 9, de-paraphrase 4, table 3,
code 3, multi-page 2, heading 1. Products most affected: Spring Batch 4,
Home Assistant 4, Spring Boot 4, PostgreSQL 4, Gradle 3, Maven 4, Kubernetes 3,
PostgreSQL/others as listed in diagnostics.

Observed causes (examples):

1. **Generic / homonymous headings** — gold headings such as `Functions`,
   `Examples`, `Validation.ts`, `Tool Support`, `Strategy`, `Generation 3`,
   `switchBox DIN`, `xiaomi_weather` are either short labels or appear in many
   documents; retrieval returns same-named sections from a different document
   (observed: `F.38.1. Functions` missed while `5.2. What to Report` ranked
   first; `Tool Support` returned another JUnit doc).
2. **Adjacent section wins inside the right document** — 13 misses retrieved the
   correct document but ranked sibling/child sections above the gold section
   (e.g. Spring Boot `Process Monitoring` returned `Process Monitoring` while
   gold was `Programmatically Enabling Process Monitoring`; Maven `Maven 3.9.x+`
   returned `Starting with Maven 4 > Step 1` etc.). Heading-path depth and
   parent/child proximity matter more than the leaf phrase.
3. **Question style limits** — template-generated noun questions ("What should
   I know about …") have low specificity compared with natural task phrasing;
   en-natural R@1 is 0.543 vs identifier 0.685. German templates drop R@1 to
   0.55 (R@10 0.80). Identifier-style questions perform best among broad
   categories.
4. **Product-specific weakness** — Gradle (MRR 0.456) and Home Assistant
   (0.466) have many near-duplicate headings across docs; Maven has low R@10
   (0.583) because gold headings are question-like or generic.

**Limitations of the classifier:** it maps expected `external_id` → document
title and compares diagnostic titles; duplicate titles across documents could
under-count "document retrieved". The raw diagnostics are retained in
`data/eval/second-holdout/eval-diagnostics.md`.

---

## 4. Existing sets and previous holdout (for continuity)

Re-measured 2026-12-24 after the `AnswerabilityGate` refactor:

- Pre-existing frozen 160-question holdout (`questions-holdout-new.yaml`):
  Recall@10 **0.875**, MRR@10 **0.7646**, strict Recall@10 0.8813, strict MRR
  0.7739, p50 88 ms / p95 189 ms; categories identifier 0.918/0.823 (n=110),
  en-natural 0.825/0.675 (n=40), de-paraphrase 0.600/0.483 (n=10). Matches the
  WP0 record exactly (0.875/0.765), so the refactor did not change retrieval.
- Existing development-style sets run 2026-12-20 (hybrid top-10): IBM 162
  (R@10 0.9815, MRR 0.8689), Spring Batch 23 (1.000, 0.9652), German
  de-freeform 35 (1.000, 0.7770), PostgreSQL 20 (1.000, 0.8500), cross-product
  8 (1.000, 0.4427), unscoped 33 (1.000, 0.8460). These are **not** independent
  holdouts (used for development/tuning).

---

## 5. DoD-B checklist

| Criterion | Status |
|---|---|
| Second independent holdout ≥200 questions | **MET** — 228 questions |
| Stable IDs, expected evidence, answerability labels, provenance, version, SHA-256, duplicate detection, leakage checks | **MET** — manifest + guard script + provenance above |
| Development / validation / final separation | **MET** — final holdout distinct from dev/validation sets; no tuning on it |
| Metrics: R@1/3/5/10, MRR@10, nDCG@10, P@K, evidence coverage, latency p50/p95 | **MET** — computed from per-question ranks; definitions stated |
| Per-category and overall results | **MET** — tables above |
| Failure analysis documented | **MET** (heuristic; limitations stated) |
| No benchmark definitions silently changed | **MET** — existing holdout hashes unchanged; new files added with manifest |

**Honest limitations:** questions are template-generated from headings, not
hand-written by domain experts; the dataset is therefore a reproducible
synthetic holdout (same methodology family as the existing 160-question holdout)
and should not be presented as human-authored gold data. The companion
ambiguous probes are inherently judgement calls and are reported separately in
`05_answerability_evaluation.md`.
