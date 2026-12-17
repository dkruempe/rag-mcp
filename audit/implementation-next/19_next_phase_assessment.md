# 19 — Next phase assessment (retrieval optimization phase 2)

Date: 2026-12-16. Branch `release-v0.3.0` with uncommitted phase-1 + phase-2 changes.
No commits, pushes, production data changes, rescans or destructive operations.

## 1. Final architecture assessment

The existing deterministic pipeline was extended in place; no second planner, runtime
agent, service, database, model or dependency was added.

- `QueryExpander`: evidence-only expansion (all glossary aliases as scope hints),
  German inflection/compound matching against existing rows, and opt-in unscoped
  canonical term append.
- `ProductScope`: PostgreSQL technical signals, uppercase COBOL statement keys, Db2
  LBAC/PL/SQL/access-plan/RESTORE/REORG terms, z/OS VTOC/LPA/binder/load-library/
  object-deck/coupling-facility/data-space/DD-statement terms.
- `SearchService`: `productEvidence` uses evidence-expanded tokens; scope decisions and
  reasons remain deterministic.
- `LuceneSearchIndex` / `HeadingTokenRerank`: English-only unscoped heading-token rerank
  for IBM and PostgreSQL candidates, separate from scoped IBM heading token/vector
  rerank; rejected experimental features remain opt-in flags and default off.
- `LuceneQueryFactory`: product-scoped HADR, PL/SQL cursor, CICS FILE-resource anchors.
- Eval capture instrumentation records expanded query, effective scope, scope reason,
  product evidence and top-hit provenance (eval-only; no MCP/wire contract change).

## 2. Final metrics (same corpus fingerprint `97313:6243:24178:a20a…ff464a`)

| Set | Baseline R@1/5/10/MRR | Final R@1/5/10/MRR | Scope FP baseline→final |
|---|---:|---:|---:|
| German 35 | .457/.629/.657/.5070 | **.486/.771/.800/.5756** | 3/35→2/35 |
| PostgreSQL 20 | .200/.300/.350/.2413 | **.450/.800/.900/.6044** | 0→0 |
| IBM unscoped 162 | .574/.741/.802/.6473 | **.735/.858/.901/.7828** | 0→0 |
| IBM scoped 162 | .796/.926/.969/.8523 | **.809/.938/.981/.8631** | explicit |
| Spring Boot 33 | .545/.879/.879/.6793 | .545/.879/.879/.6793 | 1/33 (pre-existing) |
| Spring Batch 23 | .913/.957/.957/.9217 | **.957/1.000/1.000/.9652** | 0→0 |
| Chunking 29 | .724/.862/.862/.7759 | **.724/.862/.897/.7802** | 0→0 |
| Mixed 20 | .850/.950/.950/.8875 | .850/.950/.950/.8875 | 0→0 |
| Cross-product 8 | .250/.500/.750/.3637 | **.250/.875/1.000/.4427** | 0→0 |
| **Holdout 240 (overlapping validation subset; not independent)** | **prior .767/.618** | **.621/.792/.850/.6945** | not tuned; 240/240 IDs also in dev sets |

Scope FP denominator: valid questions with a gold product (`labelledQuestions`); null-gold
questions are excluded and reported separately (`goldNullQuestions`), and explicit product
runs count as zero automatic scope FPs (`EvalReport.scope`). R@1/R@5/MRR were computed from
per-question ranks and are now serialized as `recallAt1`/`recallAt5` plus per-question
`effectiveProduct`/`scopeStrategy`/`scopeReason`.

Answerability (303 negative probes on IBM unscoped run; same request contract for
positives and negatives, recorded as `requestContract`):
- strict: negatives rejected 298/303 (FPR 1.7 %, CI 0.7–3.8 %; baseline 299/303, 1.3 %)
- all valid positives: 162; answerable all 144 (88.9 %, baseline 143/162, 88.3 %)
- positives with hit@10: 146 (baseline 130); answerable with hit 135 (baseline 126);
  TPR@hit10 92.5 % (baseline 96.9 %) because rank 6–10 hits are not in the top-5
  coverage window used by the gate; absolute answerable hits increased.
- no gate threshold or rule was changed.
- The calibrated OOF row is a refit on the current run's paired rows; the shipped classpath
  model is older (2026-10-30, 460 rows). The audit now states this provenance in `modelNote`.

Latency p95 (single-run, shared workstation; directional): German 204→187 ms,
PostgreSQL 180→154 ms, IBM unscoped 170→160 ms, IBM scoped 142→153 ms, Spring Boot
119→181 ms, Spring Batch 207→228 ms, chunking 270→326 ms, mixed 274→223 ms,
cross 439→380 ms, holdout 148 ms. No additional retrieval pass or model was introduced.

## 3. Regressions, rejected changes, and trade-offs

- **Rejected:** evidence top-product diversity (exp3). IBM +0.012 recall but rank shifts
  lowered MRR on German/PG/Spring Boot and mixed; flag default false.
- **Rejected:** CICS identifier heading rerank (exp7). IBM CICS ranks improved, but two
  valid chunking hits and one mixed hit moved 1→2; flag default false.
- **Corrected during development:** over-aggressive German stemmer matched the stopword
  `die` to `dienst` (adding `service`) and duplicate `buffer`; fixed with stopword
  filtering, safer suffix removal and phrase subsumption before acceptance.
- **Refined:** PostgreSQL heading rerank initially applied to scoped PG and combined
  with unscoped IBM rerank in a way that shifted one German query; final separates
  include-Ibm/include-Postgres and restricts unscoped rerank to English queries.
- **Remaining trade-off:** answerability TPR@hit10 decreases in percentage because
  recall now reaches more low-rank hits; FPR rises by one probe (1.3→1.7 %). Keep the
  conservative gate unchanged; revisit with support/annotation work.
- Spring Boot set has one pre-existing false scope (`batch-startup` mentions Spring
  Batch while the gold document is Spring Boot); unchanged and reported.

## 4. Deliverables and verification

Reports: `audit/implementation-next/15_retrieval_failure_analysis.md` … `19_next_phase_assessment.md`.
Experiment artifacts: `audit/implementation-next/phase2/{baseline,baseline-capture,exp1…exp12-final-combined,final-extra}`.

Verification in this session:
- `mvn -B -ntp verify`: **BUILD SUCCESS**, 2,066 tests, 0 failures/errors, 13 skipped,
  PMD check pass.
- Final validation-subset run: 240 questions, 0 invalid, same SHA `a7b26905…27e57a`,
  corpus fingerprint unchanged. All 240 IDs also occur in development sets (265 entries
  across 20 files); this is an overlapping internal validation subset, not an independent
  holdout (`scripts/check-eval-overlap.sh` reports the overlap; disjoint holdout backlog).
- Frontend unchanged in this phase; phase-1 checks remain valid (Playwright 45/45).
- `scripts/check-docs.sh`: OK (366 markdown files); `scripts/check-anchors.sh`: OK;
  `scripts/check-eval-fixtures.sh`: OK (40 sets, recursive incl. holdout; was 39 before
  the test-side holdout copy); `scripts/check-holdout.sh`: OK;
  `scripts/check-test-count.sh`: OK (2,066); `scripts/mcp-contract.sh`: OK (6 tools,
  manifest matches).

## 5. Remaining work / recommended next experiments

1. **German remaining misses** (7/35): protect against the two false PostgreSQL scopes
   (`file`/`file data`) using stronger phrase/heading evidence without weakening
   `CLEAR` scoping; consider product evidence from heading/title phrases (not body
   TF alone). Do not add synonyms for the remaining generic misses.
2. **PostgreSQL remaining misses:** `pg-sqlstate-23505` (shared SQLSTATE code) and
   `pg-log-statement`; require a safe context signal or document that shared error code
   questions remain ambiguous rather than hard-scoping them.
3. **IBM remaining 16 misses:** generic shared SQL and COBOL/z/OS paraphrases; next
   experiment should be contextual/phrase evidence or multi-product candidate coverage
   with measured MRR, not more single-word product signals.
4. **Answerability support:** expose/measure top-5 support and annotate FPR/TPR with
   independent review; keep the validation subset frozen and build a genuinely disjoint
   holdout (backlog — all current IDs occur in development sets).
5. **Operations:** no corpus mutation was done; PDF production rescan, retention apply,
   answer synthesis and `db2-zos` corpus enrichment remain blocked/unchanged as in
   phase 1.

**Bottom line:** all three workstreams improved dramatically on the fixed corpus while
preserving product separation, local-first architecture, explicit-filter behavior and
scoped retrieval. The IBM unscoped stretch target is met on the dev set (0.901/0.783),
and the overlapping 240-question validation subset improved to 0.850/0.694 without being
used for tuning. That subset is **not an independent holdout**: all 240 IDs also occur in
development sets (265 overlapping entries across 20 files); a disjoint holdout remains
backlog.
