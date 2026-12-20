# 45 — WP6 UX: Canonical Search URLs (2026-12-19)

**Ergebnis: Angenommen.** Die Suchseite normalisiert Query-Parameter beim Laden,
entfernt Default-/Leerwerte und schreibt die URL ohne neuen History-Eintrag
zurück. Browser-, Unit- und E2E-Prüfung grün.

## Ausgangsbefund

Audit 37 (UX and Operational Behavior Verification) und die Suche nach
inkonsistenten Zuständen zeigten: `SearchPage` übernahm die URL roh. Defaults
(`mode=auto`, `top_k=8`, `page=1`), leere Filter (`product=`, `lang=`) und
ungültige Werte blieben in der URL, wurden bei Pagination/Apply weitergetragen
und erzeugten nicht-kanonische teilbare Links. Außerdem matchte ein bestehender
Unit-Test für Partial Evidence sowohl den sichtbaren Grund als auch die
Live-Region-Kopie und war dadurch mehrdeutig.

## Änderungen

### `frontend/src/features/search/SearchPage.tsx`

- `canonicalSearchParams(params)` erzeugt eine deterministische Reihenfolge:
  `q`, `mode`, `product`, `lang`, `license_tag`, `top_k`, `page`.
- `q` wird getrimmt und nur nicht-leer übernommen; `product`, `lang`,
  `license_tag` werden getrimmt und leere Werte verworfen.
- Defaults werden weggelassen: `mode=auto`, `top_k=8`, `page=1`.
- Ungültige Werte werden verworfen: unbekannter `mode`, `top_k` außerhalb
  1..20 oder nicht-ganzzahlig, `page` ungültig/unter 1; unbekannte Parameter
  entfallen.
- Ein `useEffect` schreibt die kanonische URL mit `setParams(canonical,
  { replace: true })` zurück, idempotent und ohne History-Eintrag.
- `useApi`-Key, Formularwerte, Offset und `goToPage` arbeiten auf den kanonischen
  Parametern.

### Tests

- `frontend/tests/unit/searchPage.test.tsx`: drei neue Tests
  (Default-/Leer-Parameter, kanonische Reihenfolge mit gültigen Werten,
  Verwerfen ungültiger Werte). Der Partial-Evidence-Test ist auf den sichtbaren
  Answerability-Abschnitt gescopet, damit die Live-Region-Kopie nicht mehr
  kollidiert.
- `frontend/tests/e2e/search.spec.ts`: neuer Test prüft, dass
  `/search?q=%20db2start%20&mode=auto&product=&top_k=8&page=1&unexpected=1` beim
  Laden zu `/search?q=db2start` wird und das Modus-Select `auto` zeigt.

## Verifikation

| Prüfung | Ergebnis |
|---|---|
| `npm run typecheck` | Exit 0 |
| `npm run lint` | Exit 0 |
| `npm test` | 13 Dateien, 44 Tests, alle grün |
| `npm run build` | Exit 0 |
| Playwright `search.spec.ts` | 12 Tests grün (inkl. neuer Kanonisierung) |
| Playwright gesamt | 48 Tests in 7 Dateien grün (1,4 min) |
| Browser (Playwright MCP) | URL `/search?q=db2start`, 0 Console-Errors bei 1280×800 und 375×812; Screenshots beider Viewports aufgenommen (nicht committed) |

## Entscheidung

Angenommen. Die Kanonisierung ist klein, reversibel und ohne Backend-Änderung;
sie verbessert teilbare Links und verhindert, dass Defaults die URL und den
API-Aufruf aufblähen. Keine Änderung an MCP, Suche, Ranking oder Ingestion.
