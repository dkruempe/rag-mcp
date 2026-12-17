# 11 — Test report

All commands were run in this session from `/home/dominik/rag-mcp` unless stated.

| Check | Command | Result |
|---|---|---|
| Full Maven verify (tests + PMD 7.17) | `mvn -B -ntp verify` | **BUILD SUCCESS**; 2,061 tests, 0 failures, 0 errors, 13 skipped; PMD check passed (2,427 non-gating warnings) |
| Test-count gate | `scripts/check-test-count.sh` | **OK** (2,061 tests; README.md and AGENTS.md agree) |
| Docs structure/front matter | `scripts/check-docs.sh` | **OK** (236 markdown files) |
| Anchors | `scripts/check-anchors.sh` | **OK** (16 linked files, 445 anchors) |
| Eval fixtures sync | `scripts/check-eval-fixtures.sh` | **OK** (39 YAML sets identical in both copies) |
| Holdout integrity | `scripts/check-holdout.sh` | **OK** (`questions-holdout.yaml` SHA unchanged) |
| MCP live contract | `scripts/mcp-contract.sh` | **OK** (6 default tools, annotations, manifest matches `mcp-tools.json`) |
| Frontend typecheck | `npm run typecheck` (frontend) | **PASS** |
| Frontend lint | `npm run lint` | **PASS** |
| Frontend unit tests | `npm test` (Vitest) | **10/10 PASS** |
| Frontend build | `npm run build` | **PASS** (Vite production bundle) |
| Playwright E2E (full suite, packaged jar with frontend) | `npm run test:e2e` | **45/45 PASS**, including 2 new search scope tests and 6 axe routes; 1.3 min |
| Packaging with frontend profile | `mvn -B -ntp -Pfrontend -Dfrontend.npm.skip=true -DskipTests package` | **BUILD SUCCESS**; jar contains updated React bundle |

## New / updated tests

- `ProductScopeTest`: concrete Db2 platform phrases, `SQLSTATE` non-scoping, other
  indexed products, Testcontainers+JUnit multi-product.
- `QueryPlannerTest`: platforms/versions/document types/troubleshoot/scope strategy,
  platform comparison, German detection consistency.
- `SearchServiceTest`: scope strategy/reason, concrete Db2 mismatch, offset-independent
  mismatch verdict; updated ambiguous-product and off-corpus fixtures.
- `SearchFilterServiceTest`: expanded default product list.
- `KbToolCatalogContractTest`: scope fields/plan hints, partial multi-product symmetry,
  explicit filter precedence, platform warning single occurrence, malformed args,
  structured-only document read.
- `FollowUpsTest`: mismatch/product-hint classification, duplicate collapse, cap
  priority.
- `EvidenceClustersTest`: percentage claims, leaf-heading cross-prefix comparison,
  differing-peer conflict type.
- `SearchPageControllerTest`: `mode=auto` default and explicit acceptance.
- `frontend/tests/e2e/search.spec.ts`: auto mode default + effective scope display;
  explicit product scope display.

## Not run / limitations

- No real screen-reader session; axe + keyboard/responsive E2E were used.
- No RSS/heap soak, no Docker image build, no installer suite, no production corpus
  mutation/rescan/retention apply.
- E2E ran against an isolated empty-home demo server (mock document fixtures for
  search), not the 97k-chunk evaluation corpus.
- PMD reports 2,427 existing/introduced warnings but zero priority 1–2 violations
  (gate passed).
