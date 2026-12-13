# Phase 1 – Technische Bestandsaufnahme

**Gegenstand:** RAG-MCP (`kb`), Branch `feat/gui-ux-overhaul`, Stand `1f964a5`
**Datum:** 2026-12-13
**Arbeitsweise:** Quellcode, Tests, Build- und Laufzeitverhalten gelesen; keine Commits, keine Pushes,
keine Änderung des Korpus.

---

## 1. Architektur

| Schicht | Technik | Einstieg |
|---|---|---|
| Prozess / Modi | Java 21, Spring Boot 4.2 | `KbApplication`, `KbRuntime`, `config/ModeRunner` |
| Web-UI | React 19 + TypeScript + Vite, ausgeliefert unter `/ui` | `frontend/src/app/App.tsx`, `FrontendRouteFilter` |
| Server-API | Spring MVC, JSON unter `/api/**` | `web/*Controller`, `ApiExceptionHandler` |
| Suche | Lucene (BM25 + KNN), RRF, Rerank, Answerability | `search/SearchService`, `index/*`, `search/Answerability*` |
| Ablage | Derby (Standard) oder H2, Lucene als abgeleiteter Index | `store/jdbc`, `index` |
| PDF | PDFBox, seitengenaue Extraktion und Rendering | `web/pdf/PdfPageService`, `ingest/parse/PdfDocumentParser` |
| Admin | Spring Security Session + CSRF, eigene JSON-Endpunkte | `admin/*`, React `features/admin` |
| MCP | eigener Tool-Katalog, Bearer-Token | `mcp/*` (nicht Teil des UI-Audits) |

Der Server ist die einzige Laufzeitkomponente. Node/Vite sind ausschließlich Build-, Test- und
Entwicklungswerkzeuge. `KB_HOME` enthält Datenbank, Rohdaten, Lucene, Logs und Backups; pro `KB_HOME`
läuft genau ein Prozess.

## 2. Betroffene Komponenten

### 2.1 Responsive Shell

- `frontend/src/styles/global.css`, `frontend/src/styles/app.css`, `tokens.css`
- `components/layout/SiteHeader.tsx`, `AppShell.tsx`, `AdminShell.tsx`
- Tabellen in `features/documents`, `features/dashboard`, `features/admin/*`
- PDF-Viewer und Dokumentleser (`features/document-viewer`)

### 2.2 Answerability und Confidence

- `search/Answerability.java` (v1/v2/mixed/strict), `search/AnswerabilityGate.java`
- `search/SearchService.java`, `domain/SearchResult.java`, `web/SearchPageController.java`
- `frontend/src/features/search/SearchPage.tsx`
- `db/seed-term-alias.sql`, `search/QueryExpander.java`

### 2.3 Funktionale Befunde

- 404: `FrontendRouteFilter`, `app/NotFoundPage.tsx`, `ApiExceptionHandler`
- Admin deaktiviert: `app/RequireAdmin.tsx`, `features/auth/AdminLoginPage.tsx`
- URL-Filter: `features/search/SearchPage.tsx`
- Pagination: `SearchPageController`, `SearchService` (Offset war vorhanden, aber nicht exponiert),
  `components/navigation/Pagination.tsx`
- Titelsuche: `DocumentsPageController`, `DocumentRepository`/`JdbcDocumentRepository`,
  `features/documents/DocumentsPage.tsx`
- PDF: `DocumentApiController`, `web/pdf/PdfPageService`, `ingest/parse/PdfOutlineParser`,
  `DocumentPage.tsx`, `PdfViewerPage.tsx`
- Status: `features/status/StatusPage.tsx`
- Live-Regionen: `Toast.tsx`, `StateDisplay.tsx`, `CopyButton.tsx`, Shell

### 2.4 Nicht angefasste Kernbereiche

Ingestion-Pipeline, Schema, Lucene-Ranking, MCP-Schema, Sicherheitskonfiguration, Korpus. Änderungen
dort wären für die Auditbefunde nicht erforderlich gewesen.

## 3. Nachgewiesene Ursachen

| Befund | Ursache (belegt) | Nachweis |
|---|---|---|
| P0-01 Mobile Navigation | Tabellen und lange `<code>`-Inhalte erzwangen eine Dokumentbreite von 543–1102 px. `.stack`-Kinder und `.table-wrap` hatten `min-width: auto`; Tabellen und Quelltextzeilen konnten nicht schrumpfen. Der Burger lag dadurch rechts außerhalb des Viewports. | Messung `scrollWidth` vorher: `/` 543, `/search` 604, `/documents` 1102, `/document/102` 399–612. Nach `min-width:0` + Umbruchregeln: 0 Überläufe in 176 Messungen. |
| P0-02 SQL-Fall | `Answerability` erkannte „SELECT … FROM“ als Kommando-Phrase und meldete `identifier_absent`; gleichzeitig wurde die angezeigte Confidence durch eine IDF-Sicht ersetzt und erreichte 1.0. | API vorher: `answerable=false`, `reason=identifier_absent`, `confidence=1.0`, `coverageV1=1.0`. |
| P0-02 Deutsch | Der Glossar-Alias `starte → start` existierte nur für Produkt `zos`, nicht global. Die expandierte Query blieb „starte DB2-Subsystem?“, die Abdeckung lag bei 0.35/0.145 – unter der deutschen Schwelle 0.40, obwohl der Top-Treffer die richtige Passage war. | API vorher: `confidence=0.1449`, `answerable=false`, Top-Treffer `db2start – Start Db2`. |
| P1-404 | `FrontendRouteFilter` forwardete nur eine feste Routenliste. Unbekannte GET-Pfade fielen in den JSON-Fehlerhandler. | `/does-not-exist` → `application/json`, HTTP 404. |
| P1 Admin deaktiviert | `RequireAdmin` rendert den Hinweis ohne `AppShell`, ohne Navigation und ohne Rücklink. | Screenshot `shots/18-404.png`/Audit SCREEN-19; Code `RequireAdmin.tsx`. |
| P1 URL-Filter | Die Selects nutzten `defaultValue`; Optionen und URL-Werte wurden erst nach dem Fetch geladen. Ein Apply sendete die leere DOM-Auswahl. | Reproduktion `/search?q=db2start&product=db2-luw`: Select „Any product“, Apply entfernt `product`. |
| P1 Pagination | `offset` war im Service vorhanden, aber weder im API-Controller noch im Client exponiert. | `SearchPageController` hatte keinen `offset`-Parameter. |
| P1 Titelsuche | `findSummaries` filterte nur Quelle/Produkt/Sprache; ein Titelfilter existierte im Repository nicht. | `JdbcDocumentRepository.appendSummaryFilters`. |
| P1 [object Object] | `StatusPage` renderte `String(value)` für verschachtelte Objekte. | Code vorher, Screenshot `shots/16-status.png`. |
| P1 PDF-Navigation | Der Parser kann Named Destinations auflösen, aber der gespeicherte Bestand von Dokument 102 stammt aus einem älteren Ingest-Lauf: nur eine Sektion. Die PDF selbst enthält 409 Bookmarks. | PDFBox-Auslesen der Rohdatei: 409 Einträge; API `/api/documents/102` lieferte 1 Outline-Eintrag. |
| P1 PDF-Figuren | Alle 434 Assets wurden gleichzeitig in ein Raster gerendert. | Seitenhöhe 35.571 px im Audit; nach Ein-Klapp-Lösung 14.613 px. |
| P1 aria-live | Nur Ladezustand/Fehler hatten Rollen; Ergebniszahl, „Copied“ und Navigationswechsel wurden nicht angekündigt. | Kein `aria-live` außer `LoadingState`/`ErrorState`. |

## 4. Vermutete, nicht abschließend bewiesene Ursachen

- Der Unterschied 6.243 (Dashboard) vs. 6.025 (Dokumentliste) ist Status-bedingt (aktive Dokumente vs.
  alle Zeilen). Die UI zeigt seit dieser Runde beide Zahlen; die genaue Verteilung nach Status wurde
  nicht separat aufgeschlüsselt.
- Die Rohmarkup-Reste (`xref:…`) in einzelnen AsciiDoc-Chunks stammen vermutlich aus einem Ingest vor
  der Parser-Korrektur. `AsciiDocParser` ersetzt `xref` heute; bestehende Chunks brauchen einen
  `--kb.full-rescan=true`. Das wurde nicht ausgeführt (Korpus unangetastet).
- Die langsame erste PDF-Seite entsteht durch vollständiges PDF-Parsen pro Seite; `PdfPageService`
  cached danach. Nicht profiliert.

## 5. Abhängigkeiten und Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| `mvn package` ohne `-Pfrontend` enthält kein React-Bundle | UI fällt auf Legacy-Controller zurück | Prüfungen immer mit `-Pfrontend`; Jar-Status im Testbericht |
| Ein Prozess pro `KB_HOME` | Eval/Backup/Restore blockieren `serve` | Tests auf separaten `KB_HOME`; Server vor CLI gestoppt |
| PDF-Parsing ist teuer | Outline-Endpunkt könnte bei jedem Aufruf parsen | Lazy-Endpunkt mit bounded Cache (64 Dokumente) |
| Answerability ist eine Heuristik | FPR/TPR bleiben messbar begrenzt | Eval mit Negativ-Set; Status statt nur Boolean |
| Vollständiger Rescan dauert lange und ist riskant | Parser-Verbesserungen erreichen Altbestand nicht | Nicht ausgeführt; als offener Punkt dokumentiert |
| Keine echte Screenreader-Hardware | WCAG-Aussage bleibt teilweise automatisiert | axe + Tastatur + manuelle Fokusprüfung; Einschränkung dokumentiert |

## 6. Vorhandene Tests (Ausgangsbasis)

- 1.898 Java-Tests (Surefire), davon 24 übersprungen (PDF/ONNX opt-in).
- Vitest: 6 Dateien/10 Tests; Playwright: Smoke, Accessibility (axe), Admin/Ingest/Backup/Eval/Optimizer.
- `scripts/check-docs.sh`, `check-anchors.sh`, `check-eval-fixtures.sh`, `check-test-count.sh`, PMD 7.
- E2E-Infrastruktur startet eine isolierte Instanz mit temporärem `KB_HOME` (`scripts/e2e-server.sh`).

## 7. Fehlende Tests (Ausgangsbasis)

- Keine Responsive-/Reflow-Prüfung über alle Masken und Viewports.
- Keine Regressionstests für die beiden Audit-Answerability-Fälle.
- Keine UI-Tests für URL-Filter, Pagination, 404, deaktivierten Admin, Status-Detailobjekte.
- Keine PDF-Outline-/Figuren-Tests.
- Keine Prüfung der Live-Regionen oder des Fokus nach SPA-Navigation.

## 8. Implementierungsstrategie

1. **Welle 1 (P0):** responsive Grundregeln zentral in `global.css`/`app.css`; Answerability um
   Status, generische Query-Erkennung, konsistente Confidence und Glossar-Aliase erweitern.
2. **Welle 2 (P1):** 404-Fallback im Filter, Admin-Disabled-Seite im Shell, URL-gesteuerte Formulare,
   Offset-Pagination, Titelsuche im Repository/Controller/UI, Status-Renderer.
3. **Welle 3:** PDF-Outline-Endpunkt auf Basis der vorhandenen `PdfOutlineParser`-Logik, Figuren
   einklappen und seitenweise nachladen, Viewer mit Slider/Bookmark-Sprung.
4. **Welle 4:** Live-Region, Fokus/Scroll-Restoration, Tastatur, technische Details einklappen,
   schwache Treffer dämpfen.
5. **Welle 5:** Hilfe/Glossar, Theme-Dreistufigkeit, Admin-Bestätigungen, Import-/Backup-Hinweise,
   Settings-Tooltips, Job-Filter.
6. **Verifikation:** Java-Regressionen, Vitest, axe, Playwright-E2E mit API-Mocks, 176
   Viewport-Messungen über 22 Masken, isolierte CLI-Drills für Ingest/Backup/Verify/Restore/Eval.

Die Reihenfolge folgt dem Audit: erst Grundbenutzbarkeit und Vertrauen, dann Zustandskorrektheit, dann
Dokumente/PDF, dann Accessibility und Feinschliff.
