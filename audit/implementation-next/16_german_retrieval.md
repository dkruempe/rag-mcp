# 16 — German retrieval (workstream 1)

Corpus: `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`.
Dataset: `src/main/resources/eval/questions-de-freeform.yaml`, 35 questions,
`hybrid`, top-10, `--kb.eval.ignore-product=true`.

## Baseline

| n | R@1 | R@5 | R@10 | MRR@10 | p95 ms | scope FP |
|---:|---:|---:|---:|---:|---:|---:|
| 35 | 0.457 | 0.629 | 0.657 | 0.5070 | 204 | 3/35 = 8.6 % |

All 35 questions were already classified German by `ZeroHitDiagnosis.looksGerman`;
the problem was not language detection. The failures were (a) product evidence running
on raw German tokens before expansion, (b) product-scoped glossary aliases unavailable
to evidence/scoping, (c) missing German compound/inflection matching, and (d) false
scope decisions from single generic terms (`INSPECT`, `file`).

## Experiments

### Experiment 1 — evidence-only glossary expansion

**Code change:** `QueryExpander.expandForEvidence(query)` appends English translations
of every matching alias, including product-scoped aliases, and is used only by
`SearchService.productEvidence` to build stats tokens. It never changes the retrieval
query and never filters. `QueryExpanderTest` verifies product-scoped aliases appear in
evidence but not in a product-less retrieval expansion.

| Set | R@1 | R@5 | R@10 | MRR@10 | scope FP | Decision |
|---|---:|---:|---:|---:|---:|---|
| German (exp1) | 0.457 | 0.657 | 0.686 | 0.5213 | 2/35 = 5.7 % | **Accept** |
| PostgreSQL | 0.200 | 0.300 | 0.350 | 0.2413 | 0/20 | unchanged |
| IBM unscoped / scoped | 0.574/0.796 | 0.741/0.926 | 0.802/0.969 | 0.6473/0.8523 | 0/162 | unchanged |
| Spring Boot / Batch | 0.545/0.957 | 0.879/1.000 | 0.879/1.000 | 0.6793/0.9652 | 1/33, 0/23 | Batch SB-de question fixed |
| Chunking / mixed / cross | 0.724/0.850/0.250 | 0.862/0.950/0.750 | 0.862/0.950/1.000 | 0.7759/0.8875/0.4262 | 0 | unchanged |

Effect: fixed `de-free-restore` (0→2), removed false Docker scope on `de-free-inspect`;
`de-free-properties`/`de-free-flatfile` remained false PostgreSQL scopes.

### Experiment 2 / 2b — German inflection and compound matching

**Code change:** `QueryExpander.matchesGerman` + `germanStem` activate only for queries
that `looksGerman`; exact whole-word matching remains for all other languages. It
matches inflected forms symmetrically (`kopierte`/`kopiere`, `lese`/`lesen`,
`eingebetteten Servers`/`eingebetteter Server`) and splits/contains German compounds
using existing alias terms (`Datenbankverbindung`, `Konfigurationswerte`, `Pufferpool`).
No new synonym rows were added. Stop words are skipped as query tokens; shorter English
terms already subsumed by a longer added phrase (e.g. `buffer` vs `buffer pool`) are
suppressed.

The first run (exp2) had an over-aggressive stemmer (`dienst → die` matched the
stopword `die`, adding `service`, and `buffer` duplicated `buffer pool`) and was
rejected; fixed as exp2b.

| Set | R@1 | R@5 | R@10 | MRR@10 | scope FP | Decision |
|---|---:|---:|---:|---:|---:|---|
| German (exp2b) | 0.514 | 0.714 | 0.743 | 0.5698 | 2/35 | **Accept** |
| PostgreSQL | 0.200 | 0.300 | 0.350 | 0.2413 | 0/20 | unchanged |
| IBM unscoped / scoped | 0.580/0.802 | 0.741/0.926 | 0.802/0.969 | 0.6499/0.8554 | 0/162 | MRR +0.003 both |
| Spring Boot / Batch | 0.545/0.957 | 0.879/1.000 | 0.879/1.000 | 0.6793/0.9652 | 1/33, 0/23 | unchanged |
| Chunking / mixed / cross | unchanged | unchanged | 0.862/0.950/1.000 | 0.7759/0.8875/0.4262 | 0 | unchanged |

Effect: fixed `de-free-cobol-move` (0→5) and `de-free-datasource` (0→6), promoted
`de-free-restore` (2→1); no German losses.

### Experiment 8 — technical product vocabulary (COBOL uppercase)

Uppercase `INSPECT`/`EVALUATE`/`INITIALIZE`/... in `ProductScope` (case-sensitive, so
lower-case English prose is not scoped) fixed `de-free-inspect` (0→2, scoped COBOL).
German exp8: R@1 0.514, R@5 0.743, R@10 0.771, MRR 0.5841, scope FP 2/35.

### Experiment 6 — unscoped canonical rules

Allowing product-scoped canonical rules to append their canonical term for unscoped
queries fixed `de-free-explain` (0→5) without changing other German ranks.
German exp6: R@10 0.771, MRR 0.5756.

## Final accepted configuration (exp12)

| Metric | Baseline | Final | Delta |
|---|---:|---:|---:|
| R@1 | 0.457 | **0.486** | +0.029 |
| R@5 | 0.629 | **0.771** | +0.143 |
| R@10 | 0.657 | **0.800** | +0.143 |
| MRR@10 | 0.5070 | **0.5756** | +0.069 |
| scope FP | 3/35 (8.6 %) | **2/35 (5.7 %)** | −1 FP |
| p95 latency | 204 ms | 187 ms | no regression |

Final remaining failures (7 misses + 11 rank>1):
- **Misses:** `de-free-lock` (generic lock/table; PostgreSQL doc, product ambiguity),
  `de-free-sortheap` (generic memory/manual; no English evidence signal), `de-free-copy`
  (COBOL German concept), `de-free-port` / `de-free-testing` / `de-free-properties` /
  `de-free-flatfile` (product-specific but no explicit product word; false PostgreSQL
  evidence for two of them).
- **Rank>1:** pufferpool 5, jcl-pgm 2, cobol-move 5, explain 5, isc 9, cics-perf 5,
  perform-varying 5, inspect 2, catalog 2, job 5, jobstart 3 — mostly cross-manual/
  section ranking after correct product scope.

## Regression analysis and conclusion

No set regressed: IBM/PostgreSQL/Spring/Chunking/mixed/cross were unchanged or improved
(German improvements did not remove any other hit). The two remaining false scopes
(`file`/`file data` → PostgreSQL for Spring Boot/Spring Batch questions) are
vocabulary-ambiguity failures. Fixing them by weakening `ProductEvidence` or adding
product-specific synonyms would risk the measured gains; they remain open with a
recommendation to require stronger evidence (e.g. heading/title phrase stats) before
hard-scoping.

**Decision: accepted** (evidence expansion + morphology + COBOL technical signal +
unscoped canonical rules).
