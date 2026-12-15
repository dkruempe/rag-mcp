---
name: Frontend Performance
description: Keep the local web UI fast and small. Use for bundle size, code splitting, lazy loading, slow pages, unnecessary re-renders, excessive network requests, large lists, polling, memory use, or when adding a dependency. Also use before shipping a new route or after a build-size increase.
---

# Frontend Performance

This is a local application, often on a laptop or small server. Fast startup and low memory
matter more than a large feature budget.

## Budgets

- Initial JavaScript for the app shell: keep it under ~150 kB gzip.
- Any single lazy route chunk: keep it under ~50 kB gzip unless justified.
- Do not add a dependency that costs more than the problem it solves.
- A route must render meaningful content without waiting for unrelated API calls.

Check the real numbers:

```bash
cd frontend
npm run build
```

Vite prints raw and gzip sizes. Record a deliberate increase in the pull request description.

## Code splitting

- The entry point contains the shell, router and landing route only.
- Lazy-load feature pages with `React.lazy` + `Suspense`.
- Do not lazy-load a component that is needed for first paint (header, skip link, error
  boundary).
- Prefer route-level splitting over splitting every small component.

## Rendering

- Derive values during render; do not store derived state.
- Keep state as close as possible to where it is used. A context update re-renders every
  consumer.
- `useMemo`/`useCallback` only for measured expensive work or stable identities required by
  an effect. Do not wrap every function.
- Virtualize only when a list is large enough to measure; otherwise paginate on the server.
- Avoid layout thrash: batch DOM reads and writes, use CSS transforms for animation.

## Network

- Fetch only what the screen shows. Do not prefetch every tab.
- Deduplicate requests; abort stale ones on navigation or unmount.
- Poll only while a job is running and the tab is visible. Stop polling when the terminal
  state is reached.
- Use conditional requests/caching where the backend supports it. Never cache authenticated
  admin responses in a shared cache.
- Send mutations once; disable the control while the request is in flight.

## Assets

- No web fonts or CDN assets; use the system font stack.
- SVG icons inline or as small files; no icon-font package.
- Images: correct dimensions, `loading="lazy"` below the fold, no oversized originals.
- CSS: one global token/base layer plus CSS Modules. Avoid duplicate component CSS.

## Memory

- Clean up timers, listeners, observers, AbortControllers and object URLs.
- Do not keep large API payloads in context after the screen closes.
- Avoid storing large base64 strings in state.

## Verification

1. Build and read the gzip sizes.
2. Open the page with Playwright MCP, throttle the network if relevant, and check that the
   first meaningful content appears without waiting for all data.
3. Use the browser performance panel or Playwright tracing for a slow interaction.
4. Check that polling stops when the job finishes or the tab is hidden.
5. Report measured numbers, not guesses.
