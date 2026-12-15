# Frontend

React 19 + TypeScript + Vite application for every RAG-MCP UI route: dashboard, search,
documents, document/source/PDF viewers, status and the admin console.

```bash
npm ci
npm run dev        # http://127.0.0.1:5173/ (proxies /api to 127.0.0.1:8080)
npm run check      # typecheck, lint, unit tests, production build
npm run test:e2e   # Playwright against a packaged local app
```

The production artifact is built with `mvn -B -ntp -Pfrontend package` from the repository
root. Spring Boot serves the bundle at the existing routes; there is no Node server in
production.

Full setup, security rules, browser prerequisites and troubleshooting:
[`../docs/FRONTEND_DEVELOPMENT.md`](../docs/FRONTEND_DEVELOPMENT.md).
