---
name: RAG-MCP Frontend
description: Project-specific rules for every frontend change in this repository. Use whenever a task touches the web UI, admin console, search page, document reader, dashboard, React app under /ui, API calls to Spring Boot, Vite build, Maven packaging, sessions, CSRF, or browser verification. It prevents UI work from breaking the single-JVM, local-first runtime and the independent MCP surface.
---

# RAG-MCP Frontend

This repository is one Java 21 / Spring Boot 4.2 application. The web UI and the MCP server
share one process and one `KB_HOME`. The React app is an additional presentation layer, not a
new platform.

## Non-negotiable runtime contract

- One JVM, one Spring Boot process, one local data directory in production.
- No Node.js server, SSR service, external database, cloud service or extra infrastructure at
  runtime. Node is a development/test/build tool only.
- The production frontend is a static bundle inside `target/kb.jar`, served by Spring Boot
  under `/ui`. The Maven profile `-Pfrontend` builds and copies it.
- Derby/H2 and Lucene remain backend-only. The browser never uses JDBC, Lucene or Java
  classes.
- The MCP protocol implementation, tool schemas, transports and auth are independent of the
  web UI. Do not change them for a pure UI task.
- Do not change retrieval, ranking, ingestion or evaluation algorithms as part of a UI change.

## Security contract

- Keep session-based Spring Security authentication. Do not introduce JWT unless there is a
  documented, compelling reason.
- Keep CSRF protection enabled. Mutating requests carry the Spring CSRF token. Do not disable
  CSRF for a React route.
- The admin session cookie is HttpOnly and same-origin. Never read it from JavaScript.
- Never put passwords, session identifiers, bearer tokens or CSRF tokens in `localStorage`,
  `sessionStorage`, URLs, logs or screenshots.
- `/admin/**` and `/api/admin/**` remain server-side protected. Hiding a button is not
  authorization.
- `/ui` is public, like `/`, `/dashboard`, `/search` and `/documents`. A future authenticated
  React area must still call protected backend APIs and handle 401/403 explicitly.
- Treat every API response, document title, citation and admin message as untrusted. React
  escapes text; do not use `dangerouslySetInnerHTML` for server content.
- Document access, visibility and license rules are enforced by the backend. Do not
  reimplement them in the client.
- The MCP endpoint keeps its own bearer token and exposure guard. Do not route it through the
  React app.

## Route and build contract

| Area | Route | Owner |
|---|---|---|
| Dashboard, search, documents, status | `/`, `/dashboard`, `/search`, `/documents`, `/status` | React (`frontend/`) |
| Document reader, PDF, source | `/document/**` | React (`frontend/`) |
| Admin console | `/admin/**` | React (`frontend/`) + Spring session |
| Read-only dashboard progress | `/api/dashboard/progress` | Spring |
| Admin JSON API | `/api/admin/**` | Spring, ADMIN role |
| React app | `/ui/**` | `frontend/` |

- `FrontendRouteFilter` forwards the UI GET routes to `/ui/index.html`; assets come from
  Spring's static resource handler. `kb.ui.enabled=true` is the default. The old renderers
  are only a `kb.ui.enabled=false` compatibility path for legacy controller tests.
- Never add a catch-all route that can intercept `/api`, `/admin`, `/document`, `/mcp`,
  `/oauth`, `/actuator` or `/assets`.
- `vite.config.ts` uses `base: "/ui/"` and proxies `/api`, `/document`, `/admin` and
  `/actuator` to `127.0.0.1:8080` in development only.
- The default Maven build remains Node-free. `mvn -Pfrontend package` runs `npm ci` and
  `npm run build`, then copies `frontend/dist` into the jar. Do not make every `mvn test`
  require Node.
- The app must start with the existing mechanism (`java -jar target/kb.jar --kb.mode=serve`,
  installer, Docker, Homebrew). Do not add a second start command.

## Migration rules

- The React migration is complete for all UI routes; see
  `docs/plans/2026-12-09-react-ui-migration.md` for the parity matrix and the remaining
  cleanup (legacy renderer deletion, eval-set editor, profile experiments).
- No removal of an existing feature and no weakening of an existing test.
- Do not change a public URL, form action or redirect without checking the server tests and
  the admin flows.
- Keep the existing design tokens. New React surfaces must look like the current app, not a
  separate product.
- Use the MCP services through the backend (`SearchService`, etc.); never duplicate search or
  ranking logic in TypeScript.

## Working method

1. Read `AGENTS.md`, `docs/FRONTEND_DEVELOPMENT.md`, the relevant renderer/controller and its
   tests.
2. Check installed versions (`node --version`, `npm --version`, `frontend/package.json`).
3. For library APIs, consult Context7; do not rely on memory.
4. Implement the smallest vertical slice.
5. Verify in this order:
   ```bash
   cd frontend
   npm run typecheck
   npm run lint
   npm test
   npm run build
   cd ..
   mvn -B -ntp -DskipTests package
   mvn -B -ntp -Pfrontend -DskipTests package
   cd frontend && npm run test:e2e
   ```
6. Open the changed page with Playwright MCP, check the console and take a screenshot.
7. Report exactly what ran and what did not. A green unit test is not proof that a browser
   flow works.

## Known traps

- The ONNX runtime crashed with `threads=4`/`batch-size=16`. Never add a hard timeout around
  batch/rebuild/eval and do not restart `serve` during an active ingest.
- `serve` and every maintenance mode take `$KB_HOME/.kb.lock`; one process per home.
- The admin password is configured through `KB_ADMIN_PASSWORD` or
  `KB_ADMIN_PASSWORD_HASH`; never hardcode a real value.
- `data/` is git-ignored and may contain the developer's real index. E2E tests use a
  temporary home and port 18080.
- The CSP allows only same-origin scripts and styles. Do not add inline scripts, inline
  styles, CDNs or `unsafe-inline`.
- The page-wise PDF viewer needs `X-Frame-Options: SAMEORIGIN`; do not tighten it to `DENY`.
