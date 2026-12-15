# RAG-MCP remediation report — 2026-12-13

**Scope:** the confirmed findings of `audit/next-stage/` (W0–W4).
**Working tree:** `feat/gui-ux-overhaul` at `2b92c9c` plus the changes listed below.
No commit, no push, no mutation of `./data` (read-only `status`/`doctor`/`verify-backup`
and one backup to an external directory).

**Honest summary:** W0 (Trust & Contract) is implemented and verified. W1 is partially
implemented: the German alias, effective scope and platform warning are fixed, the
unscoped path improved measurably but did **not** reach the 0.90/0.75 target, and
multi-product evidence is available at the MCP layer. W2, W3 and most of W4 are **not
delivered**; they are listed with their status at the end. No unrun test or unmeasured
claim is marked PASS.

---

## 1. Baseline (before changes)

| Check | Result |
|---|---|
| `mvn -B -ntp -DskipTests package` | BUILD SUCCESS |
| `mvn -B -ntp test` | 1904 tests, 0 failures, 12 skipped |
| `status` (read-only) | READY, 6 243 documents, 97 313 chunks, fingerprint `97313:6243:24178:a20a203e…ff464a`, Lucene generation 548, 10 segments |
| IBM 162 hybrid unscoped (`--kb.eval.ignore-product=true`) | Recall@10 0.728, MRR@10 0.546, p95 145 ms |
| Negative probes (old set) | 300 probes; the anchor verification found 23 stale/colliding anchors |

The next-stage numbers were reproduced for the corpus and the IBM unscoped path.

---

## 2. W0 — Trust & Contract

### W0-1 MCP contract — DONE

- `SearchResult` now carries `effectiveProduct`/`effectiveVersion`, set from the scope
  retrieval actually applied (including auto-scope).
- `kb_search` returns `answerability_status`, `effective_product`, `effective_version`
  and computes `platform_ambiguous` from the effective scope/hits.
- One error envelope for every tool: `error` (stable), `code` (alias), `message`,
  `details` (also flattened for old clients).
- `lang` is validated by the server, not the JSON schema: a non-`en` value returns
  `unsupported_language` with `details.supported: ["en"]`.
- `kb_get_document` returns `section_overview`, `available_section_ordinals` and the
  real `valid_section_range`; `unknown_section` names the stored ordinals instead of a
  dense `0..n-1` range.
- `kb_list_sources` returns a `products` list per source (new
  `DocumentRepository.findProductsBySource`).

**Evidence:** `KbToolCatalogContractTest` (79 tests, including new contract tests),
`scripts/mcp-contract.sh` PASS with the six tools and all four hints.

### W0-2 Token budget — DONE (measured)

- `format=structured|text|both` (default `structured`), `profile=brief|full` (default
  `brief`), `diagnostics=false`, `include_highlights=false`.
- `brief` drops per-hit score/rank fields, `uri`, build/provenance and timings while
  keeping `id`, `doc_id`, `title`, `product`, `version`, `snippet`, `heading_path`,
  `chunk_kind`, `section_ordinal`, `lines`, `pages`, `citation`.
- `kb_stats detail=brief` is the default; `detail=full` keeps the operator view.
- Tool descriptions shortened and titles removed; long guidance moved into the tool
  description text that remains.

**Measured on the wire** (same corpus fingerprint, `top_k=8`):

| Item | Before | After |
|---|---:|---:|
| `tools/list` | 13 145 chars | **5 917 chars** |
| `kb_search top_k=8` | 13 091 chars | **6 444 chars** |

Both inside the acceptance budgets (6 000 / 6 500). `kb_search` still carries the
citation essentials above. Unit guards: `toolListStaysInsideTheContextBudget`,
`defaultSearchPayloadStaysInsideTheAgentBudget`.

### W0-3 Evaluation validity — DONE (second annotator open)

- Categories extended: `off-corpus`, `near-miss`, `ambiguous`, `wrong-product`,
  `insufficient-evidence`; German is the `lang` axis.
- The 300-probe set was re-verified against the active index. 23 anchors had become
  valid because the corpus grew (PostgreSQL, Docker, Gradle, TypeScript, Kubernetes,
  …); those probes were **replaced**, not relabelled, and three `wrong-product` probes
  were added. The set is now **303 probes**.
- `-Dkb.verify.probes=true` on the active index: **303 probes, 0 anchor matches**.
- `answerability.json` now includes Wilson 95 % intervals for FPR/TPR, `byKind`,
  `byLang`, `byProduct`, and `supportAt1`/`supportAt5` (deterministic proxy = gate
  answerable among positive rows with a hit).
- Measured on the active corpus (IBM 162 gold set + 303 negatives):
  Recall@10 0.969 / MRR@10 0.852 (scoped, unchanged), FPR **2.31 %** (CI 1.12–4.69 %),
  TPR **93.63 %** (CI 88.67–96.5 %), support@1 0.926, support@5 0.936.
  By kind: off-corpus 4.62 %, near-miss 0.59 %, wrong-product 0 %. The seven residual
  false positives are gate errors (wrong top passage), not in-corpus mislabels: the
  anchor verification is clean for all 303 probes.
- Review package: `audit/remediation/answerability-review-100.csv` (100 deterministic
  questions across 16 products) plus the pre-registered rubric in
  `audit/remediation/answerability-review.md`, scored with `scripts/pi-kappa.py`.
  **Open:** no independent second reviewer, so no κ is reported.

### W0-4 Backup and disaster recovery — DONE

- Full bundle created outside `./data`:
  `/home/dominik/kb-backups/kb-2026-12-13T212111Z` (2.1 GB).
- `verify-backup`: `format=kb-full-backup/v1`, schema 10, documents 6 243,
  rawFiles 11 700, **OK**.
- Restore drill into a temporary home: database readable (6 243 / 97 313), Lucene
  rebuild complete (97 313 chunks), `status` **READY**; temporary home removed.
- `doctor` reports backup age via `kb.backup-root` (`KB_BACKUP_ROOT`): with the external
  root it printed `INFO [backup-current] Latest manifest backup is 0 day(s) old`;
  without a manifest bundle it reports `backup-missing`, and above seven days
  `backup-stale`.
- Schedule/retention/storage documented in `docs/BACKUP.md`.

### W0-5 Health and shutdown — DONE

- New `/live` (process-only liveness) and `/ready` (store/index consistency, no ANN
  probe; 503 only on DOWN). `/actuator/health` stays the detailed diagnostic endpoint.
- `FrontendRouteFilter` no longer swallows `/live`/`/ready` as SPA 404s (found and
  fixed during live verification).
- Docker and Compose healthchecks use `/live`; `spring.lifecycle.timeout-per-shutdown-phase`
  is `20s` (`KB_SHUTDOWN_TIMEOUT`); Compose keeps a 30 s grace period.
- Measured: `/live` p50 7.8 ms, **p95 15.2 ms**, max 18.6 ms with 8 concurrent clients;
  a normal SIGTERM stopped the served process in **< 1 s**.
- No false positive: `/ready` returned `READY` with the real store/index check.

### W0-6 Documentation truth — DONE

Corrected the seven deviations and documented the new contract:

- answerability default `strict` (`docs/CONFIGURATION.md`, AGENTS);
- retention is **not implemented** (`AGENTS.md`, `docs/OPERATIONS.md`,
  `docs/USAGE.md` now say so without fictional flags);
- active corpus/fingerprint `97 313 / 6 243 / a20a…` (snapshot kept and marked not
  comparable);
- six default tools (`docs/ARCHITECTURE.md` now includes `kb_list_documents`);
- 300 → 303 probe description (AGENTS and the probe header);
- `lang=de` → `unsupported_language` (`docs/SEARCH.md`);
- `kb_list_sources` product list (`docs/MCP-TOOLS.md`).

`docs/MCP-TOOLS.md` documents the response profile, error envelope, effective scope and
section overview; `docs/OPERATIONS.md`/`DOCKER.md` document `/live` and `/ready`.

**Gate evidence:** `check-docs.sh` OK (133 files), `check-anchors.sh` OK,
`check-test-count.sh` OK (1921), `check-eval-fixtures.sh` OK (38 sets).

---

## 3. W1 — Retrieval trust

| Item | Status | Evidence / result |
|---|---|---|
| W1-1 auto-scope / unscoped | **PARTIAL** | Extended detection (SQLCODE, SYSCAT, CSECT/DSECT, DFH, COMMAREA, JCL/RACF, …) and an empty-scope fallback. IBM 162 unscoped: 0.728/0.546 → **0.747/0.565** (p95 153 ms). Target 0.90/0.75 **not met**; 111 of 162 questions are genuinely product-neutral, so a higher score needs a measured corpus-statistics prior, not more name patterns. |
| W1-2 Db2 platforms | **PARTIAL** | `effective_product`/`platform_ambiguous` are now correct from the effective scope; generic `db2` still means both platforms and warns. The z/OS corpus remains one Codes book; the safe “codes-only” labelling is documented, the ingestion decision is a product decision. |
| W1-3 German | **DONE (fixture + live)** | `gesperrt → lock` (old `locked` seed deleted on startup), `Sperre → lock`; `QueryExpanderTest` and the seed comment updated. Live on the audit home: unscoped “Tabelle ist gesperrt, was tun?” now returns PostgreSQL **LOCK** (no Home-Assistant lock page) with `product_ambiguous=true` and candidates `postgresql, home-assistant`; with `product=db2` the top hit is the Db2 SQL Reference **LOCK TABLE** page. That is the “clear ambiguity” branch of the acceptance, not the “Db2 unscoped” branch. |
| W1-4 multi-product | **PARTIAL (MCP)** | Live “How does Spring Batch write to a Db2 table?” returns `multi_product=true`, `sub_questions_covered=2`, two scoped sub-questions (spring-batch, db2) each with evidence, and `answerability_status=partial_evidence` (the strict gate still says insufficient for the full question). The core evaluator/ranking is unchanged, so this is an agent-facing layer, not a measured retrieval improvement. |
| W1-5 duplicates / boilerplate | **NOT DONE** | No corpus mutation; report/cleanup requires a separate review and a full rescan. |
| W1-6 holdout / gates | **PARTIAL** | `scripts/eval-gate.sh` exists; per-product frozen holdouts are not added. |

The W1-1 target remains open and is the main retrieval debt.

---

## 4. W2 / W3 / W4

| Wave | Status |
|---|---|
| W2 query planner, multi-query, clusters, conflicts, follow-ups, section navigation | **NOT DONE** (only the section overview from W0-1 is delivered) |
| W3 optional answer synthesis, provider, verifier, `kb_answer` | **NOT DONE** (no provider; deliberately not faked) |
| W4-1 concurrency limit / 429 / bounded queue | **NOT DONE** |
| W4-2 retention | **NOT DONE**; documentation now truthful (not implemented) |
| W4-3 doctor text lint | **DONE** — default off (`kb.doctor.text-lint-enabled=false`); default doctor is no longer 163 s. Opt in for a maintenance run. |
| W4-4 PDF outline/page persistence, segment merge | **NOT DONE** |
| W4-5 unified job history | **NOT DONE** |
| W4-6 backup/health in dashboard | **NOT DONE** (doctor has backup age; dashboard does not) |

No W2/W3/W4 item is marked PASS without evidence.

---

## 5. Verification commands (this session)

```bash
mvn -B -ntp test                                  # 1921 tests, 0 failures, 12 skipped
mvn -B -ntp -DskipTests package                   # target/kb.jar
scripts/mcp-contract.sh                           # six tools + hints, PASS
scripts/check-docs.sh && scripts/check-anchors.sh \
  && scripts/check-test-count.sh && scripts/check-eval-fixtures.sh
KB_HOME=./data java -jar target/kb.jar --kb.mode=status    # READY
KB_HOME=./data KB_BACKUP_ROOT=/home/dominik/kb-backups \
  java -jar target/kb.jar --kb.mode=doctor         # backup-current, lint skipped
bash scripts/kb-backup.sh                          # full + verify
bash scripts/kb-verify-restore.sh <bundle>         # READY after rebuild
KB_HOME=/home/dominik/kb-audit-home \
  mvn -Dtest=AnswerabilityProbeVerificationTest -Dkb.verify.probes=true test
```

Measured live wire (audit-home serve, port 18181): `tools/list` 5 917 chars,
`kb_search top_k=8` 6 444 chars, `/live` p95 15.2 ms under 8 clients,
`effective_product=db2`, `answerability_status=answerable`.

---

## 6. Remaining risks

1. **W1-1 target not reached** (0.747/0.565 vs 0.90/0.75). The next step is a measured
   corpus-statistics product prior, not more keyword patterns.
2. **No independent second annotator**, so no κ. The review package is ready.
3. **`db2-zos` is codes-only**; generic Db2 questions can still surface the codes book.
   The platform warning is visible, but the corpus decision is open.
4. **W2/W3 not delivered**; `kb_answer` does not exist, by design.
5. **Duplicates/boilerplate** are unchanged; a rescan needs a maintenance window and a
   new fingerprint.
6. **Backup scheduling is documented, not installed.** The verified bundle is external
   (`/home/dominik/kb-backups`); wire `KB_BACKUP_ROOT` into the operator routine.

---

## 7. Changed files (main)

- `mcp/KbToolCatalog.java`, `domain/SearchResult.java`, `search/SearchService.java`,
  `search/DocumentService.java`, `search/ProductScope.java`,
  `store/DocumentRepository.java`, `store/jdbc/JdbcDocumentRepository.java`,
  `web/HealthEndpoints.java`, `web/FrontendRouteFilter.java`,
  `config/ConfigDiagnostics.java`, `config/KbProperties.java`, `config/ModeRunner` (no),
  `resources/application.yml`, `resources/db/seed-term-alias.sql`.
- Tests: `KbToolCatalogContractTest`, `SearchServiceTest`, `ProductScopeTest`,
  `QueryExpanderTest`, `DocumentServiceTest`, `ConfigDiagnosticsTest`,
  `HealthEndpointsTest`, `FrontendRouteFilterTest`, `ModeRunnerTest`,
  `AnswerabilityProbeLoaderTest`.
- Data/docs: `answerability-negatives.yaml` (both copies), `docs/MCP-TOOLS.md`,
  `docs/SEARCH.md`, `docs/OPERATIONS.md`, `docs/USAGE.md`, `docs/DOCKER.md`,
  `docs/BACKUP.md`, `docs/CONFIGURATION.md`, `docs/ARCHITECTURE.md`, `docs/PDF-QUALITY.md`,
  `AGENTS.md`, `README.md`, `audit/remediation/`.
