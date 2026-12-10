# Contributing

Thanks for taking a look. `kb` is a single-Java application (Java 21, Spring Boot,
Derby/H2, Lucene, MCP). The existing web UI is hand-written and server-rendered; a
React/TypeScript/Vite workspace under `frontend/` is served at `/ui` when the jar is built
with `-Pfrontend`. This file covers the local loop and the checks a pull request has to
pass.
[`AGENTS.md`](AGENTS.md) holds the deeper engineering rules (runtime modes, ingestion,
PDF specifics, search invariants); when this file and `AGENTS.md` disagree, `AGENTS.md`
wins.

## Prerequisites

- JDK 21 (`java -version`)
- Maven 3.9+ (no wrapper; the repository does not ship one)
- Python 3 only for the documentation checks
- Node.js 24 LTS (`frontend/.nvmrc`) and npm 11 for frontend work
- Optional: Docker, only if you want to build the image locally

## Build and test

```bash
mvn -B -ntp test                     # full suite
mvn -B -ntp -Dtest=LuceneSearchIndexTest test
mvn -B -ntp -Dtest=LuceneSearchIndexTest#searchesIdentifiersAndFiltersByProduct test
mvn -B -ntp verify                   # tests + PMD + target/kb.jar
mvn -B -ntp -DskipTests package && bash install/tests/run.sh  # installer tests
mvn -B -ntp -Pfrontend -DskipTests package  # jar including the React bundle
scripts/package-release.sh 0.2.0     # release tarball + checksum

cd frontend
npm ci
npm run check          # typecheck, lint, Vitest, Vite build
npm run test:e2e       # Playwright against the packaged jar (port 18080)
```

After `npm ci` and the Playwright browser are installed, the Java and browser tests run
without network. Test suites that need real IBM PDFs
(`data/ibm/...`), the ONNX models (`data/models/...`) or an existing Lucene index skip
themselves; that is expected on a fresh checkout and in most CI runs. The opt-in audit
tests (`PdfFooterAuditTest`, `CorpusCatalogChunkingAuditTest`,
`SqlCodeReachabilityAuditTest`, `TableIntentLabelTest`) are documented in
[`AGENTS.md`](AGENTS.md#build-and-test) and never run by default.

## Checks that CI runs

| Check | Local command |
|---|---|
| Tests + jar | `mvn -B -ntp verify` |
| Static analysis (PMD 7) | `mvn -B -ntp -DskipTests pmd:check` |
| Frontend typecheck, lint, unit tests, build | `cd frontend && npm run check` |
| Frontend E2E against the packaged jar | `cd frontend && npm run test:e2e` |
| Documented test count matches Surefire | `scripts/check-test-count.sh` |
| Documentation structure, links, front matter | `scripts/check-docs.sh` |
| Documentation anchors (`file.md#heading`) | `scripts/check-anchors.sh` |
| Eval question sets identical in both copies | `scripts/check-eval-fixtures.sh` |
| Bash scripts | `shellcheck --severity=error <scripts install/rag-mcp install/tests/run.sh>` |
| Installer, update, backup, uninstall | `bash install/tests/run.sh` |
| Release archive and formula | `scripts/package-release.sh <version>` + `ruby -c Formula/rag-mcp.rb` |
| Workflows | `actionlint` |
| Image build + container smoke | `docker build -t kb:ci .` and `docker run --rm kb:ci --kb.mode=init` |

Run the three documentation scripts before every commit that touches Markdown; all three
take under a second and need no network.

## What belongs in the repository — and what does not

Never commit runtime data or third-party text:

- `data/` (Derby/H2, Lucene, raw documents, models, logs, eval reports)
- `data/models/*.onnx` and tokenizers
- IBM PDFs/manuals and any other `licenseTag: IBM_COPYRIGHT` material
- `hs_err_pid*.log`, `derby.log`, heap dumps

`.gitignore` covers these paths. `documents/` only contains its README; local PDFs stay
there and are mounted read-only into the container.

## Code and commit conventions

- Keep the change small and local. No drive-by refactors or reformatting of untouched
  files.
- Commit subjects use the prefixes already in the history: `feat`, `fix`, `perf`, `docs`,
  `build`, `ci`, `test`, `refactor`, `chore`; scope in parentheses, e.g.
  `fix(pdf): keep table columns for merged cells`.
- Behavior changes come with a test. Ranking changes come with a measurement against the
  gold set (numbers in the commit message or plan).
- Parallel streams use one git worktree per stream; never two writers in one working
  tree.

## Documentation rules

The single hub is [`docs/README.md`](docs/README.md). Every document under `docs/` must be
linked from the hub or from the README of its folder, carry front matter
(`status`, `updated`, `supersedes`) and use the naming rules from
[`AGENTS.md`](AGENTS.md#documentation). Living reference docs are English; dated plans,
reviews and reports stay German as the original engineering log.

## Releases

The version lives in `pom.xml` and nowhere else (the MCP server info, eval reports and
snapshots read it from the build). To publish:

1. Set the release version in `pom.xml` (no `-SNAPSHOT`).
2. Move the `Unreleased` section of [`CHANGELOG.md`](CHANGELOG.md) to the new version.
3. Commit, then tag `vX.Y.Z` and push the tag.

The `Release` workflow refuses tags that do not match `pom.xml`, runs the full build and
publishes `kb.jar`, the installer tarball, both SHA-256 files and the Homebrew formula
with generated notes. Before publishing it smoke-installs the archive and starts it; after
publishing it downloads the release asset again and repeats the start/health check. The
test-count gate is part of the release job.

## Branch policy

- `main` is the public branch and is protected: the `docs` and `build` jobs must be green.
- The `deploy` branch and everything under `.gitea/` belong to the internal Gitea
  instance. They are never merged into `main` and never pushed to GitHub.

## Security

Do not open a public issue for a vulnerability; see [`SECURITY.md`](SECURITY.md).
