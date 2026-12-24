# 32 — Independent Holdout

> Corrected for WP0 on 2026-12-18. Earlier versions of this report described a
> different, non-frozen 160-question file and a fingerprint
> `a9796336…f15958`; that file is superseded. The facts and measurements below
> are the WP0 state.

## Purpose

Provide a frozen evaluation holdout that is disjoint from development/tuning
question sets at both question-ID and normalized question-text level, and guard
it against accidental edits and optimizer leakage. The historical 240-question
holdout remains as an overlapping validation subset and is not an independent
holdout.

## Frozen independent holdout

| Item | Value |
|---|---|
| File | `src/main/resources/eval/holdout/questions-holdout-new.yaml` |
| Test mirror | `src/test/resources/eval/holdout/questions-holdout-new.yaml` (byte-identical) |
| SHA-256 (YAML bytes) | `292701a76b4a3da4d2c9f509ec1447441f9b5f276303f835d6fb3878a6033203` |
| Manifest | `holdout.sha256` lists both `questions-holdout.yaml` and `questions-holdout-new.yaml` |
| Questions | 160 unique, 160 valid in evaluation |
| Categories | 110 `identifier`, 40 `en-natural`, 10 `de-paraphrase` |
| Languages | 150 English, 10 German own-language paraphrases |
| Generated from | Frozen corpus snapshot; seed `20261218` recorded in the YAML header |

### Product quotas

| Product | Questions | Product | Questions |
|---|---:|---|---:|
| `spring-boot` | 15 | `clean-code` | 5 |
| `spring-batch` | 10 | `db2-luw` | 13 |
| `postgresql` | 13 | `zos` | 8 |
| `docker` | 10 | `db2-zos` | 4 |
| `kubernetes` | 10 | `cics` | 11 |
| `maven` | 8 | `cobol` | 10 |
| `gradle` | 8 | `hlasm` | 6 |
| `junit` | 8 | `home-assistant` | 13 |
| `typescript` | 8 | **Total** | **160** |

## Independence evidence

`python3 scripts/holdout-independence-check.py` reports:

- 160 unique IDs and unique normalized question texts;
- 0 ID and 0 normalized-text overlap with 846 development question IDs in 78
  mirrored development files (1,942 entries) and with the 240-question historical
  holdout;
- all targets are section/heading-disjoint from development anchors;
- document-level disjointness holds where a product has documents untouched by
  development. For `clean-code`, `db2-luw`, `zos`, `db2-zos`, `cics`, `cobol`
  and `hlasm`, every document is touched by development, so claim only
  section/heading-level disjointness — never claim full document-disjointness
  for those products.

The historical `questions-holdout.yaml` (240 questions, SHA-256
`a7b26905ee359854ef7ecdfebf35de5ed1ba542587814415f9868ca57827e57a`) is retained
unchanged as an overlapping validation subset. All 240 IDs occur in development
sets (265 overlapping entries across 20 files); results from it must not be
cited as an independent holdout estimate.

## Guardrails

1. **Manifest freeze:** `scripts/check-holdout.sh` runs `sha256sum -c
   holdout.sha256` for both files; any byte change fails the check.
2. **Maven build gate:** `HoldoutFreezeTest` (5 tests, runs without a corpus)
   verifies both manifest hashes, byte-identical test mirrors, schema/quotas/
   categories, unique IDs/texts, the historical holdout shape, and zero dev
   ID/text overlap.
3. **Standalone CI guard:** `.github/workflows/ci.yml` docs job runs
   `scripts/check-holdout.sh`, then `python3
   scripts/holdout-independence-check.py` under the step `Check independent
   holdout`. The script checks manifest/mirror bytes, validated schema, quotas,
   categories, uniqueness, and ID/text overlap; it fails non-zero on any finding.
4. **Fixture mirror:** `scripts/check-eval-fixtures.sh` verifies both holdout
   YAMLs and their manifest exist identically under `src/main/resources/eval/`
   and `src/test/resources/eval/`.
5. **Evaluation workflow:** the independent holdout is not part of optimizer
   development runs. Do not edit it by hand or tune retrieval/answerability
   parameters against it; the single frozen WP0 measurement is recorded in
   [`wp0-metric-sheet.md`](wp0-metric-sheet.md). Do not claim any later run is a
   fresh independent confirmation unless it is a new pre-registered evaluation.

## WP0 measured result (one run, frozen corpus)

Isolated `/home/dominik/kb-wp0-home`, `target/kb.jar` 0.3.0, `hybrid` top-10,
snippet budget 1000, explicit gold question product (`ignoreProduct=false`),
answerability rule `strict`, embedding `multilingual-e5-base`, Spring Batch
rerank `mmarco-mMiniLMv2-L12-H384-v1`. Corpus content SHA
`a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`
(6,243 documents / 97,313 chunks / 63,798 sections).

- Recall@10 **0.875**, MRR@10 **0.765** (`0.764556`); strict substring R@10
  0.881, strict MRR 0.774; p50/p95 83/291 ms.
- Answerability strict gate: 5/303 negative probes rejected incorrectly
  (FPR **1.65 %**, Wilson 95 % CI 0.71–3.80 %); retrieval-conditioned TPR@hit10
  126/140 = **90.0 %**; end-to-end `tprAll` 139/160 = **86.9 %**;
  `scripts/answerability-gate.sh` exit 0 **GRÜN**.
- Raw artifacts: `audit/implementation-next/wp0-evals/holdout-independent/`.
