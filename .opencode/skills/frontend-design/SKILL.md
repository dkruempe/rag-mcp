---
name: Frontend Design
description: Design and review professional, consistent web interfaces for this project. Use whenever a task creates or changes layout, navigation, forms, tables, dialogs, wizards, empty states, error states, loading states, spacing, typography, color, responsive behavior, or visual hierarchy - even when the user only says "make it look better", "clean this up", "add a page", or "fix the UI". Do not improvise a new visual language; extend the existing design tokens and components.
---

# Frontend Design

The goal is a calm, dense, professional tool for operators and developers. It is not a
marketing site. Clarity beats decoration, and consistency beats novelty.

## Before designing

1. Read `frontend/src/styles/tokens.css`, `frontend/src/styles/global.css` and the existing
   components under `frontend/src/components/ui/`.
2. Inspect the page you are changing in a real browser with Playwright MCP at desktop and a
   narrow viewport.
3. Reuse existing tokens and primitives. Add a token or primitive only when at least two
   screens need it.
4. Prefer the smallest visual change that solves the stated problem.

## Visual rules

- **Hierarchy:** one `h1` per page, then sections with `h2`. Use size, weight and spacing,
  not color alone, to establish order.
- **Spacing:** use the `--space-*` scale. Do not hand-pick pixel values. Groups that belong
  together get less space than groups that do not.
- **Typography:** use `--font-sans` for UI and `--font-mono` for identifiers, paths, SQL,
  code and numbers that are compared. Keep body text at `--text-base`; small print uses
  `--text-sm` or `--text-xs`, never below 12 px.
- **Color:** use semantic tokens (`--color-brand`, `--color-success-fg`, `--color-danger-bg`,
  ...). Never introduce a raw hex value in a component. Status is always text plus color.
- **Surfaces:** cards use `--color-surface`, borders use `--color-border`, elevation uses
  `--shadow-sm`. Avoid stacking shadows and gradients.
- **Radii:** `--radius-sm` for controls, `--radius-md` for cards, `--radius-lg` for dialogs.
- **Motion:** only for state changes that would otherwise be confusing. Respect
  `prefers-reduced-motion`; no decorative animation, parallax or auto-carousels.

## Page patterns

- **Tables:** real `<table>` with a caption and `scope="col"`. Right-align numbers, keep
  identifiers monospace, and show an explicit empty row instead of a blank table.
- **Forms:** visible labels, one column on narrow screens, inline validation next to the
  field, a single primary submit button. Do not use placeholder text as a label.
- **Dialogs:** only for a short, focused decision. Long forms get a page. The primary action
  is on the right, cancel on the left, destructive actions are named after the action.
- **Wizards:** show the step count and the current step; allow going back without losing
  input; validate before moving forward.
- **Navigation:** keep the current section visibly active; mobile navigation must be
  keyboard reachable and must not trap focus.
- **Density:** operators need to scan. Prefer compact rows and short labels over oversized
  hero sections, except on the landing dashboard.

## Required states

Every screen that loads or mutates data must define:

- loading: skeleton or `LoadingState`, never a frozen blank area;
- empty: explain what is missing and offer the next action;
- error: plain-language message, retry action, technical detail in the server log;
- success: a short `Toast` or inline confirmation, not an alert dialog.

## Responsive behavior

Test at 360 px, 768 px and 1280 px. Tables may scroll horizontally, but the page itself must
not. Touch targets are at least 44 px. Never hide essential information on mobile without an
accessible alternative.

## Review checklist

- No raw colors, arbitrary spacing or one-off button styles.
- Keyboard order matches visual order; focus is visible everywhere.
- Text does not overflow buttons, badges or cards at 200 % zoom.
- Light and dark mode both pass a visual check.
- The page still works with JavaScript disabled only where the server-rendered fallback is
  intentionally kept; React pages may require JavaScript.

After the change, open the page with Playwright MCP, take a screenshot and check the browser
console for errors. A design change without a browser check is not finished.
