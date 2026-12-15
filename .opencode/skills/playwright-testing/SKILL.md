---
name: Playwright Testing
description: Write, run and debug browser tests for this application with Playwright. Use for E2E tests, login and admin flows, screenshots, console and network error checks, flaky tests, regression coverage, or when a UI change must be proven in a real browser. Also use when the user asks whether a page "actually works" or wants visual evidence.
---

# Playwright Testing

Playwright is the source of truth for "works in a browser". Type checks and unit tests are
not a substitute.

## Local setup

From the repository root:

```bash
mvn -B -ntp -DskipTests package     # produces target/kb.jar
cd frontend
npm ci
npm run test:e2e                    # headless Chromium, isolated KB_HOME on port 18080
npm run test:e2e:headed             # same tests with a visible browser
npm run test:e2e:ui                 # interactive runner
```

`frontend/playwright.config.ts` starts `scripts/e2e-server.sh` unless `E2E_BASE_URL` is set.
The script uses a temporary home, enables admin with a disposable test password and never
touches `./data`.

To test an already running instance:

```bash
E2E_BASE_URL=http://127.0.0.1:8080 npm run test:e2e
```

## Test design

- One behaviour per test; the test name describes the user-visible outcome.
- Prefer accessible locators: `getByRole`, `getByLabel`, `getByText`. Use CSS selectors and
  `data-testid` only when the accessible name is genuinely ambiguous.
- Never depend on a real production credential, a real user's `./data` directory or an
  external service.
- Seed state through the UI or a documented test endpoint, not by writing the database.
- Assert the URL, the visible result and the absence of console errors. Do not assert
  implementation details such as class names.
- Use `expect(...).toHaveURL`, `toBeVisible`, `toContainText`; avoid fixed sleeps.
- For polling UIs, wait for a stable terminal state, not an arbitrary timeout.

## Required coverage when touching a flow

- happy path;
- validation or permission failure;
- reload/deep-link behaviour for a new route;
- console errors and failed same-origin requests;
- a screenshot attached as a test artifact, not a hand-made image.

Login and protected areas:

- unauthenticated access redirects to the login page;
- valid login reaches the intended page;
- logout ends the session and returns to the login page;
- do not assert the session cookie value or print it.

## Debugging failures

1. Read the full Playwright error and the trace path.
2. Re-run the single test with `npx playwright test tests/e2e/<file>.spec.ts -g "<name>"`.
3. Open the trace: `npx playwright show-trace test-results/.../trace.zip`.
4. Check the browser console and the page's network requests. A 401/403/404 is usually the
   real cause.
5. Reproduce with `--headed` if the failure depends on layout or focus.
6. Fix the application or the test; do not add retries to hide a real bug.

Artifacts are written to `frontend/test-results/` and `frontend/playwright-report/` and are
git-ignored. On CI, traces are kept for failed tests.

## Browser checks outside the test suite

Use Playwright MCP for an exploratory check:

1. Navigate to the local app.
2. Read the console messages and page errors.
3. Take a screenshot and inspect the layout at desktop and 375 px.
4. Exercise the changed interaction with keyboard and pointer.
5. Report the URL, what was clicked and what was observed.

Never present a screenshot as evidence unless it came from the running application in this
session.
