---
status: active
updated: 2026-12-12
supersedes: []
---

# Frontend development

RAG-MCP serves a React/TypeScript application at the existing UI routes. Spring Boot remains
the only runtime process; the React bundle is built by Vite and copied into `target/kb.jar`.
The detailed feature matrix lives in
[plans/2026-12-09-react-ui-migration.md](plans/2026-12-09-react-ui-migration.md).

## 1. Runtime and route model

```
Development                         Production
───────────                         ──────────
Vite dev server (5173)  ──proxy──▶  Spring Boot 8080
React source                        frontend/dist
Vitest / Playwright                 copied to target/classes/static/ui
                                    packaged in target/kb.jar
```

| Route | Owner |
|---|---|
| `/`, `/dashboard`, `/search`, `/documents`, `/status` | React Router |
| `/document/{id}`, `/document/{id}/source`, `/document/{id}/pdf/view` | React Router |
| `/admin`, `/admin/login`, `/admin/jobs`, `/admin/sources`, `/admin/documents`, `/admin/backups`, `/admin/import`, `/admin/evals`, `/admin/settings` | React Router + Spring session |
| `/api/**` | Spring JSON API |
| `/document/{id}/pdf`, `/pdf/page/**`, `/asset`, `/source/raw` | Spring technical endpoints |
| `/assets/**`, `/ui/**` | static React bundle |
| `/mcp`, `/oauth`, `/actuator` | unchanged technical endpoints |

`FrontendRouteFilter` forwards extension-less GETs for the React routes to
`/ui/index.html`. Technical endpoints, APIs, assets, MCP, OAuth and actuator are excluded.
`kb.ui.enabled=true` is the default. The old renderers are only reachable with
`kb.ui.enabled=false`; that path exists solely for the legacy controller tests and is not a
supported user interface.

## 2. Frontend structure

```
frontend/src/
  app/          App, router, AuthProvider, RequireAdmin, error boundary, title manager
  api/          client, public API, admin API, auth API
  components/
    layout/     AppShell, AdminShell, SiteHeader, PageHeader
    navigation/ Tabs, Pagination
    forms/      SelectField, TextAreaField, CheckboxField
    tables/     DataTable, MetricCard, KeyValueList, ChunkBody
    feedback/   ConfirmDialog, CopyButton
    ui/         Button, Card, Callout, Dialog, DataTable, StatusBadge, TextField,
                Toast, Loading/Empty/Error, ProgressBar
  features/
    dashboard/ search/ documents/ document-viewer/ status/ auth/
    admin/      overview, jobs, sources, documents, backups, import, evals, settings
  hooks/        useApi, usePolling, useDebouncedValue, useTheme
  styles/       tokens.css, global.css, app.css
  types/        typed API contracts
  tests/        unit (Vitest/RTL/axe), e2e (Playwright)
```

No UI kit, CSS framework or icon package is used. `react-router-dom` and `yaml` (parsing the
eval-set editor) are the only additional runtime dependencies. Components use the shared
tokens in `frontend/src/styles/tokens.css`.

## 3. Authentication and CSRF

- Session authentication stays in Spring Security. The session cookie is HttpOnly.
- `GET /api/auth/session` returns the authenticated user, roles and `adminEnabled`.
- `GET /api/csrf` returns the token, header name and parameter name. The token is kept in
  memory only; it is never written to `localStorage` or `sessionStorage`.
- Every mutating `apiRequest` sends the token in `X-CSRF-TOKEN`.
- Login posts form-encoded data to `/admin/login` with `Accept: application/json`; the
  existing Spring success/failure handlers answer with JSON and keep the session flow.
- `POST /api/auth/logout` invalidates the server session.
- `/api/admin/**` is protected by `ROLE_ADMIN`; an unauthenticated API call returns JSON 401,
  not an HTML redirect. The React `AuthProvider` clears its session state on 401 and sends
  the user to the login page.
- The login rate limiter, BCrypt work factor and CSRF filter are unchanged.

## 4. APIs added for the React UI

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/dashboard` | public dashboard status, stats, jobs, progress |
| `GET` | `/api/dashboard/progress/stream` | server-sent ingest progress (`text/event-stream`, one event per second) |
| `GET` | `/api/status` | status/stats snapshot |
| `GET` | `/api/search` | search result + filters + presentation HTML; supports `offset` |
| `GET` | `/api/documents` | paged active-document list; `q` (title/URI), `sort`, filters |
| `GET` | `/api/documents/{id}` | reader sections/chunks/assets/PDF metadata |
| `GET` | `/api/documents/{id}/source` | source line window |
| `GET` | `/api/documents/{id}/pdf` | PDF availability and page count |
| `GET` | `/api/documents/{id}/pdf/outline` | bookmarks from the source PDF (lazy, cached) |
| `GET` | `/api/csrf` | CSRF token |
| `GET` | `/api/auth/session` | current session |
| `POST` | `/api/auth/logout` | invalidate session |
| `GET/POST` | `/api/admin/jobs...` | job list, start, cancel, retry |
| `GET/POST` | `/api/admin/sources...` | source CRUD, test, ingest |
| `GET/POST` | `/api/admin/documents...` | document list and status |
| `GET/POST` | `/api/admin/backups...` | list, create, verify |
| `GET/POST` | `/api/admin/import...` | upload, list, pending, delete |
| `GET/POST` | `/api/admin/evals...` | files (with `runnable`), runs, per-product coverage, start, report JSON/text, create/delete eval sets |
| `GET` | `/api/admin/settings` | read-only runtime and ranking settings |
| `GET/POST` | `/api/admin/ranking...` | per-product ranking profiles, effective values, save and reset |
| `GET/POST` | `/api/admin/optimizer...` | optimizer policies, per-product coverage, runs, candidates, apply and discard |
| `POST` | `/api/admin/ranking/optimize` | start a bounded optimizer run |

All errors use `{ "error": "...", "message": "..." }`; server stack traces are never sent
to the browser.

The dashboard subscribes to `/api/dashboard/progress/stream` with `EventSource`; both the
stream and the polling fallback carry `percent` and `running`, so the bar is determinate and
stops at the recorded percentage when the run is finished. SSE fits
better than WebSocket here: progress is one-way JSON, needs no client messages, and the
browser reconnects on its own. If `EventSource` is unavailable or the stream fails, the hook
falls back to a two-second `GET /api/dashboard/progress` poll only while the tab is visible.

## 5. Prerequisites

- Java 21 and Maven 3.10.
- Node.js **24.15+ LTS** (`frontend/.nvmrc` pins 24.24.0).
- npm 11.
- Chromium for Playwright: `npx playwright install --with-deps chromium`.
- Without root, install the browser libraries in a user prefix and set
  `PLAYWRIGHT_EXTRA_LIBS` (section 8).

## 6. Commands

```bash
cd frontend
npm ci
npm run dev            # http://127.0.0.1:5173/ (proxy to 127.0.0.1:8080)
npm run typecheck
npm run lint
npm run format:check
npm test               # Vitest + Testing Library + axe
npm run build          # frontend/dist
npm run check          # typecheck + lint + unit + build
npm run test:e2e       # Playwright, isolated server on port 18080
npm run test:e2e:headed
npm run test:e2e:ui
```

Maven:

```bash
mvn -B -ntp test                          # existing Java suite, no Node needed
mvn -B -ntp -DskipTests package           # legacy/default jar
mvn -B -ntp -Pfrontend -DskipTests package # jar with the React UI
mvn -B -ntp -Pfrontend verify             # full gate: tests + PMD + React build + jar
```

`scripts/e2e-server.sh` starts an isolated instance on `127.0.0.1:18080` with a temporary
`KB_HOME`, disposable admin credentials and a test MCP token. It never touches `./data`.

## 7. Browser and E2E coverage

The Playwright suite covers:

- dashboard rendering, navigation and zero console errors;
- search, documents and status as React routes;
- admin redirect, login, logout and protected API 401/403;
- real Markdown ingestion through the admin API, job polling, search, reader and source
  viewer;
- the ingest wizard (test, chunk preview, start ingest) through the UI;
- backup creation plus verification, and the import error path;
- an evaluation run with report JSON, and the eval-set editor (create, add question, save,
  delete);
- the live dashboard quality card fed by the progress stream;
- the per-product coverage table and selecting a set for the launcher;
- editing and resetting a per-product ranking profile on `/admin/ranking`;
- the optimizer page with the built-in policy, start guard and policy JSON editor;
- optimizer coverage that blocks a product with too few tune/validate questions, showing the
  counts and reason from `/api/admin/optimizer/coverage`;
- a real bounded optimizer run on a fixture product, including apply of the recommendation
  and a FAILED run that shows the job's failure message;
- structured source options that survive a save and keep unknown JSON keys;
- the "Open source at line" link on a search hit;
- admin actions with `crypto.randomUUID` removed, reproducing a plain-HTTP LAN
  deployment where that secure-context API is unavailable;
- starting an evaluation from the form, including the default `questions.yaml` selection;
- WCAG 2.2 AA axe checks in real Chromium.

The suite has 23 Playwright tests and runs against a packaged `target/kb.jar`; it uses an
isolated `KB_HOME` and never touches `./data`.

Use Playwright MCP for exploratory checks: navigate, read console/network, take screenshots
at desktop and 375 px, exercise dialogs and report what was actually observed.

## 8. Browser libraries without root

```bash
mkdir -p /tmp/pw-deps ~/.local/share/playwright-deps
cd /tmp/pw-deps
apt-get download libnss3 libnspr4 libasound2t64 libatk1.0-0t64 \
  libatk-bridge2.0-0t64 libatspi2.0-0t64 libcups2t64 libxdamage1 \
  libxkbcommon0 libavahi-common3 libavahi-client3
for deb in *.deb; do dpkg-deb -x "$deb" ~/.local/share/playwright-deps; done
export PLAYWRIGHT_EXTRA_LIBS="$HOME/.local/share/playwright-deps/usr/lib/x86_64-linux-gnu"
```

`scripts/playwright-mcp.sh` and `frontend/playwright.config.ts` use the variable when it is
set.

## 9. OpenCode integration

Project configuration: `.opencode/opencode.json`.

| Server | Type | State |
|---|---|---|
| `playwright` | local stdio, headless | enabled |
| `playwright-headed` | local stdio, visible | disabled by default |
| `context7` | remote | enabled |

Project skills: `rag-mcp-frontend`, `frontend-design`, `react-typescript`,
`frontend-architecture`, `accessibility`, `playwright-testing`, `frontend-performance`.

## 10. Measured production bundle

Measured with `npm run build` (Vite 8.4.2, Node 24.24.0) on 2026-12-09:

| Asset | Raw | Gzip |
|---|---:|---:|
| Entry JS (`index-*.js`) | 291.6 kB | 92.1 kB |
| Global CSS (`index-*.css`) | 34.9 kB | 6.5 kB |
| Largest lazy route (`AdminEvalsPage`) | 12.7 kB | 3.3 kB |

All feature pages are lazy-loaded. The entry bundle contains the shell, router, auth provider,
dashboard and shared primitives. The backend caches `kb_stats`/`kb_health`; the dashboard API
uses the same snapshot, and `apiGet` deduplicates concurrent requests and applies a short
TTL for dashboard/status.

Local timings on the development host (three samples each, isolated E2E home, no model
warm-up in the request path):

| Stage | Measured |
|---|---:|
| `GET /` (SPA document) | 5–15 ms |
| `GET /api/dashboard` | 5–6 ms |
| `GET /api/csrf` | 4–5 ms |
| `POST /admin/login` (BCrypt check + session) | 79–161 ms |
| `GET /api/admin/overview` (warm) | 6–15 ms |

The login POST is dominated by the BCrypt password check, which is intentionally unchanged.
Dashboard/admin data are loaded asynchronously after the shell renders, so the React shell is
not blocked by stats or job queries.

## 11. Known limitations and next steps

- Eval sets under `KB_HOME/eval` can be created, edited, renamed and deleted in the lab. The
  structured editor covers the common question fields; unknown keys stay available in the
  raw YAML section. Bundled sets are copied back from the jar on the next run. The packaged
  jar discovers every `eval/*.yaml` resource, not only a hardcoded five, so the lab lists
  the docker, gradle, junit, kubernetes, maven, postgresql, typescript, clean-code and
  home-assistant sets as well.
- The lab groups eval questions by product (including `db2` → both platforms and an
  `unscoped` row), shows the number of active documents per product, and marks products
  without any question as `NO EVAL SET`. The launcher is a real `select`, not a text input
  with a datalist, and "Use in launcher" selects a row's first set.
- The run launcher only offers files with a top-level `questions:` list; probe sets such as
  `answerability-negatives.yaml` (`probes:`) stay visible as files but cannot be started as
  a normal eval run.
- The `stale` flag means the **statistics snapshot** is older than 30 s, not that Derby or
  Lucene are stale. The UI shows it as "Stats 42 s old" next to the current runtime status.
- **Quality gates** are shown in the report for orientation. Release enforcement stays in
  `scripts/eval-gate.sh` (baseline comparison, corpus fingerprint, exit codes); the UI does
  not duplicate that policy.
- **Global ranking settings** on Admin → Settings are read-only. Per-product overrides are
  editable on Admin → Ranking and apply without a restart; there is still no per-document
  override. The Evaluation Lab links to both pages.
- **Optimizer:** Admin → Optimizer starts a bounded, deterministic run against a structured
  policy. The product picker is driven by the selected eval set's
  `GET /api/admin/optimizer/coverage` rows: each product shows its tune/validate counts and
  a `READY`, `EXPLORATORY` or `BLOCKED` status. Start stays disabled for an ineligible
  product, and `POST /api/admin/ranking/optimize` rejects it synchronously with HTTP 400
  before any run or job is created. A `FAILED` run shows the job's failure message (for
  example a baseline gate rejection) instead of the "No feasible recommendation" card. The
  run page shows MRR-vs-p95 charts, candidate tables and a manual Apply/Discard; without
  confirmation nothing changes. Products need enough questions per split (see
  [USAGE.md](USAGE.md)). The coverage, history, chart-metric and candidate tables collapse
  to cards at 375 px; the no-recommendation text covers both policy-gate failures and a
  score gain below `quality.minScoreGain`. The recommendation card labels holdout recall,
  MRR, strict MRR and p95 separately from `Score (full tune)`; the no-recommendation
  callout shows the best feasible finalist against the required baseline +
  `quality.minScoreGain` threshold.
- **Retrieval-profile experiments** are not a backend feature; the lab compares existing
  evaluation reports, it does not invent a second evaluation engine.
- **PDF extraction quality** (table-section, term and target rates) is shown in the report
  from the existing report JSON.
- **Legacy renderers/assets** are still in the tree for `kb.ui.enabled=false` controller
  tests; they are not reachable in the default UI. Physical deletion is the remaining
  Phase E cleanup.
- **Docker** builds the React bundle in a Node stage; the image build was not executed in
  the environment that created this document.
- Login-stage timing was measured for the local E2E instance; it was not profiled on low-end
  hardware.
- Source JSON is edited through a structured, kind-specific form (globs, depth, pagination,
  Confluence options, git ref, ...) with the raw JSON left as a fallback for unknown keys.
- Search results link back to the original: PDF hits open the page viewer at `pageFrom`,
  AsciiDoc hits open the source viewer at `sourceLineStart`.
- Visual regression snapshots are not enabled; screenshots are artifacts, not assertions.
- The UI must not depend on secure-context-only browser APIs. `crypto.randomUUID` is
  undefined over plain HTTP on a LAN address; toast ids therefore use a local counter.

## 12. Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `npm ci` fails | Node too old | use Node 24 LTS from `.nvmrc` |
| Playwright browser fails with `libnss3.so` | missing libraries | section 8 or `npx playwright install --with-deps` |
| `/` returns JSON 404 | jar built without `-Pfrontend` | rebuild with `-Pfrontend` |
| Deep link returns 404 | `FrontendRouteFilter` disabled | set `kb.ui.enabled=true` (default) and rebuild |
| Admin API returns HTML redirect | old jar/security config | rebuild and restart; API 401 must be JSON |
| Admin login fails in E2E | different password | set `E2E_ADMIN_PASSWORD` |
| Port 18080 busy | leftover E2E server | stop it or set `E2E_PORT`/`E2E_BASE_URL` |
| CSRF 403 | token missing/stale | fetch `/api/csrf` again and send `X-CSRF-TOKEN` |
EOF