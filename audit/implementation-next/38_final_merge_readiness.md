# 38 — Final Merge Readiness

> Corrected for WP0 on 2026-12-18. Earlier versions of this report cited a
> superseded holdout fingerprint (`a9796336…f15958`), claimed "all 15 protected
> baselines within ≤0.0005" without the stale-artifact caveat, and listed an
> incorrect Spring Boot baseline (`1.000/0.927`). This file records the
> corrected WP0 verification state. WP0 is evaluation-integrity groundwork only;
> WP1 ranking/answerability work has not started.

## Repository and scope state

| Item | Status |
|---|---|
| Branch / HEAD | `feat/reliability` at `c5cad87` (adds audit reports 30–38; runtime source otherwise same as `85973af`) |
| WP0 working tree | Uncommitted WP0 holdout/guardrail/doc changes present (no commit or push performed) |
| Production baseline | `/home/dominik/kb-impl-baseline` untouched |
| Evaluation home | `/home/dominik/kb-wp0-home` isolated copy; `.kb.lock` removed before eval |
| Runtime evaluated | `target/kb.jar` 0.3.0, schema 12, Java 21 |
| WP1 scope | Not started — no ranking, retrieval, answerability, ingest or frontend changes in WP0 |

## Independent holdout (WP0)

- **File:** `src/main/resources/eval/holdout/questions-holdout-new.yaml`
- **Frozen SHA-256:** `292701a76b4a3da4d2c9f509ec1447441f9b5f276303f835d6fb3878a6033203`
- **Manifest:** `holdout.sha256` lists both historical and new YAMLs; byte-identical
  test mirror under `src/test/resources/eval/holdout/`.
- **Content:** 160 unique questions, 17 product quotas, 110 `identifier`, 40
  `en-natural`, 10 `de-paraphrase` (10 German).
- **Independence:** 0 ID/text overlap with 846 development IDs in 78 files
  (1,942 entries) and the historical 240-question holdout; targets are
  section/heading-disjoint. Document-disjointness holds only where a product has
  document-free docs; `clean-code`, `db2-luw`, `zos`, `db2-zos`, `cics`, `cobol`
  and `hlasm` are section/heading-disjoint only.
- **Historical holdout:** `questions-holdout.yaml` (240 Q, SHA
  `a7b26905ee359854ef7ecdfebf35de5ed1ba542587814415f9868ca57827e57a`) retained
  unchanged as an overlapping validation subset (all 240 IDs occur in
  development sets; 265 entries across 20 files). Never cite it as independent.
- **Guardrails:** `scripts/check-holdout.sh` verifies both manifest hashes;
  `scripts/holdout-independence-check.py` (CI step `Check independent holdout`)
  checks schema, quotas, uniqueness, mirror bytes and zero ID/text overlap;
  `HoldoutFreezeTest` (5 tests, no corpus) enforces the same contract in every
  Maven build; `scripts/check-eval-fixtures.sh` checks both copies.

## WP0 independent-holdout result

Isolated frozen corpus `a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`
(6,243 docs / 97,313 chunks / 63,798 sections), `hybrid`, top-10, snippet tokens
1000, explicit per-question gold product (`ignoreProduct=false`), answerability
rule `strict`, embedding `multilingual-e5-base`, Spring Batch rerank
`mmarco-mMiniLMv2-L12-H384-v1`:

| Metric | Value |
|---|---:|
| Recall@1 / @5 / @10 | 0.700 / 0.856 / **0.875** |
| MRR@10 | **0.765** (0.764556) |
| Strict substring R@10 / MRR@10 | 0.881 / 0.774 |
| p50 / p95 latency | 83 ms / 291 ms (warmup 5,858 ms) |
| Citations resolvable / terms matched | 140/140 / 140/140 |
| Category R@10 (identifier / en-natural / de-paraphrase) | 0.918 / 0.825 / 0.600 |
| Strict answerability FPR (negative probes rejected) | 5/303 = **1.65 %** (95 % CI 0.71–3.80 %) |
| Strict `tprGivenHit10` (retrieval-conditioned) | 126/140 = **90.0 %** |
| Strict `tprAll` (end-to-end) | 139/160 = 86.9 % |
| `scripts/answerability-gate.sh` | exit 0, **GRÜN** (FPR ≤ 10 %, TPR ≥ 90 %) |

Raw artifacts: `audit/implementation-next/wp0-evals/holdout-independent/`;
one-page summary: [`wp0-metric-sheet.md`](wp0-metric-sheet.md).

## Answerability and metric definitions (corrected)

| Metric | Formula | Independent holdout | Historical IBM unscoped |
|---|---|---:|---:|
| `tprAll` | `answerableAll / positivesTotal` | 139/160 = 86.875 % | 144/162 = 88.889 % |
| `tprGivenHit10` | `answerableWithHit / positivesWithHit` | 126/140 = 90.0 % | 135/146 = 92.466 % |
| `falsePositiveRate` / strict `fpr` | `fp / (fp + tn)` | 5/303 = 1.650 % | 5/303 = 1.650 % |
| strict row TP/FP/FN/TN | paired rows | 126/5/14/298 | 135/5/11/298 |
| strict precision | `tp / (tp + fp)` | 96.2 % | 96.4 % |

`supportAt1`/`supportAt5` are deprecated aliases for `tprAll`/`tprGivenHit10`.
Calibrated remains opt-in (on independent holdout: TP 61, FP 2, FN 79, TN 301,
FPR 0.66 %, TPR 43.6 %) and is not the default gate. Reports record
`corpus.contentSha`, `eval_file_sha256`, `topK`, `mode`, `ignoreProduct`,
request contract and `runConfig`; comparisons require matching contract and
corpus/content SHA.

## Protected retrieval baselines

WP0 made no runtime ranking/answerability changes. Fresh isolated reruns with
the current runtime reproduced 14 protected positive sets exactly (Δ =
0.000000; threshold ≤ 0.0005), plus the 303-probe answerability set at FPR
1.65 % / TPR@hit10 92.47 %:

| Set | Recorded / WP0 fresh R@10 / MRR@10 | Delta R / MRR |
|---|---|---:|
| German free-form (35) | 0.800 / 0.576 | 0 / 0 |
| PostgreSQL (20) | 0.900 / 0.604 | 0 / 0 |
| IBM unscoped (162) | 0.901 / 0.783 | 0 / 0 |
| IBM scoped (162) | 0.981 / 0.863 | 0 / 0 |
| Spring Boot (33) | 0.879 / 0.679 (earlier `1.000/0.927` was wrong) | 0 / 0 |
| Spring Batch (23) | 1.000 / 0.965 | 0 / 0 |
| Chunking (29) | 0.897 / 0.780 | 0 / 0 |
| Unscoped/mixed (20) | 0.950 / 0.888 | 0 / 0 |
| Cross-product (8) | 1.000 / 0.443 | 0 / 0 |
| Historical holdout (240, overlapping) | 0.850 / 0.694 | 0 / 0 |
| Docker (20) | 0.950 / 0.790 | 0 / 0 |
| Gradle (20) | 0.950 / 0.575 | 0 / 0 |
| Kubernetes (20) | 1.000 / 0.772 | 0 / 0 |
| Maven (20) | 0.800 / 0.675 | 0 / 0 |

**Stale stored-report caveat:** three schema-11 `final-evals` reports generated
2026-12-16 (`clean-code-unscoped`, `junit-unscoped`, `typescript-unscoped`) do
not reproduce under current runtime: clean-code 0.650/0.607 → 0.650/0.606;
JUnit 0.700/0.512 → 0.700/0.474; TypeScript 0.900/0.792 → 0.900/0.777. These
are pre-existing stale artifacts, not WP0 changes; preserve the caveat instead
of claiming every stored product report was reproduced ≤0.0005.

## Verification evidence

- `bash scripts/check-docs.sh` → OK (400 markdown files)
- `bash scripts/check-anchors.sh` → OK (16 linked files, 445 anchors)
- `bash scripts/check-eval-fixtures.sh` → OK (41 yaml sets identical)
- `bash scripts/check-holdout.sh` → OK (both manifest entries verified)
- `python3 scripts/holdout-independence-check.py` → OK (160 unique, quotas,
  zero overlap with 846 dev IDs / 1,942 entries and 240 historical questions)
- `bash scripts/answerability-gate.sh audit/implementation-next/wp0-evals/holdout-independent`
  → OK / GRÜN
- `mvn -B -ntp -Dtest=HoldoutFreezeTest test` → 5 tests, 0 failures
- `mvn -B -ntp verify` → **BUILD SUCCESS** (exit 0), 2190 tests, 0 failures,
  0 errors, 13 skipped; PMD 7.17.0 clean (2,502 warnings). `README.md`/`AGENTS.md`
  test count updated to 2190 and `scripts/check-test-count.sh` OK.

## WP0 completion state

WP0 has frozen the independent holdout, added reproducible guardrails and CI
enforcement, measured the frozen independent holdout on the isolated corpus,
recorded the metric sheet/raw reports, and corrected the false claims in audit
32/33/38 plus `docs/SEARCH.md`, `docs/DEVELOPMENT.md` and `CHANGELOG.md`.
Known stale schema-11 reports are documented as an artifact gap, not silently
claimed as passing. WP1 has not been started; do not start it until this WP0
record is reviewed and accepted.
