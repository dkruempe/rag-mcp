---
status: active
updated: 2026-12-09
supersedes: []
---

# React-UI-Migration: vollständige Ablösung der HTML-Oberfläche

Ziel: eine einzige React-Oberfläche für alle öffentlichen und Admin-Funktionen. Spring Boot
bleibt der einzige Laufzeitprozess; Node ist nur Build-/Testwerkzeug.

## Leitentscheidungen

- React Router besitzt `/`, `/dashboard`, `/search`, `/documents`, `/document/**`, `/status`
  und `/admin/**`. `FrontendRouteFilter` liefert für diese GET-Routen `index.html` aus.
- Technische Endpunkte bleiben Spring: `/api/**`, `/assets/**`, `/ui/assets/**`,
  `/document/{id}/pdf`, `/pdf/page/**`, `/asset`, `/source/raw`, `/mcp`, `/oauth`,
  `/actuator`.
- `kb.ui.enabled=true` ist der Default. Die alten Renderer sind nur noch über
  `kb.ui.enabled=false` erreichbar und dienen ausschließlich bestehenden Controller-Tests
  als Kompatibilitätspfad. Sie sind keine Benutzeroberfläche mehr.
- Admin-Mutationen laufen über `/api/admin/**`, Session-Cookie + CSRF-Header. Der
  CSRF-Token wird über `/api/csrf` geholt und nur im Speicher gehalten.
- Keine Änderung an Retrieval, Ranking, Embeddings, Ingestion oder Evaluation.
- Die PDF-/Source-Rohdaten werden weiterhin von den bestehenden Spring-Endpunkten
  ausgeliefert; React lädt nur eine Seite bzw. ein Zeilenfenster.

## Feature-Matrix

| Funktion | Alte Implementierung | Neue React-Komponente | API | Status |
|---|---|---|---|---|
| Dashboard | `DashboardPageRenderer` | `features/dashboard/DashboardPage` | `GET /api/dashboard` | erledigt |
| Ingest-Fortschritt | `DashboardPageRenderer` + `app.js` | Dashboard-Card + `useProgressStream` | `GET /api/dashboard/progress/stream` (SSE), Polling-Fallback | erledigt |
| Suche/Start | `SearchPageRenderer` | `features/search/SearchPage` | `GET /api/search` | erledigt |
| Suchfilter | `SearchPageRenderer` | `SearchPage` | `GET /api/search` | erledigt |
| Treffer + Präsentation | `SearchPageRenderer`, `ChunkBodyRenderer` HTML | `ChunkBody` | `presentations` im Search-Response | erledigt |
| Answerability/Transparenz | `SearchPageRenderer` | `SearchPage` | `SearchResult` | erledigt |
| Zitat kopieren | `app.js` `data-copy` | `CopyButton` | – | erledigt |
| Dokumentliste | `DocumentsPageRenderer` | `features/documents/DocumentsPage` | `GET /api/documents` | erledigt |
| Dokumentenreader | `DocumentPageRenderer` | `features/document-viewer/DocumentPage` | `GET /api/documents/{id}` | erledigt |
| Reader-Outline/Chunks | `DocumentPageRenderer` | `DocumentPage` | `DocumentView` | erledigt |
| Reader-Assets | `DocumentPageRenderer` | `DocumentPage` | `/document/{id}/asset` | erledigt |
| Source-Viewer | `DocumentSourceRenderer` | `features/document-viewer/SourcePage` | `GET /api/documents/{id}/source` | erledigt |
| Source-Rohdatei | `DocumentSourceController.raw` | Link | `/document/{id}/source/raw` | erledigt |
| PDF-Viewer | `DocumentPdfViewerRenderer` | `features/document-viewer/PdfViewerPage` | `GET /api/documents/{id}/pdf` + Bild-Endpunkt | erledigt |
| PDF-Original | `DocumentPdfController` | Link | `/document/{id}/pdf` | erledigt |
| Status/Health | `StatusPageRenderer` | `features/status/StatusPage` | `GET /api/status` | erledigt |
| Navigation/Theme | `PageChrome` + `app.js` | `SiteHeader`, `useTheme` | – | erledigt |
| Admin-Login | `AdminLoginPageRenderer` | `features/auth/AdminLoginPage` | `POST /admin/login` (JSON), `GET /api/csrf` | erledigt |
| Admin-Logout | Form-POST | `AdminShell` | `POST /api/auth/logout` | erledigt |
| Admin-Übersicht | `AdminPageRenderer.overview` | `AdminOverviewPage` | `GET /api/admin/overview` | erledigt |
| Job-Liste/Detail | `AdminPageRenderer.jobs/job` | `AdminJobsPage`, `AdminJobPage` | `GET /api/admin/jobs/**` | erledigt |
| Job starten/abbrechen/retry | Form-POSTs | `JobLauncher`, Detail-Buttons | `POST /api/admin/jobs/**` | erledigt |
| Quellenliste | `AdminSourcePageRenderer.list` | `AdminSourcesPage` | `GET /api/admin/sources` (inkl. Dokumentanzahl) | erledigt |
| Quelle anlegen/bearbeiten | `AdminSourcePageRenderer.form` | `AdminSourceFormPage` | `GET/POST /api/admin/sources` | erledigt |
| Quelle testen/preview/ingest | Form-POSTs | `IngestWizard`, `JobMonitor` | `POST /api/admin/sources/{id}/test|ingest`, `POST /api/admin/jobs` | erledigt |
| Quelle enable/disable | Form-POSTs | `AdminSourcesPage` | `POST /api/admin/sources/{id}/enable|disable` | erledigt |
| Dokumenten-Admin | `AdminDocumentPageRenderer` | `AdminDocumentsPage` | `GET /api/admin/documents`, Status-POSTs | erledigt |
| Backup-Liste/verify/create | `AdminBackupPageRenderer` | `AdminBackupsPage` | `GET/POST /api/admin/backups` | erledigt |
| Import-Upload/pending/delete | `AdminImportPageRenderer` | `AdminImportPage` | `GET/POST /api/admin/import` | erledigt |
| Evaluation-Sets anzeigen | `AdminEvalPageRenderer` | `AdminEvalsPage` | `GET /api/admin/evals` (`runnable`-Flag, `products`-Abdeckung) | erledigt |
| Evaluation starten | Form-POST | `JobLauncher` | `POST /api/admin/evals` | erledigt |
| Eval-Report ansehen | `AdminEvalController.report` | `ReportPanel` | `GET /api/admin/evals/{name}/report.json` | erledigt |
| Läufe vergleichen | – (alt nur Tabelle) | `ComparePanel` | Report-JSON je Lauf | erledigt |
| Quality Gates | – | `ReportBody`/`GATES` | bestehende Report-Metriken | erledigt (Anzeige; Erzwingung `scripts/eval-gate.sh`) |
| Eval-Testfälle bearbeiten | – | `EvalSetEditor` + Raw-YAML | `GET/POST /api/admin/evals/sets` | erledigt (Formular + validiertes YAML) |
| Eval-Sets anlegen/löschen | – | `AdminEvalsPage` YAML editor | `GET/POST /api/admin/evals/sets`, `POST .../delete` | erledigt (Anlegen, Umbenennen, Löschen) |
| Retrieval-Profile vergleichen | – | – | – | **offen** (keine Profil-API) |
| PDF-Extraktionsqualität im UI | Reports/CLI | `ReportBody` | Report-JSON enthält Tabellenmetriken | erledigt |
| Restore | CLI/Container | Erklärung in Import/Backups | – | bewusst CLI |
| Admin-Settings | `AdminPageRenderer.settings` | `AdminSettingsPage` | `GET /api/admin/settings` | erledigt |
| Systemdiagnostik | Status/Health | `StatusPage`, Dashboard | `GET /api/status` | erledigt |
| Sessionablauf | Redirect | AuthProvider + 401-Handler | Session/CSRF | erledigt |
| CSRF | Form-`_csrf` | `apiRequest` Header | `GET /api/csrf` | erledigt |
| Alte Renderer entfernen | – | – | – | **offen** (Code bleibt als toter Kompatibilitätspfad) |
| Alte Assets entfernen | `app.css/app.js` | React-CSS | – | **offen** (nur bei `kb.ui.enabled=false`) |
| Performance-Messung Login | – | – | – | erledigt (in `docs/FRONTEND_DEVELOPMENT.md`) |

## Phasen

- **A – Fundament:** erledigt. AppShell, Router, API-Client, Auth, CSRF, ErrorBoundary,
  Design-Tokens, gemeinsame Primitives.
- **B – Öffentlich:** erledigt. Dashboard, Suche, Dokumente, Reader, Source, PDF, Status.
- **C – Admin-Grundfunktionen:** erledigt. Login, Overview, Jobs, Quellen, Dokumente,
  Import, Backup, Settings.
- **D – Evaluation Lab:** erledigt. Sets anzeigen, anlegen, bearbeiten, umbenennen und
  löschen (Formular plus validiertes YAML), Läufe starten, Reports, Vergleich, Gates und
  abgeleitete Qualitätskennzahlen. Profilvergleich bleibt offen, weil es dafür keinen
  Backend-Vertrag gibt.
- **E – Ablösung:** teilweise. React besitzt alle UI-Routen; Legacy-Renderer und alte
  Assets sind standardmäßig nicht erreichbar, aber noch nicht physisch gelöscht.

## Verifikation

```bash
cd frontend
npm run check
npm run test:e2e
cd ..
mvn -B -ntp -Pfrontend verify
```

Zusätzlich mit Playwright MCP: Dashboard, Suche, Admin-Login, Admin-Übersicht,
Dokumentenreader, Source-Viewer und PDF-Viewer bei 1280 px und 375 px prüfen.

Stand 2026-12-10: 19 Playwright-E2E-Tests grün, `mvn -Pfrontend clean verify` grün,
Installer-Suite 76/76 grün, Release-Tarball mit React-Bundle gebaut.
