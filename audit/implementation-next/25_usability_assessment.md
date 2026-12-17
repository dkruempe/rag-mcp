# 25 — Usability assessment (UX & operational usability)

Read-only audit of React UI (`frontend/src`), API controllers and docs. No server/tests
run.

## P1 — Trust and operational correctness

### UX-01 — Answerability banner contradicts itself for `low_coverage` mapped to `no_match`

- `AnswerabilityGate.java:289-292` returns status `no_match` while retaining reason
  `low_coverage`.
- `SearchPage.tsx:449-450` renders "No matching evidence found"; `:466-467` renders
  `low_coverage` copy "Passages were found, but they cover too little…" (source lines
  `:24-37`).
- **Fix:** make reason/status pair consistent in gate or render status-specific copy
  when status is `no_match`; test fixture asserting no contradictory text.

### UX-02 — `partial_evidence` has no web rendering; multi-product partial detail MCP-only

- `frontend/src/types/api.ts:212-214` advertises `partial_evidence`, but
  `SearchPage.tsx:24-37` has no reason text; `:446-456` falls back to "Relevant passages
  found, but no reliable answer"; `:547-552` labels all hits "Weak matches".
- Backend aggregation is MCP-only (`MultiProductEvidence.java:21-23,92-113`);
  `SearchPageController.java:85-88` returns single raw `SearchResult`; no
  `missing_sub_questions`/`multi_product_complete` fields.
- **Fix:** explicit partial-evidence heading/reason/announcement; either expose
  aggregate on `/api/search` or scope `partial_evidence` out of web type; e2e partial
  fixture + MCP/API parity test.

### UX-03 — Transient polling error erases running job page and stops polling

- `useApi.ts:44-54` sets `data: null` on any error. `AdminJobsPage.tsx:209,214-226`
  replaces job page with "Job unavailable" (no Retry) and `job.data?.running` becomes
  false, stopping polling; same in `JobMonitor.tsx:8-12` and job-history polling
  `AdminJobsPage.tsx:26-31`.
- **Fix:** retain previous data on refresh failure, expose non-blocking "last refresh
  failed" alert with Retry, keep polling; hook unit test + e2e poll failure while
  RUNNING.

### UX-04 — Admin job history type filter omits real job types; `started` not running

- `JobHistoryService.java:121-124` hardcodes `ingest, backup, restore, eval, retention,
  optimizer`; actual `AdminJobType` includes `REBUILD_INDEX`, `RETRY_FAILED`, `PREFLIGHT`,
  `PREVIEW`, `SOURCE_TEST`, `DOCUMENT_STATUS`, `OPTIMIZE` (`AdminJobType.java:4-16`).
  Dropdown `AdminJobsPage.tsx:93-112` cannot filter those; "optimizer" yields zero for
  `optimize`.
- `JobHistoryService.java:55-57` treats only `running`/`queued` as running; Spring
  Batch serializes `started` at `:148-155`, so `AdminJobsPage.tsx:29-31` stops polling
  active batch runs.
- **Fix:** derive filter types from `AdminJobType` plus batch types; treat `started` as
  running; tests.

### UX-05 — Page-local job filter hides pagination, trapping user on empty page

- `AdminJobsPage.tsx:36-43` filters current page; `:130-134` shows "No job matches"
  while pagination `:191-197` nested under `visible.length > 0` (`:135`).
- **Fix:** render pagination whenever `history.data.total > 0` (or > PAGE_SIZE); label
  input "Filter on this page"; e2e two-page filter.

### UX-06 — Missing citations silently ignored; documented hash links don't work

- `DocumentPage.tsx:43-53` scrolls only if element exists, no notice. Backend
  `DocumentApiController.java:78-100` keeps `selectedChunkId` even when no focus found
  and returns full document.
- `docs/USAGE.md:325-326` claims `/document/108#L3583-L3583` works; React
  `DocumentPage.tsx:28-31` reads only query params and `RouteEffects.tsx:38-52` scrolls
  to top.
- **Fix:** return focusFound/requested-citation flag; show `role="status"` notice; parse
  hash `#chunk-…`/`#L…` or correct documented URL; e2e tests.

## P2 — Transparency, accessibility, error UX

- **UX-07 — Search transparency:** `SearchPage.tsx:460-462` always says confidence is
  question-term coverage even when `confidenceBasis` is calibrated/identifier; `scopeReason`
  returned but never displayed (`api.ts:221`, `SearchResult.java:48-49`); `scopeSummary`
  `:102-126` omits guessed product on `fallback_unscoped` (SearchService discards it);
  unscoped copy mentions nonexistent document-type filter; `modeLabel` `:95-100` says
  Deep rerank even when `passageReranked=false`; "Search form" `:497-501` labels
  expanded query. Fix copy/display and tests.
- **UX-08 — Live announcements:** `SearchPage.tsx:172-182` omits effective scope;
  `:166` + `ErrorState` (`StateDisplay.tsx:47 role="alert"`) can double-announce
  failures. Include scope in announcement; one error path.
- **UX-09 — Cited-passage navigation:** `DocumentPage.tsx:47-50` announces only "Cited
  passage N highlighted" without heading/line context, doesn't move focus, ignores
  reduced-motion; `:134-138` PDF viewer opens page 1 not selected chunk `pageFrom`;
  `:149-153` source link drops `sourceLineStart`; `:191-196` reports bookmarks
  unavailable while loading; "Back to search" `:131` always points `/search` even from
  other pages. Fix and test.
- **UX-10 — Dashboard/admin stale/degraded:** `DashboardPage.tsx:107-114`,
  `AdminOverviewPage.tsx:61-68` put cached-snapshot explanation only in `title`;
  dashboard banner `:99-117` omits `status.reasons` unlike admin overview. Add visible
  badge/note and reasons.
- **UX-11 — API error parsing:** `api/client.ts:78-80` unguarded `response.json()` can
  leak raw `SyntaxError`; `apiText` `:143-152` ignores `{error,message}` envelope and
  returns generic status; most pages ignore `errorCode`, CSRF 403 generic. Wrap parse,
  reuse envelope parser, surface 401/403/409 copy; unit tests.
- **UX-12 — Help/USAGE stale:** `HelpPage.tsx:68-70` misdefines negative answerability
  (not all negatives mean weak evidence); search tips omit auto-scope/effective
  scope/partial evidence. `docs/USAGE.md:81-87` says schema 10/records 9 while
  `DatabaseBootstrap.java:38` is schema 11; `:343-344` old transparency fields; fix and
  run `check-docs.sh`.

## P3 — Polish

- `AdminJobsPage.tsx:84` `aria-label` on plain `<div>`; use `role="group"`/fieldset.
- `JobMonitor.tsx:11-12` error `<p>` lacks `role="alert"`; loading lacks `aria-busy`.
- `DashboardPage.tsx:182-194` failed-job list has no link to job detail when admin.
- `StatusPage.tsx:160-168,201-240` reasons always warning tone even DOWN; stale badge
  unexplained; filter changes not announced.
- `DocumentPage.tsx:321-345` figures without descriptions get filename-like alt; prefer
  "Figure on page N" or empty alt.
- `docs/USAGE.md:81-87` schema version fix.

## Minimal test set

Playwright search (low-coverage contradiction, `partial_evidence`, live announcement
effective scope, calibrated/identifier confidence, scopeReason, deep fallback); document
(invalid chunk notice, hash citation, focus/announcement, contextual links, bookmarks
loading); Vitest `useApi`/client; server `JobHistoryService`/`AnswerabilityGate`; admin
pagination/polling.
