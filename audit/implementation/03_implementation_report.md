# Implementierungsbericht

**Branch:** `feat/gui-ux-overhaul` · **Basis:** `1f964a5` · **Datum:** 2026-12-13
**Keine Commits, keine Pushes.** Alle Änderungen liegen uncommitted im Arbeitsbaum.

---

## 1. P0-01 – Responsive Shell

- **Problem:** Keine Navigation und abgeschnittene Inhalte bei 320–414 px; Dokumentbreite bis
  1.102 px.
- **Ursache:** Flex-/Grid-Kinder mit `min-width:auto`; Tabellen und lange `<code>`/URI-Tokens konnten
  die Seite verbreitern; der Burger saß am rechten Rand der überbreiten Kopfzeile.
- **Komponenten:** `frontend/src/styles/global.css`, `styles/app.css`, `SiteHeader.tsx`,
  `Pagination.tsx`, Tabellen in Dashboard/Dokumenten/Admin.
- **Lösung:**
  - `.stack`, `.page-main`, `.table-wrap` und Stack-Kinder auf `min-width: 0`.
  - `overflow-wrap: anywhere` für `code`, `.mono`, URIs, Metadaten.
  - Tabellen bleiben semantisch, scrollen intern oder stapeln unter 640 px (`responsive-table` mit
    `data-label`).
  - Burger bleibt bei < 860 px sichtbar; Menü schließt bei Navigation/Escape und setzt den Fokus
    zurück; Theme-Button bleibt im Viewport.
  - Touch-Ziele: Buttons/Icon-Buttons mindestens 2,75 rem.
- **Entscheidungen:** Kein UI-Framework, keine Breakpoint-Bibliothek. Bestehende Tokens und
  Komponenten bleiben.
- **Seiteneffekte:** Tabellen scrollen auf schmalen Geräten intern statt die Seite zu verbreitern;
  sehr lange Codezeilen brechen um.
- **Tests:** `responsive.spec.ts`, `admin-responsive.spec.ts`, 176 Messungen (22 Masken × 8
  Viewports), 0 Überläufe.

## 2. P0-02 – Answerability und Confidence

- **Problem:** „No reliable answer“ + „Confidence 100 %“; deutsche DB2-Frage mit korrektem
  Top-Treffer als unbeantwortbar.
- **Ursache:**
  1. `SELECT * FROM table` wurde als Kommando-Phrase gewertet (`identifier_absent`).
  2. Die angezeigte Confidence wurde für `strict` durch eine IDF-Sicht ersetzt, unabhängig von der
     Entscheidung.
  3. `starte → start` fehlte als globaler Glossar-Alias.
- **Komponenten:** `search/Answerability.java`, `AnswerabilityGate.java`, `SearchService.java`,
  `domain/SearchResult.java`, `db/seed-term-alias.sql`, `SearchPage.tsx`,
  `web/ApiExceptionHandler.java`.
- **Lösung:**
  - `isGenericQuery`: Eine Query aus reinen SQL-Syntaxwörtern ergibt `answerable=false`,
    `reason=query_too_generic`, `confidence=0`.
  - `answerabilityStatus` als stabile API/UI-Kategorie: `answerable`, `no_match`,
    `insufficient_evidence`, `query_too_generic`, `offset_exhausted`.
  - Confidence = Score, gegen den die Schwelle tatsächlich geprüft wurde; `coverage_v1` bleibt separat.
  - Der UI-Banner zeigt Prozent nur bei positiver Aussage; negative Fälle nennen den Grund im
    Klartext. „Weak matches“ werden visuell gedämpft.
  - Neue globale Verben im Glossar (`starte/starten/startest`, `beende/beenden`, `erstelle/erstellen`,
    `lösche/löschen`, `öffne/öffnen`, `schließe/schließen`, `prüfe`, `zeige`, `konfiguriere`,
    `aktiviere`, `deaktiviere`).
- **Entscheidungen:** Keine künstliche Anhebung der Confidence. Keine pauschale Schwelle. Der
  SQL-Fall bleibt eine Absage, aber als „zu allgemein“ statt als fehlender Identifier.
- **Seiteneffekte:** Die Query-Log-Spalte `confidence` enthält jetzt den Entscheidungsscore; die
  Bedeutung ist dokumentiert. Bestehende Eval-Metriken für Retrieval sind unverändert.
- **Tests:** `AnswerabilityTest` (generische Query, deutscher Treffer, bestehende 51 Fälle),
  `SearchServiceTest` (SQL-Status, deutscher Fall, 64 Fälle), Live-API A1/A2/A10,
  `answerability.spec.ts`-Abdeckung in `search.spec.ts`.

## 3. P1-01 – Gestaltete 404-Seite

- **Ursache:** `FrontendRouteFilter` kannte nur bekannte Routen.
- **Lösung:** `isFallbackUiPath` für unbekannte extension-lose GETs, technische Pfade (API, MCP,
  OAuth, Actuator, Assets, PDF/Source-Bytes, Login/Logout, `.well-known`) bleiben ausgenommen.
  Antwort behält HTTP 404; die SPA rendert `NotFoundPage` mit Suche, Dashboard- und Dokumentlink.
- **Tests:** `FrontendRouteFilterTest`, `responsive.spec.ts` (404), Live-Test.

## 4. P1-02 – Deaktivierter Admin

- **Ursache:** `RequireAdmin` zeigte nur einen Satz ohne Shell/Rückweg.
- **Lösung:** Eigene Seite im `AppShell` mit Erklärung („nichts ist kaputt“), Operator-Hinweis und
  Links zu Dashboard, Suche, Status. Das Loginformular wird bei deaktiviertem Admin nicht mehr
  angeboten.
- **Tests:** Live-Test auf `/tmp/opencode/kb-disabled` (Heading, Links, kein Overflow, kein Formular).

## 5. P1-03 – URL-Filter

- **Ursache:** Uncontrolled Selects + Optionen erst nach Fetch.
- **Lösung:** Formularzustand wird aus der URL initialisiert und bei History-Änderungen
  synchronisiert; Apply baut die URL aus dem State. Unbekannte Produktwerte bleiben als sichtbare
  Option erhalten und werden erklärt. Modus wird auf die erlaubten Werte begrenzt, `top_k` validiert.
- **Tests:** `search.spec.ts` (URL → Select, Apply erhält Filter).

## 6. P1-04 – Pagination

- **Ursache:** `offset` fehlte in Controller und Client.
- **Lösung:** `offset` (0–180) im `/api/search`; URL-Parameter `page`; `Pagination` mit
  First/Previous/Next/Last und Sprungfeld; Ergebniszähler; Reset bei neuer Suche.
- **Tests:** `search.spec.ts`, Live-API (offset 0 vs. 2).

## 7. P1-05 – PDF

- **Ursache:** Altbestand ohne Outline-Sektionen; alle Figuren gleichzeitig.
- **Lösung:**
  - `PdfPageService.outline()` liest die Bookmarks der Originaldatei über den vorhandenen
    `PdfOutlineParser` (inkl. Named Destinations), bounded Cache (64), Endpoint
    `/api/documents/{id}/pdf/outline`.
  - `pdfInfo` nutzt die echte Seitenzahl der Datei (1180 statt 1163).
  - Dokumentleser: Bookmark-Liste mit Seitenlink, 60 initial, „alle anzeigen“; Sektionen separat.
  - Figuren: `<details>`, 24 initial, lazy, „24 mehr“, Seitenlink.
  - Viewer: Kapitel-Dropdown, Seiten-Slider, echtes Seitenlimit, Lade-/Fehlerzustand, Erklärung bei
    fehlenden Bookmarks. Keine erfundene Kapitelstruktur.
- **Tests:** `pdf-status.spec.ts`, PDFBox-Auslesen (409 Einträge), Seitenhöhe 14.613 px.

## 8. P1-06 – Titelsuche

- **Ursache:** Repository/Controller hatten keinen Titelfilter.
- **Lösung:** `q` filtert `LOWER(title)` und `LOWER(uri)`; `sort` whitelisted
  (`title_asc/title_desc/chunks_desc`); `storedTotal` zählt alle Status; UI zeigt aktiv/gespeichert,
  Live-Filter mit 300 ms Debounce, 0-Chunk-Badge, Sortierung, Pagination.
- **Tests:** `DocumentsPageController`-Tests, `search.spec.ts`, Live-API (1 Treffer, 6.025/6.243).

## 9. P1-07 – Statusdarstellung

- **Ursache:** `String(value)` auf Objekten.
- **Lösung:** Rekursiver Renderer für Objekte/Arrays/Verschachtelungen, ISO-Zeitstempel lokal,
  Boolean als Yes/No, leer als „–“, Gruppierung nach Subsystem, Filterfeld.
- **Tests:** `pdf-status.spec.ts` (kein `[object Object]`, Gruppen, Filter).

## 10. P1-08 – Accessibility

- **Lösung:** Globale `role=status`/`aria-live=polite`-Region, Copy-Ansage, Toast-Region mit
  `aria-live`, Fokus auf `main` nach SPA-Navigation, Scroll-Restoration, Skip-Link bleibt erstes
  Element, Menü per Tastatur/Escape, sichtbare Fokuszustände.
- **Tests:** axe auf `/`, `/search`, `/documents`, `/status`, `/help`, `/admin/login`; Tastatur- und
  Fokustests in `responsive.spec.ts`; manuelle Sichtprüfung.
- **Grenze:** Kein echter Screenreader-Test (NVDA/JAWS/VoiceOver) möglich.

## 11. Weitere UI-Verbesserungen

| Bereich | Änderung |
|---|---|
| Modus | Label aus angeforderter Betriebsart; Deep wird nicht mehr „hybrid“ genannt |
| Ergebnisse | Inline-Validierung 1–20, `aria-invalid` |
| Scores | Aus der Hauptzeile entfernt, in „Ranking details“ |
| Schwache Treffer | Warnblock und gedämpfte Darstellung |
| Suche | Sprachhinweis am Feld, technische Details eingeklappt |
| Dokument | „Back“, „Back to search“, Metadaten in `<details>`, Chunk-Scroll, 0-Chunk-Hinweis |
| Quelle | Vor-/Zurück-Fenster, Fensterangabe, Zeilen-Key |
| PDF | Seiten-Slider, Kapitel, Ladezustand, Limit |
| Status | Gruppen, Filter, Formatierung |
| Theme | System/Dunkel/Hell zyklisch |
| Hilfe | `/help` mit Glossar, Workflow, Tastatur |
| Admin Shell | Navigation auf Telefonen eingeklappt („Show admin menu“), Desktop unverändert sticky |
| Admin Quellen | Filter, responsive Tabelle, Bestätigungsdialog für Disable/Enable |
| Admin Jobs | Typ-/Status-/Textfilter, Hinweis auf getrennte Historie, Error-Hinweis ohne Logpfad |
| Admin Backups | Restore-Anleitung, Aufbewahrungshinweis, responsive Tabelle |
| Admin Import | Format-, Größen-, Schema- und Backup-Hinweise |
| Admin Settings | Tooltips für Ranking-/DB-Parameter |
| Fehlertexte | Kein `KB_HOME/logs` mehr im Nutzertext; invalid_query als 400 |

## 12. Nicht geänderte Bereiche

- Kein Eingriff in Ingestion, Schema, Lucene-Ranking, MCP-Schema, Security-Konfiguration oder Korpus.
- Kein vollständiger Rescan; der produktive Index bleibt unverändert.
- Keine neuen Runtime-Abhängigkeiten im Frontend.
