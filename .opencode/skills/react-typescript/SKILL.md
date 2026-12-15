---
name: React and TypeScript
description: Implement or review React 19 and TypeScript code in this repository. Use for components, hooks, props, state, effects, context, forms, data fetching, or any .tsx/.ts change, including small fixes. It enforces strict typing, no any, clear UI/business separation, and the local component conventions.
---

# React and TypeScript

## Component rules

- Write function components. Do not add class components except for an error boundary.
- One component per file; export the component by name. Co-locate its CSS module.
- Keep components focused on rendering. Put data access in `frontend/src/api/`, reusable
  state in `frontend/src/hooks/` or a feature hook, and pure formatting in small helpers.
- Prefer composition and `children` over configuration props with many booleans.
- Do not create a wrapper component that only forwards props without adding behaviour.
- Use `type` for props and unions, `interface` for extendable object contracts.

## Typing

- `strict` is on. Never use `any`; use `unknown` and narrow it.
- Do not silence errors with `@ts-ignore` or non-null assertions. If a value can be absent,
  model it.
- Type API payloads in `frontend/src/types/`, validate at the boundary, and keep the parsed
  shape separate from server DTOs when they drift.
- Use `import type` for type-only imports.
- Prefer discriminated unions for async state:
  `{ status: "idle" } | { status: "loading" } | { status: "error"; message: string } | { status: "ready"; data: T }`.
- Event handlers use the React event types; do not type them as `any` or `Event`.

## Hooks and effects

- Derive values during render instead of storing them in state.
- An effect is for synchronizing with an external system (DOM, network, timer), not for
  copying props to state.
- Every subscription, timer and fetch gets a cleanup. Abort fetches on unmount.
- Follow the rules of hooks. Do not disable `react-hooks` lint rules; restructure instead.
- Use `useId` for label/description wiring, `useRef` for DOM handles, `useCallback` only
  when a dependency identity matters, and `useMemo` only for measured expensive work.
- Use `useTransition` or `useDeferredValue` for expensive filtering, not for basic state.

## Forms

- Keep form state local until submission unless another feature needs it.
- Validate on blur and on submit; show the error next to the field and focus the first invalid
  field.
- Disable the submit button only while a request is in flight, not as a substitute for
  validation.
- Never store passwords, session tokens or CSRF tokens in `localStorage` or `sessionStorage`.

## Error handling

- Catch errors at the boundary where you can act on them. Do not swallow them.
- Show a safe message to the user; log technical detail with `console.error` only for
  unexpected UI errors. Never render raw server exception text.
- Provide a retry path for transient failures.

## Project conventions

- Components: `frontend/src/components/ui/` for primitives, `components/layout/` for shells,
  `features/<feature>/` for page-level features.
- Styling: CSS Modules plus the tokens in `frontend/src/styles/tokens.css`.
- Use the existing `Button`, `Card`, `Dialog`, `TextField`, `DataTable`, `StatusBadge`,
  `Callout`, `ToastProvider`, `LoadingState`, `EmptyState` and `ErrorState` before adding
  new primitives.

## Verification

Run from `frontend/`:

```bash
npm run typecheck
npm run lint
npm test
```

Then exercise the changed interaction in a real browser with Playwright MCP and check the
console. Type checks alone do not prove a UI works.
