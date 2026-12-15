---
name: Accessibility
description: Make and verify accessible web interfaces. Use for any new page, form, dialog, table, navigation, toast, status message, error handling, keyboard interaction, focus management, or accessibility review. Target WCAG 2.2 AA, not "looks fine". This applies to React pages under /ui and to changes in the server-rendered templates.
---

# Accessibility

WCAG 2.2 AA is the default target. Accessibility is a correctness property, not a polish
step at the end.

## Structure

- Use semantic HTML first: `header`, `nav`, `main`, `section`, `form`, `table`, `button`,
  `a`, `label`, `dialog`.
- One `h1` per page; do not skip heading levels.
- Every page has a skip link to `#main`.
- Landmarks have accessible names when there is more than one (`aria-label="Main"`).
- Do not use a `div` with a click handler as a button. Use `<button>`.
- Links navigate; buttons perform actions. Do not mix them.

## Keyboard and focus

- Every interactive element is reachable and operable with Tab, Enter, Space and Escape.
- Focus order follows the visual order. Do not use positive `tabindex`.
- `:focus-visible` is always visible and has sufficient contrast.
- Dialogs move focus into the dialog, keep Tab inside while open, close on Escape, and restore
  focus to the opener. Prefer the native `<dialog>` element.
- Do not remove focus outlines without a replacement.
- Custom menus and comboboxes need arrow-key, Home/End and type-ahead behaviour. Prefer native
  `<select>` unless the custom widget is unavoidable.

## Forms

- Every input has a visible `<label>` connected with `htmlFor`/`id`. Placeholder text is not a
  label.
- Required fields are marked in text, not only with color or an asterisk.
- Hints and errors are connected with `aria-describedby`; invalid fields set `aria-invalid`.
- Error messages are specific and actionable, and are announced (`role="alert"` or a live
  region).
- Group related controls with `fieldset`/`legend`.
- Do not block paste or autofill. Keep `autocomplete` values meaningful.

## Color and contrast

- Body text and controls meet at least 4.5:1; large text and graphical objects meet 3:1.
- Never use color as the only signal. Status badges include the status word.
- Test light and dark mode. Use the tokens in `frontend/src/styles/tokens.css`.
- Do not put text over images or gradients without a contrast check.

## Dynamic content

- Use `role="status"` / `aria-live="polite"` for progress and success messages.
- Use `role="alert"` only for errors that need immediate attention.
- Do not announce every polling tick. Announce meaningful transitions, not raw counters.
- Toasts must be dismissible and must not steal focus.
- Loading states use `aria-busy` where appropriate and always have a text label.

## Tables

- Use `<caption>` (visible or visually hidden) and `<th scope="col">`.
- Do not use tables for layout.
- For sortable columns, expose `aria-sort` and keep the button inside the header.

## Verification

1. Keyboard-only pass: complete the primary task without a mouse.
2. Zoom to 200 % and use a 320 px-wide viewport; no content is lost.
3. Run the automated checks:

```bash
cd frontend
npm test                       # includes axe-core in jsdom
npm run test:e2e               # includes axe in Chromium
```

4. For dialogs and forms, inspect the accessibility tree in Playwright MCP when the automated
   result is ambiguous.
5. Automated checks cannot prove screen-reader quality. State clearly what was checked
   manually and what was not.
