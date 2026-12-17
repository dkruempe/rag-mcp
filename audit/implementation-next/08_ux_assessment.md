# 08 — Frontend and usability assessment

## Implemented

- **Automatic mode is the default:** React search page offers `auto` as first option
  and uses it when the URL has no `mode`; an explicit `mode=auto` deep link is
  preserved. The legacy server-rendered search controller/renderer accepts `auto` too.
- **Automatic context is visible:**
  - answerability panel shows a scope note (`data-testid="scope-note"`);
  - query transparency shows `Automatic context` (`data-testid="scope-context"`) with
    explicit vs named-product vs corpus-evidence vs multi-product vs fallback wording;
  - resolved mode is shown for `auto` (for example `Automatic (resolved: Keyword)`).
- **Result provenance:** document group header and each hit show product/version, so an
  unscoped/multi-product result is understandable without opening a document.
- **Navigation continuity:** search result links pass the current search URL in router
  state; `DocumentPage` "Back to search" returns to it instead of dropping filters.
- **Form validation:** search form uses `noValidate` so the custom empty-query message
  is reachable; TypeScript API types include effective scope fields and
  `partial_evidence`.
- **No visual redesign:** existing CSS classes/components (`answerability-note`,
  `hit-meta`, `tech-list`, `result-doc`) are reused.

## Tests

- `npm run typecheck`: PASS
- `npm run lint`: PASS
- `npm test`: 10/10 Vitest PASS
- `npm run build`: PASS (Vite production bundle)
- Playwright search specs (`frontend/tests/e2e/search.spec.ts`) include two new tests:
  default automatic mode + effective scope display, and explicit product scope display.
  Full E2E suite against the packaged jar with the updated frontend bundle:
  **45/45 PASS** (including 6 axe routes, responsive checks and the two new search tests).

## Open / not changed

- Result pagination near the 200-match/offset-180 boundary is unchanged from baseline.
- Document-list pagination/filter behavior is unchanged (already covered by prior
  remediation).
- Screen-reader testing was not performed with a real screen reader in this session.
- The React `SearchPage` still exposes `deep`/`vector` modes as advanced options; no
  product-specific document-type selector was added (document type is inferred, not
  required).
