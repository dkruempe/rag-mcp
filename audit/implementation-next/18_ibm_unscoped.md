# 18 — IBM unscoped retrieval (workstream 3)

Corpus: `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a`.
Dataset: `src/main/resources/eval/questions-ibm.yaml`, 162 questions (`db2-luw` 53,
`cics` 43, `cobol` 32, `zos` 32, `db2-zos` 2; two questions where DB2 platform split
applies), `hybrid`, top-10, `--kb.eval.ignore-product=true`; scoped control with the
question product.

## Baseline

| Scope | n | R@1 | R@5 | R@10 | MRR@10 | p95 ms | scope FP |
|---|---:|---:|---:|---:|---:|---:|---:|
| Unscoped | 162 | 0.574 | 0.741 | 0.802 | 0.6473 | 170 | 0/162 |
| Scoped | 162 | 0.796 | 0.926 | 0.969 | 0.8523 | 142 | explicit |

Failure taxonomy:

- **36 product-signal failures** (16 misses + 20 rank>1): 35/36 questions named no
  product; 13 Db2, 12 COBOL, 3 z/OS misses. Generic SQL stems (truncate, savepoint,
  create index, merge, lock table) are genuinely shared with PostgreSQL; technical
  vocabulary (COBOL uppercase statements, Db2 LBAC/PL/SQL/access plan, z/OS
  VTOC/LPA/load library/object deck/binder/coupling facility/data spaces/DD statement)
  was missing from `ProductScope`.
- **19 same-manual section mapping errors:** heading token/vector rerank active only
  in scoped mode; unscoped ranking lacked it; identifier queries (`EXEC CICS LINK` etc.)
  skipped heading rerank; MMR/per-document cap hid the expected section.
- **14 within-product wrong-manual errors:** reference vs guide/manual selection.
- **Query expansion/German paraphrases:** product-scoped canonical rules (truncate
  table, savepoint, listagg, nested cobol programs) did not fire unscoped; German
  inflection/compound gaps.

## Experiments

### Experiment 6 — unscoped canonical term append

Existing product-scoped canonical rules append their canonical term without filtering
when no product is named (`kb.search.unscoped-canonical-rules-enabled`, default true).

IBM unscoped: R@1 .580→.593, R@5 .741→.753, R@10 .802→.815, MRR .650→.662; scoped
unchanged .969/.855; PostgreSQL .50→.80 R@10; German .743→.771 R@10; chunking
.862→.897. Fixed `cobol-nat-nested-programs` (0→1) and `db2-sql-listagg` (0→1) without
regression. **Accepted.**

### Experiment 7 — CICS `EXEC CICS` identifier heading rerank (rejected for default)

Allowing heading-token rerank for CICS queries carrying `EXEC CICS` identifiers improved
IBM scoped MRR .855→.866 and unscoped .650→.660 (`cics-channels-link-xctl` 3→1,
`cics-getmain-shared` 2→1, `cics-link-commarea-migrate` 2→1), but it also demoted two
valid chunking hits (rank 1→2: `chunk-cics-link-commarea`, `chunk-cics-return-commarea`)
and one mixed-set hit (1→2), causing chunking MRR .782→.746 and mixed MRR .888→.863.
The heading rerank prefers a different valid CICS section; this is an explained but
undesired regression. **Rejected as default**; the flag
`kb.search.cics-identifier-heading-rerank-enabled` remains opt-in (false).

### Experiment 8 — technical product vocabulary signals

`ProductScope` extended with:
- uppercase COBOL statement keys (`INSPECT`, `EVALUATE`, `INITIALIZE`, `PERFORM`,
  `UNSTRING`, `GOBACK`, `COMPUTE`, `PICTURE`, `DECLARATIVES`, `MOVE`, `SORT`, `CALL`,
  `STRING`, `SEARCH`, `COPY`) — case-sensitive so lower-case English prose is untouched;
- Db2 (`lbac`, `pl/sql`, `plsql`);
- z/OS (`vtoc`, `volume table of contents`, `link pack area`, `lpa`, `load library`,
  `object deck`, `binder`, `coupling facility`, `data spaces`, `z/arch...`,
  `dd statement`).

| Set | R@1 | R@5 | R@10 | MRR@10 | scope FP | Decision |
|---|---:|---:|---:|---:|---:|---|
| IBM unscoped exp8 | 0.673 | 0.796 | **0.840** | **0.7225** | 0/162 | **Accept** |
| IBM scoped | 0.802 | 0.926 | 0.969 | 0.8554 | explicit | unchanged |
| German | 0.514 | 0.743 | 0.771 | 0.5841 | 2/35 | improved |
| PostgreSQL/Spring/Batch/Chunking/mixed/cross | unchanged | unchanged | unchanged | unchanged | 0 | unchanged |

Fixes: `cobol-ident-evaluate/sort` (0→1), Db2 LBAC (0→1), PL/SQL exception (2→1),
z/OS `jcl-disp`/`load-library`/`binder-message-exit` (0→1), plus rank improvements
(INITIALIZE/CALL/PICTURE/etc.).

### Experiment 5 (refined) — unscoped IBM heading-token rerank

English-only unscoped heading-token rerank fixed rank>1 cases (`cics-async-start-retrieve`
8→1, `cics-db2-attachment-tuning` 4→1, `db2-sql-json-value` 3→1, `db2-ha-history-status`
3→1, `zos-vsam` 9→1, `zos-object-deck` 10→1, `zos-cf-encryption` 7→1, etc.), while
scoped queries kept heading token+vector rerank. Initial broad application caused one
German rank shift (`de-free-catalog` 1→2); the accepted final version gates unscoped
rerank to English queries and separates IBM/PG flags with explicit include booleans.
Combined IBM unscoped became .852/.757 vs .802/.647.

### Experiment 11 — additional technical signals

Added `vsam file`, `figurative constants`, `else clause` (COBOL); `access plan`,
`restore (a) database`, `reorganize` (Db2). IBM unscoped R@10 .852→.883, MRR .757→.773,
R@1 .716→.728; IBM scoped unchanged. **Accepted.**

### Experiment 12 — product-scoped section anchors

`LuceneQueryFactory` product-scoped anchors added:
- Db2: HADR → title `data recovery and high availability` + heading
  `high availability disaster recovery`; PL/SQL + cursor → title `sql procedural
  languages` + heading `opening a cursor`;
- CICS: define + file → title `resource reference` + heading `file resources`;
- Db2 RESTORE DATABASE regex accepts `restore a database`.

These fixed the three remaining scoped misses (`cics-define-file`, `db2-ha-hadr`,
`db2-plsql-cursor`) and `db2-cmd-restore` unscoped.

## Final results (exp12)

R@1/R@5/MRR were computed from per-question ranks; `EvalReport` now serializes them as
`recallAt1`/`recallAt5` and records per-question scope fields plus the scope summary.

| Metric | Baseline unscoped | Final unscoped | Final scoped |
|---|---:|---:|---:|
| R@1 | 0.574 | **0.735** | 0.809 |
| R@5 | 0.741 | **0.858** | 0.938 |
| R@10 | 0.802 | **0.901** | **0.981** |
| MRR@10 | 0.6473 | **0.7828** | **0.8631** |
| scope FP | 0/162 | **0/162** | n/a explicit |
| p95 latency | 170 ms | 160 ms | 153 ms |

Target check: IBM unscoped **Recall@10 ≥ 0.90 and MRR@10 ≥ 0.75 reached**
(0.901 / 0.783). Scoped IBM did not regress; it improved .969/.852 → .981/.863.
Other sets: Spring Boot .879/.679 unchanged, Spring Batch 1.000/.965 (improved),
chunking .897/.780 (improved), mixed .950/.888 unchanged, cross-product 1.000/.443
(improved). The 240-question validation subset confirmed once at **0.850/0.694**
(prior recorded 0.767/0.618). It is an overlapping internal validation subset, not an
independent holdout: all 240 IDs also occur in development sets (see
`scripts/check-eval-overlap.sh`).

Remaining IBM unscoped misses (16): generic shared SQL (`lock table`, `merge`,
`truncate`, `create index`, `savepoint`, `rename`) and product-neutral COBOL/z/OS
paraphrases (`binary-search`, `declaratives`, `inline-perform`, `redefines`,
`changing-case`, `share-data`, `VSAM` definition, German dataset naming). They require
phrase/context product evidence or multi-product evidence; adding single generic words
to `ProductScope` would create false product matches and was rejected.

Answerability note: strict gate thresholds unchanged; negative probes 298/303 rejected
(FPR 1.7 %, CI 0.7–3.8 %) vs baseline 299/303 (1.3 %); answerable-with-hit absolute
count increased 126→135, TPR@hit10 96.9→92.5 % because recall@10 gained hits at
ranks 6–10 that the top-5 coverage gate does not see. The gate was not weakened.

## Decision

**Accepted.** IBM unscoped and scoped improved with no cross-set regression; the CICS
identifier-heading experiment was rejected and left opt-in.
