# 00 — Current state (2026-12-16)

## Repository

| Item | Value |
|---|---|
| Branch | `release-v0.3.0` |
| HEAD before work | `aea408e7b76f62220c46e59bc04bad6fc60342fe` (same commit as `github/main`, tag `v0.3.0`) |
| Working tree before work | clean |
| Project version | `0.3.0` (`pom.xml`; `target/kb.jar` manifest/build info) |
| Corpus used for evaluation | isolated copy `/home/dominik/kb-impl-baseline` copied from `data/derby`, `data/lucene`, `data/models`; `./data` was not modified |
| Corpus fingerprint | `97313:6243:24178:a20a203e4d766e14b43cdd4652205a7e2607ff5d4b2bce9ef99d4d615dff464a` (6,243 documents, 97,313 chunks) |

No commits, pushes, branch switches or destructive corpus operations were performed. All
mutating work in this round is uncommitted source/docs/test changes in the working tree.

## Audit consolidation

The repository already contained completed remediation rounds (`audit/next-stage/`,
`audit/remediation/final-acceptance/`, `final-phase/`, `waves-2026-12-14/`). Their
already-implemented findings were treated as baseline, not re-implemented:

- product evidence layer + evidence soft boost (measured, default on);
- answerability v1/v2/strict/calibrated gate, negative probes, offset-exhaustive status;
- multi-query planner/fusion (opt-in, measured neutral-to-negative);
- evidence clusters, follow-ups, multi-product evidence contract;
- PDF schema v11/outline persistence, retention service (dry-run), job history/dashboard;
- schema v11 and the forward migration of `./data` (historical decision recorded in the
  wave report; `./data` was not opened in this round).

Open/partial items from those rounds were re-verified against the current source before
work: German unscoped retrieval (0.657/0.507), IBM unscoped below 0.90/0.75, DataFrame
`db2-zos` coverage codes-only, PDF production rescan blocked, retention apply blocked,
answer synthesis blocked (no local provider). Historical audit claims that were already
resolved were not added back to the finding register.

## Baseline verification in this session

| Check | Result |
|---|---|
| `mvn -B -ntp test` (before changes, from existing build) | baseline documented as 2,041 tests; final round runs below |
| `mvn -B -ntp -DskipTests package` | BUILD SUCCESS (jar 0.3.0 built from HEAD) |
| Baseline evals (hybrid, top-10, unscoped unless noted) | IBM scoped 0.969/0.852; IBM unscoped 0.802/0.651; Spring Boot 33 0.879/0.679; Spring Batch 23 0.957/0.922; chunking 29 0.862/0.776; German 35 0.657/0.507; cross-product 8 0.750/0.364; unscoped-20 0.950/0.888 |
| Answerability negatives (303 probes, IBM unscoped run) | 299/303 rejected, FPR 1.3 %; positives 143/162 answerable, TPR@hit10 96.9 % |
| Extra product sets baseline | PostgreSQL 0.350/0.241; Docker 0.950/0.727; Kubernetes 1.000/0.772; Maven 0.750/0.529; Gradle 0.900/0.475; JUnit 0.700/0.512; TypeScript 0.900/0.792; Clean Code 0.650/0.607 |

Baseline reports are under `audit/implementation-next/baseline-evals/` and
`baseline-evals-extra/`.

## Version and CI consistency

- `pom.xml` is `0.3.0`, matching the `v0.3.0` tag and the Homebrew/release inputs.
- `.github/workflows/release.yml` derives the version from `pom.xml` and refuses a tag
  mismatch; `scripts/package-release.sh` does the same when called without an explicit
  version.
- CI's `0.2.0`/`0.2.1` installer archives are deliberate upgrade/uninstall test fixtures,
  not a version claim about the current build; `install/rag-mcp version` prints both the
  installed fixture version and the jar's manifest version.
- One stale example was fixed: the CI server-manifest step now derives the version from
  `pom.xml` instead of hardcoding `0.2.0`.
