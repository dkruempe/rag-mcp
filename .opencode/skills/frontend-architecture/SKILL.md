---
name: Frontend Architecture
description: Decide where frontend code belongs and how it talks to Spring Boot. Use for new features, folder structure, routing, API clients, state management, loading and error boundaries, or when a component starts mixing transport, business rules and rendering. Also use before adding a dependency or a second state library.
---

# Frontend Architecture

## Boundaries

```
Browser (React)
   │  documented HTTP APIs only
   ▼
Spring Boot (sessions, CSRF, auth, documents, persistence)
   │
   ├── Derby/H2 (system of record)
   └── Lucene (derived index)
```

- The browser never imports Java code and never talks to Derby, H2, Lucene or the raw
  filesystem. Those are backend responsibilities.
- The MCP surface is independent of the web UI. UI work must not change MCP tool schemas,
  transport behaviour or auth semantics.
- The production artifact is one Spring Boot JVM. Do not add a Node server, SSR service or
  external database for the frontend.

## Directory contract

```
frontend/src/
  app/          bootstrapping, router, providers, error boundary
  components/   primitives and layout shells
  features/     one folder per product capability
  api/          fetch client and endpoint functions
  hooks/        reusable non-feature hooks
  styles/       tokens and global CSS
  types/        shared API and domain types
frontend/tests/
  unit/         Vitest + Testing Library
  e2e/          Playwright
```

Rules:

- A feature owns its page components, feature hooks and feature-specific CSS.
- `components/ui` must not import from `features` or `api`.
- `api` must not import React.
- Shared code moves up only after a second consumer exists.
- Keep route components thin; put data loading in a hook or loader.

## API layer

- One `apiRequest` function handles base URL, credentials, JSON parsing and HTTP errors.
- Endpoint functions return typed data and never return raw `Response` objects.
- Use `credentials: "same-origin"`; the admin session is an HttpOnly cookie.
- Mutating requests will need the Spring CSRF token. Fetch it from a backend endpoint or a
  server-rendered meta tag; never invent a client-side token and never store it in
  `localStorage`.
- Do not cache auth or authorization decisions in the client. The server decides on every
  request; the UI only hides controls it knows are useless.
- Treat all API text as untrusted. React escapes text by default; never use
  `dangerouslySetInnerHTML` for server content.

## Routing

- The React app is mounted under `/ui` with `basename="/ui"`; the server-rendered pages keep
  `/`, `/dashboard`, `/search`, `/documents`, `/status`, `/document/**` and `/admin/**`.
- Spring forwards extension-less `/ui/**` GET requests to `/ui/index.html`. Do not add a
  catch-all that can swallow `/api`, `/admin`, `/document` or static assets.
- Deep links under `/ui` must work after a reload, not only after client navigation.
- Unknown `/ui` routes render a safe fallback, not a blank screen.

## State

- Local UI state: `useState`.
- Server state: a small hook per endpoint with explicit loading/error/data states. Do not add
  a query library until caching, deduplication or background refresh is actually needed and
  measured.
- Cross-page state: React context only for genuinely global concerns (toasts, theme).
- Never mirror server state into two stores.

## Dependencies

Before adding a package, write down:

1. the concrete problem it solves;
2. its bundle and maintenance cost;
3. why the platform or an existing primitive is not enough.

Prefer platform APIs (`dialog`, `progress`, `fetch`, `Intl`) and the local primitives. Avoid
UI kits, CSS frameworks and state libraries by default. A routing library is justified because
deep links are a real requirement.

## Error and loading boundaries

- The app has one top-level error boundary. Add a feature boundary only when a feature can
  fail without taking the whole page down.
- Every route that fetches shows loading, empty and error states.
- A failed API call must not leave stale data on screen as if it were current.

## Verification

```bash
cd frontend
npm run typecheck
npm run lint
npm test
npm run build
```

For routing or integration changes, run the app and verify deep links and a full reload in a
real browser.
